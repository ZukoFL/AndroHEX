package ua.romhex

import java.io.ByteArrayOutputStream

/**
 * Таблиця символів (.tbl). Рядки виду:
 *   80=A          один байт → символ
 *   8081=ab       кілька байтів → кілька символів
 *   /FF=[END]     кінець рядка
 *   *FE           перенос рядка
 */
class TblTable(val name: String) {
    private val single = arrayOfNulls<String>(256)
    private val entries = LinkedHashMap<String, String>()
    private val encodeMap = HashMap<String, ByteArray>()
    private var maxValLen = 1

    val size: Int get() = entries.size

    fun add(hexKey: String, value: String) {
        val bytes = parseHexBytes(hexKey) ?: return
        val key = bytes.toHexString("")
        entries[key] = value
        if (bytes.size == 1) single[bytes[0].toInt() and 0xFF] = value
        if (value.isNotEmpty() && !encodeMap.containsKey(value)) encodeMap[value] = bytes
        if (value.length > maxValLen) maxValLen = value.length
    }

    fun charFor(b: Int): String? = single[b and 0xFF]

    /** Текст → байти. Підтримує <FF> для «сирих» байтів. null, якщо символу немає. */
    fun encode(text: String): ByteArray? {
        val out = ByteArrayOutputStream()
        var i = 0
        while (i < text.length) {
            var matched = false
            val maxL = minOf(maxValLen, text.length - i)
            for (l in maxL downTo 1) {
                val b = encodeMap[text.substring(i, i + l)]
                if (b != null) {
                    out.write(b, 0, b.size)
                    i += l
                    matched = true
                    break
                }
            }
            if (matched) continue
            if (text[i] == '<') {
                val close = text.indexOf('>', i)
                if (close > i) {
                    val raw = parseHexBytes(text.substring(i + 1, close))
                    if (raw != null) {
                        out.write(raw, 0, raw.size)
                        i = close + 1
                        continue
                    }
                }
            }
            return null
        }
        return out.toByteArray()
    }

    fun toTblText(): String = buildString {
        for ((k, v) in entries) {
            if (v == "\n") append('*').append(k) else append(k).append('=').append(v)
            append('\n')
        }
    }

    companion object {
        val ASCII: TblTable by lazy {
            TblTable("ASCII").apply {
                for (c in 0x20..0x7E) add(c.hex2(), c.toChar().toString())
            }
        }

        fun parse(name: String, text: String): TblTable {
            val t = TblTable(name)
            for (raw in text.removePrefix("\uFEFF").lines()) {
                var l = raw.trimEnd('\r')
                if (l.isBlank()) continue
                if (l.startsWith("/")) l = l.substring(1)
                if (l.startsWith("*")) {
                    t.add(l.substring(1).trim(), "\n")
                    continue
                }
                val eq = l.indexOf('=')
                if (eq <= 0) continue
                t.add(l.substring(0, eq).trim(), l.substring(eq + 1))
            }
            return t
        }
    }
}
