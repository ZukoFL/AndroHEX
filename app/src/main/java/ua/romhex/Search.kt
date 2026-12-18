package ua.romhex

object Search {

    /** Пошук шаблону (-1 = будь-який байт). Йде по колу. Повертає -1, якщо нічого. */
    fun find(data: ByteArray, pat: IntArray, from: Int, forward: Boolean): Int {
        val n = data.size
        val m = pat.size
        if (m == 0 || m > n) return -1
        val last = n - m
        fun matchAt(i: Int): Boolean {
            for (k in 0 until m) {
                val p = pat[k]
                if (p >= 0 && (data[i + k].toInt() and 0xFF) != p) return false
            }
            return true
        }
        if (forward) {
            val start = from.coerceIn(0, last + 1)
            for (i in start..last) if (matchAt(i)) return i
            for (i in 0 until minOf(start, last + 1)) if (matchAt(i)) return i
        } else {
            val start = from.coerceIn(-1, last)
            for (i in start downTo 0) if (matchAt(i)) return i
            for (i in last downTo start + 1) if (matchAt(i)) return i
        }
        return -1
    }

    class RelResult(
        val offset: Int,
        val length: Int,
        val upperBase: Int?,
        val lowerBase: Int?,
        val digitBase: Int?,
    )

    /**
     * Відносний пошук: шукає місця, де байти мають такі ж відстані між собою,
     * як літери слова. Великі, малі літери й цифри рахуються окремими групами.
     * Інші символи (пробіл, розділові знаки) — «будь-що».
     */
    fun relative(data: ByteArray, word: String, limit: Int = 300): List<RelResult> {
        val m = word.length
        val n = data.size
        if (m < 2 || m > n) return emptyList()
        val upA = word.indexOfFirst { it in 'A'..'Z' }
        val loA = word.indexOfFirst { it in 'a'..'z' }
        val diA = word.indexOfFirst { it in '0'..'9' }
        val ks = ArrayList<Int>()
        val anchors = ArrayList<Int>()
        val diffs = ArrayList<Int>()
        for (k in 0 until m) {
            val c = word[k]
            val a = when (c) {
                in 'A'..'Z' -> upA
                in 'a'..'z' -> loA
                in '0'..'9' -> diA
                else -> -1
            }
            if (a >= 0 && a != k) {
                ks.add(k); anchors.add(a); diffs.add(c.code - word[a].code)
            }
        }
        if (ks.isEmpty()) return emptyList()
        val res = ArrayList<RelResult>()
        outer@ for (i in 0..n - m) {
            for (j in ks.indices) {
                val d = (data[i + ks[j]].toInt() and 0xFF) - (data[i + anchors[j]].toInt() and 0xFF)
                if (d != diffs[j]) continue@outer
            }
            val ub = if (upA >= 0) (data[i + upA].toInt() and 0xFF) - (word[upA] - 'A') else null
            val lb = if (loA >= 0) (data[i + loA].toInt() and 0xFF) - (word[loA] - 'a') else null
            val db = if (diA >= 0) (data[i + diA].toInt() and 0xFF) - (word[diA] - '0') else null
            res.add(RelResult(i, m, ub, lb, db))
            if (res.size >= limit) break
        }
        return res
    }

    /** Будує таблицю з результату відносного пошуку: A..Z, a..z, 0..9 підряд. */
    fun tableFrom(r: RelResult): TblTable {
        val t = TblTable("з відносного пошуку")
        r.upperBase?.let { b -> for (c in 0 until 26) { val v = b + c; if (v in 0..255) t.add(v.hex2(), ('A' + c).toString()) } }
        r.lowerBase?.let { b -> for (c in 0 until 26) { val v = b + c; if (v in 0..255) t.add(v.hex2(), ('a' + c).toString()) } }
        r.digitBase?.let { b -> for (c in 0 until 10) { val v = b + c; if (v in 0..255) t.add(v.hex2(), ('0' + c).toString()) } }
        return t
    }

    fun preview(data: ByteArray, r: RelResult, len: Int = 28): String {
        val t = tableFrom(r)
        val end = minOf(data.size, r.offset + len)
        val sb = StringBuilder()
        for (i in r.offset until end) sb.append(t.charFor(data[i].toInt()) ?: "·")
        return sb.toString()
    }
}
