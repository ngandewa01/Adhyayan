package app.adhyayandesk.ai

import android.content.Context
import androidx.work.*
import app.adhyayandesk.AppSettings
import app.adhyayandesk.students.today
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

@Serializable data class Cite(val title: String, val domain: String, val uri: String)
@Serializable data class KeyDate(val label: String, val value: String, val cite: Int)

/** One ${AppSettings.exam} news item or one current-affairs point. Every line shown was backed by a cited page. */
@Serializable
data class NewsItem(
    val id: String, val kind: String, // NEWS or CA
    val day: Long, val type: String = "", val exam: String = "", val title: String = "", val forWho: String = "",
    val en: String, val mr: String = "", val dates: List<KeyDate> = emptyList(), val cites: List<Cite>,
    val official: Boolean = false, val read: Boolean = false, val posted: Boolean = false, val at: Long = System.currentTimeMillis(),
    val priority: String = "HIGH", // VERY HIGH or HIGH (study guidance, from the topic checklist)
)

/**
 * ${AppSettings.exam} news and the daily current-affairs digest, made by Gemini with Google Search and checked by the app:
 * a line is kept only when Google's grounding data shows a page that backs it, and only pages from
 * government sites and trusted newspapers count. Anything not about ${AppSettings.exam} exams is dropped.
 */
object News {
    const val NEWS = "NEWS"; const val CA = "CA"; const val WEEK = "WEEK"; const val MONTH = "MONTH"
    val TYPES = listOf("Advertisement", "Result", "Answer key", "Timetable", "Admit card", "Notice")
    private val OFFICIAL: List<String> get() = listOfNotNull(AppSettings.examSite.takeIf { it.isNotBlank() })
    private val TRUSTED: List<String> get() = OFFICIAL + listOf("gov.in", "nic.in", "rbi.org.in", "pib.gov.in",
        "thehindu.com", "indianexpress.com", "timesofindia.indiatimes.com", "hindustantimes.com", "livemint.com", "unfccc.int", "un.org")
    private val OTHER_EXAMS = Regex("""\b(UPSC|SSC|IBPS|RRB|NEET|JEE|CUET|GATE)\b""", RegexOption.IGNORE_CASE)

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val lock = Mutex()
    private val _items = MutableStateFlow<List<NewsItem>>(emptyList())
    val items: StateFlow<List<NewsItem>> = _items
    private var file: File? = null

    fun load(ctx: Context) {
        val f = File(ctx.filesDir, "news.json").also { file = it }
        _items.value = runCatching { json.decodeFromString<List<NewsItem>>(f.readText()) }.getOrDefault(emptyList())
    }
    private val fileLock = Mutex()
    private fun save(list: List<NewsItem>) {
        val keep = list.sortedByDescending { it.at }.take(300)
        _items.value = keep
        val f = file ?: return
        // the file is written off the main thread; each write stores the latest list, so the last write wins
        bg.launch { fileLock.withLock { runCatching { f.writeText(json.encodeToString(_items.value)) } } }
    }
    fun update(item: NewsItem) = save(_items.value.map { if (it.id == item.id) item else it })
    fun markAllRead(kind: String) = save(_items.value.map { if (it.kind == kind) it.copy(read = true) else it })

    private fun trusted(d: String) = TRUSTED.any { d == it || d.endsWith(".$it") }
    private fun official(d: String) = OFFICIAL.any { d == it || d.endsWith(".$it") }
    private fun keyOf(vararg s: String) = s.joinToString(" ").lowercase().filter { it.isLetterOrDigit() }.take(90)

    // ───────────── prompts ─────────────

    private val fmt = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)

    private fun newsPrompt(known: List<String>) = """
Today is ${LocalDate.now().format(fmt)}. Use Google Search to find announcements made by the ${AppSettings.exam} exam body in the last 7 days.
Only these kinds count: new exam advertisements, results, answer keys, exam timetables or date changes, admit cards / hall tickets, and important notices about ${AppSettings.exam} exams (syllabus or pattern changes, exam postponed).
Search ${AppSettings.examSite} first. Newspaper reports are fine only when they report an ${AppSettings.exam} announcement.
Leave out: other commissions and exams not conducted by the ${AppSettings.exam} body, tenders, ${AppSettings.exam} staff matters, opinions, coaching-class ads, rumours.
Write only facts found in the search results. Never guess a date, fee, number of posts or cut-off. If a detail is not in the results, leave that line out.
${if (known.isNotEmpty()) "Already known, do not repeat:\n" + known.joinToString("\n") { "- $it" } else ""}
Answer in exactly this format, one block per announcement, nothing else:
###
TYPE: one of ${TYPES.joinToString(", ")}
EXAM: exam name, e.g. Rajyaseva Prelims 2026
TITLE: short English title
EN: two or three short English sentences with the main facts
MR: the same in simple Marathi
DATE: label | value   (one line per important date, fee, posts or cut-off; e.g. Last date to apply | 12 December 2025)
FOR: who it matters to, e.g. All ${AppSettings.exam} students
If there is nothing new, answer only: NONE
""".trim()

    /**
     * Current affairs from the real feeds: the headlines go to Groq, which picks the ${AppSettings.exam}-relevant ones. Every point is
     * linked to its feed article, so it can be checked. Returns null when no feed answers (then the search route runs).
     */
    private suspend fun digestFromFeeds(): Grounded? {
        val items = Feeds.fetch()
        if (items.isEmpty()) return null
        val answer = AiRouter.ask("""
Here are today's headlines from official and trusted news feeds (number. title | article link | date). Pick 5 to 10 that ${AppSettings.exam} exam students should know, following the checklist in the system instructions. Use only these headlines. Put Maharashtra picks first. Give each pick the link of its headline in SOURCE. Answer in exactly this format, one block per fact:
###
TOPIC: exactly one checklist theme name in English, written in full, as in the checklist
PRIORITY: VERY HIGH for the most exam-relevant themes; otherwise HIGH
EN: one clear English sentence
MR: the same in simple Marathi
SOURCE: the link from the headline

${Feeds.asPrompt(items)}
""".trim(), app.adhyayandesk.ai.Groq.CURRENT_AFFAIRS_SYSTEM)
        val sources = items.map { Source(it.title, it.domain, it.link) }
        // each point is backed only by the headline its own SOURCE line names (not by the whole feed)
        val supports = mutableListOf<Support>()
        var en: String? = null
        for (raw in answer.text.lines()) {
            val l = raw.trim().removePrefix("*").removePrefix("-").trim()
            if (l.startsWith("EN:", true)) en = l
            if (l.startsWith("SOURCE:", true)) {
                val idx = items.indexOfFirst { it.link.isNotBlank() && l.contains(it.link) }
                en?.let { if (idx >= 0) supports += Support(it, listOf(idx)) }
            }
        }
        return Grounded(answer.text, sources, supports)
    }

    private fun digestPrompt() = """
Today is ${LocalDate.now().format(fmt)}. Use Google Search to pick 5 to 10 current-affairs facts from the last 2 days that ${AppSettings.exam} students should know.
Each fact must fit a theme of the checklist in the system instructions. The most exam-relevant facts come first.
Leave out: sports scores, films and celebrities, crime, party politics and statements, opinion pieces.
Prefer government sources (gov.in, pib.gov.in, rbi.org.in, maharashtra.gov.in) and major newspapers. Write only facts found in the results.
Answer in exactly this format, one block per fact, nothing else:
###
TOPIC: the checklist theme name in English, exactly as written in the checklist
PRIORITY: VERY HIGH for the most exam-relevant themes; otherwise HIGH
EN: one clear English sentence
MR: the same in simple Marathi
""".trim()

    // ───────────── checking what came back ─────────────

    /** One "KEY: value" line of the answer and where it sits in the text. */
    private class Line(val key: String, val value: String, val start: Int, val end: Int)

    /** Splits the answer into blocks of lines, keeping each line's place in the text. */
    private fun blocks(text: String): List<List<Line>> {
        val out = mutableListOf<MutableList<Line>>()
        var pos = 0
        for (raw in text.split('\n')) {
            val start = pos; pos += raw.length + 1
            val l = raw.trim().removePrefix("*").removePrefix("-").trim()
            if (l.startsWith("###")) { out += mutableListOf<Line>(); continue }
            val i = l.indexOf(':')
            if (i in 2..12 && out.isNotEmpty()) out.last() += Line(l.substring(0, i).trim().uppercase().replace("*", ""), l.substring(i + 1).trim().trim('*').trim(), start, start + raw.length)
        }
        return out.filter { it.isNotEmpty() }
    }

    /** Where each supported piece of text sits in the answer. */
    private fun placed(g: Grounded): List<Triple<Int, Int, List<Int>>> {
        val out = mutableListOf<Triple<Int, Int, List<Int>>>()
        var from = 0
        for (s in g.supports) {
            val t = s.text.trim(); if (t.length < 4) continue
            var i = g.text.indexOf(t, from); if (i < 0) i = g.text.indexOf(t)
            if (i < 0) continue
            out += Triple(i, i + t.length, s.sources); from = i
        }
        return out
    }

    /** The sources (indices) backing a line, or empty if nothing backs it. */
    private fun backing(line: Line, p: List<Triple<Int, Int, List<Int>>>): Set<Int> =
        p.filter { (a, b, _) -> a < line.end && b > line.start }.flatMap { it.third }.toSet()

    internal fun check(g: Grounded, kind: String, day: Long): List<NewsItem> {
        if (g.text.trim().equals("NONE", true)) return emptyList()
        val p = placed(g)
        return blocks(g.text).mapNotNull { b ->
            fun v(k: String) = b.firstOrNull { it.key == k }?.value.orEmpty()
            val enLine = b.firstOrNull { it.key == "EN" } ?: return@mapNotNull null
            val enSrc = backing(enLine, p)
            if (enSrc.isEmpty()) return@mapNotNull null // the main sentence must be backed by a page
            val dateLines = b.filter { it.key == "DATE" && it.value.contains('|') }.mapNotNull { l -> backing(l, p).takeIf { it.isNotEmpty() }?.let { l to it } }
            val used = (enSrc + dateLines.flatMap { it.second }).filter { it in g.sources.indices && trusted(g.sources[it].domain) }.distinct()
            if (used.isEmpty()) return@mapNotNull null // no trusted page backs it
            val cites = used.map { g.sources[it].let { s -> Cite(s.title, s.domain, s.uri) } }
            val num = used.withIndex().associate { (i, s) -> s to i + 1 }
            val dates = dateLines.mapNotNull { (l, src) ->
                val c = src.firstNotNullOfOrNull { num[it] } ?: return@mapNotNull null
                val (label, value) = l.value.split('|', limit = 2).map { it.trim() }
                KeyDate(label, value, c)
            }
            if (kind == NEWS) {
                val type = TYPES.firstOrNull { it.equals(v("TYPE"), true) } ?: "Notice"
                val exam = v("EXAM"); val title = v("TITLE").ifBlank { exam }
                val text = "$exam $title ${enLine.value}"
                if (exam.isBlank() || (OTHER_EXAMS.containsMatchIn(text) && !text.contains(AppSettings.exam, true))) return@mapNotNull null // not about this exam
                NewsItem(keyOf(type, exam, title), NEWS, day, type, exam, title, v("FOR"), enLine.value, v("MR"), dates, cites, used.any { official(g.sources[it].domain) })
            } else NewsItem(keyOf(enLine.value) + day, CA, day, title = v("TOPIC"), en = enLine.value, mr = v("MR"), cites = cites,
                official = used.any { official(g.sources[it].domain) },
                priority = if (v("PRIORITY").uppercase().startsWith("VERY")) "VERY HIGH" else "HIGH")
        }
    }

    // ───────────── running ─────────────

    /** Looks for new ${AppSettings.exam} news (and makes today's digest if it is not made yet). Returns how many new items. */
    // ── a check started from a button keeps going in the background (switching tabs does not stop it) ──
    private val bg = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO)
    private val _busy = MutableStateFlow(false); val busy: StateFlow<Boolean> = _busy
    private val _status = MutableStateFlow<String?>(null); val status: StateFlow<String?> = _status
    /** True while the ${AppSettings.exam} News page is open (then no notification is needed when the check finishes). */
    @Volatile var pageOpen = false

    fun checkNow(ctx: Context, only: String? = null) {
        if (_busy.value) return
        val app = ctx.applicationContext
        _busy.value = true
        _status.value = when (only) { NEWS -> "Searching for ${AppSettings.exam} announcements…"; CA -> "Making today's current affairs…"; else -> "Checking ${AppSettings.exam} and current affairs…" }
        bg.launch {
            val msg = runCatching { refresh(app, force = true, only = only) }.fold({
                if (it > 0) "$it new item${if (it == 1) "" else "s"} ✓" else if (only == CA) "No new points found ✓" else "No new ${AppSettings.exam} announcement right now ✓"
            }, { it.message ?: "Could not check" })
            _status.value = msg; _busy.value = false
            if (!pageOpen) app.adhyayandesk.notify.Reminders.notify(app, msg, id = 8,
                title = if (only == CA) "Current affairs" else "${AppSettings.exam} News")
        }
    }

    /** [only]: NEWS or CA to check just one of them (the buttons); null = both (the automatic check). */
    suspend fun refresh(ctx: Context, force: Boolean = false, only: String? = null): Int = lock.withLock {
        if (file == null) load(ctx)
        if (!AiRouter.ready()) return 0
        val t = today()
        var added = 0
        val now = System.currentTimeMillis()
        val doNews = (only ?: NEWS) == NEWS && (only == NEWS || AppSettings.newsOn) && (force || now - AppSettings.newsLast > 20 * 3_600_000L)
        val doDigest = (only ?: CA) == CA && (only == CA || AppSettings.digestOn) && (force || AppSettings.digestDay != t)
        val have = _items.value.filter { it.kind == NEWS }
        // both questions go to Gemini at the same time
        val (newsAns, digestAns) = kotlinx.coroutines.coroutineScope {
            val a = if (doNews) async { runCatching { AiRouter.ask(newsPrompt(have.take(25).map { "${it.exam}: ${it.title}" })) } } else null
            val b = if (doDigest) async { runCatching { digestFromFeeds() ?: AiRouter.ask(digestPrompt(), app.adhyayandesk.ai.Groq.CURRENT_AFFAIRS_SYSTEM) } } else null
            a?.await() to b?.await()
        }
        (newsAns?.exceptionOrNull() ?: digestAns?.exceptionOrNull())?.takeIf { (newsAns?.isFailure ?: true) && (digestAns?.isFailure ?: true) }?.let { throw it }
        if (newsAns?.isSuccess == true) {
            val fresh = check(newsAns.getOrThrow(), NEWS, t).filter { n -> have.none { it.id == n.id } }.distinctBy { it.id }
            AppSettings.newsLast = now
            if (fresh.isNotEmpty()) {
                save(fresh + _items.value); added += fresh.size
                if (AppSettings.newsNotify) app.adhyayandesk.notify.Reminders.notify(ctx,
                    fresh.joinToString("\n") { "• ${it.type}: ${it.title}" }, id = 7, title = "${AppSettings.exam} News · ${fresh.size} new")
            }
        }
        if (digestAns?.isSuccess == true) {
            val pts = check(digestAns.getOrThrow(), CA, t).distinctBy { it.id }
            AppSettings.digestDay = t
            if (pts.isNotEmpty()) { save(pts + _items.value.filter { !(it.kind == CA && it.day == t) }); added += pts.size }
        }
        // Sunday: a weekly summary of this week's saved daily points (no new fetch)
        if (only == null || only == CA) {
            val today = LocalDate.now()
            if (today.dayOfWeek == DayOfWeek.SUNDAY && AppSettings.weekDay != t) {
                val week = _items.value.filter { it.kind == CA && it.day > t - 7 && it.day <= t }
                added += summarise(WEEK, week, "Weekly summary of the last 7 days", t)
                AppSettings.weekDay = t
            }
            // 1st of the month: a monthly summary of last month's VERY HIGH daily points (no new fetch)
            if (today.dayOfMonth == 1 && AppSettings.monthDay != t) {
                val prev = today.minusMonths(1)
                val month = _items.value.filter { it.kind == CA && it.priority == "VERY HIGH" &&
                    LocalDate.ofEpochDay(it.day).let { d -> d.year == prev.year && d.month == prev.month } }
                added += summarise(MONTH, month, "Monthly summary of ${prev.month.name.lowercase()} ${prev.year}", t)
                AppSettings.monthDay = t
            }
        }
        added
    }

    /** Makes a weekly or monthly summary from saved daily points. Each point keeps the sources of the daily points it used. */
    private suspend fun summarise(kind: String, items: List<NewsItem>, label: String, day: Long): Int {
        if (items.isEmpty()) return 0
        val list = items.withIndex().joinToString("\n") { (i, n) -> "${i + 1}. [${n.priority}] ${n.title} | ${n.en}" }
        val g = AiRouter.ask("""
$label. Below are the saved daily points, numbered, as: number. [PRIORITY] topic | summary.
Keep only the points ${AppSettings.exam} students must know, merge repeats, and use only these points.
Answer in exactly this format, one block per point, nothing else:
###
TOPIC: Paper and topic in Marathi, complete
PRIORITY: VERY HIGH or HIGH
PICK: the numbers of the daily points used, comma separated
EN: one clear English sentence
MR: the same in simple Marathi

$list
""".trim())
        val out = blocks(g.text).mapNotNull { b ->
            fun v(k: String) = b.firstOrNull { it.key == k }?.value.orEmpty()
            val en = v("EN"); if (en.isBlank()) return@mapNotNull null
            val nums = Regex("\\d+").findAll(v("PICK")).mapNotNull { it.value.toIntOrNull() }.filter { it in 1..items.size }.toSet()
            val cites = nums.flatMap { items[it - 1].cites }.distinctBy { it.uri }
            if (cites.isEmpty()) return@mapNotNull null // a point without a source is not shown
            NewsItem(keyOf(kind, day.toString(), en), kind, day, title = v("TOPIC"), en = en, mr = v("MR"), cites = cites,
                priority = if (v("PRIORITY").uppercase().startsWith("VERY")) "VERY HIGH" else "HIGH")
        }
        if (out.isNotEmpty()) save(out + _items.value)
        return out.size
    }

    // ───────────── sharing ─────────────

    fun post(n: NewsItem, lang: String): String = buildString {
        val mr = lang != "en" && n.mr.isNotBlank()
        if (n.kind == NEWS) append("🎓 ${n.title}\n\n") else append("📰 चालू घडामोडी · ${n.title}\n\n")
        if (lang == "both") { append(n.mr).append("\n\n").append(n.en) } else append(if (mr) n.mr else n.en)
        if (n.dates.isNotEmpty()) append("\n\n").append(n.dates.joinToString("\n") { "• ${it.label}: ${it.value} [${it.cite}]" })
        append("\n\n📎 ${if (lang == "en") "Sources" else "स्रोत / Sources"}:\n")
        append(n.cites.withIndex().joinToString("\n") { (i, c) -> "[${i + 1}] ${c.domain.ifBlank { c.title }}" + (if (c.uri.isNotBlank()) "\n${c.uri}" else "") })
        if (n.kind == NEWS) append("\n🔗 ${AppSettings.examSite}")
        append("\n— ${AppSettings.academyName}")
    }

    /** The daily digest as one post. */
    fun digestPost(points: List<NewsItem>, lang: String): String = buildString {
        append("📰 आजच्या चालू घडामोडी · ${LocalDate.now().format(DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH))}\n\n")
        val all = points.flatMap { it.cites }.distinctBy { it.uri }
        points.forEachIndexed { i, p ->
            val nums = p.cites.map { c -> all.indexOfFirst { it.uri == c.uri } + 1 }.joinToString(",")
            append("${i + 1}. ").append(if (lang == "en" || p.mr.isBlank()) p.en else p.mr).append(" [$nums]")
            if (p.title.isNotBlank()) append(" (${p.title})")
            append("\n")
        }
        append("\n📎 स्रोत / Sources:\n").append(all.withIndex().joinToString("\n") { (i, c) -> "[${i + 1}] ${c.domain.ifBlank { c.title }}" + (if (c.uri.isNotBlank()) "\n${c.uri}" else "") })
        append("\n— ${AppSettings.academyName}")
    }

    /** Once a day at 8 AM (India time). Weekly and monthly summaries are made from the same saved points. */
    fun schedule(ctx: Context) {
        val zone = ZoneId.of("Asia/Kolkata")
        val now = ZonedDateTime.now(zone)
        var next = now.toLocalDate().atTime(8, 0).atZone(zone)
        if (!next.isAfter(now)) next = next.plusDays(1)
        val req = PeriodicWorkRequestBuilder<NewsWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(Duration.between(now, next).toMillis(), TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES).build()
        val wm = WorkManager.getInstance(ctx)
                wm.enqueueUniquePeriodicWork("exam-news-daily", ExistingPeriodicWorkPolicy.KEEP, req)
    }
}

/** Twice a day (when online): new ${AppSettings.exam} news and today's current affairs. */
class NewsWorker(ctx: Context, p: WorkerParameters) : CoroutineWorker(ctx, p) {
    override suspend fun doWork(): Result = try {
        News.refresh(applicationContext); Result.success()
    } catch (e: AiProblem) { Result.success() } // a bad key or the free limit: try at the next run
    catch (e: Exception) { if (runAttemptCount < 2) Result.retry() else Result.success() }
}
