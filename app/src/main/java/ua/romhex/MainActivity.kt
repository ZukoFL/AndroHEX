package ua.romhex

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.collectLatest

class MainActivity : ComponentActivity() {
    private val vm: EditorViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        setContent { AndroHEXTheme(vm.themeMode) { AndroHEXApp(vm) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(i: Intent?) {
        if (i != null && i.action == Intent.ACTION_VIEW) {
            val uri = i.data
            if (uri != null) vm.open(uri)
        }
    }
}

@Composable
fun AndroHEXTheme(mode: Int, content: @Composable () -> Unit) {
    val dark = when (mode) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            val ctl = WindowCompat.getInsetsController(window, view)
            ctl.isAppearanceLightStatusBars = !dark
            ctl.isAppearanceLightNavigationBars = !dark
        }
    }
    val ctx = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = scheme) {
        Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
            content()
        }
    }
}

private enum class Dlg { COMPARE_PICK, DIFF_LIST, GOTO, SEARCH, WRITE, BOOKMARKS, INFO, IPS_HELP, CONFIRM_OPEN, CONFIRM_EXIT, HELP }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AndroHEXApp(vm: EditorViewModel) {
    val ctx = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    var dialog by remember { mutableStateOf<Dlg?>(null) }
    var menu by remember { mutableStateOf(false) }

    val anyFile = arrayOf("*/*")
    val openRom = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.open(uri)
    }
    val saveAs = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) vm.save(uri)
    }
    val openTbl = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.loadTable(uri)
    }
    val saveTbl = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null) vm.saveTable(uri)
    }
    val saveIps = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) vm.writePendingIps(uri)
    }
    val pickClean = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.buildIps(uri) { saveIps.launch((vm.fileName ?: "patch").baseName() + ".ips") }
    }
    var pendingBytes by remember { mutableStateOf<ByteArray?>(null) }
    val saveBytes = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val b = pendingBytes
        if (uri != null && b != null) vm.saveBytesTo(uri, b)
        pendingBytes = null
    }
    val openIps = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.applyIps(uri)
    }

    fun tryOpen() {
        openRom.launch(anyFile)
    }

    LaunchedEffect(Unit) {
        vm.messages.collectLatest { snackbar.showSnackbar(it) }
    }

    var closeIndex by remember { mutableStateOf(-1) }
    fun requestClose(i: Int) {
        if (vm.isTabDirty(i)) closeIndex = i else vm.closeTab(i)
    }

    BackHandler(enabled = vm.anyDirty) { dialog = Dlg.CONFIRM_EXIT }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { AppIcon(Modifier.padding(start = 12.dp, end = 4.dp)) },
                title = {
                    Column {
                        Text(
                            vm.fileName ?: "AndroHEX",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (vm.hasFile) {
                            Text(
                                "${vm.data.size} байт" + if (vm.dirty) " • є незбережені зміни" else "",
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                            )
                        }
                    }
                },
                actions = {
                    if (vm.hasFile) {
                        IconButton(onClick = { dialog = Dlg.SEARCH }) {
                            Icon(Icons.Default.Search, contentDescription = "Пошук")
                        }
                        IconButton(onClick = { vm.save() }, enabled = vm.dirty) {
                            Icon(
                                painterResource(R.drawable.ic_save),
                                contentDescription = "Зберегти",
                                tint = if (vm.dirty) Color(0xFFE53935) else LocalContentColor.current,
                            )
                        }
                    }
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Меню")
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            val item: @Composable (String, () -> Unit) -> Unit = { label, action ->
                                DropdownMenuItem(text = { Text(label) }, onClick = { menu = false; action() })
                            }
                            item(if (vm.hasFile) "Відкрити ще файл…" else "Відкрити ROM…") { tryOpen() }
                            if (vm.hasFile) item("Закрити вкладку") { requestClose(vm.activeTab) }
                            if (vm.hasFile) {
                                item("Зберегти як…") { saveAs.launch(vm.fileName ?: "rom.bin") }
                                item("Перейти до адреси…") { dialog = Dlg.GOTO }
                                item("Закладки…") { dialog = Dlg.BOOKMARKS }
                                HorizontalDivider()
                                item("Завантажити таблицю (.tbl)…") { openTbl.launch(anyFile) }
                                if (vm.table != null) {
                                    item("Зберегти таблицю…") { saveTbl.launch((vm.fileName ?: "table").baseName() + ".tbl") }
                                    item("Вимкнути таблицю") { vm.clearTable() }
                                }
                                HorizontalDivider()
                                if (vm.pinned != null) {
                                    item("Перейти до виділення") { vm.goToSelection() }
                                    item("Зняти виділення") { vm.clearSelection() }
                                }
                                item("Копіювати як hex") { vm.copySelection(asText = false) }
                                item("Копіювати як текст") { vm.copySelection(asText = true) }
                                item("Вставити hex") { vm.pasteHex() }
                                item("Вставити текст") { vm.pasteText() }
                                item("Зберегти виділене у файл…") {
                                    pendingBytes = vm.selectionBytes()
                                    if (pendingBytes != null) saveBytes.launch(vm.selectionFileName())
                                }
                                HorizontalDivider()
                                if (vm.compareName == null) {
                                    if (vm.tabs.size >= 2) {
                                        item("Порівняти з…") {
                                            if (vm.tabs.size == 2) vm.startCompare(1 - vm.activeTab) else dialog = Dlg.COMPARE_PICK
                                        }
                                    } else {
                                        item("Порівняти з… (відкрий ще файл)") { tryOpen() }
                                    }
                                } else {
                                    item("Список відмінностей…") { vm.refreshCompare(); dialog = Dlg.DIFF_LIST }
                                    item("Завершити порівняння") { vm.stopCompare() }
                                }
                                item("Інформація / контрольна сума") { dialog = Dlg.INFO }
                                item("Створити IPS-патч…") { dialog = Dlg.IPS_HELP }
                                item("Застосувати IPS-патч…") { openIps.launch(anyFile) }
                                HorizontalDivider()
                                val mode = vm.bytesPerRowSetting
                                item((if (mode == 0) "✓ " else "    ") + "Байтів у рядку: авто") { vm.setBytesPerRowMode(0) }
                                item((if (mode == 8) "✓ " else "    ") + "Байтів у рядку: 8") { vm.setBytesPerRowMode(8) }
                                item((if (mode == 16) "✓ " else "    ") + "Байтів у рядку: 16") { vm.setBytesPerRowMode(16) }
                                HorizontalDivider()
                            }
                            val th = vm.themeMode
                            item((if (th == 0) "✓ " else "    ") + "Тема: як у системі") { vm.setTheme(0) }
                            item((if (th == 1) "✓ " else "    ") + "Тема: денна") { vm.setTheme(1) }
                            item((if (th == 2) "✓ " else "    ") + "Тема: нічна") { vm.setTheme(2) }
                            HorizontalDivider()
                            item("Як користуватися") { dialog = Dlg.HELP }
                        }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            if (vm.tabs.isNotEmpty()) {
                TabStrip(vm, onAdd = { tryOpen() }, onClose = { requestClose(it) })
            }
            if (!vm.hasFile) {
                Welcome(vm.loading, onOpen = { tryOpen() }, onHelp = { dialog = Dlg.HELP })
            } else {
                EditorScreen(vm, onWriteText = { dialog = Dlg.WRITE })
            }
        }
    }

    val close = { dialog = null }
    when (dialog) {
        Dlg.GOTO -> GoToDialog(vm, close)
        Dlg.COMPARE_PICK -> ChooseCompareDialog(vm, close)
        Dlg.DIFF_LIST -> DiffListDialog(vm, close)
        Dlg.SEARCH -> SearchDialog(vm, close)
        Dlg.WRITE -> WriteTextDialog(vm, close)
        Dlg.BOOKMARKS -> BookmarksDialog(vm, close)
        Dlg.INFO -> InfoDialog(vm, close)
        Dlg.IPS_HELP -> MessageDialog(
            title = "Створити IPS-патч",
            text = "IPS-патч — маленький файл, де записані тільки твої зміни. Ним діляться перекладами замість самого ROM.\n\n" +
                "Зараз вибери ОРИГІНАЛЬНИЙ (чистий, незмінений) ROM. Редактор порівняє його з тим, що відкрито зараз, і запропонує зберегти .ips.\n\n" +
                "Обмеження: IPS працює з файлами до 16 МБ. Деякі ігри GBA (32 МБ) не підійдуть.",
            confirm = "Вибрати оригінал",
            onConfirm = { dialog = null; pickClean.launch(anyFile) },
            onDismiss = close,
        )
        Dlg.CONFIRM_OPEN -> MessageDialog(
            title = "Незбережені зміни",
            text = "Якщо відкрити інший файл, зміни в цьому пропадуть.",
            confirm = "Відкрити інший",
            onConfirm = { dialog = null; openRom.launch(anyFile) },
            onDismiss = close,
        )
        Dlg.CONFIRM_EXIT -> MessageDialog(
            title = "Незбережені зміни",
            text = "У деяких вкладках є незбережені зміни (позначені червоною крапкою). Вийти без збереження?",
            confirm = "Вийти",
            onConfirm = { dialog = null; (ctx as? Activity)?.finish() },
            onDismiss = close,
        )
        Dlg.HELP -> MessageDialog(
            title = "AndroHEX",
            text = HELP_TEXT,
            confirm = "Зрозуміло",
            onConfirm = close,
            onDismiss = close,
            dismiss = null,
        )
        null -> {}
    }
    if (closeIndex >= 0) CloseTabDialog(vm, closeIndex) { closeIndex = -1 }
}

@Composable
private fun CloseTabDialog(vm: EditorViewModel, index: Int, onDone: () -> Unit) {
    MessageDialog(
        title = "Незбережені зміни",
        text = "У файлі «${vm.tabName(index)}» є незбережені зміни. Закрити вкладку без збереження?",
        confirm = "Закрити",
        onConfirm = { vm.closeTab(index); onDone() },
        onDismiss = onDone,
    )
}

/** Рядок вкладок: назва файлу, червона крапка — є незбережені зміни, × — закрити. */
@Composable
private fun TabStrip(vm: EditorViewModel, onAdd: () -> Unit, onClose: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .background(cs.surfaceContainer)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 4.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (i in vm.tabs.indices) {
            val active = i == vm.activeTab
            Surface(
                onClick = { vm.switchTab(i) },
                shape = RoundedCornerShape(8.dp),
                color = if (active) cs.primaryContainer else cs.surfaceVariant,
                contentColor = if (active) cs.onPrimaryContainer else cs.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 2.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 10.dp)) {
                    if (vm.isTabDirty(i)) {
                        Box(Modifier.size(7.dp).clip(RoundedCornerShape(50)).background(Color(0xFFE53935)))
                        Spacer(Modifier.width(5.dp))
                    }
                    Text(
                        vm.tabName(i),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.widthIn(max = 150.dp),
                    )
                    Box(
                        Modifier.size(32.dp).clickable { onClose(i) },
                        contentAlignment = Alignment.Center,
                    ) { Text("×", style = MaterialTheme.typography.titleMedium) }
                }
            }
        }
        Surface(
            onClick = onAdd,
            shape = RoundedCornerShape(8.dp),
            color = cs.surfaceVariant,
            modifier = Modifier.padding(horizontal = 2.dp).size(32.dp),
        ) {
            Box(contentAlignment = Alignment.Center) { Text("+", style = MaterialTheme.typography.titleMedium) }
        }
    }
}

/** Іконка програми (робот) у верхньому лівому куті. */
@Composable
private fun AppIcon(modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF0F4C5C)),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            painter = painterResource(R.drawable.ic_fg),
            contentDescription = "AndroHEX",
            modifier = Modifier.requiredSize(56.dp),
        )
    }
}

@Composable
private fun Welcome(loading: Boolean, onOpen: () -> Unit, onHelp: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("AndroHEX", style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(8.dp))
        Text("Хекс-редактор для ромхакінгу", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(4.dp))
        Text(
            "NES • SNES • Game Boy • GBC • GBA • Sega Genesis",
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        if (loading) {
            CircularProgressIndicator()
        } else {
            Button(onClick = onOpen) { Text("Відкрити ROM") }
        }
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onHelp) { Text("Як користуватися") }
    }
}
