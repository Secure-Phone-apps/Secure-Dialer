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

package io.github.securephoneapps.securedialer.util

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import java.text.Normalizer

object T9HighlightHelper {

    private val nameT9Cache: MutableMap<String, String> = java.util.Collections.synchronizedMap(
        object : java.util.LinkedHashMap<String, String>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 1024
        }
    )

    private val nonAsciiDigitCache: MutableMap<Char, Char> = java.util.Collections.synchronizedMap(
        object : java.util.LinkedHashMap<Char, Char>(128, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Char, Char>?): Boolean = size > 512
        }
    )

    @RequiresApi(Build.VERSION_CODES.Q)
    private object Api29HanTransliterator {
        val instance: android.icu.text.Transliterator? by lazy {
            try {
                android.icu.text.Transliterator.getInstance("Han-Latin")
            } catch (_: Throwable) {
                null
            }
        }

        fun transliterate(c: Char): String? = try {
            instance?.transliterate(c.toString())
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Converts a single character to its T9 keypad digit while strictly preserving 1-to-1 character index length.
     * Supports accented Latin, Cyrillic, and European diacritics.
     */
    private fun charToT9Digit(c: Char): Char {
        if (c in 'A'..'Z') {
            return when (c) {
                in 'A'..'C' -> '2'
                in 'D'..'F' -> '3'
                in 'G'..'I' -> '4'
                in 'J'..'L' -> '5'
                in 'M'..'O' -> '6'
                in 'P'..'S' -> '7'
                in 'T'..'V' -> '8'
                else -> '9'
            }
        }
        if (c in 'a'..'z') {
            return when (c) {
                in 'a'..'c' -> '2'
                in 'd'..'f' -> '3'
                in 'g'..'i' -> '4'
                in 'j'..'l' -> '5'
                in 'm'..'o' -> '6'
                in 'p'..'s' -> '7'
                in 't'..'v' -> '8'
                else -> '9'
            }
        }
        if (c.code <= 127) return c
        nonAsciiDigitCache[c]?.let { return it }

        val resolved = computeNonAsciiT9Digit(c)
        nonAsciiDigitCache[c] = resolved
        return resolved
    }

    private fun computeNonAsciiT9Digit(c: Char): Char {
        val upper = c.uppercaseChar()

        // 1. Direct standard Latin (for characters whose uppercase is ASCII Latin, e.g. ſ)
        if (upper in 'A'..'Z') {
            return when (upper) {
                in 'A'..'C' -> '2'
                in 'D'..'F' -> '3'
                in 'G'..'I' -> '4'
                in 'J'..'L' -> '5'
                in 'M'..'O' -> '6'
                in 'P'..'S' -> '7'
                in 'T'..'V' -> '8'
                else -> '9'
            }
        }

        // 2. Full-width Latin and full-width digits
        if (upper in '\uFF21'..'\uFF3A') {
            val latin = (upper.code - 0xFEE0).toChar()
            return when (latin) {
                in 'A'..'C' -> '2'
                in 'D'..'F' -> '3'
                in 'G'..'I' -> '4'
                in 'J'..'L' -> '5'
                in 'M'..'O' -> '6'
                in 'P'..'S' -> '7'
                in 'T'..'V' -> '8'
                else -> '9'
            }
        }
        if (upper in '\uFF10'..'\uFF19') {
            return (upper.code - 0xFEE0).toChar()
        }

        // 3. Turkish specials (explicit mapping to guard against locale-specific uppercase quirks)
        when (upper) {
            'Ç' -> return '2'
            'Ğ', 'İ', 'I' -> return '4'
            'Ö' -> return '6'
            'Ş' -> return '7'
            'Ü' -> return '8'
        }

        // 4. Cyrillic (Russian, Ukrainian, Belarusian, Bulgarian, Serbian)
        when (upper) {
            'А', 'Б', 'В', 'Г', 'Ґ' -> return '2'
            'Д', 'Е', 'Ё', 'Ж', 'З', 'Є' -> return '3'
            'И', 'Й', 'К', 'Л', 'І', 'Ї' -> return '4'
            'М', 'Н', 'О', 'П' -> return '5'
            'Р', 'С', 'Т', 'У', 'Ў' -> return '6'
            'Ф', 'Х', 'Ц', 'Ч' -> return '7'
            'Ш', 'Щ', 'Ъ', 'Ы' -> return '8'
            'Ь', 'Э', 'Ю', 'Я' -> return '9'
        }

        // 5. Greek
        when (upper) {
            'Α', 'Β', 'Γ', 'Ά' -> return '2'
            'Δ', 'Ε', 'Ζ', 'Έ' -> return '3'
            'Η', 'Θ', 'Ι', 'Ή', 'Ί', 'Ϊ' -> return '4'
            'Κ', 'Λ', 'Μ' -> return '5'
            'Ν', 'Ξ', 'Ο', 'Ό' -> return '6'
            'Π', 'Ρ', 'Σ', 'ς' -> return '7'
            'Τ', 'Υ', 'Φ', 'Ύ', 'Ϋ' -> return '8'
            'Χ', 'Ψ', 'Ω', 'Ώ' -> return '9'
        }

        // 6. Arabic (harakat U+064B..U+065F are stripped in nameToT9/highlightName)
        when (c) {
            'ا', 'أ', 'إ', 'آ', 'ب', 'ت', 'ث', 'ة', 'ى' -> return '2'
            'ج', 'ح', 'خ' -> return '3'
            'د', 'ذ', 'ر', 'ز' -> return '4'
            'س', 'ش', 'ص', 'ض' -> return '5'
            'ط', 'ظ', 'ع', 'غ' -> return '6'
            'ف', 'ق', 'ك' -> return '7'
            'ل', 'م', 'ن' -> return '8'
            'ه', 'و', 'ي', 'ء', 'ؤ', 'ئ' -> return '9'
        }

        // 7. Devanagari (Hindi; virama '्' and anusvara 'ं' are stripped in nameToT9/highlightName)
        when (c) {
            'अ', 'आ', 'इ', 'ई', 'क', 'ख', 'ग', 'घ', 'ङ', 'ा', 'ि', 'ी' -> return '2'
            'उ', 'ऊ', 'ऋ', 'च', 'छ', 'ज', 'झ', 'ञ', 'ु', 'ू', 'ृ' -> return '3'
            'ए', 'ऐ', 'ट', 'ठ', 'ड', 'ढ', 'ण', 'े', 'ै' -> return '4'
            'ओ', 'औ', 'त', 'थ', 'द', 'ध', 'न', 'ो', 'ौ' -> return '5'
            'प', 'फ', 'ब', 'भ', 'म' -> return '6'
            'य', 'र', 'ल', 'व' -> return '7'
            'श', 'ष', 'स', 'ह' -> return '8'
            'ळ', 'ॐ' -> return '9'
        }

        // 8. Japanese Kana (Hiragana & Katakana 50-on phone keypad standard)
        when (c) {
            'あ', 'い', 'う', 'え', 'お', 'か', 'き', 'く', 'け', 'こ', 'が', 'ぎ', 'ぐ', 'げ', 'ご',
            'ア', 'イ', 'ウ', 'エ', 'オ', 'カ', 'キ', 'ク', 'ケ', 'コ', 'ガ', 'ギ', 'グ', 'ゲ', 'ゴ' -> return '2'
            'さ', 'し', 'す', 'せ', 'そ', 'ざ', 'じ', 'ず', 'ぜ', 'ぞ',
            'サ', 'シ', 'ス', 'セ', 'ソ', 'ザ', 'ジ', 'ズ', 'ゼ', 'ゾ' -> return '3'
            'た', 'ち', 'つ', 'て', 'と', 'だ', 'ぢ', 'づ', 'で', 'ど', 'っ',
            'タ', 'チ', 'ツ', 'テ', 'ト', 'ダ', 'ヂ', 'ヅ', 'デ', 'ド', 'ッ' -> return '4'
            'な', 'に', 'ぬ', 'ね', 'の',
            'ナ', 'ニ', 'ヌ', 'ネ', 'ノ' -> return '5'
            'は', 'ひ', 'ふ', 'へ', 'ほ', 'ば', 'び', 'ぶ', 'べ', 'ぼ', 'ぱ', 'ぴ', 'ぷ', 'ぺ', 'ぽ',
            'ハ', 'ヒ', 'フ', 'ヘ', 'ホ', 'バ', 'ビ', 'ブ', 'ベ', 'ボ', 'パ', 'ピ', 'プ', 'ペ', 'ポ' -> return '6'
            'ま', 'み', 'む', 'め', 'も',
            'マ', 'ミ', 'ム', 'メ', 'モ' -> return '7'
            'や', 'ゆ', 'よ', 'ら', 'り', 'る', 'れ', 'ろ', 'ゃ', 'ゅ', 'ょ',
            'ヤ', 'ユ', 'ヨ', 'ラ', 'リ', 'ル', 'レ', 'ロ', 'ャ', 'ュ', 'ョ' -> return '8'
            'わ', 'を', 'ん', 'ワ', 'ヲ', 'ン' -> return '9'
        }

        // Special European / Nordic characters (Ł, ß, Ø, Æ, Œ)
        when (upper) {
            'Ł' -> return '5'
            'ß' -> return '7'
            'Ø' -> return '6'
            'Æ' -> return '2'
            'Œ' -> return '6'
        }
        when (c) {
            'ł' -> return '5'
            'ø' -> return '6'
            'æ' -> return '2'
            'œ' -> return '6'
        }

        // Chinese Pinyin T9 support (Hanzi)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            (c.code in 0x4E00..0x9FAF || c.code in 0x3400..0x4DBF || Character.UnicodeBlock.of(c) == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS)
        ) {
            val pinyin = Api29HanTransliterator.transliterate(c)
            val firstLatin = pinyin?.firstOrNull { it in 'a'..'z' || it in 'A'..'Z' }
            if (firstLatin != null) {
                return charToT9Digit(firstLatin)
            }
        }

        // 9. Decompose single accented character to extract base Latin letter without altering length
        val decomposed = Normalizer.normalize(upper.toString(), Normalizer.Form.NFD)
        val baseChar = decomposed.firstOrNull { it in 'A'..'Z' } ?: return upper

        return when (baseChar) {
            in 'A'..'C' -> '2'
            in 'D'..'F' -> '3'
            in 'G'..'I' -> '4'
            in 'J'..'L' -> '5'
            in 'M'..'O' -> '6'
            in 'P'..'S' -> '7'
            in 'T'..'V' -> '8'
            else -> '9'
        }
    }

    private fun isSkippableT9Mark(c: Char): Boolean {
        return c in '\u064B'..'\u065F' || // Arabic harakat (tashkeel)
            c == '\u094D' || // Devanagari virama (्)
            c == '\u0902'    // Devanagari anusvara (ं)
    }

    /**
     * Converts a name string to its corresponding T9 keypad digit sequence, stripping non-spacing
     * Arabic harakat and Devanagari virama/anusvara marks so accented/conjunct names still match.
     */
    fun nameToT9(name: String): String {
        if (name.isEmpty()) return ""
        if (name.length <= 96) {
            nameT9Cache[name]?.let { return it }
        }
        val mapped = buildString(name.length) {
            for (i in 0 until name.length) {
                val c = name[i]
                if (!isSkippableT9Mark(c)) {
                    append(charToT9Digit(c))
                }
            }
        }
        if (name.length <= 96) {
            nameT9Cache[name] = mapped
        }
        return mapped
    }

    /**
     * Highlights the matching substring in [displayName] using [query] (via direct name match or T9 mapping).
     */
    fun highlightName(
        displayName: String,
        query: String,
        highlightColor: Color,
        defaultColor: Color,
        highlightFontWeight: FontWeight = FontWeight.SemiBold,
        defaultFontWeight: FontWeight = FontWeight.Medium
    ): AnnotatedString {
        if (displayName.isEmpty()) return AnnotatedString("")
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) {
            return buildAnnotatedString {
                append(displayName)
                addStyle(SpanStyle(color = defaultColor, fontWeight = defaultFontWeight), 0, displayName.length)
            }
        }

        // 1. Direct substring match (case-insensitive)
        val directIndex = displayName.indexOf(cleanQuery, ignoreCase = true)
        var matchStart = -1
        var matchEnd = -1
        if (directIndex >= 0) {
            matchStart = directIndex
            matchEnd = (directIndex + cleanQuery.length).coerceAtMost(displayName.length)
        } else {
            // 2. Index-mapped T9 matching (handles stripped Arabic harakat & Devanagari virama/anusvara)
            val charIndices = IntArray(displayName.length)
            var t9Count = 0
            val t9 = buildString(displayName.length) {
                for (i in 0 until displayName.length) {
                    val c = displayName[i]
                    if (!isSkippableT9Mark(c)) {
                        charIndices[t9Count++] = i
                        append(charToT9Digit(c))
                    }
                }
            }
            val t9Index = t9.indexOf(cleanQuery, ignoreCase = true)
            if (t9Index >= 0 && t9Index + cleanQuery.length <= t9Count) {
                matchStart = charIndices[t9Index]
                var end = charIndices[t9Index + cleanQuery.length - 1] + 1
                while (end < displayName.length && isSkippableT9Mark(displayName[end])) {
                    end++
                }
                matchEnd = end.coerceAtMost(displayName.length)
            }
        }

        return buildAnnotatedString {
            append(displayName)
            addStyle(SpanStyle(color = defaultColor, fontWeight = defaultFontWeight), 0, displayName.length)
            if (matchStart >= 0 && matchStart < matchEnd) {
                addStyle(
                    SpanStyle(color = highlightColor, fontWeight = highlightFontWeight),
                    matchStart,
                    matchEnd
                )
            }
        }
    }

    /**
     * Highlights the matching digit sequence in [number] based on [query].
     */
    fun highlightNumber(
        number: String,
        query: String,
        highlightColor: Color,
        defaultColor: Color,
        highlightFontWeight: FontWeight = FontWeight.SemiBold,
        defaultFontWeight: FontWeight = FontWeight.Normal
    ): AnnotatedString {
        if (number.isEmpty()) return AnnotatedString("")
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) {
            return buildAnnotatedString {
                append(number)
                addStyle(SpanStyle(color = defaultColor, fontWeight = defaultFontWeight), 0, number.length)
            }
        }

        // 1. Direct substring match
        val directIndex = number.indexOf(cleanQuery, ignoreCase = true)
        if (directIndex >= 0) {
            val end = (directIndex + cleanQuery.length).coerceAtMost(number.length)
            return buildAnnotatedString {
                append(number)
                addStyle(SpanStyle(color = defaultColor, fontWeight = defaultFontWeight), 0, number.length)
                if (directIndex < end) {
                    addStyle(SpanStyle(color = highlightColor, fontWeight = highlightFontWeight), directIndex, end)
                }
            }
        }

        // 2. Formatted number match (e.g. query "55512" matches "+1 (555) 123-4567")
        val cleanQueryDigits = cleanQuery.filter { it.isDigit() || it == '+' }
        if (cleanQueryDigits.isNotEmpty()) {
            val digitIndices = IntArray(number.length)
            var digitCount = 0
            val cleanNumber = buildString(number.length) {
                for (i in number.indices) {
                    val c = number[i]
                    if (c.isDigit() || c == '+') {
                        digitIndices[digitCount++] = i
                        append(c)
                    }
                }
            }

            val matchInClean = cleanNumber.indexOf(cleanQueryDigits, ignoreCase = true)
            if (matchInClean >= 0 && matchInClean + cleanQueryDigits.length <= digitCount) {
                val startCharIdx = digitIndices[matchInClean]
                val endCharIdx = (digitIndices[matchInClean + cleanQueryDigits.length - 1] + 1).coerceAtMost(number.length)
                return buildAnnotatedString {
                    append(number)
                    addStyle(SpanStyle(color = defaultColor, fontWeight = defaultFontWeight), 0, number.length)
                    if (startCharIdx < endCharIdx) {
                        addStyle(
                            SpanStyle(color = highlightColor, fontWeight = highlightFontWeight),
                            startCharIdx,
                            endCharIdx
                        )
                    }
                }
            }
        }

        return buildAnnotatedString {
            append(number)
            addStyle(SpanStyle(color = defaultColor, fontWeight = defaultFontWeight), 0, number.length)
        }
    }
}