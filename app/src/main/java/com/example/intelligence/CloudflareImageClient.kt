package com.example.intelligence

import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import com.example.data.local.ServerEndpointConfig
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

data class ImageQuotaStatus(
    val dailyLimit: Int = 7,
    val usedToday: Int = 0,
    val remaining: Int = 7,
    val resetAtEpochMs: Long? = null,
    val exhausted: Boolean = false
)

sealed interface ImageGenerationResult {
    data class Success(
        val localFile: File,
        val fileUriString: String,
        val mimeType: String,
        val fileName: String,
        val width: Int,
        val height: Int,
        val modelUsed: String,
        val quota: ImageQuotaStatus
    ) : ImageGenerationResult

    data class QuotaExhausted(
        val quota: ImageQuotaStatus,
        val userMessage: String
    ) : ImageGenerationResult

    data class Failure(
        val errorMessage: String,
        val retryable: Boolean = true
    ) : ImageGenerationResult
}

/**
 * Communicates strictly with Jasper's backend proxy (/v1/images/generate, /v1/images/quota)
 * authenticated via the user's Firebase Auth ID token. Never embeds or receives Cloudflare keys.
 */
class CloudflareImageClient(
    private val context: Context,
    baseHttpClient: OkHttpClient = SelfHostedAiClient.defaultPooledClient(),
    private val idTokenProvider: suspend (Boolean) -> String? = { forceRefresh ->
        runCatching {
            Firebase.auth.currentUser?.getIdToken(forceRefresh)?.await()?.token
        }.getOrNull()
    }
) {
    private val httpClient: OkHttpClient = baseHttpClient.newBuilder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(130, TimeUnit.SECONDS)
        .build()

    suspend fun fetchQuota(gatewayBaseUrl: String): Result<ImageQuotaStatus> = withContext(Dispatchers.IO) {
        val base = ServerEndpointConfig.normalizeBaseUrl(gatewayBaseUrl)
        if (!ServerEndpointConfig.isValidEndpointUrl(base)) {
            return@withContext Result.failure(
                IllegalStateException("Image generation gateway URL is not configured.")
            )
        }
        val token = idTokenProvider(false)
        if (token.isNullOrBlank()) {
            return@withContext Result.failure(
                IllegalStateException("Sign in to view your daily image generation quota.")
            )
        }
        runCatching {
            val req = Request.Builder()
                .url("$base/v1/images/quota")
                .get()
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IOException("Quota check returned HTTP ${resp.code}")
                }
                val body = resp.body?.string().orEmpty()
                parseQuotaJson(JSONObject(body))
            }
        }
    }

    suspend fun generateImage(
        userId: String,
        gatewayBaseUrl: String,
        prompt: String,
        width: Int = 1024,
        height: Int = 1024,
        steps: Int = 4
    ): ImageGenerationResult = withContext(Dispatchers.IO) {
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isBlank()) {
            return@withContext ImageGenerationResult.Failure(
                errorMessage = "Describe the image you want Jasper to generate.",
                retryable = false
            )
        }

        val base = ServerEndpointConfig.normalizeBaseUrl(gatewayBaseUrl)
        if (!ServerEndpointConfig.isValidEndpointUrl(base)) {
            return@withContext ImageGenerationResult.Failure(
                errorMessage = "Image generation backend URL is not configured yet. Deploy the Jasper server (`/server`) with Cloudflare Workers AI credentials and add `JASPER_BACKEND_URL` in Secrets or Settings → Privacy & Files → Image Generation Gateway.",
                retryable = false
            )
        }

        var token = idTokenProvider(false)
        if (token.isNullOrBlank()) {
            token = idTokenProvider(true)
        }
        if (token.isNullOrBlank()) {
            return@withContext ImageGenerationResult.Failure(
                errorMessage = "Your sign-in session could not be verified. Please sign in again to generate images.",
                retryable = true
            )
        }

        val clampedWidth = width.coerceIn(256, 1536)
        val clampedHeight = height.coerceIn(256, 1536)
        val aspectRatio = when {
            clampedWidth > clampedHeight * 1.45 -> "16:9"
            clampedHeight > clampedWidth * 1.45 -> "9:16"
            clampedWidth > clampedHeight -> "4:3"
            clampedHeight > clampedWidth -> "3:4"
            else -> "1:1"
        }
        val payloadJson = JSONObject().apply {
            put("prompt", cleanPrompt.take(1200))
            put("width", clampedWidth)
            put("height", clampedHeight)
            put("aspect_ratio", aspectRatio)
            put("steps", steps.coerceIn(1, 8))
        }.toString()

        try {
            var responseResult = executeGenerateCall(base, token, payloadJson)
            if (responseResult.code == 401) {
                val refreshed = idTokenProvider(true)
                if (!refreshed.isNullOrBlank() && refreshed != token) {
                    responseResult = executeGenerateCall(base, refreshed, payloadJson)
                }
            }

            when (responseResult.code) {
                in 200..299 -> {
                    val mime = responseResult.mimeType
                    val bytes = responseResult.imageBytes
                    val modelUsed = responseResult.modelUsed.ifBlank { "cloudflare-flux" }
                    val quota = responseResult.quota ?: ImageQuotaStatus()

                    val decodedBounds = decodeAndValidateImageBytes(bytes)
                    if (decodedBounds == null) {
                        return@withContext ImageGenerationResult.Failure(
                            errorMessage = "The server returned an unreadable image. Your daily limit was not charged — please try again.",
                            retryable = true
                        )
                    }

                    val savedFile = persistGeneratedImageFile(
                        userId = userId,
                        imageBytes = bytes,
                        mimeType = mime
                    )
                    ImageGenerationResult.Success(
                        localFile = savedFile,
                        fileUriString = Uri.fromFile(savedFile).toString(),
                        mimeType = mime,
                        fileName = savedFile.name,
                        width = decodedBounds.first,
                        height = decodedBounds.second,
                        modelUsed = modelUsed,
                        quota = quota
                    )
                }

                401 -> ImageGenerationResult.Failure(
                    errorMessage = "Your authentication session expired. Sign out and sign back in, then try generating the image again.",
                    retryable = true
                )

                429 -> {
                    val quota = responseResult.quota ?: ImageQuotaStatus(
                        dailyLimit = 7,
                        usedToday = 7,
                        remaining = 0,
                        exhausted = true
                    )
                    ImageGenerationResult.QuotaExhausted(
                        quota = quota,
                        userMessage = buildQuotaExhaustedMessage(quota)
                    )
                }

                504, 408 -> ImageGenerationResult.Failure(
                    errorMessage = "Image generation timed out before completion. Failed requests do not count toward your daily 7-image limit — please tap Retry.",
                    retryable = true
                )

                in 500..599 -> {
                    val detail = responseResult.errorDetail
                    val msg = when {
                        detail.isBlank() -> "Jasper's image server is temporarily busy. Failed attempts do not count toward your daily 7-image limit."
                        detail.contains("limit", ignoreCase = true) || detail.contains("quota", ignoreCase = true) -> detail
                        else -> "$detail. Failed attempts do not count toward your daily 7-image limit."
                    }
                    ImageGenerationResult.Failure(
                        errorMessage = msg,
                        retryable = true
                    )
                }

                else -> ImageGenerationResult.Failure(
                    errorMessage = responseResult.errorDetail.ifBlank {
                        "Image request could not be completed (HTTP ${responseResult.code}). Failed attempts do not consume your quota."
                    },
                    retryable = responseResult.code >= 500
                )
            }
        } catch (_: SocketTimeoutException) {
            ImageGenerationResult.Failure(
                errorMessage = "Image generation timed out waiting for the server. Failed attempts do not count toward your 7-image daily limit.",
                retryable = true
            )
        } catch (e: IOException) {
            val detail = ServerEndpointConfig.redactSecrets(e.localizedMessage.orEmpty())
            ImageGenerationResult.Failure(
                errorMessage = if (detail.isNotBlank()) {
                    "Unable to reach the image generation server ($detail). Check your connection and try again — your quota was not charged."
                } else {
                    "Network error while generating your image. Your quota was not charged — please retry."
                },
                retryable = true
            )
        } catch (e: Exception) {
            val detail = ServerEndpointConfig.redactSecrets(e.localizedMessage.orEmpty())
            ImageGenerationResult.Failure(
                errorMessage = detail.ifBlank {
                    "Unable to generate image right now. Failed requests do not count toward your daily limit."
                },
                retryable = true
            )
        }
    }

    private data class RawGenerateResponse(
        val code: Int,
        val imageBytes: ByteArray = ByteArray(0),
        val mimeType: String = "image/png",
        val modelUsed: String = "",
        val quota: ImageQuotaStatus? = null,
        val errorDetail: String = ""
    )

    private fun executeGenerateCall(
        baseUrl: String,
        bearerToken: String,
        payloadJson: String
    ): RawGenerateResponse {
        val req = Request.Builder()
            .url("$baseUrl/v1/images/generate")
            .post(payloadJson.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("Authorization", "Bearer $bearerToken")
            .header("Accept", "image/png, image/jpeg, image/webp, application/json")
            .build()

        return httpClient.newCall(req).execute().use { resp ->
            val headerQuota = parseQuotaFromHeaders(resp)
            val headerModel = resp.header("X-Jasper-Image-Model").orEmpty()
            val contentType = resp.header("Content-Type").orEmpty().lowercase(Locale.US)
            val rawBytes = resp.body?.bytes() ?: ByteArray(0)

            if (!resp.isSuccessful) {
                val errText = rawBytes.toString(Charsets.UTF_8)
                var detail = ""
                var parsedQuota = headerQuota
                if (contentType.contains("json") || errText.trimStart().startsWith("{")) {
                    runCatching {
                        val json = JSONObject(errText)
                        val inner = json.opt("detail")
                        if (inner is JSONObject) {
                            detail = inner.optString("message", inner.optString("error", ""))
                            parsedQuota = parseQuotaJson(inner)
                        } else {
                            detail = json.optString("message", json.optString("detail", json.optString("error", "")))
                            val nestedQuota = json.optJSONObject("quota")
                            if (nestedQuota != null) {
                                parsedQuota = parseQuotaJson(nestedQuota)
                            } else if (
                                json.has("daily_limit") || json.has("limit") ||
                                json.has("used_today") || json.has("used") ||
                                json.has("reset_at_epoch_ms") || json.has("remaining")
                            ) {
                                parsedQuota = parseQuotaJson(json)
                            }
                        }
                    }
                }
                return RawGenerateResponse(
                    code = resp.code,
                    quota = parsedQuota,
                    errorDetail = ServerEndpointConfig.redactSecrets(detail)
                )
            }

            if (contentType.startsWith("image/")) {
                val cleanMime = contentType.substringBefore(';').trim()
                RawGenerateResponse(
                    code = resp.code,
                    imageBytes = rawBytes,
                    mimeType = cleanMime,
                    modelUsed = headerModel,
                    quota = headerQuota
                )
            } else {
                val jsonStr = rawBytes.toString(Charsets.UTF_8)
                val obj = JSONObject(jsonStr)
                val b64 = obj.optString("image_base64", obj.optString("image", ""))
                val decoded = if (b64.isNotBlank()) Base64.decode(b64, Base64.DEFAULT) else ByteArray(0)
                val mime = obj.optString("mime_type", "image/png")
                val model = obj.optString("model", headerModel)
                val quotaObj = obj.optJSONObject("quota")
                val quota = when {
                    quotaObj != null -> parseQuotaJson(quotaObj)
                    obj.has("limit") || obj.has("daily_limit") || obj.has("remaining") -> parseQuotaJson(obj)
                    else -> headerQuota
                }
                RawGenerateResponse(
                    code = resp.code,
                    imageBytes = decoded,
                    mimeType = mime,
                    modelUsed = model,
                    quota = quota
                )
            }
        }
    }

    private fun parseQuotaFromHeaders(resp: okhttp3.Response): ImageQuotaStatus? {
        val limitStr = resp.header("X-Jasper-Quota-Limit") ?: return null
        val limit = limitStr.toIntOrNull() ?: 7
        val used = resp.header("X-Jasper-Quota-Used")?.toIntOrNull() ?: 0
        val remaining = resp.header("X-Jasper-Quota-Remaining")?.toIntOrNull() ?: (limit - used).coerceAtLeast(0)
        val resetAt = resp.header("X-Jasper-Quota-Reset-At")?.toLongOrNull()
        return ImageQuotaStatus(
            dailyLimit = limit,
            usedToday = used,
            remaining = remaining,
            resetAtEpochMs = resetAt,
            exhausted = remaining <= 0
        )
    }

    private fun parseQuotaJson(json: JSONObject): ImageQuotaStatus {
        val rawLimit = when {
            json.has("daily_limit") -> json.optInt("daily_limit", 7)
            json.has("limit") -> json.optInt("limit", 7)
            else -> 7
        }
        val limit = rawLimit.coerceAtLeast(1)
        val rawUsed = when {
            json.has("used_today") -> json.optInt("used_today", 0)
            json.has("used") -> json.optInt("used", 0)
            else -> 0
        }
        val used = rawUsed.coerceAtLeast(0)
        val remaining = json.optInt("remaining", (limit - used).coerceAtLeast(0)).coerceAtLeast(0)
        val resetAt = if (json.has("reset_at_epoch_ms") && !json.isNull("reset_at_epoch_ms")) {
            json.optLong("reset_at_epoch_ms").takeIf { it > 0L }
        } else {
            null
        }
        val exhausted = json.optBoolean("exhausted", remaining <= 0)
        return ImageQuotaStatus(
            dailyLimit = limit,
            usedToday = used,
            remaining = remaining,
            resetAtEpochMs = resetAt,
            exhausted = exhausted
        )
    }

    private fun decodeAndValidateImageBytes(bytes: ByteArray): Pair<Int, Int>? {
        if (bytes.size < 64) return null
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        return if (opts.outWidth > 0 && opts.outHeight > 0) {
            opts.outWidth to opts.outHeight
        } else {
            null
        }
    }

    private fun persistGeneratedImageFile(
        userId: String,
        imageBytes: ByteArray,
        mimeType: String
    ): File {
        val ext = when {
            mimeType.contains("jpeg") || mimeType.contains("jpg") -> "jpg"
            mimeType.contains("webp") -> "webp"
            else -> "png"
        }
        val safeUser = userId.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "default" }
        val userDir = File(context.filesDir, "jasper_generated/$safeUser")
        if (!userDir.exists()) userDir.mkdirs()

        val id = UUID.randomUUID().toString()
        val finalFile = File(userDir, "jasper_img_${System.currentTimeMillis()}_${id.take(8)}.$ext")
        val tmpFile = File(userDir, "${finalFile.name}.tmp")
        FileOutputStream(tmpFile).use { out ->
            out.write(imageBytes)
            out.fd.sync()
        }
        if (!tmpFile.renameTo(finalFile)) {
            tmpFile.copyTo(finalFile, overwrite = true)
            tmpFile.delete()
        }
        return finalFile
    }

    companion object {
        fun buildQuotaExhaustedMessage(quota: ImageQuotaStatus): String {
            val resetText = quota.resetAtEpochMs?.let { epochMs ->
                val remainingMs = (epochMs - System.currentTimeMillis()).coerceAtLeast(60_000L)
                val hours = remainingMs / 3_600_000L
                val minutes = (remainingMs % 3_600_000L) / 60_000L
                val timeFmt = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(epochMs))
                if (hours > 0L) {
                    "Your quota refreshes around $timeFmt (in about ${hours}h ${minutes}m)."
                } else {
                    "Your quota refreshes around $timeFmt (in about ${minutes}m)."
                }
            } ?: "Please try again after the rolling 24-hour window resets."

            return "You've reached today's limit of ${quota.dailyLimit} generated images for your account. $resetText"
        }

        suspend fun saveImageToGallery(
            context: Context,
            localUriOrPath: String,
            displayName: String = "Jasper_${System.currentTimeMillis()}"
        ): Result<Uri> = withContext(Dispatchers.IO) {
            runCatching {
                val parsed = Uri.parse(localUriOrPath)
                val sourceFile = if (parsed.scheme == "file" || parsed.scheme.isNullOrBlank()) {
                    File(parsed.path ?: localUriOrPath)
                } else null

                val bytes = if (sourceFile != null && sourceFile.exists()) {
                    sourceFile.readBytes()
                } else {
                    context.contentResolver.openInputStream(parsed)?.use { it.readBytes() }
                        ?: throw IOException("Generated image file could not be found.")
                }

                val lower = localUriOrPath.lowercase(Locale.US)
                val mimeType = when {
                    lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> "image/jpeg"
                    lower.endsWith(".webp") -> "image/webp"
                    else -> "image/png"
                }
                val ext = when (mimeType) {
                    "image/jpeg" -> "jpg"
                    "image/webp" -> "webp"
                    else -> "png"
                }
                val cleanTitle = displayName
                    .replace(Regex("\\.[^.]+$"), "")
                    .replace(Regex("[^a-zA-Z0-9_ -]"), "_")
                    .trim()
                    .ifBlank { "Jasper_Image_${System.currentTimeMillis()}" }

                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, "$cleanTitle.$ext")
                    put(MediaStore.Images.Media.MIME_TYPE, mimeType)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Jasper")
                        put(MediaStore.Images.Media.IS_PENDING, 1)
                    }
                }

                val resolver = context.contentResolver
                val destUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                    ?: throw IOException("Unable to create image entry in device gallery.")

                try {
                    resolver.openOutputStream(destUri)?.use { out ->
                        out.write(bytes)
                        out.flush()
                    } ?: throw IOException("Unable to write image to device gallery.")

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val done = ContentValues().apply {
                            put(MediaStore.Images.Media.IS_PENDING, 0)
                        }
                        resolver.update(destUri, done, null, null)
                    }
                    destUri
                } catch (e: Exception) {
                    runCatching { resolver.delete(destUri, null, null) }
                    throw e
                }
            }
        }
    }
}
