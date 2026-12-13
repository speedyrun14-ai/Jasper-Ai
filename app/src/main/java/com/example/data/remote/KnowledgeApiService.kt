package com.example.data.remote

import com.example.data.model.Citation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit

data class KnowledgeItem(
    val source: String,
    val title: String,
    val summary: String,
    val url: String
) {
    fun toCitation(): Citation = Citation(
        id = UUID.randomUUID().toString(),
        title = title,
        url = url,
        source = source,
        snippet = summary.take(260),
        retrievedAtMillis = System.currentTimeMillis()
    )
}

data class DiscoveredHfModel(
    val repoId: String,
    val displayName: String,
    val fileName: String,
    val downloadUrl: String,
    val sizeBytes: Long,
    val sha256Hex: String,
    val downloads: Long,
    val description: String
)

class KnowledgeApiService(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectionPool(okhttp3.ConnectionPool(5, 5, TimeUnit.MINUTES))
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(14, TimeUnit.SECONDS)
        .build()
) {
    private val userAgent = "JasperAssistant/1.0 (Android; Personal Knowledge Client)"

    private fun getJson(url: String): Result<String> {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", userAgent)
                .header("Accept", "application/json")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return Result.failure(IllegalStateException("HTTP ${resp.code} from ${resp.request.url.host}"))
                }
                val body = resp.body?.string() ?: ""
                if (body.isBlank()) {
                    return Result.failure(IllegalStateException("Empty response from ${resp.request.url.host}"))
                }
                Result.success(body)
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun searchWikipedia(query: String, limit: Int = 3): Result<List<KnowledgeItem>> =
        withContext(Dispatchers.IO) {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val searchUrl =
                "https://en.wikipedia.org/w/api.php?action=query&list=search&srsearch=$encoded&srlimit=$limit&format=json&utf8=1"
            val raw = getJson(searchUrl).getOrElse { return@withContext Result.failure(it) }
            try {
                val root = JSONObject(raw)
                val searchArr = root.optJSONObject("query")?.optJSONArray("search") ?: JSONArray()
                val items = mutableListOf<KnowledgeItem>()
                for (i in 0 until searchArr.length()) {
                    val entry = searchArr.optJSONObject(i) ?: continue
                    val title = entry.optString("title").trim()
                    if (title.isBlank()) continue
                    val slug = URLEncoder.encode(title.replace(" ", "_"), "UTF-8")
                    val summaryUrl = "https://en.wikipedia.org/api/rest_v1/page/summary/$slug"
                    val summaryItem = getJson(summaryUrl).getOrNull()?.let { summaryRaw ->
                        val sJson = JSONObject(summaryRaw)
                        val extract = sJson.optString("extract").trim()
                        val pageUrl = sJson.optJSONObject("content_urls")
                            ?.optJSONObject("desktop")
                            ?.optString("page")
                            ?.takeIf { it.isNotBlank() }
                            ?: "https://en.wikipedia.org/wiki/$slug"
                        if (extract.isNotBlank()) {
                            KnowledgeItem(
                                source = "Wikipedia",
                                title = sJson.optString("title", title),
                                summary = extract,
                                url = pageUrl
                            )
                        } else null
                    }
                    if (summaryItem != null) {
                        items.add(summaryItem)
                    } else {
                        val cleanSnippet = entry.optString("snippet")
                            .replace(Regex("<[^>]+>"), "")
                            .replace("&quot;", "\"")
                            .replace("&#039;", "'")
                            .trim()
                        if (cleanSnippet.isNotBlank()) {
                            items.add(
                                KnowledgeItem(
                                    source = "Wikipedia",
                                    title = title,
                                    summary = cleanSnippet,
                                    url = "https://en.wikipedia.org/wiki/$slug"
                                )
                            )
                        }
                    }
                }
                Result.success(items)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun searchWikidata(query: String, limit: Int = 3): Result<List<KnowledgeItem>> =
        withContext(Dispatchers.IO) {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val url =
                "https://www.wikidata.org/w/api.php?action=wbsearchentities&search=$encoded&language=en&limit=$limit&format=json"
            val raw = getJson(url).getOrElse { return@withContext Result.failure(it) }
            try {
                val root = JSONObject(raw)
                val arr = root.optJSONArray("search") ?: JSONArray()
                val items = mutableListOf<KnowledgeItem>()
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id")
                    val label = obj.optString("label", id)
                    val desc = obj.optString("description")
                    val conceptUri = obj.optString("concepturi")
                        .ifBlank { "https://www.wikidata.org/wiki/$id" }
                    if (label.isNotBlank() && desc.isNotBlank()) {
                        items.add(
                            KnowledgeItem(
                                source = "Wikidata",
                                title = "$label ($id)",
                                summary = desc,
                                url = conceptUri
                            )
                        )
                    }
                }
                Result.success(items)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun searchDuckDuckGoInstant(query: String): Result<List<KnowledgeItem>> =
        withContext(Dispatchers.IO) {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val url = "https://api.duckduckgo.com/?q=$encoded&format=json&no_html=1&skip_disambig=1"
            val raw = getJson(url).getOrElse { return@withContext Result.failure(it) }
            try {
                val root = JSONObject(raw)
                val items = mutableListOf<KnowledgeItem>()
                val abstractText = root.optString("AbstractText").trim()
                val heading = root.optString("Heading").trim()
                val abstractUrl = root.optString("AbstractURL").trim()
                val sourceName = root.optString("AbstractSource", "DuckDuckGo Instant").ifBlank { "DuckDuckGo Instant" }
                if (abstractText.isNotBlank() && abstractUrl.isNotBlank()) {
                    items.add(
                        KnowledgeItem(
                            source = sourceName,
                            title = heading.ifBlank { query },
                            summary = abstractText,
                            url = abstractUrl
                        )
                    )
                }
                val answer = root.optString("Answer").trim()
                if (answer.isNotBlank()) {
                    items.add(
                        KnowledgeItem(
                            source = "DuckDuckGo Answer",
                            title = heading.ifBlank { query },
                            summary = answer,
                            url = abstractUrl.ifBlank { "https://duckduckgo.com/?q=$encoded" }
                        )
                    )
                }
                Result.success(items)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun searchMdnDocs(query: String, limit: Int = 3): Result<List<KnowledgeItem>> =
        withContext(Dispatchers.IO) {
            val encoded = URLEncoder.encode(query.trim(), "UTF-8")
            val url = "https://developer.mozilla.org/api/v1/search?q=$encoded&locale=en-US"
            val raw = getJson(url).getOrElse { return@withContext Result.failure(it) }
            try {
                val root = JSONObject(raw)
                val docs = root.optJSONArray("documents") ?: JSONArray()
                val items = mutableListOf<KnowledgeItem>()
                for (i in 0 until minOf(limit, docs.length())) {
                    val doc = docs.optJSONObject(i) ?: continue
                    val title = doc.optString("title").trim()
                    val summary = doc.optString("summary").trim()
                    val mdnPath = doc.optString("mdn_url").trim()
                    if (title.isNotBlank() && summary.isNotBlank()) {
                        items.add(
                            KnowledgeItem(
                                source = "MDN Web Docs",
                                title = title,
                                summary = summary,
                                url = "https://developer.mozilla.org$mdnPath"
                            )
                        )
                    }
                }
                Result.success(items)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun fetchOpenMeteoWeather(locationQuery: String): Result<KnowledgeItem> =
        withContext(Dispatchers.IO) {
            val encoded = URLEncoder.encode(locationQuery.trim(), "UTF-8")
            val geoUrl = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=1&language=en&format=json"
            val geoRaw = getJson(geoUrl).getOrElse { return@withContext Result.failure(it) }
            try {
                val geoJson = JSONObject(geoRaw)
                val results = geoJson.optJSONArray("results") ?: JSONArray()
                if (results.length() == 0) {
                    return@withContext Result.failure(IllegalArgumentException("No location found for '$locationQuery'"))
                }
                val loc = results.getJSONObject(0)
                val name = loc.optString("name", locationQuery)
                val country = loc.optString("country", "")
                val lat = loc.getDouble("latitude")
                val lon = loc.getDouble("longitude")

                val weatherUrl =
                    "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon&current=temperature_2m,relative_humidity_2m,apparent_temperature,wind_speed_10m,weather_code&timezone=auto"
                val wRaw = getJson(weatherUrl).getOrElse { return@withContext Result.failure(it) }
                val wJson = JSONObject(wRaw)
                val current = wJson.getJSONObject("current")
                val tempC = current.optDouble("temperature_2m")
                val feelsC = current.optDouble("apparent_temperature")
                val humidity = current.optInt("relative_humidity_2m")
                val windKmh = current.optDouble("wind_speed_10m")
                val code = current.optInt("weather_code")
                val condition = describeWmoCode(code)

                val placeLabel = if (country.isNotBlank()) "$name, $country" else name
                val summary =
                    "Current weather in $placeLabel: $condition, ${tempC}°C (feels like ${feelsC}°C), humidity $humidity%, wind ${windKmh} km/h."
                Result.success(
                    KnowledgeItem(
                        source = "Open-Meteo",
                        title = "Weather for $placeLabel",
                        summary = summary,
                        url = "https://open-meteo.com/"
                    )
                )
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    suspend fun discoverHuggingFaceLiteRtModels(): Result<List<DiscoveredHfModel>> =
        withContext(Dispatchers.IO) {
            val listUrl =
                "https://huggingface.co/api/models?author=litert-community&sort=downloads&direction=-1&limit=16"
            val raw = getJson(listUrl).getOrElse { return@withContext Result.failure(it) }
            try {
                val arr = JSONArray(raw)
                val discovered = mutableListOf<DiscoveredHfModel>()
                for (i in 0 until arr.length()) {
                    val repoObj = arr.optJSONObject(i) ?: continue
                    val repoId = repoObj.optString("id").trim()
                    if (repoId.isBlank()) continue
                    val downloads = repoObj.optLong("downloads", 0L)

                    val treeUrl = "https://huggingface.co/api/models/$repoId/tree/main"
                    val treeRaw = getJson(treeUrl).getOrNull() ?: continue
                    val treeArr = runCatching { JSONArray(treeRaw) }.getOrNull() ?: continue
                    for (j in 0 until treeArr.length()) {
                        val fileObj = treeArr.optJSONObject(j) ?: continue
                        val path = fileObj.optString("path").trim()
                        if (path.endsWith(".task") || path.endsWith(".bin")) {
                            val size = fileObj.optJSONObject("lfs")?.optLong("size", 0L)
                                ?: fileObj.optLong("size", 0L)
                            val oid = fileObj.optJSONObject("lfs")?.optString("oid", "") ?: ""
                            if (size > 0L) {
                                val shortName = repoId.substringAfter('/')
                                discovered.add(
                                    DiscoveredHfModel(
                                        repoId = repoId,
                                        displayName = "$shortName (${path.substringAfterLast('/')})",
                                        fileName = path.substringAfterLast('/'),
                                        downloadUrl = "https://huggingface.co/$repoId/resolve/main/$path",
                                        sizeBytes = size,
                                        sha256Hex = oid,
                                        downloads = downloads,
                                        description = "Downloadable offline model"
                                    )
                                )
                            }
                        }
                    }
                    if (discovered.size >= 8) break
                }
                Result.success(discovered)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    private fun describeWmoCode(code: Int): String = when (code) {
        0 -> "Clear sky"
        1, 2, 3 -> "Partly cloudy"
        45, 48 -> "Foggy"
        51, 53, 55 -> "Drizzle"
        61, 63, 65 -> "Rain"
        71, 73, 75 -> "Snow"
        80, 81, 82 -> "Rain showers"
        95, 96, 99 -> "Thunderstorm"
        else -> "Variable conditions (WMO $code)"
    }
}
