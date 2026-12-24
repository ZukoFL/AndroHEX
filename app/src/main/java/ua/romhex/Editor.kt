package ua.romhex

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

@Composable
fun EditorScreen(vm: EditorViewModel, onWriteText: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        if (maxWidth > maxHeight) {
            // Горизонтально: сітка ліворуч, клавіатура праворуч
            Row(Modifier.fillMaxSize()) {
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    HexGrid(vm, Modifier.weight(1f))
                    InfoBar(vm)
                }
                Keypad(vm, 6, Modifier.width(264.dp).fillMaxHeight(), onWriteText)
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                HexGrid(vm, Modifier.weight(1f))
                InfoBar(vm)
                Keypad(vm, 8, Modifier.fillMaxWidth(), onWriteText)
            }
        }
    }
}

@Composable
fun HexGrid(vm: EditorViewModel, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val cs = MaterialTheme.colorScheme
    BoxWithConstraints(modifier.fillMaxWidth().background(cs.surface)) {
        val barW = 22.dp
        val avail = (maxWidth - barW).value - 4f
        val bpr = when (vm.bytesPerRowSetting) {
            8 -> 8
            16 -> 16
            else -> if (avail >= 500f) 16 else 8
        }
        SideEffect { vm.bytesPerRow = bpr }

        // Розмір шрифту підбирається під ширину екрана
        val units = 7f + bpr * 2.6f + 0.6f + bpr * 1.15f
        val fontDp = (avail / units / 0.6f).coerceIn(8f, 20f)
        val charW = min(avail / units, fontDp * 0.75f)
        val fontSize = with(density) { fontDp.dp.toSp() }
        val rowH = (fontDp * 1.75f).dp
        val style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = fontSize, color = cs.onSurface)

        val size = vm.data.size
        val rows = (size + bpr - 1) / bpr
        val listState = rememberLazyListState()
        @Suppress("UNUSED_VARIABLE") val v = vm.version

        // Тримаємо курсор на екрані
        LaunchedEffect(vm.cursor, bpr, vm.fileName) {
            val row = vm.cursor / bpr
            val vis = listState.layoutInfo.visibleItemsInfo
            if (vis.isEmpty()) {
                listState.scrollToItem(max(0, row - 2))
                return@LaunchedEffect
            }
            val first = vis.first().index
            val count = vis.size
            if (row < first) listState.scrollToItem(max(0, row - 1))
            else if (row > first + count - 2) listState.scrollToItem(max(0, row - count + 3))
        }

        Column(Modifier.fillMaxSize()) {
            Row(Modifier.height(rowH).padding(start = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Адр.",
                    style = style.copy(color = cs.primary),
                    modifier = Modifier.width((charW * 7).dp),
                )
                for (i in 0 until bpr) {
                    Text(
                        i.hex2(),
                        style = style.copy(color = cs.primary),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.width((charW * 2.6f).dp),
                    )
                }
            }
            Row(Modifier.fillMaxSize()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).fillMaxHeight().padding(start = 2.dp),
                ) {
                    items(rows) { r -> HexRow(vm, r, bpr, charW, rowH, style) }
                }
                FastScrollbar(listState, rows, Modifier.width(barW).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun HexRow(vm: EditorViewModel, row: Int, bpr: Int, charW: Float, rowH: Dp, style: TextStyle) {
    val cs = MaterialTheme.colorScheme
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    val data = vm.data
    val start = row * bpr
    val end = min(start + bpr, data.size)
    val cursor = vm.cursor
    val sel = vm.markRange ?: IntRange.EMPTY
    val hlS = vm.hlStart
    val hlE = vm.hlStart + vm.hlLen
    val table = vm.table ?: TblTable.ASCII
    val cellW = (charW * 2.6f).dp
    val chW = (charW * 1.15f).dp
    val dim = cs.onSurface.copy(alpha = 0.38f)
    val changed = Color(0xFFE53935)
    val diffBg = Color(0x66FFB74D)
    val comparing = vm.compareName != null

    fun isHl(off: Int) = hlS >= 0 && off >= hlS && off < hlE
    fun bg(off: Int): Color = when {
        off == cursor -> cs.primary
        off in sel -> cs.secondaryContainer
        isHl(off) -> cs.tertiaryContainer
        comparing && vm.isDiff(off) -> diffBg
        else -> Color.Transparent
    }
    fun fg(off: Int, normal: Color): Color = when {
        off == cursor -> cs.onPrimary
        off in sel -> cs.onSecondaryContainer
        isHl(off) -> cs.onTertiaryContainer
        else -> normal
    }

    Row(Modifier.height(rowH), verticalAlignment = Alignment.CenterVertically) {
        Text(
            start.hexOffset(),
            style = style.copy(color = cs.onSurfaceVariant),
            modifier = Modifier.width((charW * 7).dp),
        )
        for (i in 0 until bpr) {
            val off = start + i
            if (off < end) {
                val b = data[off].toInt() and 0xFF
                Box(
                    Modifier.width(cellW).fillMaxHeight().background(bg(off)).clickable { vm.tap(off) },
                    contentAlignment = Alignment.Center,
                ) {
                    val normal = when {
                        vm.isModified(off) -> changed
                        b == 0 -> dim
                        else -> cs.onSurface
                    }
                    val mod = vm.isModified(off)
                    Text(
                        b.hex2(),
                        style = style.copy(
                            color = fg(off, normal),
                            fontWeight = if (mod) FontWeight.Bold else FontWeight.Normal,
                        ),
                    )
                }
            } else {
                Spacer(Modifier.width(cellW))
            }
        }
        Spacer(Modifier.width((charW * 0.6f).dp))
        for (i in 0 until bpr) {
            val off = start + i
            if (off >= end) break
            val b = data[off].toInt() and 0xFF
            val s = table.charFor(b)
            val shown = when {
                s == null -> "·"
                s == "\n" -> "↵"
                s.length == 1 -> s
                else -> "•"
            }
            Box(
                Modifier.width(chW).fillMaxHeight().background(bg(off)).clickable { vm.tap(off) },
                contentAlignment = Alignment.Center,
            ) {
                val normal = when {
                    vm.isModified(off) -> changed
                    s == null -> dim
                    else -> cs.onSurface
                }
                Text(shown, style = style.copy(color = fg(off, normal)), maxLines = 1)
            }
        }
    }
}

/** Смужка праворуч: тягни або торкайся — і швидко стрибаєш по файлу. */
@Composable
private fun FastScrollbar(state: LazyListState, rows: Int, modifier: Modifier) {
    val scope = rememberCoroutineScope()
    val cs = MaterialTheme.colorScheme
    val jump: (Float, Int) -> Unit = { y, h ->
        if (rows > 0 && h > 0) {
            val f = (y / h).coerceIn(0f, 1f)
            scope.launch { state.scrollToItem(((rows - 1) * f).toInt()) }
        }
    }
    BoxWithConstraints(
        modifier
            .background(cs.surfaceVariant.copy(alpha = 0.6f))
            .pointerInput(rows) {
                detectVerticalDragGestures(onDragStart = { jump(it.y, size.height) }) { change, _ ->
                    jump(change.position.y, size.height)
                }
            }
            .pointerInput(rows) {
                detectTapGestures { jump(it.y, size.height) }
            }
    ) {
        val frac = if (rows <= 1) 0f else state.firstVisibleItemIndex.toFloat() / (rows - 1)
        val thumbH = 44.dp
        val top = ((maxHeight - thumbH) * frac).coerceAtLeast(0.dp)
        Box(
            Modifier
                .padding(top = top)
                .padding(horizontal = 4.dp)
                .fillMaxWidth()
                .height(thumbH)
                .background(cs.primary, RoundedCornerShape(6.dp))
        )
    }
}

@Composable
fun InfoBar(vm: EditorViewModel) {
    val cs = MaterialTheme.colorScheme
    @Suppress("UNUSED_VARIABLE") val v = vm.version
    val data = vm.data
    if (data.isEmpty()) return
    val c = vm.cursor.coerceIn(0, data.size - 1)
    val b = data[c].toInt() and 0xFF
    val t = (vm.table ?: TblTable.ASCII).charFor(b)
    Surface(color = cs.surfaceVariant, contentColor = cs.onSurfaceVariant) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                val ch = t?.let { "  «" + (if (it == "\n") "↵" else it) + "»" } ?: ""
                Text(
                    "0x${c.hexOffset()} → ${b.hex2()} ($b)$ch",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                    maxLines = 1,
                )
                val other = vm.otherData()
                val extra = buildList {
                    if (other != null) {
                        add("там: " + (if (c < other.size) (other[c].toInt() and 0xFF).hex2() else "—"))
                    }
                    if (vm.lowNibble) add("введи другу цифру")
                    vm.markRange?.let { r ->
                        add((if (vm.selecting) "виділяю " else "закріплено ") + "${r.last - r.first + 1} б")
                    }
                    vm.table?.let { add("таблиця: ${it.name}") }
                }.joinToString(" • ")
                if (extra.isNotEmpty()) Text(extra, fontSize = 11.sp, maxLines = 1)
            }
            if (vm.compareName != null) {
                Text("різн.", fontSize = 11.sp)
                TextButton(onClick = { vm.nextDiff(false) }) { Text("◀") }
                TextButton(onClick = { vm.nextDiff(true) }) { Text("▶") }
            }
            if (vm.canFindAgain) {
                Text("пошук", fontSize = 11.sp)
                TextButton(onClick = { vm.findAgain(false) }) { Text("◀") }
                TextButton(onClick = { vm.findAgain(true) }) { Text("▶") }
            }
        }
    }
}

private const val KEY_TEXT = "Текст"
private const val KEY_SEL = "Виділ."

@Composable
fun Keypad(vm: EditorViewModel, columns: Int, modifier: Modifier, onWriteText: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val keys = remember {
        "0123456789ABCDEF".map { it.toString() } + listOf("◀", "▶", "▲", "▼", "↶", "↷", KEY_TEXT, KEY_SEL)
    }
    Column(
        modifier.background(cs.surfaceContainer).padding(3.dp),
        verticalArrangement = Arrangement.Bottom,
    ) {
        for (rowKeys in keys.chunked(columns)) {
            Row(Modifier.fillMaxWidth()) {
                for (k in rowKeys) {
                    val isHex = k.length == 1 && k[0] in "0123456789ABCDEF"
                    val enabled = when (k) {
                        "↶" -> vm.undoCount > 0
                        "↷" -> vm.redoCount > 0
                        else -> true
                    }
                    val active = k == KEY_SEL && vm.selecting
                    val bgc = when {
                        active -> cs.tertiary
                        isHex -> cs.primaryContainer
                        else -> cs.secondaryContainer
                    }
                    val fgc = when {
                        active -> cs.onTertiary
                        isHex -> cs.onPrimaryContainer
                        else -> cs.onSecondaryContainer
                    }
                    Surface(
                        onClick = { press(vm, k, onWriteText) },
                        enabled = enabled,
                        shape = RoundedCornerShape(8.dp),
                        color = bgc,
                        contentColor = fgc,
                        modifier = Modifier.weight(1f).height(46.dp).padding(2.dp),
                    ) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                k,
                                fontSize = if (k.length == 1) 19.sp else 12.sp,
                                fontWeight = if (isHex) FontWeight.Bold else FontWeight.Normal,
                                color = if (enabled) fgc else fgc.copy(alpha = 0.35f),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun press(vm: EditorViewModel, k: String, onWriteText: () -> Unit) {
    when (k) {
        "◀" -> vm.moveCursor(-1)
        "▶" -> vm.moveCursor(1)
        "▲" -> vm.moveCursor(-vm.bytesPerRow)
        "▼" -> vm.moveCursor(vm.bytesPerRow)
        "↶" -> vm.undo()
        "↷" -> vm.redo()
        KEY_TEXT -> onWriteText()
        KEY_SEL -> vm.toggleSelect()
        else -> vm.hexKey(k.toInt(16))
    }
}
