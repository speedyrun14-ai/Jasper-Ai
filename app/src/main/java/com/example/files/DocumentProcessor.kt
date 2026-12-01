package com.example.files

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.data.local.SavedDocumentEntity
import com.example.data.model.AttachmentInfo
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.UUID

class DocumentProcessor(private val context: Context) {

    init {
        runCatching { PDFBoxResourceLoader.init(context.applicationContext) }
    }

    data class ProcessedAttachmentResult(
        val attachment: AttachmentInfo,
        val savedDocument: SavedDocumentEntity?
    )

    suspend fun processDocumentUri(
        userId: String,
        uri: Uri,
        isImage: Boolean = false
    ): Result<ProcessedAttachmentResult> = withContext(Dispatchers.IO) {
        try {
            val cr = context.contentResolver
            var fileName = "document"
            var sizeBytes = 0L
            val mimeType = cr.getType(uri) ?: if (isImage) "image/*" else "application/octet-stream"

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
                    IllegalArgumentException("File '$fileName' is ${sizeBytes / (1024 * 1024)} MB, exceeding the 25 MB safe mobile limit.")
                )
            }

            if (isImage || mimeType.startsWith("image/")) {
                val attachment = AttachmentInfo(
                    id = UUID.randomUUID().toString(),
                    name = fileName,
                    mimeType = mimeType,
                    sizeBytes = sizeBytes,
                    localUri = uri.toString(),
                    isImage = true,
                    extractedPreview = "Image attached ($fileName). Note: Current on-device text models process text prompts; visual image inspection requires a vision-capable model."
                )
                return@withContext Result.success(ProcessedAttachmentResult(attachment, null))
            }

            val lowerName = fileName.lowercase()
            val isPdf = mimeType == "application/pdf" || lowerName.endsWith(".pdf")
            val isTextLike = mimeType.startsWith("text/") ||
                mimeType == "application/json" ||
                mimeType == "application/xml" ||
                lowerName.endsWith(".txt") ||
                lowerName.endsWith(".md") ||
                lowerName.endsWith(".csv") ||
                lowerName.endsWith(".json") ||
                lowerName.endsWith(".kt") ||
                lowerName.endsWith(".java") ||
                lowerName.endsWith(".py") ||
                lowerName.endsWith(".js") ||
                lowerName.endsWith(".ts") ||
                lowerName.endsWith(".xml") ||
                lowerName.endsWith(".yaml") ||
                lowerName.endsWith(".yml") ||
                lowerName.endsWith(".log")

            if (!isPdf && !isTextLike) {
                return@withContext Result.failure(
                    IllegalArgumentException("Unsupported file type '$mimeType' ($fileName). Supported formats: PDF, TXT, MD, CSV, JSON, XML, and source code files.")
                )
            }

            var pageCount = 1
            val extractedText = if (isPdf) {
                cr.openInputStream(uri)?.use { stream ->
                    PDDocument.load(stream).use { pdDoc ->
                        pageCount = pdDoc.numberOfPages.coerceAtLeast(1)
                        val stripper = PDFTextStripper().apply {
                            sortByPosition = true
                            endPage = minOf(pageCount, 40) // safe mobile page bound
                        }
                        stripper.getText(pdDoc).trim()
                    }
                } ?: ""
            } else {
                cr.openInputStream(uri)?.use { stream ->
                    BufferedReader(InputStreamReader(stream)).use { reader ->
                        val sb = StringBuilder()
                        var line = reader.readLine()
                        while (line != null && sb.length < 150_000) {
                            sb.appendLine(line)
                            line = reader.readLine()
                        }
                        sb.toString().trim()
                    }
                } ?: ""
            }

            if (extractedText.isBlank()) {
                return@withContext Result.failure(
                    IllegalStateException("No extractable text was found in '$fileName'. If this is a scanned image-only PDF, OCR is not enabled.")
                )
            }

            val trimmedText = extractedText.take(120_000)
            val wordCount = trimmedText.split(Regex("\\s+")).count { it.isNotBlank() }
            val docId = UUID.randomUUID().toString()
            val savedDoc = SavedDocumentEntity(
                id = docId,
                userId = userId,
                name = fileName,
                mimeType = mimeType,
                sizeBytes = sizeBytes.takeIf { it > 0L } ?: trimmedText.length.toLong(),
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
            Result.failure(e)
        }
    }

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
            // slight boost for introductory sentences
            val posBoost = if (idx < 2) 1.25 else 1.0
            Triple(idx, s, score * posBoost)
        }

        return scored
            .sortedByDescending { it.third }
            .take(maxSentences)
            .sortedBy { it.first }
            .joinToString("\n\n") { "• ${it.second}" }
    }

    fun searchDocumentPassages(text: String, query: String, maxPassages: Int = 3): List<String> {
        val keywords = query.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 3 }
            .toSet()

        val chunks = text.split(Regex("\\n{2,}|(?<=[.!?])\\s{2,}"))
            .map { it.trim() }
            .filter { it.isNotBlank() }

        if (chunks.isEmpty()) return emptyList()
        if (keywords.isEmpty()) return chunks.take(maxPassages)

        return chunks
            .map { chunk ->
                val lower = chunk.lowercase()
                val hits = keywords.count { lower.contains(it) }
                chunk to hits
            }
            .filter { it.second > 0 }
            .sortedByDescending { it.second }
            .take(maxPassages)
            .map { it.first.take(600) }
            .ifEmpty { chunks.take(2).map { it.take(500) } }
    }
}
