package ua.romhex

import java.util.Locale

enum class RomSystem(val label: String) {
    NES("NES"),
    SNES("SNES"),
    GB("Game Boy"),
    GBC("Game Boy Color"),
    GBA("Game Boy Advance"),
    GENESIS("Sega Genesis / Mega Drive"),
    UNKNOWN("невідома система"),
}

class RomInfo(
    val system: RomSystem,
    val lines: List<String>,
    val checksumOk: Boolean?,
    val fixes: List<Change>,
)

object RomTools {
    private fun u8(d: ByteArray, i: Int) = d[i].toInt() and 0xFF

    private fun ascii(d: ByteArray, from: Int, to: Int): String {
        val sb = StringBuilder()
        for (i in from until minOf(to, d.size)) {
            val c = u8(d, i)
            if (c == 0) break
            sb.append(if (c in 0x20..0x7E) c.toChar() else ' ')
        }
        return sb.toString().trim()
    }

    private fun ext(name: String) = name.substringAfterLast('.', "").lowercase(Locale.ROOT)

    fun detect(d: ByteArray, name: String): RomSystem {
        val e = ext(name)
        if (d.size >= 16 && u8(d, 0) == 0x4E && u8(d, 1) == 0x45 && u8(d, 2) == 0x53 && u8(d, 3) == 0x1A) {
            return RomSystem.NES
        }
        if (d.size >= 0x150 && u8(d, 0x104) == 0xCE && u8(d, 0x105) == 0xED &&
            u8(d, 0x106) == 0x66 && u8(d, 0x107) == 0x66
        ) {
            return if ((u8(d, 0x143) and 0x80) != 0) RomSystem.GBC else RomSystem.GB
        }
        if (d.size >= 0xC0 && u8(d, 0xB2) == 0x96 && u8(d, 0x04) == 0x24 && u8(d, 0x05) == 0xFF) {
            return RomSystem.GBA
        }
        if (d.size >= 0x200 && ascii(d, 0x100, 0x110).contains("SEGA")) return RomSystem.GENESIS
        if (snesHeader(d, e) != null) return RomSystem.SNES
        return when (e) {
            "nes" -> RomSystem.NES
            "sfc", "smc" -> RomSystem.SNES
            "gb" -> RomSystem.GB
            "gbc" -> RomSystem.GBC
            "gba" -> RomSystem.GBA
            "md", "gen" -> RomSystem.GENESIS
            else -> RomSystem.UNKNOWN
        }
    }

    /** Абсолютна адреса заголовка SNES у файлі (LoROM 0x7FC0 / HiROM 0xFFC0). */
    fun snesHeader(d: ByteArray, e: String): Int? {
        val off = if (d.size % 1024 == 512) 512 else 0
        val candidates = listOf(
            0x7FC0 to setOf(0x20, 0x30, 0x22, 0x32, 0x23, 0x33),
            0xFFC0 to setOf(0x21, 0x31, 0x25, 0x35, 0x2A, 0x3A),
        )
        var best = -1
        var bestScore = 0
        for ((rel, modes) in candidates) {
            val b = off + rel
            if (b + 0x20 > d.size) continue
            var s = 0
            val comp = u8(d, b + 0x1C) or (u8(d, b + 0x1D) shl 8)
            val chk = u8(d, b + 0x1E) or (u8(d, b + 0x1F) shl 8)
            if ((comp xor chk) == 0xFFFF) s += 4
            if (u8(d, b + 0x15) in modes) s += 2
            if ((0 until 21).all { u8(d, b + it) in 0x20..0x7E }) s += 1
            if (s > bestScore) { bestScore = s; best = b }
        }
        val snesExt = e == "sfc" || e == "smc"
        return when {
            bestScore >= 4 -> best
            snesExt && best >= 0 -> best
            snesExt && d.size >= off + 0x7FE0 -> off + 0x7FC0
            else -> null
        }
    }

    private fun sizeStr(n: Int): String {
        val human = when {
            n >= 1 shl 20 -> String.format(Locale.US, "%.2f МБ", n / 1048576.0)
            n >= 1024 -> String.format(Locale.US, "%.1f КБ", n / 1024.0)
            else -> "$n байт"
        }
        return "$human (0x${n.toString(16).uppercase()})"
    }

    private fun snesSum(t: ByteArray): Int {
        fun sumRange(a: Int, b: Int): Long {
            var s = 0L
            for (i in a until b) s += (t[i].toInt() and 0xFF)
            return s
        }
        val len = t.size
        if (len == 0) return 0
        val total: Long = if ((len and (len - 1)) == 0) {
            sumRange(0, len)
        } else {
            // ROM не степінь двійки: хвіст «дзеркалиться» до повного розміру
            val base = Integer.highestOneBit(len)
            val rest = len - base
            val mult = if (base % rest == 0) base / rest else 1
            sumRange(0, base) + sumRange(base, len) * mult
        }
        return (total and 0xFFFFL).toInt()
    }

    fun info(d: ByteArray, name: String): RomInfo {
        val sys = detect(d, name)
        val lines = mutableListOf("Система: ${sys.label}", "Розмір: ${sizeStr(d.size)}")
        var ok: Boolean? = null
        val fixes = mutableListOf<Change>()

        when (sys) {
            RomSystem.NES -> {
                if (d.size >= 16) {
                    val prg = u8(d, 4) * 16
                    val chr = u8(d, 5) * 8
                    val mapper = (u8(d, 6) shr 4) or (u8(d, 7) and 0xF0)
                    lines.add("PRG-ROM (код і дані): $prg КБ")
                    lines.add("CHR-ROM (графіка): " + (if (chr == 0) "немає (CHR-RAM)" else "$chr КБ"))
                    lines.add("Маппер: $mapper")
                    lines.add("Перші 16 байт — заголовок iNES. Адреса всередині ROM = адреса у файлі − 0x10.")
                }
                lines.add("У NES немає контрольної суми — нічого виправляти не треба.")
            }

            RomSystem.GB, RomSystem.GBC -> {
                lines.add("Назва: ${ascii(d, 0x134, 0x144)}")
                var h = 0
                for (i in 0x134..0x14C) h = h - u8(d, i) - 1
                h = h and 0xFF
                var g = 0
                for (i in d.indices) {
                    if (i != 0x14D && i != 0x14E && i != 0x14F) g = (g + u8(d, i)) and 0xFFFF
                }
                g = (g + h) and 0xFFFF
                val curH = u8(d, 0x14D)
                val curG = (u8(d, 0x14E) shl 8) or u8(d, 0x14F)
                lines.add("Сума заголовка (0x14D): ${curH.hex2()}, має бути ${h.hex2()}")
                lines.add("Глобальна сума (0x14E): ${curG.hex4()}, має бути ${g.hex4()}")
                if (curH != h) fixes.add(Change(0x14D, byteArrayOf(curH.toByte()), byteArrayOf(h.toByte())))
                if (curG != g) fixes.add(
                    Change(0x14E, d.copyOfRange(0x14E, 0x150), byteArrayOf((g shr 8).toByte(), g.toByte()))
                )
                ok = fixes.isEmpty()
                lines.add("Якщо сума заголовка неправильна, справжній Game Boy не запустить гру. Глобальну суму консоль не перевіряє, але деякі емулятори попереджають.")
            }

            RomSystem.GBA -> {
                lines.add("Назва: ${ascii(d, 0xA0, 0xAC)}")
                lines.add("Код гри: ${ascii(d, 0xAC, 0xB0)}")
                var c = 0
                for (i in 0xA0..0xBC) c -= u8(d, i)
                c = (c - 0x19) and 0xFF
                val cur = u8(d, 0xBD)
                lines.add("Сума заголовка (0xBD): ${cur.hex2()}, має бути ${c.hex2()}")
                if (cur != c) fixes.add(Change(0xBD, byteArrayOf(cur.toByte()), byteArrayOf(c.toByte())))
                ok = fixes.isEmpty()
                lines.add("Без правильної суми заголовка справжній GBA не запустить гру. Емулятори зазвичай її ігнорують.")
            }

            RomSystem.GENESIS -> {
                val t = ascii(d, 0x150, 0x180).ifBlank { ascii(d, 0x120, 0x150) }
                lines.add("Назва: $t")
                var s = 0
                var i = 0x200
                while (i + 1 < d.size) {
                    s = (s + ((u8(d, i) shl 8) or u8(d, i + 1))) and 0xFFFF
                    i += 2
                }
                val cur = (u8(d, 0x18E) shl 8) or u8(d, 0x18F)
                lines.add("Контрольна сума (0x18E): ${cur.hex4()}, має бути ${s.hex4()}")
                if (cur != s) fixes.add(
                    Change(0x18E, d.copyOfRange(0x18E, 0x190), byteArrayOf((s shr 8).toByte(), s.toByte()))
                )
                ok = fixes.isEmpty()
                lines.add("Деякі ігри Sega самі перевіряють суму під час запуску і показують червоний екран, якщо вона не збігається.")
            }

            RomSystem.SNES -> {
                val base = snesHeader(d, ext(name))
                if (base == null || base + 0x20 > d.size) {
                    lines.add("Не вдалося знайти заголовок SNES.")
                } else {
                    val off = if (d.size % 1024 == 512) 512 else 0
                    if (off > 0) lines.add("На початку є копірний заголовок 512 байт (0x200).")
                    lines.add("Назва: ${ascii(d, base, base + 21)}")
                    lines.add("Тип: " + (if (base - off == 0x7FC0) "LoROM" else "HiROM"))
                    val rel = base - off
                    val tmp = d.copyOfRange(off, d.size)
                    tmp[rel + 0x1C] = 0xFF.toByte()
                    tmp[rel + 0x1D] = 0xFF.toByte()
                    tmp[rel + 0x1E] = 0
                    tmp[rel + 0x1F] = 0
                    val sum = snesSum(tmp)
                    val comp = sum xor 0xFFFF
                    val curComp = u8(d, base + 0x1C) or (u8(d, base + 0x1D) shl 8)
                    val curSum = u8(d, base + 0x1E) or (u8(d, base + 0x1F) shl 8)
                    lines.add("Контрольна сума: ${curSum.hex4()}, має бути ${sum.hex4()}")
                    if (curSum != sum || curComp != comp) {
                        fixes.add(
                            Change(
                                base + 0x1C,
                                d.copyOfRange(base + 0x1C, base + 0x20),
                                byteArrayOf(
                                    (comp and 0xFF).toByte(), (comp shr 8).toByte(),
                                    (sum and 0xFF).toByte(), (sum shr 8).toByte(),
                                ),
                            )
                        )
                    }
                    ok = fixes.isEmpty()
                    lines.add("Справжня SNES суму не перевіряє, але емулятори та флеш-картриджі можуть показувати попередження.")
                }
            }

            RomSystem.UNKNOWN -> lines.add("Не вдалося визначити систему, тому контрольну суму перевірити не можу.")
        }
        return RomInfo(sys, lines, ok, fixes)
    }
}
