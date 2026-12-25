/*
 * Copyright (C) 2026 Secure-Phone-apps
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package io.github.securephoneapps.securedialer.data

import java.io.ByteArrayOutputStream

/**
 * Pure RFC 2426 vCard encoding/decoding utilities (quoted-printable, escaping, structured field splitting).
 */
internal object VcfEncodingUtils {

    fun isInsideQuotedPrintableLine(line: String): Boolean {
        val colonIdx = findUnquotedColonIndex(line)
        return if (colonIdx > 0) {
            line.substring(0, colonIdx).contains("QUOTED-PRINTABLE", ignoreCase = true)
        } else {
            false
        }
    }

    fun findUnquotedColonIndex(line: String): Int {
        var inQuotes = false
        for (i in line.indices) {
            val c = line[i]
            if (c == '"') {
                inQuotes = !inQuotes
            } else if (c == ':' && !inQuotes) {
                return i
            }
        }
        return -1
    }

    fun splitVcfStructuredValue(value: String): List<String> {
        val parts = mutableListOf<String>()
        val sb = StringBuilder()
        var escaped = false
        for (c in value) {
            if (escaped) {
                sb.append('\\').append(c)
                escaped = false
            } else if (c == '\\') {
                escaped = true
            } else if (c == ';') {
                parts.add(sb.toString())
                sb.clear()
            } else {
                sb.append(c)
            }
        }
        if (escaped) sb.append('\\')
        parts.add(sb.toString())
        return parts
    }

    fun decodeVcfFieldWithoutUnescape(header: String, rawValue: String): String {
        if (header.contains("QUOTED-PRINTABLE", ignoreCase = true)) {
            val charsetName = extractCharsetFromHeader(header)
            return decodeQuotedPrintable(rawValue, charsetName)
        }
        return rawValue
    }

    fun decodeVcfField(tag: String, rawValue: String): String {
        val value = decodeVcfFieldWithoutUnescape(tag, rawValue)
        return unescapeVcfValue(value)
    }

    private fun extractCharsetFromHeader(header: String): String {
        val match = Regex("CHARSET=([^;:]+)", RegexOption.IGNORE_CASE).find(header)
        return match?.groupValues?.getOrNull(1)?.trim()?.removeSurrounding("\"") ?: "UTF-8"
    }

    private fun decodeQuotedPrintable(input: String, charsetName: String = "UTF-8"): String {
        return try {
            val bytes = ByteArrayOutputStream()
            var i = 0
            while (i < input.length) {
                val c = input[i]
                if (c == '=' && i + 2 < input.length) {
                    val hex = input.substring(i + 1, i + 3)
                    val b = hex.toIntOrNull(16)
                    if (b != null) {
                        bytes.write(b)
                        i += 3
                        continue
                    }
                }
                bytes.write(c.code and 0xFF)
                i++
            }
            try {
                bytes.toString(charsetName)
            } catch (_: Exception) {
                bytes.toString("UTF-8")
            }
        } catch (_: Exception) {
            input
        }
    }

    fun escapeVcfValue(value: String): String {
        return buildString(value.length) {
            for (c in value) {
                when (c) {
                    '\\' -> append("\\\\")
                    '\n' -> append("\\n")
                    '\r' -> {}
                    ',' -> append("\\,")
                    ';' -> append("\\;")
                    else -> append(c)
                }
            }
        }
    }

    fun unescapeVcfValue(value: String): String {
        val trimmed = value.trim()
        if (!trimmed.contains('\\')) return trimmed
        val sb = StringBuilder(trimmed.length)
        var i = 0
        while (i < trimmed.length) {
            val c = trimmed[i]
            if (c == '\\' && i + 1 < trimmed.length) {
                when (val next = trimmed[i + 1]) {
                    'n', 'N' -> sb.append('\n')
                    ',' -> sb.append(',')
                    ';' -> sb.append(';')
                    ':' -> sb.append(':')
                    '\\' -> sb.append('\\')
                    else -> sb.append(next)
                }
                i += 2
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }
}
