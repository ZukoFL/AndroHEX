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
        val stride: Int = 1,
    )

    /**
     * Відносний пошук: шукає місця, де байти мають такі ж відстані між собою,
     * як літери слова. Великі, малі літери й цифри рахуються окремими групами.
     * Інші символи (пробіл, розділові знаки) — «будь-що».
     */
    fun relative(data: ByteArray, word: String, stride: Int = 1, limit: Int = 300): List<RelResult> {
        val m = word.length
        val n = data.size
        val st = stride.coerceAtLeast(1)
        val span = (m - 1) * st + 1
        if (m < 2 || span > n) return emptyList()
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
        fun at(i: Int, k: Int) = data[i + k * st].toInt() and 0xFF
        outer@ for (i in 0..n - span) {
            for (j in ks.indices) {
                if (at(i, ks[j]) - at(i, anchors[j]) != diffs[j]) continue@outer
            }
            val ub = if (upA >= 0) at(i, upA) - (word[upA] - 'A') else null
            val lb = if (loA >= 0) at(i, loA) - (word[loA] - 'a') else null
            val db = if (diA >= 0) at(i, diA) - (word[diA] - '0') else null
            res.add(RelResult(i, span, ub, lb, db, st))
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

    /** Текст навколо знахідки — бере кожен stride-й байт, як і сам пошук. */
    fun preview(data: ByteArray, r: RelResult, chars: Int = 24): String {
        val t = tableFrom(r)
        val sb = StringBuilder()
        var i = r.offset
        var c = 0
        while (i < data.size && c < chars) {
            sb.append(t.charFor(data[i].toInt()) ?: "·")
            i += r.stride
            c++
        }
        return sb.toString()
    }
}
