package ua.romhex

private const val HEX = "0123456789ABCDEF"

fun Int.hex2(): String = "${HEX[(this shr 4) and 0xF]}${HEX[this and 0xF]}"

fun Int.hex4(): String = ((this shr 8) and 0xFF).hex2() + (this and 0xFF).hex2()

fun Int.hexOffset(digits: Int = 6): String = this.toString(16).uppercase().padStart(digits, '0')

fun ByteArray.toHexString(sep: String = " "): String =
    joinToString(sep) { (it.toInt() and 0xFF).hex2() }

fun String.baseName(): String = substringBeforeLast('.')

private fun cleanHex(s: String): String =
    s.uppercase().replace("0X", "").filter { !it.isWhitespace() && it != ',' }

/** "48 45 52 4F" або "4845524F" → байти. null, якщо це не hex. */
fun parseHexBytes(s: String): ByteArray? {
    val c = cleanHex(s)
    if (c.isEmpty() || c.length % 2 != 0 || !c.all { it in HEX }) return null
    return ByteArray(c.length / 2) { i -> c.substring(i * 2, i * 2 + 2).toInt(16).toByte() }
}

/** Як parseHexBytes, але "??" означає будь-який байт (повертається -1). */
fun parseHexPattern(s: String): IntArray? {
    val c = cleanHex(s)
    if (c.isEmpty() || c.length % 2 != 0) return null
    val out = IntArray(c.length / 2)
    for (i in out.indices) {
        val p = c.substring(i * 2, i * 2 + 2)
        out[i] = if (p == "??") -1 else {
            if (!p.all { it in HEX }) return null
            p.toInt(16)
        }
    }
    return out
}

/** "1A3F0", "0x1A3F0", "$1A3F0", "+200", "-10" (відносно current). */
fun parseOffset(s: String, current: Int): Int? {
    var t = s.trim().uppercase().replace("0X", "").replace("$", "").replace(" ", "")
    if (t.isEmpty()) return null
    val rel = when (t[0]) {
        '+' -> 1
        '-' -> -1
        else -> 0
    }
    if (rel != 0) t = t.substring(1)
    val v = t.toLongOrNull(16) ?: return null
    val r = if (rel == 0) v else current + rel * v
    return if (r in 0..Int.MAX_VALUE.toLong()) r.toInt() else null
}
