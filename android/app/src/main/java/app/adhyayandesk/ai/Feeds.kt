package app.adhyayandesk.ai

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

/** One headline from an official or trusted news feed, with the real article address. */
data class Headline(val title: String, val link: String, val domain: String, val published: LocalDate?)

/**
 * Reads the RSS feeds of PIB and trusted newspapers directly, so the links are the real article addresses
 * (no search quota used). Feed addresses can change; a feed that fails is skipped.
 */
object Feeds {
    val FEEDS = listOf(
        "https://www.pib.gov.in/RssMain.aspx?ModId=6&Lang=1&Regid=3" to "pib.gov.in",
        "https://www.thehindu.com/news/national/feeder/default.rss" to "thehindu.com",
        "https://indianexpress.com/section/india/feed/" to "indianexpress.com",
    )

    private val http = OkHttpClient.Builder().callTimeout(20, TimeUnit.SECONDS).build()
    private val rfc = DateTimeFormatter.RFC_1123_DATE_TIME

    /** Headlines from the last two days across all feeds that answer. */
    suspend fun fetch(): List<Headline> = withContext(Dispatchers.IO) {
        val today = LocalDate.now(ZoneId.of("Asia/Kolkata"))
        FEEDS.flatMap { (url, domain) ->
            runCatching {
                val body = http.newCall(Request.Builder().url(url).header("User-Agent", "Mozilla/5.0").build()).execute().use { it.body.string() }
                items(body).map { (title, link, date) ->
                    val d = runCatching { ZonedDateTime.parse(date, rfc).withZoneSameInstant(ZoneId.of("Asia/Kolkata")).toLocalDate() }.getOrNull()
                    Headline(title, link, domain, d)
                }
            }.getOrDefault(emptyList())
        }.filter { it.published == null || !it.published.isBefore(today.minusDays(2)) }
            .distinctBy { it.link }
            .take(60)
    }

    /** The <item> entries of an RSS feed: title, link and date. */
    private fun items(xml: String): List<Triple<String, String, String>> =
        Regex("<item>(.*?)</item>", RegexOption.DOT_MATCHES_ALL).findAll(xml).mapNotNull { m ->
            val b = m.groupValues[1]
            fun tag(t: String) = Regex("<$t[^>]*>(.*?)</$t>", RegexOption.DOT_MATCHES_ALL).find(b)?.groupValues?.get(1)
                ?.replace(Regex("<!\\[CDATA\\[|\\]\\]>"), "")?.replace("&amp;", "&")?.trim()
            val title = tag("title") ?: return@mapNotNull null
            val link = tag("link") ?: return@mapNotNull null
            Triple(title, link, tag("pubDate").orEmpty())
        }.toList()

    /** The headlines as a numbered list for the AI, so it can pick and summarise without browsing. */
    fun asPrompt(items: List<Headline>): String = items.withIndex().joinToString("\n") { (i, h) ->
        "${i + 1}. ${h.title} | ${h.link} | ${h.published ?: "date not given"}"
    }
}
