package com.example.intelligence

import com.example.data.local.KnowledgeCacheDao
import com.example.data.local.KnowledgeCacheEntity
import com.example.data.remote.KnowledgeApiService
import com.example.data.remote.KnowledgeItem
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID

data class KnowledgeSearchResult(
    val items: List<KnowledgeItem>,
    val usedOfflineCache: Boolean,
    val sourceErrors: List<String>
)

class KnowledgeRetrievalEngine(
    private val apiService: KnowledgeApiService,
    private val cacheDao: KnowledgeCacheDao
) {
    private val nonWordKeyRegex = Regex("[^a-z0-9_]")
    private val whitespaceRegex = Regex("\\s+")
    private val tokenSplitRegex = Regex("[^a-z0-9]+")
    private val leadInPattern = Regex(
        "^(can you|could you|would you|will you|please|hey jasper|jasper)?\\s*(please\\s+)?(tell me about|tell me|what is|what are|who is|who are|where is|when did|when was|how does|how do|how to|why does|why do|explain|search for|look up|research|find info on|find out about|define|give me info on)\\s+",
        RegexOption.IGNORE_CASE
    )

    private val builtInReferencePack = listOf(
        KnowledgeItem(
            source = "Jasper Local Reference",
            title = "Kotlin Coroutines & Flow Best Practices",
            summary = "Kotlin Coroutines provide structured concurrency via CoroutineScope. Use StateFlow for hot UI state, Flow for cold reactive streams, Dispatchers.IO for blocking network/disk work, and never swallow CancellationException.",
            url = "https://kotlinlang.org/docs/coroutines-guide.html"
        ),
        KnowledgeItem(
            source = "Jasper Local Reference",
            title = "Jetpack Compose State & Performance",
            summary = "Hoist state cleanly, observe StateFlow with collectAsStateWithLifecycle(), stabilize lambdas and lists, and use remember and derivedStateOf to avoid unnecessary recompositions.",
            url = "https://developer.android.com/develop/ui/compose/state"
        ),
        KnowledgeItem(
            source = "Jasper Local Reference",
            title = "HTTP Status Codes Reference",
            summary = "200 OK, 201 Created, 400 Bad Request, 401 Unauthorized, 403 Forbidden, 404 Not Found, 429 Too Many Requests, 500 Internal Server Error, 503 Service Unavailable.",
            url = "https://developer.mozilla.org/en-US/docs/Web/HTTP/Status"
        ),
        KnowledgeItem(
            source = "Jasper Local Reference",
            title = "Fundamental Physics & Math Constants",
            summary = "Speed of light c = 299,792,458 m/s; Planck constant h = 6.626e-34 J*s; Avogadro constant = 6.022e23 mol^-1; Gravitational acceleration g = 9.80665 m/s^2; Pi = 3.14159265359; Euler's number e = 2.71828182846.",
            url = "https://physics.nist.gov/cuu/Constants/"
        ),
        KnowledgeItem(
            source = "Jasper Local Reference",
            title = "Big-O Time Complexity Quick Guide",
            summary = "O(1) constant hash lookup; O(log n) binary search; O(n) linear scan; O(n log n) merge/timsort; O(n^2) nested loops; O(2^n) naive exponential recursion.",
            url = "https://en.wikipedia.org/wiki/Time_complexity"
        )
    )

    suspend fun search(
        userId: String,
        query: String,
        allowOnline: Boolean,
        isOnline: Boolean,
        preferDocs: Boolean = false
    ): KnowledgeSearchResult {
        val cleanQuery = cleanSearchQuery(query)
        val errors = mutableListOf<String>()
        val collected = mutableListOf<KnowledgeItem>()

        if (allowOnline && isOnline && cleanQuery.isNotBlank()) {
            val completedInBudget = withTimeoutOrNull(8_500L) {
                coroutineScope {
                    val wikiDeferred = async { apiService.searchWikipedia(cleanQuery, limit = 3) }
                    val wikidataDeferred = async { apiService.searchWikidata(cleanQuery, limit = 2) }
                    val ddgDeferred = async { apiService.searchDuckDuckGoInstant(cleanQuery) }
                    val mdnDeferred = if (preferDocs) {
                        async { apiService.searchMdnDocs(cleanQuery, limit = 2) }
                    } else null

                    wikiDeferred.await().fold(
                        onSuccess = { collected.addAll(it) },
                        onFailure = { errors.add("Wikipedia: ${it.localizedMessage ?: "unavailable"}") }
                    )
                    wikidataDeferred.await().fold(
                        onSuccess = { collected.addAll(it) },
                        onFailure = { errors.add("Wikidata: ${it.localizedMessage ?: "unavailable"}") }
                    )
                    ddgDeferred.await().fold(
                        onSuccess = { collected.addAll(it) },
                        onFailure = { errors.add("DuckDuckGo: ${it.localizedMessage ?: "unavailable"}") }
                    )
                    mdnDeferred?.await()?.fold(
                        onSuccess = { collected.addAll(it) },
                        onFailure = { errors.add("MDN: ${it.localizedMessage ?: "unavailable"}") }
                    )
                }
                true
            }
            if (completedInBudget == null) {
                errors.add("Online reference lookup timed out")
            }

            if (collected.isNotEmpty()) {
                val deduped = deduplicateAndRank(collected, cleanQuery)
                val now = System.currentTimeMillis()
                cacheDao.upsertAll(
                    deduped.map { item ->
                        KnowledgeCacheEntity(
                            userId = userId,
                            id = "${item.source}_${item.title}".lowercase().replace(nonWordKeyRegex, "_").take(80),
                            queryKey = cleanQuery.lowercase(),
                            source = item.source,
                            title = item.title,
                            url = item.url,
                            summary = item.summary.take(2000),
                            cachedAtMillis = now
                        )
                    }
                )
                return KnowledgeSearchResult(
                    items = deduped,
                    usedOfflineCache = false,
                    sourceErrors = errors
                )
            }
        }

        // Offline / cache / local reference fallback
        val keywords = cleanQuery.lowercase().split(whitespaceRegex).filter { it.length >= 3 }
        val cached = mutableListOf<KnowledgeCacheEntity>()
        for (kw in keywords.take(3)) {
            cached.addAll(cacheDao.searchCache(userId, kw))
        }
        val cacheItems = cached.distinctBy { it.url.ifBlank { it.title } }.map {
            KnowledgeItem(
                source = "${it.source} (Cached)",
                title = it.title,
                summary = it.summary,
                url = it.url
            )
        }
        val refMatches = builtInReferencePack.filter { item ->
            val hay = "${item.title} ${item.summary}".lowercase()
            keywords.any { hay.contains(it) }
        }
        val combinedOffline = deduplicateAndRank(cacheItems + refMatches, cleanQuery)
        return KnowledgeSearchResult(
            items = combinedOffline,
            usedOfflineCache = true,
            sourceErrors = errors
        )
    }

    private fun cleanSearchQuery(raw: String): String {
        var cleaned = raw.trim()
        repeat(2) {
            val next = cleaned.replace(leadInPattern, "").trim()
            if (next == cleaned) return@repeat
            cleaned = next
        }
        return cleaned
            .replace("?", "")
            .trim()
            .take(120)
    }

    private fun deduplicateAndRank(items: List<KnowledgeItem>, query: String): List<KnowledgeItem> {
        val tokens = query.lowercase().split(tokenSplitRegex).filter { it.length >= 2 }
        return items
            .distinctBy { it.title.lowercase().trim() }
            .sortedByDescending { item ->
                val text = "${item.title} ${item.summary}".lowercase()
                val tokenHits = tokens.count { text.contains(it) }
                val titleBoost = if (tokens.any { item.title.lowercase().contains(it) }) 3 else 0
                val sourceBoost = when {
                    item.source.startsWith("Wikipedia") -> 2
                    item.source.startsWith("MDN") -> 2
                    else -> 1
                }
                tokenHits + titleBoost + sourceBoost
            }
            .take(5)
    }
}
