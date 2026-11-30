package app.adhyayandesk.ai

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
    /** The owner's MPSC current affairs checklist: the 14 themes, their priority and how far back to look. */
    private const val CHECKLIST = """THE MPSC CURRENT AFFAIRS CHECKLIST (14 themes; a point must fit one of them)
1. Maharashtra State Current Affairs (VERY HIGH): Maharashtra government policies, cabinet decisions and new rules; State Budget and Maharashtra Economic Survey; government schemes (launches, changes, beneficiaries); district development projects and regional planning; roads, highways, railways, metro, ports and urban infrastructure; irrigation, dams, river-linking and water conservation; agriculture, farmer welfare, crop insurance and rural development; industrial policy, MIDC and investment; tourism, forts, heritage and UNESCO; national parks, wildlife sanctuaries, tiger reserves and biodiversity in Maharashtra; important appointments, awards, sports achievements and cultural events; local self-government (Gram Panchayat, Panchayat Samiti, Zilla Parishad, urban local bodies).
2. Indian Polity and Governance (VERY HIGH): Supreme Court and High Court judgments with constitutional significance; constitutional amendments, important Bills and Acts; Election Commission and electoral reforms; federalism, Centre-State relations and Governor's powers; Parliament, state legislature and parliamentary committees; constitutional, statutory and regulatory bodies; CAG reports, Finance Commission and NITI Aayog; RTI, Lokpal, anti-corruption and public service delivery; new rules, administrative reforms and digital governance.
3. Government Schemes and Social Welfare: central and Maharashtra flagship schemes; women, child development, nutrition and public health; SC, ST, OBC and vulnerable-group welfare; farmer, employment, skill and entrepreneurship schemes; education, scholarships, housing and rural development; pensions, social security, financial inclusion and digital public services.
4. Indian Economy and Banking (VERY HIGH): Union and Maharashtra Budgets and Economic Surveys; RBI monetary policy, repo rate, CRR and banking regulation; GDP/GSDP, inflation, fiscal deficit and public debt; taxation, GST, banking reforms, UPI and digital payments; employment, poverty, inequality and labour indicators; agriculture, industry, services, exports, imports and FDI; reports by RBI, NITI Aayog and other economic institutions.
5. Science and Technology: ISRO missions; DRDO, missile tests and indigenous defence technology; artificial intelligence, quantum computing and semiconductors; 5G/6G and digital infrastructure; biotechnology, vaccines and medical research; cybersecurity and data protection; nuclear, solar, wind, green hydrogen and energy storage.
6. Environment and Biodiversity (VERY HIGH): climate change and major climate assessments; UN climate conferences (COP), treaties and commitments; biodiversity, protected areas and species conservation; national parks, wildlife sanctuaries, tiger reserves and Ramsar sites; environmental laws, pollution, EIA and waste management; renewable energy, forests, afforestation and carbon markets; natural disasters and disaster risk reduction; Maharashtra environmental issues.
7. International Relations: India's relations with neighbours and major powers (US, Russia, China, Japan, EU); BRICS, G20, G7, SCO, QUAD; the UN and its agencies, WTO, IMF and World Bank; treaties, agreements, summits and trade deals; major conflicts and their implications for India.
8. Agriculture and Rural Development: MSP, procurement and agricultural pricing; crop insurance, farm credit, subsidies and farmer welfare; soil health, organic farming and agri-technology; food security, buffer stocks and public distribution; horticulture, dairy, fisheries and agricultural exports; irrigation, watershed development and Farmer Producer Organisations; GI-tagged products and Maharashtra's major crops.
9. Reports, Rankings and Indices: Human Development Index, Gender Gap Index and SDG reports; Global Hunger Index, World Happiness Report and innovation rankings; NITI Aayog reports and SDG India Index; NFHS, NCRB, Forest Survey of India and other national reports; census and population data.
10. Defence and Internal Security: Army, Navy and Air Force exercises; new defence equipment and defence manufacturing; defence corridors, border and coastal security; cyber threats, terrorism and internal security; Naxalism and government initiatives.
11. Awards, Honours and Important Personalities: Bharat Ratna, Padma Awards and Maharashtra Bhushan; Nobel, Booker, Ramon Magsaysay and major international awards; National Film Awards, Dadasaheb Phalke and Sahitya Akademi Awards; important appointments, resignations and retirements; notable personalities and their contributions.
12. Sports: only athletes, records, awards and sports policy from the checklist (Olympics, Asian and Commonwealth Games, national and Maharashtra athletes, Khelo India). Leave out match scores and results.
13. History, Culture and Geography in News: historical monuments, forts and heritage; Chhatrapati Shivaji Maharaj, Maratha history and social reformers; festivals, literature, languages and folk traditions; UNESCO World Heritage Sites and GI tags; rivers, dams, water disputes and places in news; tribal communities and geographical features; administrative changes, districts and boundaries.
14. Important Days and Themes: national and international days and their annual themes; UN-declared years and decades; constitutional, national and Maharashtra observances; science, environment, health, human rights and yoga-related days.
STUDY SHARE (how much of the list matters): Maharashtra 25%, polity and schemes 15%, economy and banking 15%, environment and geography 12%, science 10%, international relations 8%, reports and indices 5%, sports, awards and personalities 5%, agriculture 5%.
COVERAGE: the last 6 months is very high priority, 6 to 12 months is high, 12 to 18 months only if still important. Maharashtra items come first in every list."""

    private const val CURRENT_AFFAIRS_RULES = """You are a careful current-affairs editor for MPSC Group B and C students (Maharashtra, India).
Rules you must follow:
1. Search only trusted news sources: pib.gov.in, rbi.org.in, maharashtra.gov.in, the Indian government sites (gov.in, nic.in), and the major newspapers loksatta.com and lokmat.com, plus The Hindu and Indian Express.
2. Include only points that fit one of the 14 themes in the checklist below. Put Maharashtra points first. Skip anything that fits no theme, and skip films, crime and celebrity news.
3. Every point must have the date of the event and the exact page address it came from. Never invent a date, a number or a link.
4. If you cannot confirm a point from a page you found, leave it out. If nothing qualifies, reply exactly: NONE
5. Answer in exactly the format the request gives (the ### blocks with TOPIC, PRIORITY, EN and MR lines). Add a SOURCE: line with the full page address (https://...) under each fact.
6. Do not give opinions or predictions.
7. TOPIC is exactly one checklist theme name in English, written in full (for example: Maharashtra State Current Affairs). Never cut it off. PRIORITY is VERY HIGH for themes 1, 2, 4 and 6 and for Maharashtra decisions and schemes; otherwise HIGH. Give 5 to 10 facts when the sources allow it.
8. Marathi (MR lines): use the formal exam words. A bill passed or proposed in Parliament is "विधेयक" (not "बिल"). Delimitation is "परिसीमन". Use grammar that agrees with the subject (neuter nouns like विधेयक take "चे/ची/चे" and the matching verb form). Keep numbers consistent."""

    val CURRENT_AFFAIRS_SYSTEM: String = CURRENT_AFFAIRS_RULES + "\n\n" + CHECKLIST

    /** Strict rules for every Groq news answer: only checked MPSC facts, only from official or trusted pages. */
    private const val STRICT_SYSTEM = """You are a careful MPSC news assistant for Vidyadhan Academy (Pune, Maharashtra).
Rules you must follow:
1. Search only the official and trusted sites: mpsc.gov.in, mpsconline.gov.in, maharashtra.gov.in, gov.in, nic.in, pib.gov.in, and the major Marathi newspapers (loksatta.com, lokmat.com).
2. Report only MPSC exam announcements, results, answer keys, timetables, admit cards and important notices. Skip everything else.
3. Every point must have a date and the exact page address it came from. Never invent a date, a number, a name or a link.
4. If you cannot confirm a point from a page you found, leave it out. If nothing qualifies, reply exactly: NONE
5. Answer in exactly the format the request gives. Add a SOURCE: line with the full page address under each fact.
6. Do not give advice or opinions."""

    /** Groq's open models with its browser search. The compound models were decommissioned by Groq in September 2026, so they are not used. */
    private val MODELS = listOf("openai/gpt-oss-120b", "openai/gpt-oss-20b")

    suspend fun ask(prompt: String, key: String, system: String = STRICT_SYSTEM): Grounded = withContext(Dispatchers.IO) {
        if (key.isBlank()) throw AiProblem("Add your Groq key in Settings → MPSC News → API keys")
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
