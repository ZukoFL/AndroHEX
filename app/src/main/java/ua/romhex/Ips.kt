package ua.romhex

import java.io.ByteArrayOutputStream

object Ips {
    private const val EOF_OFF = 0x454F46

    /** Створює IPS-патч: orig (чистий ROM) → mod (змінений). */
    fun create(orig: ByteArray, mod: ByteArray): ByteArray {
        require(mod.size <= 0x1000000) { "IPS не підтримує файли більші за 16 МБ" }
        val out = ByteArrayOutputStream()
        val header = "PATCH".toByteArray(Charsets.US_ASCII)
        out.write(header, 0, header.size)
        val n = mod.size
        fun differs(k: Int) = k >= orig.size || orig[k] != mod[k]
        var i = 0
        while (i < n) {
            if (!differs(i)) { i++; continue }
            var start = i
            if (start == EOF_OFF) start-- // офсет 0x454F46 читається як "EOF"
            var end = i
            while (end < n && end - start < 0xFFFF && differs(end)) end++
            val len = end - start
            out.write((start shr 16) and 0xFF)
            out.write((start shr 8) and 0xFF)
            out.write(start and 0xFF)
            out.write((len shr 8) and 0xFF)
            out.write(len and 0xFF)
            out.write(mod, start, len)
            i = end
        }
        out.write('E'.code); out.write('O'.code); out.write('F'.code)
        if (mod.size < orig.size) {
            out.write((mod.size shr 16) and 0xFF)
            out.write((mod.size shr 8) and 0xFF)
            out.write(mod.size and 0xFF)
        }
        return out.toByteArray()
    }

    fun apply(src: ByteArray, patch: ByteArray): ByteArray {
        if (patch.size < 8 || String(patch, 0, 5, Charsets.US_ASCII) != "PATCH") {
            throw IllegalArgumentException("це не IPS-файл")
        }
        var out = src.copyOf()
        fun u8(k: Int) = patch[k].toInt() and 0xFF
        var p = 5
        while (true) {
            if (p + 3 > patch.size) throw IllegalArgumentException("пошкоджений IPS (немає EOF)")
            if (u8(p) == 0x45 && u8(p + 1) == 0x4F && u8(p + 2) == 0x46) {
                p += 3
                if (p + 3 <= patch.size) {
                    val t = (u8(p) shl 16) or (u8(p + 1) shl 8) or u8(p + 2)
                    out = out.copyOf(t)
                }
                break
            }
            if (p + 5 > patch.size) throw IllegalArgumentException("пошкоджений IPS")
            val off = (u8(p) shl 16) or (u8(p + 1) shl 8) or u8(p + 2)
            val size = (u8(p + 3) shl 8) or u8(p + 4)
            p += 5
            if (size == 0) {
                if (p + 3 > patch.size) throw IllegalArgumentException("пошкоджений IPS")
                val rle = (u8(p) shl 8) or u8(p + 1)
                val v = patch[p + 2]
                p += 3
                if (off + rle > out.size) out = out.copyOf(off + rle)
                java.util.Arrays.fill(out, off, off + rle, v)
            } else {
                if (p + size > patch.size) throw IllegalArgumentException("пошкоджений IPS")
                if (off + size > out.size) out = out.copyOf(off + size)
                System.arraycopy(patch, p, out, off, size)
                p += size
            }
        }
        return out
    }
}
