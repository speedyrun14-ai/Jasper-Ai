package com.example.files

import android.content.Context
import android.net.Uri
import com.example.data.local.SavedDocumentEntity
import com.example.data.model.AttachmentInfo
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DocumentGenerator(private val context: Context) {

    init {
        runCatching { PDFBoxResourceLoader.init(context.applicationContext) }
    }

    enum class OutputFormat(
        val extension: String,
        val mimeType: String,
        val displayLabel: String
    ) {
        PDF("pdf", "application/pdf", "PDF"),
        DOCX("docx", DocumentProcessor.MIME_DOCX, "Word (.docx)"),
        XLSX("xlsx", DocumentProcessor.MIME_XLSX, "Excel (.xlsx)"),
        PPTX("pptx", DocumentProcessor.MIME_PPTX, "PowerPoint (.pptx)"),
        CSV("csv", "text/csv", "CSV"),
        JSON("json", "application/json", "JSON"),
        MARKDOWN("md", "text/markdown", "Markdown (.md)"),
        TXT("txt", "text/plain", "Text (.txt)")
    }

    data class FileTaskSpec(
        val format: OutputFormat,
        val title: String,
        val targetFileName: String,
        val isEdit: Boolean,
        val sourceDocument: SavedDocumentEntity?
    )

    data class GeneratedFileResult(
        val file: File,
        val attachment: AttachmentInfo,
        val savedDocument: SavedDocumentEntity,
        val extractedText: String
    )

    fun parseFileTaskSpec(
        userPrompt: String,
        candidateDocs: List<SavedDocumentEntity>
    ): FileTaskSpec {
        val lower = userPrompt.lowercase(Locale.ROOT)
        val sourceDoc = selectSourceDocument(lower, candidateDocs)
        val explicitlyEditing = sourceDoc != null && EDIT_VERB_REGEX.containsMatchIn(lower)
        val format = detectRequestedFormat(lower, sourceDoc)

        val explicitFileName = EXPLICIT_FILENAME_REGEX.find(userPrompt)?.value?.trim()
        val rawTitle = when {
            !explicitFileName.isNullOrBlank() -> explicitFileName.substringBeforeLast('.')
            sourceDoc != null && explicitlyEditing -> "${sourceDoc.name.substringBeforeLast('.')}_edited"
            else -> deriveTitleFromPrompt(userPrompt)
        }.ifBlank { "jasper_document" }

        val finalBaseName = sanitizeBaseFileName(rawTitle)
        val targetFileName = if (explicitlyEditing &&
            !finalBaseName.endsWith("_edited", ignoreCase = true) &&
            finalBaseName.equals(sourceDoc?.name?.substringBeforeLast('.'), ignoreCase = true)
        ) {
            "${finalBaseName}_edited.${format.extension}"
        } else {
            "$finalBaseName.${format.extension}"
        }

        return FileTaskSpec(
            format = format,
            title = rawTitle.replace('_', ' ').replaceFirstChar { it.uppercase() },
            targetFileName = targetFileName,
            isEdit = explicitlyEditing,
            sourceDocument = sourceDoc
        )
    }

    suspend fun createOrEditFile(
        userId: String,
        spec: FileTaskSpec,
        generatedBody: String
    ): Result<GeneratedFileResult> = withContext(Dispatchers.IO) {
        runCatching {
            val userDir = File(context.filesDir, "jasper_docs/${sanitizeSegment(userId)}")
            if (!userDir.exists()) userDir.mkdirs()

            val uniqueFile = resolveNonCollidingFile(userDir, spec.targetFileName)
            val tmpFile = File(userDir, "${uniqueFile.name}.tmp")

            val cleanedBody = normalizeBodyForFormat(spec.format, spec.title, generatedBody)
            var pageCount = 1

            when (spec.format) {
                OutputFormat.TXT, OutputFormat.MARKDOWN -> {
                    writeBytesAtomically(tmpFile, uniqueFile, cleanedBody.toByteArray(StandardCharsets.UTF_8))
                }

                OutputFormat.CSV -> {
                    val csvText = ensureCsvStructure(cleanedBody)
                    writeBytesAtomically(tmpFile, uniqueFile, csvText.toByteArray(StandardCharsets.UTF_8))
                }

                OutputFormat.JSON -> {
                    val jsonText = ensureValidJson(cleanedBody, spec.title)
                    writeBytesAtomically(tmpFile, uniqueFile, jsonText.toByteArray(StandardCharsets.UTF_8))
                }

                OutputFormat.PDF -> {
                    val (bytes, pages) = buildPdfBytes(spec.title, cleanedBody)
                    pageCount = pages
                    writeBytesAtomically(tmpFile, uniqueFile, bytes)
                }

                OutputFormat.DOCX -> {
                    val (bytes, sections) = buildDocxBytes(spec.title, cleanedBody)
                    pageCount = sections
                    writeBytesAtomically(tmpFile, uniqueFile, bytes)
                }

                OutputFormat.XLSX -> {
                    val csvRows = parseTabularRows(ensureCsvStructure(cleanedBody))
                    val bytes = buildXlsxBytes(spec.title, csvRows)
                    pageCount = 1
                    writeBytesAtomically(tmpFile, uniqueFile, bytes)
                }

                OutputFormat.PPTX -> {
                    val (bytes, slides) = buildPptxBytes(spec.title, cleanedBody)
                    pageCount = slides
                    writeBytesAtomically(tmpFile, uniqueFile, bytes)
                }
            }

            if (!uniqueFile.exists() || uniqueFile.length() == 0L) {
                throw IOException("Generated file '${uniqueFile.name}' was empty.")
            }

            val wordCount = cleanedBody.split(Regex("\\s+")).count { it.isNotBlank() }
            val docId = UUID.randomUUID().toString()
            val fileUri = Uri.fromFile(uniqueFile).toString()
            val savedDoc = SavedDocumentEntity(
                id = docId,
                userId = userId,
                name = uniqueFile.name,
                mimeType = spec.format.mimeType,
                sizeBytes = uniqueFile.length(),
                sourceUri = fileUri,
                extractedText = cleanedBody.take(120_000),
                wordCount = wordCount,
                pageCount = pageCount,
                createdAtMillis = System.currentTimeMillis()
            )
            val attachment = AttachmentInfo(
                id = UUID.randomUUID().toString(),
                name = uniqueFile.name,
                mimeType = spec.format.mimeType,
                sizeBytes = uniqueFile.length(),
                localUri = fileUri,
                isImage = false,
                extractedPreview = cleanedBody.take(600),
                savedDocumentId = docId
            )
            GeneratedFileResult(
                file = uniqueFile,
                attachment = attachment,
                savedDocument = savedDoc,
                extractedText = cleanedBody
            )
        }
    }

    suspend fun copyDocumentToUri(sourceLocalUri: String, destUri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val parsed = Uri.parse(sourceLocalUri)
            val sourceBytes = if (parsed.scheme == "file" || parsed.scheme.isNullOrBlank()) {
                val f = File(parsed.path ?: sourceLocalUri)
                if (!f.exists()) throw IOException("Source file no longer exists on device.")
                f.readBytes()
            } else {
                context.contentResolver.openInputStream(parsed)?.use { it.readBytes() }
                    ?: throw IOException("Unable to read source file.")
            }

            context.contentResolver.openOutputStream(destUri)?.use { out ->
                out.write(sourceBytes)
                out.flush()
            } ?: throw IOException("Unable to write to the selected destination.")
            Unit
        }
    }

    private fun selectSourceDocument(lower: String, docs: List<SavedDocumentEntity>): SavedDocumentEntity? {
        if (docs.isEmpty()) return null
        val matchedByName = docs.firstOrNull { doc ->
            val nameLower = doc.name.lowercase(Locale.ROOT)
            val stem = nameLower.substringBeforeLast('.')
            nameLower.isNotBlank() && (lower.contains(nameLower) || (stem.length >= 3 && lower.contains(stem)))
        }
        return matchedByName ?: docs.firstOrNull()
    }

    private fun detectRequestedFormat(lower: String, sourceDoc: SavedDocumentEntity?): OutputFormat {
        return when {
            lower.contains(".pdf") || lower.contains("pdf") -> OutputFormat.PDF
            lower.contains(".docx") || lower.contains(".doc") || lower.contains("word doc") ||
                lower.contains("word file") || lower.contains("docx") -> OutputFormat.DOCX
            lower.contains(".xlsx") || lower.contains(".xls") || lower.contains("excel") ||
                lower.contains("xlsx") || lower.contains("spreadsheet") || lower.contains("workbook") -> OutputFormat.XLSX
            lower.contains(".pptx") || lower.contains(".ppt") || lower.contains("powerpoint") ||
                lower.contains("pptx") || lower.contains("presentation") || lower.contains("slide deck") -> OutputFormat.PPTX
            lower.contains(".csv") || lower.contains("csv") -> OutputFormat.CSV
            lower.contains(".json") || lower.contains("json") -> OutputFormat.JSON
            lower.contains(".md") || lower.contains("markdown") -> OutputFormat.MARKDOWN
            lower.contains(".txt") || lower.contains("text file") || lower.contains("plain text") -> OutputFormat.TXT
            sourceDoc != null -> formatFromExisting(sourceDoc)
            else -> OutputFormat.TXT
        }
    }

    private fun formatFromExisting(doc: SavedDocumentEntity): OutputFormat {
        val lowerName = doc.name.lowercase(Locale.ROOT)
        val mime = doc.mimeType.lowercase(Locale.ROOT)
        return when {
            lowerName.endsWith(".pdf") || mime == "application/pdf" -> OutputFormat.PDF
            lowerName.endsWith(".docx") || mime == DocumentProcessor.MIME_DOCX -> OutputFormat.DOCX
            lowerName.endsWith(".xlsx") || mime == DocumentProcessor.MIME_XLSX -> OutputFormat.XLSX
            lowerName.endsWith(".pptx") || mime == DocumentProcessor.MIME_PPTX -> OutputFormat.PPTX
            lowerName.endsWith(".csv") || mime.contains("csv") -> OutputFormat.CSV
            lowerName.endsWith(".json") || mime.contains("json") -> OutputFormat.JSON
            lowerName.endsWith(".md") || mime.contains("markdown") -> OutputFormat.MARKDOWN
            else -> OutputFormat.TXT
        }
    }

    private fun deriveTitleFromPrompt(prompt: String): String {
        val cleaned = prompt
            .replace(TITLE_STRIP_PREFIX_REGEX, "")
            .replace(FORMAT_WORDS_REGEX, "")
            .replace(Regex("[^a-zA-Z0-9\\s_-]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val words = cleaned.split(" ").filter { it.isNotBlank() }.take(5)
        return if (words.isEmpty()) "jasper_document" else words.joinToString("_")
    }

    private fun sanitizeBaseFileName(raw: String): String {
        val cleaned = raw
            .replace(Regex("[^a-zA-Z0-9_-]+"), "_")
            .trim('_')
            .take(48)
        return cleaned.ifBlank { "jasper_document" }
    }

    private fun sanitizeSegment(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "default" }

    private fun resolveNonCollidingFile(dir: File, desiredName: String): File {
        val direct = File(dir, desiredName)
        if (!direct.exists()) return direct
        val stem = desiredName.substringBeforeLast('.')
        val ext = desiredName.substringAfterLast('.', "")
        val suffix = System.currentTimeMillis().toString().takeLast(5)
        val candidateName = if (ext.isNotBlank()) "${stem}_$suffix.$ext" else "${stem}_$suffix"
        return File(dir, candidateName)
    }

    private fun writeBytesAtomically(tmpFile: File, finalFile: File, bytes: ByteArray) {
        FileOutputStream(tmpFile).use { out ->
            out.write(bytes)
            out.fd.sync()
        }
        if (!tmpFile.renameTo(finalFile)) {
            tmpFile.copyTo(finalFile, overwrite = true)
            tmpFile.delete()
        }
    }

    private fun normalizeBodyForFormat(
        format: OutputFormat,
        title: String,
        raw: String
    ): String {
        var text = raw.replace("\r\n", "\n").trim()
        // Strip outer markdown fence if the LLM wrapped the whole artifact inside ```json / ```csv / ```markdown
        val fencedMatch = OUTER_CODE_FENCE_REGEX.matchEntire(text)
        if (fencedMatch != null) {
            text = fencedMatch.groupValues[1].trim()
        }
        return when (format) {
            OutputFormat.CSV, OutputFormat.JSON -> text
            OutputFormat.MARKDOWN -> if (text.startsWith("#")) text else "# $title\n\n$text"
            else -> text.ifBlank { title }
        }
    }

    private fun ensureCsvStructure(raw: String): String {
        val lines = raw.lines().map { it.trim() }.filter { it.isNotBlank() }
        if (lines.isEmpty()) return "Item,Value\nSample,1"
        val hasCommas = lines.any { it.contains(',') }
        if (hasCommas) {
            // Convert markdown pipe tables if present, otherwise emit clean CSV lines
            val nonDivider = lines.filterNot { MARKDOWN_TABLE_DIVIDER_REGEX.matches(it) }
            return nonDivider.joinToString("\n") { line ->
                if (line.startsWith("|") && line.endsWith("|")) {
                    line.trim('|').split('|').joinToString(",") { cell -> escapeCsvCell(cell.trim()) }
                } else {
                    line
                }
            }
        }
        if (lines.any { it.startsWith("|") }) {
            val nonDivider = lines.filterNot { MARKDOWN_TABLE_DIVIDER_REGEX.matches(it) }
            return nonDivider.joinToString("\n") { line ->
                line.trim('|').split('|').joinToString(",") { cell -> escapeCsvCell(cell.trim()) }
            }
        }
        return buildString {
            appendLine("Line,Content")
            lines.forEachIndexed { idx, line ->
                appendLine("${idx + 1},${escapeCsvCell(line)}")
            }
        }.trim()
    }

    private fun escapeCsvCell(value: String): String {
        return if (value.contains(',') || value.contains('"') || value.contains('\n')) {
            "\"${value.replace("\"", "\"\"")}\""
        } else {
            value
        }
    }

    private fun parseTabularRows(csvText: String): List<List<String>> {
        return csvText.lineSequence()
            .filter { it.isNotBlank() }
            .take(400)
            .map { parseCsvRow(it) }
            .toList()
            .ifEmpty { listOf(listOf("Item", "Details"), listOf("Generated by Jasper", "Empty")) }
    }

    private fun parseCsvRow(line: String): List<String> {
        val cells = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' && inQuotes && i + 1 < line.length && line[i + 1] == '"' -> {
                    cur.append('"')
                    i++
                }
                ch == '"' -> inQuotes = !inQuotes
                ch == ',' && !inQuotes -> {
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

    private fun ensureValidJson(raw: String, title: String): String {
        val trimmed = raw.trim()
        runCatching {
            return if (trimmed.startsWith("[")) {
                JSONArray(trimmed).toString(2)
            } else {
                JSONObject(trimmed).toString(2)
            }
        }
        // Fallback: extract embedded JSON block or wrap cleanly in a valid JSON object
        val firstObj = trimmed.indexOf('{')
        val lastObj = trimmed.lastIndexOf('}')
        if (firstObj >= 0 && lastObj > firstObj) {
            runCatching {
                return JSONObject(trimmed.substring(firstObj, lastObj + 1)).toString(2)
            }
        }
        val firstArr = trimmed.indexOf('[')
        val lastArr = trimmed.lastIndexOf(']')
        if (firstArr >= 0 && lastArr > firstArr) {
            runCatching {
                return JSONArray(trimmed.substring(firstArr, lastArr + 1)).toString(2)
            }
        }
        return JSONObject().apply {
            put("title", title)
            put("content", trimmed)
            put("generatedBy", "Jasper")
        }.toString(2)
    }

    private fun buildPdfBytes(title: String, body: String): Pair<ByteArray, Int> {
        val doc = PDDocument()
        try {
            val pageSize = PDRectangle.LETTER
            val margin = 52f
            val contentWidth = pageSize.width - margin * 2f
            val bodyFont = PDType1Font.HELVETICA
            val boldFont = PDType1Font.HELVETICA_BOLD
            val bodyFontSize = 11f
            val titleFontSize = 16f
            val leading = 15.5f

            val sanitizedTitle = toWinAnsiSafe(title)
            val paragraphs = body.replace("\r\n", "\n").split("\n")

            var page = PDPage(pageSize)
            doc.addPage(page)
            var stream = PDPageContentStream(doc, page)
            var y = pageSize.height - margin
            var pageCount = 1

            fun nextPage() {
                stream.close()
                page = PDPage(pageSize)
                doc.addPage(page)
                pageCount++
                stream = PDPageContentStream(doc, page)
                y = pageSize.height - margin
            }

            // Title block
            if (sanitizedTitle.isNotBlank()) {
                stream.beginText()
                stream.setFont(boldFont, titleFontSize)
                stream.newLineAtOffset(margin, y)
                stream.showText(sanitizedTitle.take(80))
                stream.endText()
                y -= 24f
            }

            for (rawPara in paragraphs) {
                val safeLine = toWinAnsiSafe(rawPara.trimEnd())
                val isHeading = safeLine.startsWith("#")
                val displayLine = safeLine.trimStart('#', ' ').ifBlank { "" }
                if (displayLine.isEmpty()) {
                    y -= leading * 0.65f
                    if (y < margin + leading) nextPage()
                    continue
                }
                val font = if (isHeading) boldFont else bodyFont
                val size = if (isHeading) 12.5f else bodyFontSize
                val wrapped = wrapTextToWidth(displayLine, font, size, contentWidth)
                for (wLine in wrapped) {
                    if (y < margin + leading) {
                        nextPage()
                    }
                    stream.beginText()
                    stream.setFont(font, size)
                    stream.newLineAtOffset(margin, y)
                    stream.showText(wLine)
                    stream.endText()
                    y -= leading
                }
            }
            stream.close()

            val baos = ByteArrayOutputStream()
            doc.save(baos)
            return baos.toByteArray() to pageCount
        } finally {
            doc.close()
        }
    }

    private fun wrapTextToWidth(
        text: String,
        font: PDType1Font,
        fontSize: Float,
        maxWidth: Float
    ): List<String> {
        val words = text.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return listOf("")
        val lines = mutableListOf<String>()
        var current = StringBuilder()
        for (word in words) {
            val candidate = if (current.isEmpty()) word else "$current $word"
            val w = runCatching { font.getStringWidth(candidate) / 1000f * fontSize }.getOrDefault(candidate.length * fontSize * 0.52f)
            if (w <= maxWidth || current.isEmpty()) {
                current = StringBuilder(candidate)
            } else {
                lines += current.toString()
                current = StringBuilder(word)
            }
        }
        if (current.isNotEmpty()) lines += current.toString()
        return lines
    }

    private fun toWinAnsiSafe(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                '\u2018', '\u2019' -> sb.append('\'')
                '\u201C', '\u201D' -> sb.append('"')
                '\u2013', '\u2014' -> sb.append('-')
                '\u2022' -> sb.append('*')
                '\t' -> sb.append("    ")
                else -> if (ch.code in 0x20..0x7E || ch.code in 0xA0..0xFF) sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun buildDocxBytes(title: String, body: String): Pair<ByteArray, Int> {
        val lines = body.replace("\r\n", "\n").lines()
        val bodyXml = buildString {
            if (title.isNotBlank()) {
                append("<w:p><w:pPr><w:pStyle w:val=\"Heading1\"/></w:pPr>")
                append("<w:r><w:rPr><w:b/><w:sz w:val=\"32\"/></w:rPr>")
                append("<w:t xml:space=\"preserve\">${xmlEscape(title)}</w:t></w:r></w:p>")
            }
            lines.forEach { rawLine ->
                val trimmed = rawLine.trimEnd()
                val isHeading = trimmed.startsWith("#")
                val text = if (isHeading) trimmed.trimStart('#', ' ') else trimmed
                append("<w:p>")
                if (isHeading) {
                    append("<w:r><w:rPr><w:b/><w:sz w:val=\"26\"/></w:rPr>")
                } else {
                    append("<w:r>")
                }
                append("<w:t xml:space=\"preserve\">${xmlEscape(text)}</w:t></w:r></w:p>")
            }
        }

        val documentXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">
  <w:body>
    $bodyXml
    <w:sectPr><w:pgSz w:w="12240" w:h="15840"/></w:sectPr>
  </w:body>
</w:document>"""

        val contentTypesXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
</Types>"""

        val relsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            putZipEntry(zip, "[Content_Types].xml", contentTypesXml)
            putZipEntry(zip, "_rels/.rels", relsXml)
            putZipEntry(zip, "word/document.xml", documentXml)
        }
        val approxPages = (body.length / 2200).coerceAtLeast(1)
        return baos.toByteArray() to approxPages
    }

    private fun buildXlsxBytes(sheetTitle: String, rows: List<List<String>>): ByteArray {
        val cleanSheetName = sheetTitle
            .replace(Regex("[\\\\/?*\\[\\]:]"), "")
            .trim()
            .take(28)
            .ifBlank { "Sheet1" }

        val sheetDataXml = buildString {
            rows.forEachIndexed { rIdx, cols ->
                val rowNum = rIdx + 1
                append("<row r=\"$rowNum\">")
                cols.forEachIndexed { cIdx, rawVal ->
                    val cellRef = "${excelColumnName(cIdx)}$rowNum"
                    val trimmed = rawVal.trim()
                    val numVal = if (rIdx > 0) trimmed.toDoubleOrNull() else null
                    if (numVal != null && numVal.isFinite() && !trimmed.startsWith("0") || trimmed == "0") {
                        if (numVal != null && numVal.isFinite()) {
                            append("<c r=\"$cellRef\"><v>$trimmed</v></c>")
                        } else {
                            append("<c r=\"$cellRef\" t=\"inlineStr\"><is><t>${xmlEscape(trimmed)}</t></is></c>")
                        }
                    } else {
                        append("<c r=\"$cellRef\" t=\"inlineStr\"><is><t>${xmlEscape(trimmed)}</t></is></c>")
                    }
                }
                append("</row>")
            }
        }

        val sheetXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <sheetData>$sheetDataXml</sheetData>
</worksheet>"""

        val workbookXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>
    <sheet name="${xmlEscape(cleanSheetName)}" sheetId="1" r:id="rId1"/>
  </sheets>
</workbook>"""

        val workbookRelsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
</Relationships>"""

        val rootRelsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

        val contentTypesXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
</Types>"""

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            putZipEntry(zip, "[Content_Types].xml", contentTypesXml)
            putZipEntry(zip, "_rels/.rels", rootRelsXml)
            putZipEntry(zip, "xl/workbook.xml", workbookXml)
            putZipEntry(zip, "xl/_rels/workbook.xml.rels", workbookRelsXml)
            putZipEntry(zip, "xl/worksheets/sheet1.xml", sheetXml)
        }
        return baos.toByteArray()
    }

    private fun buildPptxBytes(title: String, body: String): Pair<ByteArray, Int> {
        val slidesContent = splitIntoSlides(title, body)
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            val slideOverrides = buildString {
                for (i in 1..slidesContent.size) {
                    append("<Override PartName=\"/ppt/slides/slide$i.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.presentationml.slide+xml\"/>")
                }
            }
            val contentTypesXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/ppt/presentation.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/>
  <Override PartName="/ppt/slideMasters/slideMaster1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideMaster+xml"/>
  <Override PartName="/ppt/slideLayouts/slideLayout1.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.slideLayout+xml"/>
  $slideOverrides
</Types>"""

            val rootRelsXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="ppt/presentation.xml"/>
</Relationships>"""

            val sldIdList = buildString {
                for (i in 1..slidesContent.size) {
                    append("<p:sldId id=\"${255 + i}\" r:id=\"rId$i\"/>")
                }
            }
            val presentationXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:presentation xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:sldMasterIdLst><p:sldMasterId id="2147483648" r:id="rIdMaster"/></p:sldMasterIdLst>
  <p:sldIdLst>$sldIdList</p:sldIdLst>
  <p:sldSz cx="9144000" cy="6858000" type="screen4x3"/>
  <p:notesSz cx="6858000" cy="9144000"/>
</p:presentation>"""

            val presRels = buildString {
                append("<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">")
                append("<Relationship Id=\"rIdMaster\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster\" Target=\"slideMasters/slideMaster1.xml\"/>")
                for (i in 1..slidesContent.size) {
                    append("<Relationship Id=\"rId$i\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide\" Target=\"slides/slide$i.xml\"/>")
                }
                append("</Relationships>")
            }

            val slideMasterXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sldMaster xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/></p:spTree></p:cSld>
  <p:sldLayoutIdLst><p:sldLayoutId id="2147483649" r:id="rId1"/></p:sldLayoutIdLst>
</p:sldMaster>"""
            val slideMasterRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/>
</Relationships>"""
            val slideLayoutXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sldLayout xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main" type="titleAndObj">
  <p:cSld><p:spTree><p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr><p:grpSpPr/></p:spTree></p:cSld>
</p:sldLayout>"""
            val slideLayoutRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideMaster" Target="../slideMasters/slideMaster1.xml"/>
</Relationships>"""

            putZipEntry(zip, "[Content_Types].xml", contentTypesXml)
            putZipEntry(zip, "_rels/.rels", rootRelsXml)
            putZipEntry(zip, "ppt/presentation.xml", presentationXml)
            putZipEntry(zip, "ppt/_rels/presentation.xml.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n$presRels")
            putZipEntry(zip, "ppt/slideMasters/slideMaster1.xml", slideMasterXml)
            putZipEntry(zip, "ppt/slideMasters/_rels/slideMaster1.xml.rels", slideMasterRels)
            putZipEntry(zip, "ppt/slideLayouts/slideLayout1.xml", slideLayoutXml)
            putZipEntry(zip, "ppt/slideLayouts/_rels/slideLayout1.xml.rels", slideLayoutRels)

            val slideRelXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/>
</Relationships>"""

            slidesContent.forEachIndexed { idx, (slideTitle, slideBullets) ->
                val i = idx + 1
                val paragraphsXml = buildString {
                    slideBullets.forEach { bullet ->
                        append("<a:p><a:r><a:rPr lang=\"en-US\" sz=\"2000\"/><a:t>${xmlEscape(bullet)}</a:t></a:r></a:p>")
                    }
                }
                val slideXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<p:sld xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:p="http://schemas.openxmlformats.org/presentationml/2006/main">
  <p:cSld>
    <p:spTree>
      <p:nvGrpSpPr><p:cNvPr id="1" name=""/><p:cNvGrpSpPr/><p:nvPr/></p:nvGrpSpPr>
      <p:grpSpPr/>
      <p:sp>
        <p:nvSpPr><p:cNvPr id="2" name="Title"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr>
        <p:spPr><a:xfrm><a:off x="457200" y="365760"/><a:ext cx="8229600" cy="914400"/></a:xfrm></p:spPr>
        <p:txBody><a:bodyPr/><a:lstStyle/><a:p><a:r><a:rPr lang="en-US" sz="3200" b="1"/><a:t>${xmlEscape(slideTitle)}</a:t></a:r></a:p></p:txBody>
      </p:sp>
      <p:sp>
        <p:nvSpPr><p:cNvPr id="3" name="Content"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr>
        <p:spPr><a:xfrm><a:off x="457200" y="1463040"/><a:ext cx="8229600" cy="4754880"/></a:xfrm></p:spPr>
        <p:txBody><a:bodyPr/><a:lstStyle/>$paragraphsXml</p:txBody>
      </p:sp>
    </p:spTree>
  </p:cSld>
</p:sld>"""
                putZipEntry(zip, "ppt/slides/slide$i.xml", slideXml)
                putZipEntry(zip, "ppt/slides/_rels/slide$i.xml.rels", slideRelXml)
            }
        }
        return baos.toByteArray() to slidesContent.size
    }

    private fun splitIntoSlides(title: String, body: String): List<Pair<String, List<String>>> {
        val slides = mutableListOf<Pair<String, List<String>>>()
        var currentTitle = title.ifBlank { "Overview" }
        var currentLines = mutableListOf<String>()

        for (rawLine in body.replace("\r\n", "\n").lines()) {
            val trimmed = rawLine.trim()
            when {
                trimmed == "---" -> {
                    if (currentLines.isNotEmpty()) {
                        slides += currentTitle to currentLines.toList()
                        currentLines = mutableListOf()
                    }
                }
                trimmed.startsWith("# ") || trimmed.startsWith("## ") || trimmed.startsWith("### ") -> {
                    if (currentLines.isNotEmpty()) {
                        slides += currentTitle to currentLines.toList()
                        currentLines = mutableListOf()
                    }
                    currentTitle = trimmed.trimStart('#', ' ').ifBlank { "Slide ${slides.size + 1}" }
                }
                trimmed.isNotBlank() -> {
                    currentLines += trimmed.removePrefix("- ").removePrefix("* ").trim()
                }
            }
        }
        if (currentLines.isNotEmpty() || slides.isEmpty()) {
            slides += currentTitle to currentLines.ifEmpty { listOf("Generated by Jasper") }
        }
        return slides.take(25)
    }

    private fun excelColumnName(zeroBasedIndex: Int): String {
        var idx = zeroBasedIndex + 1
        val sb = StringBuilder()
        while (idx > 0) {
            val rem = (idx - 1) % 26
            sb.insert(0, ('A'.code + rem).toChar())
            idx = (idx - 1) / 26
        }
        return sb.toString()
    }

    private fun putZipEntry(zip: ZipOutputStream, name: String, xml: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(xml.toByteArray(StandardCharsets.UTF_8))
        zip.closeEntry()
    }

    private fun xmlEscape(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> if (ch.code == 0x9 || ch.code == 0xA || ch.code == 0xD || ch.code >= 0x20) {
                    sb.append(ch)
                }
            }
        }
        return sb.toString()
    }

    companion object {
        private val EDIT_VERB_REGEX = Regex(
            """\b(?:edit|update|modify|rewrite|revise|append|add\s+to|convert|turn\s+into)\b""",
            RegexOption.IGNORE_CASE
        )
        private val EXPLICIT_FILENAME_REGEX = Regex(
            """[A-Za-z0-9][A-Za-z0-9._-]{1,48}\.(?:pdf|docx|xlsx|pptx|csv|json|md|txt)\b""",
            RegexOption.IGNORE_CASE
        )
        private val TITLE_STRIP_PREFIX_REGEX = Regex(
            """^(?:please\s+|can you\s+|could you\s+)?(?:create|generate|make|build|write|prepare|draft|export|edit|update|modify)\s+(?:me\s+)?(?:an?\s+)?""",
            RegexOption.IGNORE_CASE
        )
        private val FORMAT_WORDS_REGEX = Regex(
            """\b(?:pdf|docx|word\s+document|word\s+file|excel|xlsx|spreadsheet|workbook|pptx|powerpoint|presentation|slide\s+deck|csv|json|markdown|text\s+file|file|document)\b""",
            RegexOption.IGNORE_CASE
        )
        private val OUTER_CODE_FENCE_REGEX = Regex(
            """^```[a-zA-Z0-9_-]*\n([\s\S]*?)\n```$"""
        )
        private val MARKDOWN_TABLE_DIVIDER_REGEX = Regex("""^\|?[\s:|-]+\|?$""")
    }
}
