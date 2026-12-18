package ua.romhex

/** Одна зміна: на offset було old, стало new (однакової довжини). */
class Change(val offset: Int, val old: ByteArray, val new: ByteArray)

/** Крок для скасування/повтору. */
sealed class Edit {
    class Bytes(val changes: List<Change>) : Edit()
    class Whole(val old: ByteArray, val new: ByteArray) : Edit()
}

class Bookmark(val name: String, val offset: Int)
