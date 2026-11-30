package app.adhyayandesk.telegram

import android.content.Context
import app.adhyayandesk.AppSettings
import java.io.File

/**
 * The PDFs the bot sends to new students (syllabus and other notes). The owner picks them in
 * Telegram bot and they are kept in the app, so replacing one when a syllabus changes takes one tap.
 */
object WelcomeFiles {
    const val SLOTS = 2

    private fun dir(ctx: Context) = File(ctx.filesDir, "welcome").apply { mkdirs() }

    fun file(ctx: Context, i: Int): File = File(dir(ctx), "f$i.pdf")

    fun has(ctx: Context, i: Int): Boolean = file(ctx, i).let { it.exists() && it.length() > 0 }

    /** The files that are set, each with the caption students see above it. */
    fun present(ctx: Context): List<Pair<File, String>> =
        (0 until SLOTS).filter { has(ctx, it) }.map { file(ctx, it) to AppSettings.welcomeName(it).ifBlank { "Document ${it + 1}" } }
}
