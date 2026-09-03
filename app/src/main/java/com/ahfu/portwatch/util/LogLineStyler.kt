package com.ahfu.portwatch.util

import android.content.Context
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import androidx.core.content.ContextCompat
import com.ahfu.portwatch.R

/**
 * Colorizes one container log line for display.
 *
 * Container logs are unstructured text from whatever the image happens to run,
 * so this deliberately does not try to parse a format. It marks up only the
 * three things that are near-universal and worth finding by eye while
 * scrolling: the leading timestamp, a severity word, and quoted values.
 *
 * Everything is drawn from the app's own palette so the result stays inside the
 * theme rather than importing ANSI's sixteen colors.
 */
object LogLineStyler {

    /**
     * Docker's own prefix (`timestamps=1`) is RFC3339, and [LogCursor] reformats
     * it for display, so both shapes appear here. Matching a leading run of
     * digits, dashes, colons, dots and a possible `T`/`Z` covers both without
     * committing to either.
     */
    private val TIMESTAMP = Regex("""^\d{2,4}[-/]\d{2}[-/]\d{2}[T ]\d{2}:\d{2}:\d{2}(\.\d+)?Z?|^\d{2}:\d{2}:\d{2}(\.\d+)?""")

    private val QUOTED = Regex("""'[^']{1,80}'|"[^"]{1,80}"""")

    /**
     * Severity words, longest first so `WARNING` is not matched as `WARN` with a
     * dangling suffix. Word boundaries keep "information" from reading as INFO.
     */
    private val SEVERITIES = listOf(
        Severity(Regex("""\b(FATAL|CRITICAL|CRIT|PANIC|EMERG)\b""", RegexOption.IGNORE_CASE), Tone.FATAL),
        Severity(Regex("""\b(ERROR|ERR)\b""", RegexOption.IGNORE_CASE), Tone.ERROR),
        Severity(Regex("""\b(WARNING|WARN)\b""", RegexOption.IGNORE_CASE), Tone.WARN),
        Severity(Regex("""\b(NOTICE|INFO)\b""", RegexOption.IGNORE_CASE), Tone.INFO),
        Severity(Regex("""\b(DEBUG|TRACE|VERBOSE)\b""", RegexOption.IGNORE_CASE), Tone.MUTED),
    )

    private class Severity(val pattern: Regex, val tone: Tone)

    /** Not private: [Palette.of] takes one, and Palette is part of the API. */
    enum class Tone { FATAL, ERROR, WARN, INFO, MUTED }

    /** Resolved once per screen rather than per line - onBind is a hot path. */
    class Palette(context: Context) {
        val timestamp = ContextCompat.getColor(context, R.color.md_theme_onSurfaceVariant)
        val quoted = ContextCompat.getColor(context, R.color.md_theme_tertiary)
        val fatal = ContextCompat.getColor(context, R.color.md_theme_onError)
        val error = ContextCompat.getColor(context, R.color.status_unhealthy)
        val warn = ContextCompat.getColor(context, R.color.pw_gold)
        val info = ContextCompat.getColor(context, R.color.pw_foam)
        val muted = ContextCompat.getColor(context, R.color.md_theme_outline)

        fun of(tone: Tone): Int = when (tone) {
            Tone.FATAL -> fatal
            Tone.ERROR -> error
            Tone.WARN -> warn
            Tone.INFO -> info
            Tone.MUTED -> muted
        }
    }

    fun style(line: String, palette: Palette): CharSequence {
        val out = SpannableStringBuilder(line)

        TIMESTAMP.find(line)?.let { m ->
            out.setSpan(ForegroundColorSpan(palette.timestamp),
                m.range.first, m.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

        QUOTED.findAll(line).forEach { m ->
            out.setSpan(ForegroundColorSpan(palette.quoted),
                m.range.first, m.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

        // First match wins: a line saying "ERROR ... retrying (warn)" is an error.
        for (s in SEVERITIES) {
            val m = s.pattern.find(line) ?: continue
            out.setSpan(ForegroundColorSpan(palette.of(s.tone)),
                m.range.first, m.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            out.setSpan(StyleSpan(Typeface.BOLD),
                m.range.first, m.range.last + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            break
        }

        return out
    }
}
