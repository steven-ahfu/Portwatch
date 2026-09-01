package com.dokeraj.androtainer.util

import com.dokeraj.androtainer.models.Port

/**
 * Collapses a container's port list into a short line for the list card.
 *
 * Docker returns one entry per published binding, so a single service routinely
 * appears several times (IPv4 + IPv6, or the same port on several host
 * addresses). Rendering that verbatim fills the card with duplicates, so
 * entries are de-duplicated by public port and the tail is summarised.
 *
 * Published ports come first because they are the ones you can actually reach;
 * a container with only internal ports still gets a line, since "exposed but
 * not published" is worth seeing on a card.
 */
object PortFormatter {

    private const val MAX_SHOWN = 3
    private const val SEPARATOR = "  ·  "

    /** null when there is nothing worth showing, so the row can stay GONE. */
    fun format(ports: List<Port>): String? {
        if (ports.isEmpty()) return null

        val published = ports.mapNotNull { it.publicPort?.takeIf(String::isNotBlank) }.distinct()
        val internal = ports.filter { it.publicPort.isNullOrBlank() }
            .map { it.privatePort }
            .distinct()

        val shown: List<String>
        val total: Int
        if (published.isNotEmpty()) {
            shown = published.take(MAX_SHOWN).map { ":$it" }
            total = published.size
        } else {
            shown = internal.take(MAX_SHOWN).map { "$it" }
            total = internal.size
        }
        if (shown.isEmpty()) return null

        val overflow = total - shown.size
        val body = shown.joinToString(SEPARATOR)
        return if (overflow > 0) "$body  +$overflow" else body
    }

    /**
     * Full `host -> container/proto` mapping for the details screen, one entry
     * per line. Unpublished ports render as `container/proto` alone.
     */
    fun formatDetailed(ports: List<Port>): List<String> =
        ports.map { p ->
            val pub = p.publicPort?.takeIf(String::isNotBlank)
            if (pub != null) "$pub → ${p.privatePort}/${p.type}"
            else "${p.privatePort}/${p.type}"
        }.distinct()
}
