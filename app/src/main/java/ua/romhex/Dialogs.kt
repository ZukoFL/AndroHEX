package ua.romhex

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val hexKeyboard = KeyboardOptions(
    capitalization = KeyboardCapitalization.Characters,
    keyboardType = KeyboardType.Ascii,
)

@Composable
private fun Hint(text: String) {
    Text(text, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ErrorText(text: String?) {
    if (text != null) Text(text, fontSize = 12.sp, color = MaterialTheme.colorScheme.error)
}

@Composable
fun GoToDialog(vm: EditorViewModel, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Перейти до адреси") },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it; error = null },
                    singleLine = true,
                    label = { Text("Адреса (hex)") },
                    placeholder = { Text("напр. 1A3F0 або +200") },
                    isError = error != null,
                    keyboardOptions = hexKeyboard,
                    modifier = Modifier.fillMaxWidth(),
                )
                ErrorText(error)
                Spacer(Modifier.height(6.dp))
                Hint("«+» або «-» перед числом — перехід відносно курсора (зараз 0x${vm.cursor.hexOffset()}). Кінець файлу: 0x${(vm.data.size - 1).coerceAtLeast(0).hexOffset()}.")
                Row {
                    TextButton(onClick = { vm.goTo(0); onDismiss() }) { Text("На початок") }
                    TextButton(onClick = { vm.goTo(vm.data.size - 1); onDismiss() }) { Text("В кінець") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val o = parseOffset(text, vm.cursor)
                if (o == null || o >= vm.data.size) error = "Такої адреси у файлі немає"
                else { vm.goTo(o); onDismiss() }
            }) { Text("Перейти") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Скасувати") } },
    )
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun SearchDialog(vm: EditorViewModel, onDismiss: () -> Unit) {
    var mode by remember { mutableIntStateOf(vm.searchMode) }
    var query by remember { mutableStateOf(vm.searchQuery) }
    var error by remember { mutableStateOf<String?>(null) }
    var rel by remember { mutableStateOf<List<Search.RelResult>?>(null) }
    var strideText by remember { mutableStateOf((vm.relStride - 1).toString()) }
    var allUpTo by remember { mutableStateOf(vm.relAllUpTo) }

    fun runFind(forward: Boolean) {
        vm.searchMode = mode
        vm.searchQuery = query
        val pat: IntArray? = if (mode == 0) {
            parseHexPattern(query)
        } else {
            vm.encodeText(query)?.map { it.toInt() and 0xFF }?.toIntArray()
        }
        if (pat == null || pat.isEmpty()) {
            error = if (mode == 0) "Не схоже на hex. Приклад: 48 45 ?? 4F" else "Деяких символів немає в таблиці"
            return
        }
        vm.usePattern(pat)
        if (vm.findAgain(forward)) onDismiss() else error = "Нічого не знайдено"
    }

    fun runRelative() {
        val w = query.trim()
        if (w.count { it in 'A'..'Z' || it in 'a'..'z' } < 3) {
            error = "Потрібно щонайменше 3 латинські літери"
            return
        }
        val gap = strideText.trim().toIntOrNull()
        if (gap == null || gap !in 0..63) {
            error = "Інтервал — число від 0 до 63"
            return
        }
        val stride = gap + 1
        vm.searchMode = mode
        vm.searchQuery = query
        vm.relStride = stride
        vm.relAllUpTo = allUpTo
        val strides = if (allUpTo) 1..stride else stride..stride
        val out = ArrayList<Search.RelResult>()
        for (st in strides) {
            if (out.size >= 300) break
            out.addAll(Search.relative(vm.data, w, st, 300 - out.size))
        }
        rel = out
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Пошук") },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("Hex", "Текст", "Відносний").forEachIndexed { i, label ->
                        FilterChip(
                            selected = mode == i,
                            onClick = { mode = i; error = null; rel = null },
                            label = { Text(label) },
                        )
                    }
                }
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it; error = null },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(when (mode) { 0 -> "Байти"; 1 -> "Текст"; else -> "Слово з гри" }) },
                    isError = error != null,
                    keyboardOptions = if (mode == 0) hexKeyboard else KeyboardOptions.Default,
                )
                ErrorText(error)
                Spacer(Modifier.height(6.dp))
                Hint(
                    when (mode) {
                        0 -> "Байти через пробіл або разом: 48 45 52 4F. «??» означає будь-який байт."
                        1 -> "Шукає текст через завантажену таблицю (або ASCII, якщо таблиці немає). Байт можна вписати так: <FF>."
                        else -> "Впиши слово, яке бачиш у грі, наприклад HERO або Potion. Пошук знайде місця, де байти йдуть з тими самими відстанями, що й літери, навіть якщо кодування невідоме."
                    }
                )
                if (mode == 2) {
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = strideText,
                            onValueChange = { v -> strideText = v.filter { it.isDigit() }.take(2); error = null },
                            singleLine = true,
                            label = { Text("Інтервал") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.width(110.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Row(
                            Modifier.clickable { allUpTo = !allUpTo },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = allUpTo, onCheckedChange = { allUpTo = it })
                            Text("усі від 0 до цього", fontSize = 13.sp)
                        }
                    }
                    Hint("Інтервал — скільки байтів між літерами. 0 — літери підряд, 1 — через один байт (часто так у 16-бітному тексті), 2 — через два байти і т.д.")
                }
                val list = rel
                if (mode == 2 && list != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        if (list.isEmpty()) "Нічого не знайдено. Спробуй інше слово, довше або без пробілів."
                        else "Знайдено: ${list.size}${if (list.size >= 300) "+" else ""}. «Таблиця» — і редактор почне показувати текст гри.",
                        fontSize = 13.sp,
                    )
                    LazyColumn(Modifier.heightIn(max = 260.dp)) {
                        items(list) { r ->
                            val preview = remember(r) { Search.preview(vm.data, r) }
                            Column(Modifier.padding(vertical = 2.dp)) {
                                Text(
                                    "0x${r.offset.hexOffset()}" + (if (r.stride > 1) " інт.${r.stride - 1}" else "") + "  $preview",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                )
                                Row {
                                    TextButton(onClick = { vm.useRelativeResults(list, r); onDismiss() }) { Text("Перейти") }
                                    TextButton(onClick = { vm.useTable(Search.tableFrom(r)) }) { Text("Таблиця") }
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (mode == 2) {
                TextButton(onClick = { runRelative() }) { Text("Шукати") }
            } else {
                Row {
                    TextButton(onClick = { runFind(false) }) { Text("◀ Назад") }
                    TextButton(onClick = { runFind(true) }) { Text("Далі ▶") }
                }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Закрити") } },
    )
}

@Composable
fun WriteTextDialog(vm: EditorViewModel, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf("") }
    val bytes = remember(text, vm.table) { if (text.isEmpty()) null else vm.encodeText(text) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Записати текст") },
        text = {
            Column {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Текст") },
                )
                Spacer(Modifier.height(6.dp))
                if (text.isNotEmpty()) {
                    if (bytes == null) {
                        ErrorText("Деяких символів немає в ${if (vm.table != null) "таблиці" else "ASCII"}.")
                    } else {
                        Text(
                            "Байти (${bytes.size}): ${bytes.toHexString().take(150)}",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.sp,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                }
                Hint(
                    "Текст запишеться поверх байтів, починаючи з 0x${vm.cursor.hexOffset()}. Розмір файлу не зміниться. " +
                        "Кодування: ${vm.table?.name ?: "ASCII (таблицю не завантажено)"}. " +
                        "Байт, якого немає в таблиці, можна вписати так: <FF>."
                )
            }
        },
        confirmButton = {
            TextButton(enabled = bytes != null, onClick = {
                val b = bytes ?: return@TextButton
                val start = vm.cursor
                val n = vm.writeBytes(start, b)
                vm.placeCursor(start + n)
                vm.say("Записано $n байт")
                onDismiss()
            }) { Text("Записати") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Скасувати") } },
    )
}

@Composable
fun BookmarksDialog(vm: EditorViewModel, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Закладки") },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        label = { Text("Назва для 0x${vm.cursor.hexOffset()}") },
                    )
                    TextButton(onClick = { vm.addBookmark(name); name = "" }) { Text("Додати") }
                }
                if (vm.bookmarks.isEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Hint("Поки порожньо. Закладки зберігаються окремо для кожного файлу.")
                }
                LazyColumn(Modifier.heightIn(max = 300.dp)) {
                    items(vm.bookmarks.toList()) { b ->
                        Row(
                            Modifier.fillMaxWidth().clickable { vm.goTo(b.offset); onDismiss() }.padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(b.name)
                                Text("0x${b.offset.hexOffset()}", fontFamily = FontFamily.Monospace, fontSize = 12.sp)
                            }
                            IconButton(onClick = { vm.removeBookmark(b) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Видалити")
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Готово") } },
    )
}

@Composable
fun InfoDialog(vm: EditorViewModel, onDismiss: () -> Unit) {
    val info = remember(vm.version, vm.fileName) { RomTools.info(vm.data, vm.fileName ?: "") }
    val cs = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Інформація про ROM") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (l in info.lines) {
                    Text(l, fontSize = 14.sp)
                    Spacer(Modifier.height(4.dp))
                }
                when (info.checksumOk) {
                    true -> Text("✓ Контрольна сума правильна", color = cs.primary)
                    false -> Text("✗ Контрольна сума неправильна — натисни «Виправити»", color = cs.error)
                    null -> {}
                }
            }
        },
        confirmButton = {
            if (info.fixes.isNotEmpty()) {
                TextButton(onClick = {
                    vm.applyChanges(info.fixes)
                    vm.say("Контрольну суму виправлено. Не забудь зберегти файл.")
                    onDismiss()
                }) { Text("Виправити") }
            } else {
                TextButton(onClick = onDismiss) { Text("OK") }
            }
        },
        dismissButton = if (info.fixes.isNotEmpty()) {
            { TextButton(onClick = onDismiss) { Text("Закрити") } }
        } else null,
    )
}

@Composable
fun MessageDialog(
    title: String,
    text: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismiss: String? = "Скасувати",
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { Text(text) } },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm) } },
        dismissButton = if (dismiss != null) {
            { TextButton(onClick = onDismiss) { Text(dismiss) } }
        } else null,
    )
}

const val HELP_TEXT = """Як користуватися:

• Торкнись байта — курсор стане на нього.
• Кнопки 0–F змінюють байт під курсором: перша цифра — ліва половина, друга — права, після чого курсор іде далі.
• ◀ ▶ ▲ ▼ — рух курсора. ↶ ↷ — скасувати / повторити.
• «Текст» — записати слово поверх байтів (через таблицю, якщо вона завантажена).
• «Виділ.» — натисни, торкнись іншого байта (кінець шматка) і натисни «Виділ.» ще раз: виділення закріпиться і лишиться підсвіченим, навіть коли гортаєш далі. Зняти його або повернутися до нього — у меню.
• Смужка праворуч — швидка прокрутка по всьому файлу.
• Справа від hex-стовпців — ті самі байти у вигляді тексту.

Таблиця (.tbl) пояснює редактору, яка літера яким байтом записана в грі. Немає таблиці? Скористайся «Пошук → Відносний» (relative search): впиши слово з гри, і редактор сам складе таблицю. Поле «Інтервал» — скільки байтів між літерами: 0 — підряд, 1 — через один байт і т.д.

Порівняння: відкрий два файли, у меню «Порівняти з…». Відмінності підсвітяться помаранчевим, «різн. ◀ ▶» унизу — стрибати між ними, «там: XX» — байт у другому файлі.

Можна відкрити до 8 файлів одночасно: вони з'являються вкладками під заголовком. «+» — відкрити ще, «×» — закрити, червона крапка — є незбережені зміни.

Зміни потрапляють у файл тільки після «Зберегти». Порада: працюй з копією ROM."""


@Composable
fun ChooseCompareDialog(vm: EditorViewModel, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Порівняти з…") },
        text = {
            Column {
                Hint("«${vm.fileName}» порівнюється побайтово з вибраним файлом. Відмінності підсвітяться помаранчевим.")
                Spacer(Modifier.height(8.dp))
                for (i in vm.tabs.indices) {
                    if (i == vm.activeTab) continue
                    Text(
                        vm.tabName(i),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { vm.startCompare(i); onDismiss() }
                            .padding(vertical = 12.dp),
                    )
                    HorizontalDivider()
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Скасувати") } },
    )
}

@Composable
fun DiffListDialog(vm: EditorViewModel, onDismiss: () -> Unit) {
    val r = vm.compareResult
    val other = vm.otherData()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Відмінності") },
        text = {
            Column {
                Text("З файлом: ${vm.compareName ?: "—"}", fontSize = 13.sp)
                if (r == null || other == null) {
                    Hint("Рахую…")
                } else {
                    Text(
                        if (r.diffBytes == 0L) "Файли однакові."
                        else "${r.blocks.size}${if (r.truncated) "+" else ""} місць, ${r.diffBytes} байт",
                        fontSize = 13.sp,
                    )
                    if (r.sizeA != r.sizeB) {
                        Hint("Розміри різні: цей ${r.sizeA} б, інший ${r.sizeB} б.")
                    }
                    Spacer(Modifier.height(6.dp))
                    LazyColumn(Modifier.heightIn(max = 340.dp)) {
                        items(r.blocks) { b ->
                            val len = b.last - b.first + 1
                            val n = minOf(len, 4)
                            val mine = (0 until n).joinToString(" ") {
                                val k = b.first + it
                                if (k < vm.data.size) (vm.data[k].toInt() and 0xFF).hex2() else "--"
                            }
                            val theirs = (0 until n).joinToString(" ") {
                                val k = b.first + it
                                if (k < other.size) (other[k].toInt() and 0xFF).hex2() else "--"
                            }
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { vm.goTo(b.first, len); onDismiss() }
                                    .padding(vertical = 6.dp),
                            ) {
                                Text("0x${b.first.hexOffset()}  ($len б)", fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                                Text(
                                    "$mine${if (len > 4) " …" else ""}  →  $theirs${if (len > 4) " …" else ""}",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            HorizontalDivider()
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Закрити") } },
        dismissButton = { TextButton(onClick = { vm.refreshCompare() }) { Text("Оновити") } },
    )
}
