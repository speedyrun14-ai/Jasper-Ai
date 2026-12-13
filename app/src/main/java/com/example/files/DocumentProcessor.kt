package com.example.files

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.local.SavedDocumentEntity
import com.example.data.model.AttachmentInfo
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlin.math.max
import kotlin.math.roundToInt

class DocumentProcessor(private val context: Context) {

    init {
        runCatching { PDFBoxResourceLoader.init(context.applicationContext) }
    }

    data class ProcessedAttachmentResult(
        val attachment: AttachmentInfo,
        val savedDocument: SavedDocumentEntity?,
        val extraImageAttachments: List<AttachmentInfo> = emptyList()
    )

    suspend fun processDocumentUri(
        userId: String,
        uri: Uri,
        isImage: Boolean = false
    ): Result<ProcessedAttachmentResult> = withContext(Dispatchers.IO) {
        try {
            val cr = context.contentResolver
            val fallbackSegment = uri.lastPathSegment
                ?.substringAfterLast('/')
                ?.takeIf { it.isNotBlank() }
            var fileName = fallbackSegment ?: if (isImage) "image.jpg" else "document"
            var sizeBytes = 0L
            val mimeType = cr.getType(uri) ?: if (isImage) "image/jpeg" else "application/octet-stream"

            cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) fileName = cursor.getString(nameIdx) ?: fileName
                        if (sizeIdx >= 0) sizeBytes = cursor.getLong(sizeIdx)
                    }
                }

            // Cap single document processing at 25 MB for mobile memory safety
            if (sizeBytes > 25L * 1024L * 1024L) {
                return@withContext Result.failure(
                    IllegalArgumentException("File '$fileName' is ${formatFileSize(sizeBytes)}, exceeding the 25 MB limit.")
                )
            }

            if (isImage || mimeType.startsWith("image/")) {
                return@withContext processImageAttachment(userId, uri, fileName, mimeType)
            }

            val lowerName = fileName.lowercase(Locale.ROOT)
            val isPdf = mimeType == "application/pdf" || lowerName.endsWith(".pdf")
            val isDocx = mimeType == MIME_DOCX || lowerName.endsWith(".docx")
            val isXlsx = mimeType == MIME_XLSX || lowerName.endsWith(".xlsx")
            val isPptx = mimeType == MIME_PPTX || lowerName.endsWith(".pptx")
            val isDoc = mimeType == MIME_DOC || lowerName.endsWith(".doc")
            val isXls = mimeType == MIME_XLS || lowerName.endsWith(".xls")
            val isPpt = mimeType == MIME_PPT || lowerName.endsWith(".ppt")
            val isTextLike = mimeType.startsWith("text/") ||
                mimeType == "application/json" ||
                mimeType == "application/xml" ||
                TEXT_AND_CODE_EXTENSIONS.any { ext -> lowerName.endsWith(ext) }

            if (!isPdf && !isDocx && !isXlsx && !isPptx && !isDoc && !isXls && !isPpt && !isTextLike) {
                return@withContext Result.failure(
                    IllegalArgumentException(
                        "Unsupported file type '$fileName'. Supported formats: images (JPG, PNG, WebP), PDF, DOC, DOCX, XLS, XLSX, PPT, PPTX, TXT, MD, CSV, JSON, XML, and code files."
                    )
                )
            }

            val isCsv = mimeType == "text/csv" || lowerName.endsWith(".csv") || lowerName.endsWith(".tsv")
            val isJson = mimeType == "application/json" || lowerName.endsWith(".json")

            var pageCount = 1
            val extractedText = when {
                isPdf -> {
                    val pdfText = try {
                        openUriStream(uri)?.use { stream ->
                            PDDocument.load(stream).use { pdDoc ->
                                pageCount = pdDoc.numberOfPages.coerceAtLeast(1)
                                val stripper = PDFTextStripper().apply {
                                    sortByPosition = true
                                    endPage = minOf(pageCount, 40)
                                }
                                stripper.getText(pdDoc).trim()
                            }
                        } ?: ""
                    } catch (_: InvalidPasswordException) {
                        return@withContext Result.failure(
                            IllegalStateException("'$fileName' is password-protected. Please remove the password and try again.")
                        )
                    } catch (_: Exception) {
                        ""
                    }
                    if (pdfText.isNotBlank()) {
                        pdfText
                    } else {
                        // Scanned / image-only PDF: render pages to compressed JPEGs for multimodal visual inspection
                        val renderedPages = renderScannedPdfPages(userId, uri, fileName)
                        if (renderedPages.isNotEmpty()) {
                            return@withContext Result.success(
                                ProcessedAttachmentResult(
                                    attachment = renderedPages.first(),
                                    savedDocument = null,
                                    extraImageAttachments = renderedPages.drop(1)
                                )
                            )
                        }
                        ""
                    }
                }
                isDocx -> {
                    openUriStream(uri)?.use { stream ->
                        val (text, sections) = extractDocxText(stream)
                        pageCount = sections
                        text
                    } ?: ""
                }
                isXlsx -> {
                    openUriStream(uri)?.use { stream ->
                        val (text, sheets) = extractXlsxText(stream)
                        pageCount = sheets
                        text
                    } ?: ""
                }
                isPptx -> {
                    openUriStream(uri)?.use { stream ->
                        val (text, slides) = extractPptxText(stream)
                        pageCount = slides
                        text
                    } ?: ""
                }
                isDoc -> {
                    openUriStream(uri)?.use { stream ->
                        val (text, sections) = extractLegacyDocText(stream)
                        pageCount = sections
                        text
                    } ?: ""
                }
                isXls -> {
                    openUriStream(uri)?.use { stream ->
                        val (text, sheets) = extractLegacyXlsText(stream)
                        pageCount = sheets
                        text
                    } ?: ""
                }
                isPpt -> {
                    openUriStream(uri)?.use { stream ->
                        val (text, slides) = extractLegacyPptText(stream)
                        pageCount = slides
                        text
                    } ?: ""
                }
                else -> {
                    val rawText = openUriStream(uri)?.use { stream ->
                        BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                            val sb = StringBuilder()
                            var line = reader.readLine()
                            while (line != null && sb.length < 150_000) {
                                sb.appendLine(line)
                                line = reader.readLine()
                            }
                            sb.toString().removePrefix("\uFEFF").trim()
                        }
                    } ?: ""
                    when {
                        isCsv && rawText.isNotBlank() -> extractCsvOrTsvText(rawText, delimiter = if (lowerName.endsWith(".tsv")) '\t' else ',')
                        isJson && rawText.isNotBlank() -> formatJsonSafely(rawText)
                        else -> rawText
                    }
                }
            }

            if (extractedText.isBlank()) {
                return@withContext Result.failure(
                    IllegalStateException(
                        "No readable text was found in '$fileName'. Make sure the file is not encrypted, empty, or corrupted."
                    )
                )
            }

            val trimmedText = extractedText.take(120_000)
            val wordCount = trimmedText.split(Regex("\\s+")).count { it.isNotBlank() }
            val resolvedSize = sizeBytes.takeIf { it > 0L } ?: trimmedText.toByteArray().size.toLong()
            val docId = UUID.randomUUID().toString()
            val savedDoc = SavedDocumentEntity(
                id = docId,
                userId = userId,
                name = fileName,
                mimeType = mimeType,
                sizeBytes = resolvedSize,
                sourceUri = uri.toString(),
                extractedText = trimmedText,
                wordCount = wordCount,
                pageCount = pageCount,
                createdAtMillis = System.currentTimeMillis()
            )
            val attachment = AttachmentInfo(
                id = UUID.randomUUID().toString(),
                name = fileName,
                mimeType = mimeType,
                sizeBytes = savedDoc.sizeBytes,
                localUri = uri.toString(),
                isImage = false,
                extractedPreview = trimmedText.take(360),
                savedDocumentId = docId
            )

            Result.success(ProcessedAttachmentResult(attachment, savedDoc))
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException("Could not open this document cleanly. Please verify the file is valid and try again.", e)
            )
        }
    }

    internal fun extractCsvOrTsvText(raw: String, delimiter: Char = ','): String {
        val clean = raw.removePrefix("\uFEFF").trim()
        if (clean.isEmpty()) return ""
        val rows = clean.lineSequence()
            .filter { it.isNotBlank() }
            .take(500)
            .map { parseCsvRow(it, delimiter) }
            .toList()
        if (rows.isEmpty()) return clean
        val tableBlock = buildString {
            val header = rows.first()
            if (header.isNotEmpty()) {
                appendLine("| " + header.joinToString(" | ") + " |")
                appendLine("| " + header.joinToString(" | ") { "---" } + " |")
            }
            rows.drop(1).forEach { cols ->
                if (cols.isNotEmpty()) {
                    appendLine("| " + cols.joinToString(" | ") + " |")
                }
            }
        }.trim()
        // Include compact raw lines for small files so both table and exact CSV searches succeed.
        return if (clean.length <= 24_000) {
            "$tableBlock\n\n$clean"
        } else {
            tableBlock
        }
    }

    private fun parseCsvRow(line: String, delimiter: Char): List<String> {
        val cells = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        cur.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == delimiter && !inQuotes -> {
                    cells += cur.toString().trim()
                    cur.clear()
                }
                else -> cur.append(ch)
            }
            i++
        }
        cells += cur.toString().trim()
        return cells
    }

    internal fun formatJsonSafely(raw: String): String {
        val trimmed = raw.removePrefix("\uFEFF").trim()
        if (trimmed.length > 40_000) return trimmed
        return runCatching {
            when {
                trimmed.startsWith("{") -> JSONObject(trimmed).toString(2)
                trimmed.startsWith("[") -> JSONArray(trimmed).toString(2)
                else -> trimmed
            }
        }.getOrDefault(trimmed)
    }

    internal fun renderScannedPdfPages(
        userId: String,
        uri: Uri,
        originalFileName: String
    ): List<AttachmentInfo> {
        val pfd = runCatching {
            when (uri.scheme) {
                "file" -> uri.path?.let {
                    android.os.ParcelFileDescriptor.open(File(it), android.os.ParcelFileDescriptor.MODE_READ_ONLY)
                }
                else -> context.contentResolver.openFileDescriptor(uri, "r")
            }
        }.getOrNull() ?: return emptyList()

        val attachments = mutableListOf<AttachmentInfo>()
        val userDir = File(context.filesDir, "jasper_attachments/${sanitizeSegment(userId)}")
        if (!userDir.exists()) userDir.mkdirs()

        val baseTitle = originalFileName.substringBeforeLast('.').ifBlank { "document" }

        pfd.use { descriptor ->
            runCatching {
                PdfRenderer(descriptor).use { renderer ->
                    val pagesToRender = minOf(renderer.pageCount, MAX_SCANNED_PDF_PAGES)
                    for (pageIdx in 0 until pagesToRender) {
                        renderer.openPage(pageIdx).use { page ->
                            val scale = MAX_PDF_PAGE_DIMENSION.toFloat() / max(page.width, page.height).coerceAtLeast(1)
                            val targetW = (page.width * scale.coerceAtMost(2.5f)).roundToInt().coerceAtLeast(1)
                            val targetH = (page.height * scale.coerceAtMost(2.5f)).roundToInt().coerceAtLeast(1)
                            val bitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                            try {
                                val canvas = Canvas(bitmap)
                                canvas.drawColor(Color.WHITE)
                                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                                val attachmentId = UUID.randomUUID().toString()
                                val outFile = File(userDir, "$attachmentId.jpg")
                                FileOutputStream(outFile).use { fos ->
                                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 90, fos)) {
                                        throw IllegalStateException("Failed to write rendered PDF page")
                                    }
                                }
                                attachments += AttachmentInfo(
                                    id = attachmentId,
                                    name = "$baseTitle (Page ${pageIdx + 1}).jpg",
                                    mimeType = "image/jpeg",
                                    sizeBytes = outFile.length(),
                                    localUri = Uri.fromFile(outFile).toString(),
                                    isImage = true,
                                    extractedPreview = ""
                                )
                            } finally {
                                if (!bitmap.isRecycled) bitmap.recycle()
                            }
                        }
                    }
                }
            }
        }
        return attachments
    }

    internal fun extractDocxText(inputStream: InputStream): Pair<String, Int> {
        val docBytes = readZipEntries(inputStream, setOf("word/document.xml"))
        val xml = docBytes["word/document.xml"] ?: return "" to 1
        val parser = newXmlParser(xml)
        val sb = StringBuilder()
        var paragraphHasText = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT && sb.length < 130_000) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (localXmlName(parser.name)) {
                        "t" -> {
                            val text = runCatching { parser.nextText() }.getOrDefault("")
                            if (text.isNotEmpty()) {
                                sb.append(text)
                                paragraphHasText = true
                            }
                        }
                        "tab" -> sb.append('\t')
                        "br" -> sb.append('\n')
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (localXmlName(parser.name)) {
                        "p" -> {
                            if (paragraphHasText) {
                                sb.append('\n')
                                paragraphHasText = false
                            }
                        }
                        "tc" -> sb.append('\t')
                        "tr" -> sb.append('\n')
                    }
                }
            }
            event = parser.next()
        }
        val text = sb.toString().replace(Regex("\\n{3,}"), "\n\n").trim()
        val approxPages = (text.length / 2400).coerceAtLeast(1)
        return text to approxPages
    }

    internal fun extractXlsxText(inputStream: InputStream): Pair<String, Int> {
        val entries = readZipEntries(inputStream) { name ->
            name == "xl/sharedStrings.xml" ||
                name == "xl/workbook.xml" ||
                (name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml"))
        }
        val sharedStrings = entries["xl/sharedStrings.xml"]?.let(::parseSharedStrings) ?: emptyList()
        val sheetNames = entries["xl/workbook.xml"]?.let(::parseWorkbookSheetNames) ?: emptyList()
        val sheetKeys = entries.keys
            .filter { it.startsWith("xl/worksheets/sheet") && it.endsWith(".xml") }
            .sortedBy { extractTrailingNumber(it) }

        if (sheetKeys.isEmpty()) return "" to 1

        val sb = StringBuilder()
        sheetKeys.forEachIndexed { idx, key ->
            val xml = entries[key] ?: return@forEachIndexed
            val rows = parseWorksheetRows(xml, sharedStrings)
            if (rows.isNotEmpty()) {
                val resolvedTitle = sheetNames.getOrNull(idx)?.takeIf { it.isNotBlank() }
                if (sheetKeys.size > 1 || resolvedTitle != null) {
                    val heading = if (resolvedTitle != null) {
                        "### Sheet ${idx + 1}: $resolvedTitle"
                    } else {
                        "### Sheet ${idx + 1}"
                    }
                    sb.appendLine(heading)
                }
                rows.forEach { row ->
                    if (sb.length < 130_000) {
                        sb.appendLine(row.joinToString(" | "))
                    }
                }
                sb.appendLine()
            }
        }
        return sb.toString().trim() to sheetKeys.size.coerceAtLeast(1)
    }

    internal fun extractPptxText(inputStream: InputStream): Pair<String, Int> {
        val entries = readZipEntries(inputStream) { name ->
            name.startsWith("ppt/slides/slide") && name.endsWith(".xml")
        }
        val slideKeys = entries.keys
            .filter { it.startsWith("ppt/slides/slide") && it.endsWith(".xml") }
            .sortedBy { extractTrailingNumber(it) }

        if (slideKeys.isEmpty()) return "" to 1

        val sb = StringBuilder()
        slideKeys.forEachIndexed { idx, key ->
            val xml = entries[key] ?: return@forEachIndexed
            val slideText = parseSlideText(xml)
            if (slideText.isNotBlank() && sb.length < 130_000) {
                sb.appendLine("Slide ${idx + 1}:")
                sb.appendLine(slideText)
                sb.appendLine()
            }
        }
        return sb.toString().trim() to slideKeys.size.coerceAtLeast(1)
    }

    internal fun extractLegacyDocText(inputStream: InputStream): Pair<String, Int> {
        val raw = readBoundedBytes(inputStream, MAX_TOTAL_ZIP_BYTES.toInt())
        if (raw.isEmpty()) return "" to 1

        // Handle RTF or HTML saved with a .doc extension
        val headAscii = raw.copyOfRange(0, minOf(raw.size, 64)).toString(Charsets.ISO_8859_1).trimStart()
        if (headAscii.startsWith("{\\rtf", ignoreCase = true)) {
            val rtfText = stripBasicRtf(raw.toString(Charsets.UTF_8))
            return rtfText to (rtfText.length / 2400).coerceAtLeast(1)
        }
        if (headAscii.startsWith("<html", ignoreCase = true) || headAscii.startsWith("<!doctype", ignoreCase = true)) {
            val plain = raw.toString(Charsets.UTF_8)
                .replace(Regex("(?is)<style.*?</style>|<script.*?</script>"), " ")
                .replace(Regex("<[^>]+>"), " ")
                .replace(Regex("\\s+"), " ")
                .trim()
            return plain to (plain.length / 2400).coerceAtLeast(1)
        }

        // Standard OLE2 Word 97-2003 binary (.doc)
        val streams = readOle2Streams(raw)
        val wordStream = streams["WordDocument"] ?: return "" to 1
        // Check Word FIB fEncrypted flag (byte 11 bit 0x01 after 10-byte prefix -> offset 11 bit 0)
        if (wordStream.size > 12 && (wordStream[11].toInt() and 0x01) != 0) {
            return "" to 1
        }
        val text = extractReadableWordBinaryText(wordStream)
        val approxPages = (text.length / 2400).coerceAtLeast(1)
        return text to approxPages
    }

    internal fun extractLegacyXlsText(inputStream: InputStream): Pair<String, Int> {
        val raw = readBoundedBytes(inputStream, MAX_TOTAL_ZIP_BYTES.toInt())
        if (raw.isEmpty()) return "" to 1
        val streams = readOle2Streams(raw)
        val workbook = streams["Workbook"] ?: streams["Book"] ?: return "" to 1
        val extracted = extractBiffWorkbookText(workbook)
        return extracted.first to extracted.second.coerceAtLeast(1)
    }

    internal fun extractLegacyPptText(inputStream: InputStream): Pair<String, Int> {
        val raw = readBoundedBytes(inputStream, MAX_TOTAL_ZIP_BYTES.toInt())
        if (raw.isEmpty()) return "" to 1
        val streams = readOle2Streams(raw)
        val pptStream = streams["PowerPoint Document"] ?: return "" to 1
        return extractPowerPointAtomsText(pptStream)
    }

    private fun readBoundedBytes(inputStream: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val read = inputStream.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (read <= 0) break
            out.write(buf, 0, read)
            total += read
        }
        return out.toByteArray()
    }

    private fun readOle2Streams(data: ByteArray): Map<String, ByteArray> {
        if (data.size < 512) return emptyMap()
        val magic = byteArrayOf(
            0xD0.toByte(), 0xCF.toByte(), 0x11.toByte(), 0xE0.toByte(),
            0xA1.toByte(), 0xB1.toByte(), 0x1A.toByte(), 0xE1.toByte()
        )
        for (i in magic.indices) {
            if (data[i] != magic[i]) return emptyMap()
        }

        val sectorShift = leU16(data, 0x1E)
        val sectorSize = (1 shl sectorShift).coerceIn(512, 4096)
        val miniSectorShift = leU16(data, 0x20)
        val miniSectorSize = (1 shl miniSectorShift).coerceIn(64, 512)
        val firstDirSector = leI32(data, 0x30)
        val miniStreamCutoff = leI32(data, 0x38).takeIf { it > 0 } ?: 4096

        fun sectorOffset(sector: Int): Int = (sector + 1) * sectorSize

        // Read DIFAT sectors + 109 inline FAT sector IDs at 0x4C
        val fatSectorIds = mutableListOf<Int>()
        for (i in 0 until 109) {
            val sid = leI32(data, 0x4C + i * 4)
            if (sid >= 0) fatSectorIds += sid
        }
        var difatSid = leI32(data, 0x44)
        var difatGuard = 0
        while (difatSid >= 0 && difatGuard++ < 32) {
            val off = sectorOffset(difatSid)
            if (off + sectorSize > data.size) break
            val entriesPerSec = (sectorSize / 4) - 1
            for (i in 0 until entriesPerSec) {
                val sid = leI32(data, off + i * 4)
                if (sid >= 0) fatSectorIds += sid
            }
            difatSid = leI32(data, off + entriesPerSec * 4)
        }

        val fat = ArrayList<Int>(fatSectorIds.size * (sectorSize / 4))
        for (sid in fatSectorIds) {
            val off = sectorOffset(sid)
            if (off < 0 || off + sectorSize > data.size) continue
            for (p in 0 until sectorSize step 4) {
                fat += leI32(data, off + p)
            }
        }
        if (fat.isEmpty()) return emptyMap()

        fun readSectorChain(startSector: Int, maxLen: Int = MAX_TOTAL_ZIP_BYTES.toInt()): ByteArray {
            if (startSector < 0) return ByteArray(0)
            val out = ByteArrayOutputStream()
            val visited = HashSet<Int>()
            var cur = startSector
            while (cur >= 0 && cur < fat.size && visited.add(cur) && out.size() < maxLen) {
                val off = sectorOffset(cur)
                if (off < 0 || off + sectorSize > data.size) break
                out.write(data, off, minOf(sectorSize, maxLen - out.size()))
                cur = fat[cur]
            }
            return out.toByteArray()
        }

        val dirBytes = readSectorChain(firstDirSector)
        if (dirBytes.size < 128) return emptyMap()

        // Root entry holds mini-stream container
        val rootStartSector = leI32(dirBytes, 0x74)
        val rootSize = leI32(dirBytes, 0x78).coerceIn(0, MAX_TOTAL_ZIP_BYTES.toInt())
        val firstMiniFatSector = leI32(data, 0x3C)
        val miniFatBytes = readSectorChain(firstMiniFatSector)
        val miniFat = IntArray(miniFatBytes.size / 4) { idx -> leI32(miniFatBytes, idx * 4) }
        val miniStream = if (rootStartSector >= 0 && rootSize > 0) {
            readSectorChain(rootStartSector, rootSize)
        } else ByteArray(0)

        fun readMiniChain(startMini: Int, size: Int): ByteArray {
            if (startMini < 0 || miniStream.isEmpty() || miniFat.isEmpty()) return ByteArray(0)
            val out = ByteArrayOutputStream()
            val visited = HashSet<Int>()
            var cur = startMini
            while (cur >= 0 && cur < miniFat.size && visited.add(cur) && out.size() < size) {
                val off = cur * miniSectorSize
                if (off < 0 || off >= miniStream.size) break
                val take = minOf(miniSectorSize, miniStream.size - off, size - out.size())
                out.write(miniStream, off, take)
                cur = miniFat[cur]
            }
            return out.toByteArray()
        }

        val result = linkedMapOf<String, ByteArray>()
        var pos = 0
        while (pos + 128 <= dirBytes.size) {
            val type = dirBytes[pos + 0x42].toInt() and 0xFF
            val nameLen = leU16(dirBytes, pos + 0x40).coerceIn(0, 64)
            if (type == 2 && nameLen >= 2) {
                val name = String(dirBytes, pos, nameLen - 2, Charsets.UTF_16LE).trim('\u0000')
                val startSec = leI32(dirBytes, pos + 0x74)
                val sizeLow = leI32(dirBytes, pos + 0x78).coerceIn(0, MAX_TOTAL_ZIP_BYTES.toInt())
                if (name.isNotBlank() && sizeLow > 0) {
                    val streamBytes = if (sizeLow < miniStreamCutoff && miniStream.isNotEmpty()) {
                        readMiniChain(startSec, sizeLow)
                    } else {
                        val full = readSectorChain(startSec, sizeLow)
                        if (full.size > sizeLow) full.copyOf(sizeLow) else full
                    }
                    if (streamBytes.isNotEmpty()) {
                        result[name] = streamBytes
                    }
                }
            }
            pos += 128
        }
        return result
    }

    private fun extractReadableWordBinaryText(wordStream: ByteArray): String {
        // Prefer FIB CCPText region if valid, otherwise scan cleanly for Unicode & ANSI text runs
        val segments = mutableListOf<String>()
        var i = 0
        val asciiBuf = StringBuilder()
        fun flushAscii() {
            val s = asciiBuf.toString().trim()
            if (s.length >= 6 && s.any { it.isLetter() }) {
                segments += s
            }
            asciiBuf.clear()
        }
        // Scan WordDocument stream starting after 68-byte FIB base if larger
        val startOffset = if (wordStream.size > 512) 512 else 0
        i = startOffset
        while (i + 1 < wordStream.size && segments.sumOf { it.length } < 130_000) {
            val b0 = wordStream[i].toInt() and 0xFF
            val b1 = wordStream[i + 1].toInt() and 0xFF
            if (b1 == 0 && (b0 in 32..126 || b0 == 10 || b0 == 13 || b0 == 9)) {
                asciiBuf.append(if (b0 == 13) '\n' else b0.toChar())
                i += 2
            } else if ((b0 in 32..126 || b0 == 10 || b0 == 13) && (b1 in 32..126 || b1 == 10 || b1 == 13)) {
                asciiBuf.append(if (b0 == 13) '\n' else b0.toChar())
                asciiBuf.append(if (b1 == 13) '\n' else b1.toChar())
                i += 2
            } else {
                flushAscii()
                i++
            }
        }
        flushAscii()
        return segments
            .filterNot { it.startsWith("Root Entry") || it.startsWith("Microsoft Word") }
            .distinct()
            .joinToString("\n\n")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    internal fun extractBiffWorkbookText(workbook: ByteArray): Pair<String, Int> {
        val sb = StringBuilder()
        var sheetCount = 0
        var pos = 0
        while (pos + 4 <= workbook.size && sb.length < 130_000) {
            val recId = leU16(workbook, pos)
            val recLen = leU16(workbook, pos + 2)
            val dataStart = pos + 4
            if (dataStart + recLen > workbook.size) break
            when (recId) {
                0x0085 -> { // BOUNDSHEET
                    sheetCount++
                    if (recLen > 8) {
                        val strLen = workbook[dataStart + 6].toInt() and 0xFF
                        val flags = workbook[dataStart + 7].toInt() and 0xFF
                        val isUnicode = (flags and 0x01) != 0
                        val nameStart = dataStart + 8
                        val byteCount = if (isUnicode) strLen * 2 else strLen
                        if (nameStart + byteCount <= dataStart + recLen) {
                            val title = String(
                                workbook,
                                nameStart,
                                byteCount,
                                if (isUnicode) Charsets.UTF_16LE else Charsets.ISO_8859_1
                            ).trim()
                            if (title.isNotBlank()) sb.appendLine("### $title")
                        }
                    }
                }
                0x00FC -> { // SST Shared String Table
                    if (recLen >= 8) {
                        val uniqueCount = leI32(workbook, dataStart + 4).coerceIn(0, 10_000)
                        var sPos = dataStart + 8
                        val endPos = dataStart + recLen
                        for (idx in 0 until uniqueCount) {
                            if (sPos + 3 > endPos) break
                            val charCount = leU16(workbook, sPos)
                            val flags = workbook[sPos + 2].toInt() and 0xFF
                            sPos += 3
                            val isUnicode = (flags and 0x01) != 0
                            val hasExt = (flags and 0x04) != 0
                            val hasRich = (flags and 0x08) != 0
                            val richRuns = if (hasRich && sPos + 2 <= endPos) {
                                leU16(workbook, sPos).also { sPos += 2 }
                            } else 0
                            val extSize = if (hasExt && sPos + 4 <= endPos) {
                                leI32(workbook, sPos).coerceAtLeast(0).also { sPos += 4 }
                            } else 0
                            val textBytes = if (isUnicode) charCount * 2 else charCount
                            if (sPos + textBytes > endPos) break
                            val str = String(
                                workbook,
                                sPos,
                                textBytes,
                                if (isUnicode) Charsets.UTF_16LE else Charsets.ISO_8859_1
                            ).trim()
                            sPos += textBytes + (richRuns * 4) + extSize
                            if (str.isNotBlank() && sb.length < 130_000) {
                                sb.appendLine(str)
                            }
                        }
                    }
                }
                0x0204 -> { // LABEL
                    if (recLen > 8) {
                        val charCount = leU16(workbook, dataStart + 6)
                        val bytesStart = dataStart + 8
                        if (bytesStart < dataStart + recLen) {
                            val take = minOf(charCount, dataStart + recLen - bytesStart)
                            val str = String(workbook, bytesStart, take, Charsets.ISO_8859_1).trim()
                            if (str.isNotBlank()) sb.appendLine(str)
                        }
                    }
                }
            }
            pos = dataStart + recLen
        }
        return sb.toString().trim() to sheetCount.coerceAtLeast(1)
    }

    internal fun extractPowerPointAtomsText(pptStream: ByteArray): Pair<String, Int> {
        val slides = mutableListOf<String>()
        val currentSlide = StringBuilder()
        var pos = 0
        while (pos + 8 <= pptStream.size && slides.sumOf { it.length } + currentSlide.length < 130_000) {
            val verInst = leU16(pptStream, pos)
            val ver = verInst and 0x0F
            val recType = leU16(pptStream, pos + 2)
            val recLen = leI32(pptStream, pos + 4)
            if (recLen < 0 || pos + 8 + recLen > pptStream.size) break

            if (recType == 0x03EE && currentSlide.isNotBlank()) { // Slide container
                slides += currentSlide.toString().trim()
                currentSlide.clear()
            }

            if (ver == 0x0F) {
                // Container record: step into children
                pos += 8
                continue
            }

            val dataStart = pos + 8
            when (recType) {
                0x0FA0 -> { // TextCharsAtom (UTF-16LE)
                    val txt = String(pptStream, dataStart, recLen, Charsets.UTF_16LE)
                        .replace('\r', '\n')
                        .trim()
                    if (txt.isNotBlank()) currentSlide.appendLine(txt)
                }
                0x0FA8 -> { // TextBytesAtom (ISO-8859-1)
                    val txt = String(pptStream, dataStart, recLen, Charsets.ISO_8859_1)
                        .replace('\r', '\n')
                        .trim()
                    if (txt.isNotBlank()) currentSlide.appendLine(txt)
                }
            }
            pos += 8 + recLen
        }
        if (currentSlide.isNotBlank()) {
            slides += currentSlide.toString().trim()
        }
        if (slides.isEmpty()) return "" to 1
        val formatted = slides.mapIndexed { idx, body -> "Slide ${idx + 1}:\n$body" }.joinToString("\n\n")
        return formatted to slides.size
    }

    private fun stripBasicRtf(raw: String): String =
        raw.replace(Regex("""\\par[d]?\b"""), "\n")
            .replace(Regex("""\\line\b"""), "\n")
            .replace(Regex("""\\[a-zA-Z]+-?\d* ?"""), "")
            .replace("{", "")
            .replace("}", "")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()

    private fun leU16(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    private fun leI32(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)

    private fun parseSharedStrings(xmlBytes: ByteArray): List<String> {
        val strings = mutableListOf<String>()
        val parser = newXmlParser(xmlBytes)
        var inSi = false
        val current = StringBuilder()
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT && strings.size < 25_000) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (localXmlName(parser.name)) {
                        "si" -> {
                            inSi = true
                            current.clear()
                        }
                        "t" -> if (inSi) {
                            current.append(runCatching { parser.nextText() }.getOrDefault(""))
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (localXmlName(parser.name) == "si" && inSi) {
                        strings += current.toString()
                        inSi = false
                    }
                }
            }
            event = parser.next()
        }
        return strings
    }

    private fun parseWorkbookSheetNames(xmlBytes: ByteArray): List<String> {
        val names = mutableListOf<String>()
        val parser = newXmlParser(xmlBytes)
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && localXmlName(parser.name) == "sheet") {
                val sheetName = parser.getAttributeValue(null, "name").orEmpty().trim()
                if (sheetName.isNotEmpty()) {
                    names += sheetName
                }
            }
            event = parser.next()
        }
        return names
    }

    private fun parseCellColumnIndex(cellRef: String?): Int? {
        if (cellRef.isNullOrBlank()) return null
        var col = 0
        var hasLetters = false
        for (ch in cellRef) {
            val upper = ch.uppercaseChar()
            if (upper in 'A'..'Z') {
                hasLetters = true
                col = col * 26 + (upper - 'A' + 1)
            } else {
                break
            }
        }
        return if (hasLetters) (col - 1).coerceIn(0, 255) else null
    }

    private fun parseWorksheetRows(xmlBytes: ByteArray, sharedStrings: List<String>): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val parser = newXmlParser(xmlBytes)
        var currentRow = mutableListOf<String>()
        var cellType = ""
        var currentColIdx = 0
        var inCell = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT && rows.size < 1500) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (localXmlName(parser.name)) {
                        "row" -> currentRow = mutableListOf()
                        "c" -> {
                            inCell = true
                            cellType = parser.getAttributeValue(null, "t").orEmpty()
                            currentColIdx = parseCellColumnIndex(parser.getAttributeValue(null, "r"))
                                ?: currentRow.size
                        }
                        "v" -> if (inCell) {
                            val raw = runCatching { parser.nextText() }.getOrDefault("")
                            val value = when (cellType) {
                                "s" -> raw.toIntOrNull()?.let { sharedStrings.getOrNull(it) } ?: raw
                                "b" -> when (raw.trim()) {
                                    "1" -> "TRUE"
                                    "0" -> "FALSE"
                                    else -> raw
                                }
                                else -> raw
                            }.trim()
                            if (value.isNotEmpty()) {
                                while (currentRow.size < currentColIdx) {
                                    currentRow += ""
                                }
                                if (currentColIdx < currentRow.size) {
                                    currentRow[currentColIdx] = value
                                } else {
                                    currentRow += value
                                }
                            }
                        }
                        "t" -> if (inCell && (cellType == "inlineStr" || cellType == "str")) {
                            val inline = runCatching { parser.nextText() }.getOrDefault("").trim()
                            if (inline.isNotEmpty()) {
                                while (currentRow.size < currentColIdx) {
                                    currentRow += ""
                                }
                                if (currentColIdx < currentRow.size) {
                                    currentRow[currentColIdx] = inline
                                } else {
                                    currentRow += inline
                                }
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (localXmlName(parser.name)) {
                        "c" -> inCell = false
                        "row" -> {
                            while (currentRow.isNotEmpty() && currentRow.last().isEmpty()) {
                                currentRow.removeAt(currentRow.lastIndex)
                            }
                            if (currentRow.any { it.isNotBlank() }) {
                                rows += currentRow
                            }
                        }
                    }
                }
            }
            event = parser.next()
        }
        return rows
    }

    private fun parseSlideText(xmlBytes: ByteArray): String {
        val parser = newXmlParser(xmlBytes)
        val sb = StringBuilder()
        var paragraphHasText = false
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    if (localXmlName(parser.name) == "t") {
                        val txt = runCatching { parser.nextText() }.getOrDefault("")
                        if (txt.isNotEmpty()) {
                            sb.append(txt)
                            paragraphHasText = true
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (localXmlName(parser.name) == "p" && paragraphHasText) {
                        sb.append('\n')
                        paragraphHasText = false
                    }
                }
            }
            event = parser.next()
        }
        return sb.toString().trim()
    }

    private fun readZipEntries(
        inputStream: InputStream,
        targetNames: Set<String>
    ): Map<String, ByteArray> = readZipEntries(inputStream) { it in targetNames }

    private fun readZipEntries(
        inputStream: InputStream,
        predicate: (String) -> Boolean
    ): Map<String, ByteArray> {
        val collected = mutableMapOf<String, ByteArray>()
        ZipInputStream(inputStream).use { zip ->
            var entryCount = 0
            var totalRead = 0L
            var entry = zip.nextEntry
            while (entry != null && entryCount < MAX_ZIP_ENTRIES && totalRead < MAX_TOTAL_ZIP_BYTES) {
                entryCount++
                val name = entry.name
                if (!entry.isDirectory && predicate(name)) {
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var read = zip.read(buf)
                    var entryBytes = 0L
                    while (read != -1 && entryBytes < MAX_XML_ENTRY_BYTES) {
                        out.write(buf, 0, read)
                        entryBytes += read
                        totalRead += read
                        read = zip.read(buf)
                    }
                    collected[name] = out.toByteArray()
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return collected
    }

    private fun newXmlParser(xmlBytes: ByteArray): XmlPullParser {
        val factory = XmlPullParserFactory.newInstance().apply {
            isNamespaceAware = false
        }
        return factory.newPullParser().apply {
            setInput(ByteArrayInputStream(xmlBytes), "UTF-8")
        }
    }

    private fun localXmlName(raw: String?): String =
        raw?.substringAfter(':') ?: ""

    private fun extractTrailingNumber(name: String): Int =
        Regex("(\\d+)\\.xml$").find(name)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: Int.MAX_VALUE

    private fun processImageAttachment(
        userId: String,
        uri: Uri,
        fileName: String,
        mimeType: String
    ): Result<ProcessedAttachmentResult> {
        val decoded = decodeScaledBitmapFromUri(uri, MAX_IMAGE_DIMENSION)
            ?: return Result.failure(
                IllegalArgumentException("Could not read image '$fileName'. Please choose a valid JPG, PNG, or WebP photo.")
            )

        val userDir = File(context.filesDir, "jasper_attachments/${sanitizeSegment(userId)}")
        if (!userDir.exists()) {
            userDir.mkdirs()
        }

        val attachmentId = UUID.randomUUID().toString()
        val isPng = mimeType.equals("image/png", ignoreCase = true) || fileName.endsWith(".png", ignoreCase = true)
        val outExt = if (isPng) "png" else "jpg"
        val outMime = if (isPng) "image/png" else "image/jpeg"
        val outFile = File(userDir, "$attachmentId.$outExt")

        try {
            FileOutputStream(outFile).use { fos ->
                val format = if (isPng) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                val quality = if (isPng) 100 else 90
                if (!decoded.compress(format, quality, fos)) {
                    throw IllegalStateException("Unable to save processed image")
                }
            }
        } finally {
            decoded.recycle()
        }

        if (!outFile.exists() || outFile.length() == 0L) {
            outFile.delete()
            return Result.failure(IllegalStateException("Failed to prepare image '$fileName'."))
        }

        val attachment = AttachmentInfo(
            id = attachmentId,
            name = fileName,
            mimeType = outMime,
            sizeBytes = outFile.length(),
            localUri = Uri.fromFile(outFile).toString(),
            isImage = true,
            extractedPreview = ""
        )
        return Result.success(ProcessedAttachmentResult(attachment, null))
    }

    suspend fun loadImageBitmapForModel(attachment: AttachmentInfo): Result<Bitmap> = withContext(Dispatchers.IO) {
        if (!attachment.isImage || attachment.localUri.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Attachment is not a readable image."))
        }
        if (attachment.sizeBytes > MAX_IMAGE_ATTACHMENT_BYTES) {
            return@withContext Result.failure(
                IllegalArgumentException("Attached image '${attachment.name}' exceeds the 25 MB limit.")
            )
        }
        val uri = runCatching { Uri.parse(attachment.localUri) }.getOrNull()
            ?: return@withContext Result.failure(IllegalArgumentException("Invalid image reference."))

        val bitmap = decodeScaledBitmapFromUri(uri, MAX_IMAGE_DIMENSION)
            ?: return@withContext Result.failure(
                IllegalStateException("Could not open attached image '${attachment.name}'. Try re-attaching it.")
            )
        Result.success(bitmap)
    }

    fun deleteAttachmentFile(localUri: String) {
        if (localUri.isBlank()) return
        runCatching {
            val parsed = Uri.parse(localUri)
            if (parsed.scheme == "file") {
                parsed.path?.let { File(it).delete() }
            }
        }
    }

    fun clearUserAttachmentCache(userId: String) {
        val safeId = sanitizeSegment(userId)
        listOf("jasper_attachments", "jasper_generated", "jasper_docs").forEach { root ->
            runCatching {
                val userDir = File(context.filesDir, "$root/$safeId")
                if (userDir.exists()) {
                    userDir.deleteRecursively()
                }
            }
        }
    }

    private fun decodeScaledBitmapFromUri(uri: Uri, maxDimension: Int): Bitmap? {
        val orientation = readExifOrientation(uri)

        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openUriStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, boundsOpts)
        }
        val srcWidth = boundsOpts.outWidth
        val srcHeight = boundsOpts.outHeight
        if (srcWidth <= 0 || srcHeight <= 0) return null

        var sampleSize = 1
        while (max(srcWidth / sampleSize, srcHeight / sampleSize) > maxDimension * 2) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val sampled = openUriStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null

        val oriented = applyExifOrientation(sampled, orientation)
        val longest = max(oriented.width, oriented.height)
        if (longest <= maxDimension) {
            return oriented
        }

        val scale = maxDimension.toFloat() / longest.toFloat()
        val targetW = (oriented.width * scale).roundToInt().coerceAtLeast(1)
        val targetH = (oriented.height * scale).roundToInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(oriented, targetW, targetH, true)
        if (scaled !== oriented) {
            oriented.recycle()
        }
        return scaled
    }

    private fun readExifOrientation(uri: Uri): Int = runCatching {
        openUriStream(uri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    internal fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.preScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.preScale(-1f, 1f)
            }
            else -> return bitmap
        }
        val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (rotated !== bitmap) {
            bitmap.recycle()
        }
        return rotated
    }

    private fun openUriStream(uri: Uri) = when (uri.scheme) {
        "file" -> uri.path?.let { File(it).takeIf(File::exists)?.inputStream() }
        else -> context.contentResolver.openInputStream(uri)
    }

    private fun sanitizeSegment(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "default" }

    fun summarizeDocumentExtractively(text: String, maxSentences: Int = 5): String {
        val sentences = text
            .replace("\r\n", "\n")
            .split(Regex("(?<=[.!?])\\s+|\\n{2,}"))
            .map { it.trim() }
            .filter { it.length >= 25 }

        if (sentences.isEmpty()) return text.take(400)
        if (sentences.size <= maxSentences) return sentences.joinToString("\n\n")

        val stopWords = setOf(
            "the", "and", "for", "that", "this", "with", "from", "have", "were",
            "been", "they", "which", "about", "there", "their", "would", "could",
            "into", "than", "then", "also", "more", "other", "such", "when", "what"
        )

        val wordFreq = mutableMapOf<String, Int>()
        for (sentence in sentences) {
            val words = sentence.lowercase().split(Regex("[^a-z0-9]+"))
            for (w in words) {
                if (w.length >= 3 && w !in stopWords) {
                    wordFreq[w] = (wordFreq[w] ?: 0) + 1
                }
            }
        }

        val scored = sentences.mapIndexed { idx, s ->
            val words = s.lowercase().split(Regex("[^a-z0-9]+")).filter { it.length >= 3 && it !in stopWords }
            val score = if (words.isEmpty()) 0.0 else words.sumOf { wordFreq[it] ?: 0 }.toDouble() / words.size
            val posBoost = if (idx < 2) 1.25 else 1.0
            Triple(idx, s, score * posBoost)
        }

        return scored
            .sortedByDescending { it.third }
            .take(maxSentences)
            .sortedBy { it.first }
            .joinToString("\n\n") { "• ${it.second}" }
    }

    fun searchDocumentPassages(text: String, query: String, maxPassages: Int = 3): List<String> =
        selectRelevantPassages(text = text, query = query, maxPassages = maxPassages)

    companion object {
        private const val MAX_IMAGE_DIMENSION = 1600
        private const val MAX_IMAGE_ATTACHMENT_BYTES = 25L * 1024L * 1024L
        private const val MAX_PDF_PAGE_DIMENSION = 1440
        private const val MAX_SCANNED_PDF_PAGES = 5
        private const val MAX_ZIP_ENTRIES = 160
        private const val MAX_XML_ENTRY_BYTES = 2 * 1024 * 1024
        private const val MAX_TOTAL_ZIP_BYTES = 16L * 1024L * 1024L

        private val TEXT_AND_CODE_EXTENSIONS = setOf(
            ".txt", ".md", ".csv", ".tsv", ".json", ".xml", ".yaml", ".yml",
            ".log", ".sql", ".html", ".css", ".kt", ".kts", ".java", ".py",
            ".js", ".jsx", ".ts", ".tsx", ".c", ".cpp", ".cc", ".h", ".hpp",
            ".go", ".rs", ".sh", ".bash", ".rb", ".php", ".swift", ".dart",
            ".ini", ".cfg", ".conf", ".toml", ".gradle", ".properties"
        )

        const val MIME_DOC = "application/msword"
        const val MIME_XLS = "application/vnd.ms-excel"
        const val MIME_PPT = "application/vnd.ms-powerpoint"
        const val MIME_DOCX = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        const val MIME_XLSX = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
        const val MIME_PPTX = "application/vnd.openxmlformats-officedocument.presentationml.presentation"

        val SUPPORTED_DOCUMENT_MIME_TYPES = arrayOf(
            "application/pdf",
            MIME_DOC,
            MIME_XLS,
            MIME_PPT,
            MIME_DOCX,
            MIME_XLSX,
            MIME_PPTX,
            "text/plain",
            "text/markdown",
            "text/csv",
            "text/xml",
            "text/*",
            "application/json",
            "application/xml"
        )

        internal fun selectRelevantPassages(
            text: String,
            query: String,
            maxPassages: Int = 4,
            maxChunkChars: Int = 650
        ): List<String> {
            val normalized = text.replace("\r\n", "\n").trim()
            if (normalized.isEmpty()) return emptyList()

            val rawParagraphs = normalized.split(Regex("\\n{2,}|(?<=[.!?])\\s{2,}"))
                .map { it.trim() }
                .filter { it.isNotBlank() }

            // Break long single-newline blocks (e.g. spreadsheets, logs, code, PDF tables) into overlapping windows
            val chunks = mutableListOf<String>()
            for (para in rawParagraphs) {
                if (para.length <= maxChunkChars) {
                    chunks += para
                } else {
                    val lines = para.lines().filter { it.isNotBlank() }
                    if (lines.size >= 4) {
                        val buf = StringBuilder()
                        for (line in lines) {
                            if (buf.isNotEmpty() && buf.length + line.length + 1 > maxChunkChars) {
                                chunks += buf.toString().trim()
                                buf.clear()
                            }
                            if (buf.isNotEmpty()) buf.append('\n')
                            buf.append(line.take(maxChunkChars))
                        }
                        if (buf.isNotBlank()) chunks += buf.toString().trim()
                    } else {
                        var start = 0
                        while (start < para.length) {
                            val end = minOf(para.length, start + maxChunkChars)
                            chunks += para.substring(start, end).trim()
                            if (end >= para.length) break
                            start = end - minOf(80, maxChunkChars / 6)
                        }
                    }
                }
            }

            if (chunks.isEmpty()) return emptyList()

            val keywords = query.lowercase()
                .split(Regex("[^a-z0-9]+"))
                .filter { it.length >= 3 }
                .toSet()

            if (keywords.isEmpty()) {
                return chunks.take(maxPassages).map { it.take(maxChunkChars) }
            }

            return chunks
                .mapIndexed { idx, chunk ->
                    val lower = chunk.lowercase()
                    val hits = keywords.count { lower.contains(it) }
                    Triple(idx, chunk, hits)
                }
                .filter { it.third > 0 }
                .sortedByDescending { it.third }
                .take(maxPassages)
                .sortedBy { it.first }
                .map { it.second.take(maxChunkChars) }
                .ifEmpty { chunks.take(minOf(2, maxPassages)).map { it.take(maxChunkChars) } }
        }

        fun buildPromptDocumentContext(
            docs: List<SavedDocumentEntity>,
            userQuery: String,
            maxTotalChars: Int = 8_000
        ): String {
            if (docs.isEmpty()) return ""
            val activeDocs = docs.take(3)
            val perDocBudget = (maxTotalChars / activeDocs.size).coerceAtLeast(1_200)

            return buildString {
                activeDocs.forEach { doc ->
                    val fullText = doc.extractedText.trim()
                    val headerLine = "Document '${doc.name}' (${doc.mimeType}, ${doc.pageCount} page(s)/section(s), ${doc.wordCount} words):"
                    appendLine(headerLine)
                    val contentBudget = (perDocBudget - headerLine.length - 96).coerceAtLeast(900)
                    if (fullText.length <= contentBudget) {
                        appendLine(fullText)
                    } else {
                        val openingCap = (contentBudget * 0.35).roundToInt().coerceAtLeast(300)
                        val closingCap = (contentBudget * 0.20).roundToInt().coerceAtLeast(200)
                        val middleBudget = (contentBudget - openingCap - closingCap).coerceAtLeast(300)

                        val opening = fullText.take(openingCap).trimEnd()
                        val tailStart = (fullText.length - closingCap).coerceAtLeast(opening.length)
                        val closing = fullText.substring(tailStart).trimStart()

                        val middleSlice = fullText.substring(opening.length, tailStart)
                        val matchedPassages = selectRelevantPassages(
                            text = middleSlice,
                            query = userQuery,
                            maxPassages = 4,
                            maxChunkChars = (middleBudget / 2).coerceIn(280, 900)
                        )

                        appendLine("[Opening section]")
                        appendLine(opening)
                        if (matchedPassages.isNotEmpty()) {
                            val selected = mutableListOf<String>()
                            var used = 0
                            for (passage in matchedPassages) {
                                if (used + passage.length + 2 > middleBudget) break
                                selected += passage
                                used += passage.length + 2
                            }
                            if (selected.isNotEmpty()) {
                                appendLine()
                                appendLine("[Query-matched & middle passages]")
                                selected.forEach {
                                    appendLine(it)
                                    appendLine()
                                }
                            }
                        }
                        if (closing.isNotBlank()) {
                            appendLine("[Closing section]")
                            appendLine(closing)
                        }
                    }
                    appendLine()
                }
            }.trim().take(maxTotalChars)
        }

        fun formatFileSize(bytes: Long): String {
            if (bytes <= 0L) return ""
            return when {
                bytes < 1024L -> "$bytes B"
                bytes < 1024L * 1024L -> "${(bytes / 1024.0).roundToInt().coerceAtLeast(1)} KB"
                else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
            }
        }

        fun formatExtensionBadge(name: String, mimeType: String, isImage: Boolean): String {
            val ext = name.substringAfterLast('.', "").uppercase(Locale.ROOT)
            if (ext.isNotBlank() && ext.length <= 5) return ext
            return when {
                isImage -> "IMG"
                mimeType == "application/pdf" -> "PDF"
                mimeType == MIME_DOC -> "DOC"
                mimeType == MIME_XLS -> "XLS"
                mimeType == MIME_PPT -> "PPT"
                mimeType == MIME_DOCX -> "DOCX"
                mimeType == MIME_XLSX -> "XLSX"
                mimeType == MIME_PPTX -> "PPTX"
                mimeType.contains("json") -> "JSON"
                mimeType.contains("csv") -> "CSV"
                mimeType.contains("xml") -> "XML"
                else -> "FILE"
            }
        }

        fun createTempCameraFile(context: Context): File {
            val dir = File(context.cacheDir, "camera")
            if (!dir.exists()) dir.mkdirs()
            return File(dir, "jasper_photo_${System.currentTimeMillis()}.jpg")
        }
    }
}
