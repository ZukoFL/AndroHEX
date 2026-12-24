package ua.romhex

/** Побайтове порівняння двох файлів. */
object Compare {

    class Result(
        val blocks: List<IntRange>,   // шматки, що відрізняються (адреси в першому файлі)
        val diffBytes: Long,          // скільки всього байтів відрізняється
        val truncated: Boolean,       // список обрізано (забагато відмінностей)
        val sizeA: Int,
        val sizeB: Int,
    )

    fun differs(a: ByteArray, b: ByteArray, i: Int): Boolean = i >= b.size || a[i] != b[i]

    fun run(a: ByteArray, b: ByteArray, limit: Int = 5000): Result {
        val blocks = ArrayList<IntRange>()
        var total = 0L
        var truncated = false
        val common = minOf(a.size, b.size)
        var i = 0
        while (i < common) {
            if (a[i] == b[i]) { i++; continue }
            val start = i
            while (i < common && a[i] != b[i]) i++
            total += i - start
            if (blocks.size < limit) blocks.add(start until i) else truncated = true
        }
        // Різний розмір: хвіст довшого файлу — теж відмінність
        if (a.size != b.size) {
            total += kotlin.math.abs(a.size - b.size).toLong()
            if (a.size > b.size) {
                if (blocks.size < limit) blocks.add(b.size until a.size) else truncated = true
            }
        }
        return Result(blocks, total, truncated, a.size, b.size)
    }

    /** Початок наступного (або попереднього) блоку відмінностей від позиції from. По колу. */
    fun nextBlock(a: ByteArray, b: ByteArray, from: Int, forward: Boolean): IntRange? {
        val n = a.size
        if (n == 0) return null
        fun isStart(i: Int) = differs(a, b, i) && (i == 0 || !differs(a, b, i - 1))
        fun blockAt(s: Int): IntRange {
            var e = s
            while (e < n && differs(a, b, e)) e++
            return s until e
        }
        if (forward) {
            for (i in (from + 1).coerceAtLeast(0) until n) if (isStart(i)) return blockAt(i)
            for (i in 0..minOf(from, n - 1)) if (isStart(i)) return blockAt(i)
        } else {
            for (i in minOf(from - 1, n - 1) downTo 0) if (isStart(i)) return blockAt(i)
            for (i in n - 1 downTo maxOf(from, 0)) if (isStart(i)) return blockAt(i)
        }
        return null
    }
}
