package ua.romhex

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.nio.charset.Charset

class EditorViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx: Context get() = getApplication<Application>()
    private val prefs = app.getSharedPreferences("romhex", Context.MODE_PRIVATE)

    var data: ByteArray = ByteArray(0)
        private set
    /** Копія файлу на момент відкриття / останнього збереження — щоб знати, що змінено. */
    private var savedData: ByteArray = ByteArray(0)

    /** Байт змінено й ще не збережено? */
    fun isModified(off: Int): Boolean =
        off >= savedData.size || data[off] != savedData[off]
    /** Збільшується при кожній зміні байтів — щоб екран перемалювався. */
    var version by mutableIntStateOf(0)
        private set
    var fileName by mutableStateOf<String?>(null)
        private set
    var fileUri by mutableStateOf<Uri?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var dirty by mutableStateOf(false)
        private set

    var cursor by mutableIntStateOf(0)
        private set
    var lowNibble by mutableStateOf(false)
        private set
    var selecting by mutableStateOf(false)
        private set
    var selAnchor by mutableIntStateOf(0)
        private set
    var hlStart by mutableIntStateOf(-1)
        private set
    var hlLen by mutableIntStateOf(0)
        private set

    var table by mutableStateOf<TblTable?>(null)
        private set
    var bytesPerRowSetting by mutableIntStateOf(prefs.getInt("bpr", 0))
        private set
    /** Скільки байтів у рядку зараз на екрані (для стрілок ▲▼). */
    var bytesPerRow = 8

    var lastPattern by mutableStateOf<IntArray?>(null)
    var searchMode = 0
    var searchQuery = ""
    var relStride = 1
    /** Результати відносного пошуку — по них ходять кнопки ◀ ▶, якщо останнім був відносний пошук. */
    var relResults by mutableStateOf<List<Search.RelResult>>(emptyList())
        private set
    var nextIsRelative by mutableStateOf(false)
        private set

    val canFindAgain: Boolean
        get() = if (nextIsRelative) relResults.isNotEmpty() else lastPattern != null

    fun useRelativeResults(list: List<Search.RelResult>, jumpTo: Search.RelResult) {
        relResults = list.sortedBy { it.offset }
        nextIsRelative = true
        goTo(jumpTo.offset, jumpTo.length)
    }

    fun usePattern(pat: IntArray) {
        lastPattern = pat
        nextIsRelative = false
    }
    var relAllUpTo = false

    val bookmarks = mutableStateListOf<Bookmark>()
    private var pendingIps: ByteArray? = null

    private var undoStack = ArrayDeque<Edit>()
    private var redoStack = ArrayDeque<Edit>()

    // ---------- Вкладки ----------

    val tabs = mutableStateListOf<DocState>()
    var activeTab by mutableIntStateOf(-1)
        private set

    /** Зберігає стан поточної вкладки в її DocState. */
    private fun stash() {
        val d = tabs.getOrNull(activeTab) ?: return
        d.data = data; d.savedData = savedData
        d.fileName = fileName ?: d.fileName; fileUri?.let { d.fileUri = it }
        d.dirty = dirty; d.cursor = cursor
        d.selecting = selecting; d.selAnchor = selAnchor; d.pinned = pinned
        d.hlStart = hlStart; d.hlLen = hlLen
        d.table = table; d.bookmarks = bookmarks.toList()
        d.undo = undoStack; d.redo = redoStack
        d.lastPattern = lastPattern; d.relResults = relResults; d.nextIsRelative = nextIsRelative
    }

    /** Завантажує стан вкладки на екран. */
    private fun restore(d: DocState) {
        data = d.data; savedData = d.savedData
        fileName = d.fileName; fileUri = d.fileUri
        dirty = d.dirty; cursor = d.cursor; lowNibble = false
        selecting = d.selecting; selAnchor = d.selAnchor; pinned = d.pinned
        hlStart = d.hlStart; hlLen = d.hlLen
        table = d.table
        bookmarks.clear(); bookmarks.addAll(d.bookmarks)
        undoStack = d.undo; redoStack = d.redo; updateCounts()
        lastPattern = d.lastPattern; relResults = d.relResults; nextIsRelative = d.nextIsRelative
        version++
    }

    private fun clearAll() {
        data = ByteArray(0); savedData = ByteArray(0)
        fileName = null; fileUri = null; dirty = false
        cursor = 0; lowNibble = false; selecting = false; pinned = null
        hlStart = -1; hlLen = 0; table = null; bookmarks.clear()
        undoStack = ArrayDeque(); redoStack = ArrayDeque(); updateCounts()
        lastPattern = null; relResults = emptyList(); nextIsRelative = false
        version++
    }

    fun switchTab(i: Int) {
        if (i == activeTab || i !in tabs.indices) return
        stash()
        activeTab = i
        restore(tabs[i])
        updateCompareName()
    }

    /** Чи є незбережені зміни у вкладці i. */
    fun isTabDirty(i: Int): Boolean = if (i == activeTab) dirty else tabs.getOrNull(i)?.dirty == true

    fun tabName(i: Int): String = if (i == activeTab) fileName ?: "" else tabs.getOrNull(i)?.fileName ?: ""

    val anyDirty: Boolean
        get() = dirty || tabs.indices.any { it != activeTab && tabs[it].dirty }

    // ---------- Порівняння ----------

    private var cmpA: DocState? = null
    private var cmpB: DocState? = null
    /** Назва файлу, з яким порівнюємо поточну вкладку (null — порівняння немає). */
    var compareName by mutableStateOf<String?>(null)
        private set
    var compareResult by mutableStateOf<Compare.Result?>(null)
        private set

    private fun activeDoc(): DocState? = tabs.getOrNull(activeTab)

    /** Дані «іншого» файлу, якщо поточна вкладка бере участь у порівнянні. */
    fun otherData(): ByteArray? {
        val a = cmpA ?: return null
        val b = cmpB ?: return null
        return when (activeDoc()) {
            a -> b.data
            b -> a.data
            else -> null
        }
    }

    private fun updateCompareName() {
        val a = cmpA; val b = cmpB
        compareName = when (activeDoc()) {
            null -> null
            a -> b?.fileName
            b -> a?.fileName
            else -> null
        }
    }

    fun isDiff(off: Int): Boolean {
        val o = otherData() ?: return false
        return Compare.differs(data, o, off)
    }

    fun startCompare(other: Int) {
        val me = activeDoc() ?: return
        val od = tabs.getOrNull(other) ?: return
        if (od === me) return
        stash()
        cmpA = me; cmpB = od
        updateCompareName()
        version++
        refreshCompare(announce = true)
    }

    fun refreshCompare(announce: Boolean = false) {
        val o = otherData() ?: return
        val mine = data
        viewModelScope.launch {
            val r = withContext(Dispatchers.Default) { Compare.run(mine, o) }
            compareResult = r
            if (announce) {
                say(
                    if (r.diffBytes == 0L) "Файли однакові"
                    else "Відмінностей: ${r.blocks.size}${if (r.truncated) "+" else ""} місць, ${r.diffBytes} байт"
                )
            }
        }
    }

    fun stopCompare() {
        cmpA = null; cmpB = null
        compareName = null; compareResult = null
        version++
    }

    fun nextDiff(forward: Boolean) {
        val o = otherData() ?: return
        val r = Compare.nextBlock(data, o, cursor, forward)
        if (r == null) {
            say(if (data.size < o.size) "Відмінностей немає (лише інший файл довший)" else "Відмінностей немає")
            return
        }
        goTo(r.first, r.last - r.first + 1)
    }

    fun closeTab(i: Int) {
        if (i !in tabs.indices) return
        val closing = tabs[i]
        if (closing === cmpA || closing === cmpB) stopCompare()
        if (i == activeTab) {
            tabs.removeAt(i)
            if (tabs.isEmpty()) {
                activeTab = -1
                clearAll()
            } else {
                activeTab = minOf(i, tabs.lastIndex)
                restore(tabs[activeTab])
                updateCompareName()
            }
        } else {
            tabs.removeAt(i)
            if (i < activeTab) activeTab--
        }
    }
    var undoCount by mutableIntStateOf(0)
        private set
    var redoCount by mutableIntStateOf(0)
        private set

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages: SharedFlow<String> = _messages
    fun say(m: String) { _messages.tryEmit(m) }

    val hasFile: Boolean get() = fileName != null

    /** Закріплене виділення: лишається на місці, поки курсор ходить по файлу. */
    var pinned by mutableStateOf<IntRange?>(null)
        private set

    /** Що підсвічувати як виділене: живе виділення або закріплене. */
    val markRange: IntRange?
        get() = if (selecting) minOf(selAnchor, cursor)..maxOf(selAnchor, cursor) else pinned

    /** З чим працюють «Копіювати»: виділення, а якщо його немає — байт під курсором. */
    val selRange: IntRange
        get() = markRange ?: (cursor..cursor)

    /** 0 — як у системі, 1 — світла, 2 — темна. */
    var themeMode by mutableIntStateOf(prefs.getInt("theme", 0))
        private set

    fun setTheme(v: Int) {
        themeMode = v
        prefs.edit().putInt("theme", v).apply()
    }

    fun setBytesPerRowMode(v: Int) {
        bytesPerRowSetting = v
        prefs.edit().putInt("bpr", v).apply()
    }

    // ---------- Файли ----------

    fun open(uri: Uri) {
        if (loading) return
        loading = true
        viewModelScope.launch {
            try {
                // Уже відкритий файл — просто перемикаємось на його вкладку
                stash()
                val existing = tabs.indexOfFirst { it.fileUri == uri }
                if (existing >= 0) {
                    switchTab(existing)
                    say("Цей файл уже відкрито")
                    return@launch
                }
                if (tabs.size >= 8) {
                    say("Відкрито вже 8 файлів — закрий якусь вкладку")
                    return@launch
                }
                val bytes = withContext(Dispatchers.IO) { readAll(uri) }
                val name = withContext(Dispatchers.IO) { displayName(uri) }
                takePermission(uri)
                stash()
                val doc = DocState(bytes, bytes.copyOf(), name, uri)
                tabs.add(doc)
                activeTab = tabs.lastIndex
                updateCompareName()
                undoStack = doc.undo; redoStack = doc.redo
                relResults = emptyList(); nextIsRelative = false
                data = bytes
                savedData = bytes.copyOf()
                fileName = name
                fileUri = uri
                cursor = 0; lowNibble = false; selecting = false; pinned = null
                hlStart = -1; hlLen = 0; lastPattern = null
                undoStack.clear(); redoStack.clear(); updateCounts()
                dirty = false
                table = null
                version++
                loadBookmarks()
                say("Відкрито: $name • ${RomTools.detect(bytes, name).label}")
                prefs.getString("tbl_$name", null)?.let { loadTableInternal(Uri.parse(it), quiet = true) }
            } catch (e: Exception) {
                say("Не вдалося відкрити: ${e.message}")
            } finally {
                loading = false
            }
        }
    }

    /** Без аргументу — перезаписати відкритий файл; з uri — «Зберегти як». */
    fun save(target: Uri? = null) {
        val u = target ?: fileUri ?: return
        val asNew = target != null
        val snapshot = data.copyOf()
        val doc = tabs.getOrNull(activeTab)
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { writeTo(u, snapshot) }
                val newName = if (asNew) withContext(Dispatchers.IO) { displayName(u) } else null
                if (asNew) takePermission(u)
                if (tabs.getOrNull(activeTab) === doc) {
                    savedData = snapshot
                    if (asNew) { fileUri = u; fileName = newName; saveBookmarks() }
                    dirty = !snapshot.contentEquals(data)
                    version++
                } else if (doc != null) {
                    // Поки зберігалось, ти перейшов на іншу вкладку
                    doc.savedData = snapshot
                    if (asNew && newName != null) { doc.fileUri = u; doc.fileName = newName }
                    doc.dirty = !snapshot.contentEquals(doc.data)
                }
                say("Збережено: ${newName ?: doc?.fileName ?: fileName}")
            } catch (e: Exception) {
                say("Не вдалося зберегти (${e.message}). Спробуй «Зберегти як…» у меню.")
            }
        }
    }

    private fun readAll(uri: Uri): ByteArray =
        ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IOException("не вдалося прочитати файл")

    private fun writeTo(uri: Uri, bytes: ByteArray) {
        val cr = ctx.contentResolver
        val os = try {
            cr.openOutputStream(uri, "wt")
        } catch (e: Exception) {
            null
        } ?: cr.openOutputStream(uri, "w") ?: throw IOException("немає доступу до файлу")
        os.use { it.write(bytes) }
    }

    private fun takePermission(uri: Uri) {
        val cr = ctx.contentResolver
        try {
            cr.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (e: Exception) {
            try {
                cr.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (e2: Exception) {
                // не всі джерела дозволяють — це не страшно
            }
        }
    }

    private fun displayName(uri: Uri): String {
        try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst() && !c.isNull(0)) return c.getString(0)
            }
        } catch (e: Exception) {
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "rom.bin"
    }

    // ---------- Редагування ----------

    private fun updateCounts() {
        undoCount = undoStack.size
        redoCount = redoStack.size
    }

    private fun push(e: Edit) {
        undoStack.addLast(e)
        if (undoStack.size > 1000) undoStack.removeFirst()
        redoStack.clear()
        updateCounts()
    }

    private fun applyForward(e: Edit) {
        when (e) {
            is Edit.Bytes -> for (c in e.changes) System.arraycopy(c.new, 0, data, c.offset, c.new.size)
            is Edit.Whole -> data = e.new
        }
        afterChange()
    }

    private fun applyBackward(e: Edit) {
        when (e) {
            is Edit.Bytes -> for (c in e.changes.asReversed()) System.arraycopy(c.old, 0, data, c.offset, c.old.size)
            is Edit.Whole -> data = e.old
        }
        afterChange()
    }

    private fun afterChange() {
        dirty = true
        if (cursor >= data.size) cursor = maxOf(0, data.size - 1)
        pinned?.let { if (it.last >= data.size) pinned = null }
        version++
    }

    fun undo() {
        val e = undoStack.removeLastOrNull() ?: return
        applyBackward(e)
        redoStack.addLast(e)
        updateCounts()
        if (e is Edit.Bytes && e.changes.isNotEmpty()) placeCursor(e.changes.first().offset)
    }

    fun redo() {
        val e = redoStack.removeLastOrNull() ?: return
        applyForward(e)
        undoStack.addLast(e)
        updateCounts()
        if (e is Edit.Bytes && e.changes.isNotEmpty()) placeCursor(e.changes.first().offset)
    }

    /** Записує байти поверх, не змінюючи розмір файлу. Повертає, скільки записано. */
    fun writeBytes(offset: Int, bytes: ByteArray): Int {
        if (data.isEmpty() || offset < 0) return 0
        val n = minOf(bytes.size, data.size - offset)
        if (n <= 0) return 0
        val old = data.copyOfRange(offset, offset + n)
        val nw = bytes.copyOf(n)
        if (old.contentEquals(nw)) return n
        val e = Edit.Bytes(listOf(Change(offset, old, nw)))
        applyForward(e)
        push(e)
        return n
    }

    fun applyChanges(changes: List<Change>) {
        if (changes.isEmpty()) return
        val e = Edit.Bytes(changes)
        applyForward(e)
        push(e)
    }

    private fun replaceAll(newData: ByteArray) {
        val e = Edit.Whole(data, newData)
        applyForward(e)
        push(e)
    }

    fun hexKey(n: Int) {
        if (data.isEmpty()) return
        val b = data[cursor].toInt() and 0xFF
        val nb = if (!lowNibble) (n shl 4) or (b and 0x0F) else (b and 0xF0) or n
        writeBytes(cursor, byteArrayOf(nb.toByte()))
        hlStart = -1
        if (lowNibble) {
            lowNibble = false
            if (cursor < data.size - 1) cursor++
        } else {
            lowNibble = true
        }
    }

    fun placeCursor(pos: Int) {
        if (data.isEmpty()) return
        cursor = pos.coerceIn(0, data.size - 1)
        lowNibble = false
    }

    fun moveCursor(delta: Int) = placeCursor(cursor + delta)

    fun tap(pos: Int) = placeCursor(pos)

    fun toggleSelect() {
        if (selecting) {
            // Завершуємо виділення — воно лишається закріпленим
            val r = minOf(selAnchor, cursor)..maxOf(selAnchor, cursor)
            selecting = false
            pinned = r
            say("Виділення закріплено: 0x${r.first.hexOffset()}–0x${r.last.hexOffset()} (${r.last - r.first + 1} б)")
        } else {
            pinned = null
            selAnchor = cursor
            selecting = true
            say("Торкнись іншого байта, щоб позначити кінець, і ще раз «Виділ.», щоб закріпити")
        }
    }

    fun clearSelection() {
        selecting = false
        pinned = null
    }

    fun goToSelection() {
        val r = pinned ?: return
        goTo(r.first)
    }

    fun goTo(pos: Int, highlight: Int = 0) {
        placeCursor(pos)
        if (highlight > 0) {
            hlStart = cursor; hlLen = highlight
        } else {
            hlStart = -1; hlLen = 0
        }
    }

    // ---------- Пошук і текст ----------

    fun encodeText(s: String): ByteArray? = (table ?: TblTable.ASCII).encode(s)

    fun findAgain(forward: Boolean): Boolean {
        if (nextIsRelative) {
            val list = relResults
            if (list.isEmpty()) return false
            val r = if (forward) list.firstOrNull { it.offset > cursor } ?: list.first()
            else list.lastOrNull { it.offset < cursor } ?: list.last()
            goTo(r.offset, r.length)
            say("Результат ${list.indexOf(r) + 1} з ${list.size}")
            return true
        }
        val pat = lastPattern ?: return false
        val from = if (forward) cursor + 1 else cursor - 1
        val p = Search.find(data, pat, from, forward)
        if (p < 0) {
            say("Нічого не знайдено")
            return false
        }
        val wrapped = if (forward) p < from else p > from
        goTo(p, pat.size)
        if (wrapped) say("Дійшов до краю файлу — пошук пішов по колу")
        return true
    }

    // ---------- Таблиці ----------

    fun loadTable(uri: Uri) = loadTableInternal(uri, quiet = false)

    private fun loadTableInternal(uri: Uri, quiet: Boolean) {
        viewModelScope.launch {
            try {
                val (text, name) = withContext(Dispatchers.IO) { decodeText(readAll(uri)) to displayName(uri) }
                val t = TblTable.parse(name, text)
                if (t.size == 0) {
                    if (!quiet) say("У файлі не знайдено жодного рядка таблиці (формат: 80=A)")
                    return@launch
                }
                table = t
                takePermission(uri)
                fileName?.let { prefs.edit().putString("tbl_$it", uri.toString()).apply() }
                say(if (quiet) "Підключено таблицю «$name»" else "Таблиця «$name»: ${t.size} символів")
            } catch (e: Exception) {
                if (!quiet) say("Не вдалося відкрити таблицю: ${e.message}")
            }
        }
    }

    private fun decodeText(b: ByteArray): String {
        val utf = String(b, Charsets.UTF_8)
        return if (utf.contains('\uFFFD')) String(b, Charset.forName("windows-1251")) else utf
    }

    fun useTable(t: TblTable) {
        table = t
        say("Таблицю створено (${t.size} символів). Збережи її через меню, щоб не загубити.")
    }

    fun clearTable() {
        table = null
        fileName?.let { prefs.edit().remove("tbl_$it").apply() }
    }

    fun saveTable(uri: Uri) {
        val t = table ?: return
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { writeTo(uri, t.toTblText().toByteArray(Charsets.UTF_8)) }
                takePermission(uri)
                fileName?.let { prefs.edit().putString("tbl_$it", uri.toString()).apply() }
                say("Таблицю збережено")
            } catch (e: Exception) {
                say("Не вдалося зберегти таблицю: ${e.message}")
            }
        }
    }

    // ---------- Буфер обміну ----------

    fun copySelection(asText: Boolean) {
        if (data.isEmpty()) return
        val r = selRange
        val len = r.last - r.first + 1
        if (len > 1 shl 20) {
            say("Забагато для копіювання (більше 1 МБ)")
            return
        }
        val bytes = data.copyOfRange(r.first, r.last + 1)
        val str = if (asText) {
            val t = table ?: TblTable.ASCII
            bytes.joinToString("") { t.charFor(it.toInt()) ?: "<${(it.toInt() and 0xFF).hex2()}>" }
        } else {
            bytes.toHexString()
        }
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("AndroHEX", str))
        say("Скопійовано $len байт")
    }

    fun pasteText() {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip
        val txt = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(ctx)?.toString() else null
        if (txt.isNullOrEmpty()) {
            say("Буфер обміну порожній")
            return
        }
        val b = encodeText(txt)
        if (b == null) {
            say("Деяких символів з буфера немає в ${if (table != null) "таблиці" else "ASCII"}")
            return
        }
        val start = cursor
        val n = writeBytes(start, b)
        say("Вставлено текст: $n байт поверх, з 0x${start.hexOffset()}")
    }

    /** Байти виділення (або байт під курсором) — для збереження в окремий файл. */
    fun selectionBytes(): ByteArray? {
        if (data.isEmpty()) return null
        val r = selRange
        return data.copyOfRange(r.first, r.last + 1)
    }

    fun selectionFileName(): String {
        val r = selRange
        return (fileName ?: "rom").baseName() + "_" + r.first.hexOffset() + "-" + r.last.hexOffset() + ".bin"
    }

    fun saveBytesTo(uri: Uri, bytes: ByteArray) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { writeTo(uri, bytes) }
                say("Файл створено: ${bytes.size} байт")
            } catch (e: Exception) {
                say("Не вдалося створити файл: ${e.message}")
            }
        }
    }

    fun pasteHex() {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = cm.primaryClip
        val txt = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).coerceToText(ctx)?.toString() else null
        val b = txt?.let { parseHexBytes(it) }
        if (b == null) {
            say("У буфері немає hex-байтів (приклад: 48 45 52 4F)")
            return
        }
        val n = writeBytes(cursor, b)
        say("Вставлено $n байт поверх, з 0x${cursor.hexOffset()}")
    }

    // ---------- IPS ----------

    fun buildIps(cleanUri: Uri, onReady: () -> Unit) {
        val current = data
        viewModelScope.launch {
            try {
                val clean = withContext(Dispatchers.IO) { readAll(cleanUri) }
                if (clean.contentEquals(current)) {
                    say("Файли однакові — у патчі не було б жодної зміни")
                    return@launch
                }
                pendingIps = withContext(Dispatchers.Default) { Ips.create(clean, current) }
                onReady()
            } catch (e: Exception) {
                say("Не вдалося створити патч: ${e.message}")
            }
        }
    }

    fun writePendingIps(uri: Uri) {
        val p = pendingIps ?: return
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { writeTo(uri, p) }
                say("Патч збережено (${p.size} байт)")
            } catch (e: Exception) {
                say("Не вдалося зберегти патч: ${e.message}")
            }
        }
    }

    fun applyIps(uri: Uri) {
        viewModelScope.launch {
            try {
                val patch = withContext(Dispatchers.IO) { readAll(uri) }
                val src = data
                val out = withContext(Dispatchers.Default) { Ips.apply(src, patch) }
                replaceAll(out)
                say("Патч застосовано (розмір: ${out.size} байт). Не забудь зберегти.")
            } catch (e: Exception) {
                say("Не вдалося застосувати патч: ${e.message}")
            }
        }
    }

    // ---------- Закладки ----------

    private fun loadBookmarks() {
        bookmarks.clear()
        val name = fileName ?: return
        val s = prefs.getString("bm_$name", null) ?: return
        try {
            val arr = JSONArray(s)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                bookmarks.add(Bookmark(o.getString("n"), o.getInt("o")))
            }
        } catch (e: Exception) {
        }
    }

    private fun saveBookmarks() {
        val name = fileName ?: return
        val arr = JSONArray()
        for (b in bookmarks) arr.put(JSONObject().put("n", b.name).put("o", b.offset))
        prefs.edit().putString("bm_$name", arr.toString()).apply()
    }

    fun addBookmark(name: String) {
        if (data.isEmpty()) return
        bookmarks.add(Bookmark(name.trim().ifEmpty { "0x" + cursor.hexOffset() }, cursor))
        bookmarks.sortBy { it.offset }
        saveBookmarks()
    }

    fun removeBookmark(b: Bookmark) {
        bookmarks.remove(b)
        saveBookmarks()
    }
}
