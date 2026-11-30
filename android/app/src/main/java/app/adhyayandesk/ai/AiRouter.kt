package app.adhyayandesk.ai

import app.adhyayandesk.AppSettings

/** An error from any AI, with a message the owner can read. */
open class AiProblem(msg: String) : Exception(msg)

/** The AIs the owner can choose. [connected] is false until the AI's search is confirmed working. */
enum class AiProvider(val label: String, val note: String, val connected: Boolean, val keyPrefix: String, val keyLink: String) {
    GROQ("Groq", "Free key · web search (compound) · tried first", true, "gsk_", "https://console.groq.com/keys"),
    GEMINI("Gemini", "Free key · Google Search · backup when Groq is used up", true, "AIza or aq", "https://aistudio.google.com/app/apikey"),
    CLAUDE("Claude", "Needs API billing (not your subscription) · web search on trusted sites", true, "sk-ant-", "https://console.anthropic.com/settings/keys"),
    GPT("GPT (OpenAI)", "Needs API billing (not ChatGPT) · web search on trusted sites", true, "sk-", "https://platform.openai.com/api-keys");

    /** A key of this provider: Gemini keys start with AIza or aq (either case); the others have one prefix. */
    fun accepts(key: String): Boolean = if (this == GEMINI) key.startsWith("AIza") || key.startsWith("aq", ignoreCase = true)
        else key.startsWith(keyPrefix)
}

/** Chooses the main AI and the backup, and asks them. */
object AiRouter {
    private const val TEST = "Search mpsc.gov.in for the latest MPSC announcement and reply in one short sentence."

    fun keyOf(p: AiProvider): String = if (p == AiProvider.GEMINI) AppSettings.geminiKey else AppSettings.keyOf(p.name)
    fun saveKey(p: AiProvider, key: String) {
        if (p == AiProvider.GEMINI) { AppSettings.geminiKey = key.trim(); AppSettings.geminiFromFirebase = false } // typed by the owner: the Firebase key must not replace it
        else { AppSettings.setKeyOf(p.name, key); if (p == AiProvider.GROQ) AppSettings.groqFromFirebase = false }
    }

    fun primary(): AiProvider = runCatching { AiProvider.valueOf(AppSettings.aiPrimary) }.getOrDefault(AiProvider.GROQ)
    /** The backup, if one is chosen, is different from the main AI, and is connected. */
    fun backup(): AiProvider? = runCatching { AiProvider.valueOf(AppSettings.aiBackup) }.getOrNull()?.takeIf { it != primary() && it.connected }

    /** True when the main AI is connected and has a key. */
    fun ready(): Boolean = primary().let { it.connected && keyOf(it).isNotBlank() }

    /**
     * Groq is the main AI for news: it searches the web and writes the answer. If Groq fails or is used up, Gemini answers.
     * Any other main AI (Gemini, Claude, GPT) answers on its own, with the backup if it fails.
     */
    suspend fun ask(prompt: String, system: String? = null): Grounded {
        val first = primary()
        if (!ready()) throw AiProblem("Add a ${first.label} key in Settings → MPSC News → API keys")
        if (first == AiProvider.GROQ) {
            // Groq first (it searches and writes the answer); Gemini only if Groq fails or is used up
            val groq = runCatching { if (system == null) askWith(AiProvider.GROQ, prompt) else Groq.ask(prompt, keyOf(AiProvider.GROQ), system) }
            groq.getOrNull()?.takeIf { it.text.isNotBlank() }?.let { return it }
            // both reasons are shown, so the owner knows what to fix
            val groqWhy = groq.exceptionOrNull()?.message ?: "Groq gave an empty answer"
            // the backup the owner chose answers; Gemini only when no usable backup is set
            val next = backup()?.takeIf { keyOf(it).isNotBlank() } ?: AiProvider.GEMINI
            return try { askWith(next, prompt) } catch (e: Exception) {
                throw AiProblem("Groq: $groqWhy\n${next.label}: ${e.message}")
            }
        }
        val got = runCatching { askWith(first, prompt) }
        val value = got.getOrNull()
        if (value != null && value.sources.isNotEmpty()) return value
        val b = backup()?.takeIf { keyOf(it).isNotBlank() } ?: return value ?: throw (got.exceptionOrNull() ?: AiProblem("No answer"))
        return askWith(b, prompt)
    }

    suspend fun askWith(p: AiProvider, prompt: String, key: String = keyOf(p)): Grounded = when (p) {
        AiProvider.GEMINI -> Gemini.ask(prompt, key)
        AiProvider.CLAUDE -> Claude.ask(prompt, key)
        AiProvider.GPT -> Gpt.ask(prompt, key)
        AiProvider.GROQ -> Groq.ask(prompt, key)
    }

    /** Checks a key with a real search. Returns how many pages were found. */
    suspend fun test(p: AiProvider, key: String): Int = askWith(p, TEST, key).sources.size
}
