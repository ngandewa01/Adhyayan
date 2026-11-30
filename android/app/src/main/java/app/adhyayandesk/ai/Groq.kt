package app.adhyayandesk.ai

import app.adhyayandesk.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Groq through its OpenAI-compatible chat API, with the owner's key. Uses Groq's built-in browser search (gpt-oss models).
 * Groq does not return citations, so the answer lists the pages it used in its text.
 */
object Groq {
    private const val URL = "https://api.groq.com/openai/v1/chat/completions"
    private const val MODEL = "groq/compound"

    private val http = OkHttpClient.Builder().callTimeout(90, TimeUnit.SECONDS).readTimeout(90, TimeUnit.SECONDS).build()
    private val json = Json { ignoreUnknownKeys = true }

    /** Strict rules for current affairs: syllabus-relevant items only, from trusted news sites, dated and linked. */
    /** The academy's own checklist of what counts as a current-affairs point (Settings → News). Empty = a short generic one. */
    private val CHECKLIST: String get() = "THE ${AppSettings.exam} CURRENT AFFAIRS CHECKLIST\n" +
        AppSettings.aiChecklist.ifBlank { GENERIC_CHECKLIST }

    private const val GENERIC_CHECKLIST = """1. Government decisions, new laws, rules and schemes (state and national)
2. Economy, budget, banking and RBI decisions
3. Polity, courts and constitutional bodies
4. Science, technology and space
5. Environment and climate
6. International relations and summits
7. Awards, appointments and important days
8. Anything the exam body itself has announced about the syllabus or pattern
Newest and most exam-relevant items first. Skip films, crime, celebrity and match scores."""

    private val CURRENT_AFFAIRS_RULES: String get() = """You are a careful current-affairs editor for ${AppSettings.exam} students (India).
Rules you must follow:
1. Search only trusted news sources: ${AppSettings.examSite}, pib.gov.in, rbi.org.in, the Indian government sites (gov.in, nic.in), and the major newspapers such as The Hindu and Indian Express.
2. Include only points that fit a theme in the checklist below. Put the most exam-relevant points first. Skip anything that fits no theme, and skip films, crime and celebrity news.
3. Every point must have the date of the event and the exact page address it came from. Never invent a date, a number or a link.
4. If you cannot confirm a point from a page you found, leave it out. If nothing qualifies, reply exactly: NONE
5. Answer in exactly the format the request gives (the ### blocks with TOPIC, PRIORITY, EN and MR lines). Add a SOURCE: line with the full page address (https://...) under each fact.
6. Do not give opinions or predictions.
7. TOPIC is exactly one checklist theme name in English, written in full. Never cut it off. PRIORITY is VERY HIGH for the most exam-relevant themes; otherwise HIGH. Give 5 to 10 facts when the sources allow it.
8. Marathi (MR lines): use the formal exam words. A bill passed or proposed in Parliament is "विधेयक" (not "बिल"). Delimitation is "परिसीमन". Use grammar that agrees with the subject (neuter nouns like विधेयक take "चे/ची/चे" and the matching verb form). Keep numbers consistent."""

    val CURRENT_AFFAIRS_SYSTEM: String get() = CURRENT_AFFAIRS_RULES + "\n\n" + CHECKLIST

    /** Strict rules for every Groq news answer: only checked exam facts, only from official or trusted pages. */
    private val STRICT_SYSTEM: String get() = """You are a careful ${AppSettings.exam} news assistant for ${AppSettings.academyName}.
Rules you must follow:
1. Search only the official and trusted sites: ${AppSettings.examSite}, gov.in, nic.in, pib.gov.in, and the major national newspapers.
2. Report only ${AppSettings.exam} exam announcements, results, answer keys, timetables, admit cards and important notices. Skip everything else.
3. Every point must have a date and the exact page address it came from. Never invent a date, a number, a name or a link.
4. If you cannot confirm a point from a page you found, leave it out. If nothing qualifies, reply exactly: NONE
5. Answer in exactly the format the request gives. Add a SOURCE: line with the full page address under each fact.
6. Do not give advice or opinions."""

    /** Groq's open models with its browser search. The compound models were decommissioned by Groq in September 2026, so they are not used. */
    private val MODELS = listOf("openai/gpt-oss-120b", "openai/gpt-oss-20b")

    suspend fun ask(prompt: String, key: String, system: String = STRICT_SYSTEM): Grounded = withContext(Dispatchers.IO) {
        if (key.isBlank()) throw AiProblem("Add your Groq key in Settings → News → API keys")
        var lastError = "Groq did not answer"
        for (model in MODELS) {
            val body = buildJsonObject {
                put("model", model)
                put("temperature", 0.2)
                // these models reason before they write; a small limit can leave the written answer empty
                put("max_completion_tokens", 8192)
                // the gpt-oss models need Groq's browser search switched on; compound already searches
                if (model.startsWith("openai/")) putJsonArray("tools") { addJsonObject { put("type", "browser_search") } }
                putJsonArray("messages") {
                    addJsonObject { put("role", "system"); put("content", system) }
                    addJsonObject { put("role", "user"); put("content", prompt) }
                }
            }
            // a server-side fault (5xx) is often gone a moment later: try the same model once more
            var attempt = 0
            var r: okhttp3.Response
            var text: String
            while (true) {
                r = http.newCall(Request.Builder().url(URL).header("Authorization", "Bearer $key")
                    .post(body.toString().toRequestBody("application/json".toMediaType())).build()).execute()
                text = r.use { it.body.string() }
                if (r.code < 500 || attempt >= 1) break
                attempt++
                kotlinx.coroutines.delay(3000)
            }
            if (!r.isSuccessful) {
                val msg = runCatching { json.parseToJsonElement(text).jsonObject["error"]?.jsonObject?.get("message")?.jsonPrimitive?.content }.getOrNull()
                lastError = "Groq ($model): " + (msg ?: "error ${r.code}")
                // only a model the account cannot use moves on to the next one; anything else is shown now
                // a model the account cannot use, or one that is rate-limited, moves on to the next model (each has its own limit)
                if (r.code == 400 || r.code == 404 || r.code == 429) continue
                throw AiProblem(lastError.take(400))
            }
            val answer = summary(text)
            if (answer.text.isNotBlank()) return@withContext answer
            // a blank answer is not an answer: try the next model, and say why if none gives one
            val finish = runCatching { json.parseToJsonElement(text).jsonObject["choices"]?.jsonArray?.firstOrNull()?.jsonObject
                ?.get("finish_reason")?.jsonPrimitive?.content }.getOrNull()
            lastError = "Groq ($model) gave an empty answer" + (finish?.let { " (reason: $it)" } ?: "")
        }
        throw AiProblem(lastError.take(400))
    }

    private fun summary(text: String): Grounded {
        val answer = json.parseToJsonElement(text).jsonObject["choices"]?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("message")?.jsonObject?.get("content")?.jsonPrimitive?.content
            ?: throw AiProblem("Groq gave no answer")
        // Groq gives no citation list, so the page addresses written in its answer become the sources
        val urls = Regex("""https?://[^\s)\]>,"']+""").findAll(answer).map { it.value.trimEnd('.', ';') }.distinct().toList()
        val sources = urls.map { u ->
            val host = runCatching { java.net.URI(u).host.orEmpty().lowercase().removePrefix("www.") }.getOrDefault("")
            Source(host, host, u)
        }
        return Grounded(answer, sources, if (sources.isEmpty()) emptyList() else listOf(Support(answer, sources.indices.toList())))
    }
}
