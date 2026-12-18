package ua.romhex

import android.net.Uri

/** Усе, що належить одній вкладці (одному відкритому файлу). */
class DocState(
    var data: ByteArray,
    var savedData: ByteArray,
    var fileName: String,
    var fileUri: Uri,
) {
    var dirty = false
    var cursor = 0
    var selecting = false
    var selAnchor = 0
    var pinned: IntRange? = null
    var hlStart = -1
    var hlLen = 0
    var table: TblTable? = null
    var bookmarks: List<Bookmark> = emptyList()
    var undo = ArrayDeque<Edit>()
    var redo = ArrayDeque<Edit>()
    var lastPattern: IntArray? = null
    var relResults: List<Search.RelResult> = emptyList()
    var nextIsRelative = false
}
