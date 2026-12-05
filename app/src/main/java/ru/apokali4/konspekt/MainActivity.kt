package ru.apokali4.konspekt

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.GlasmioBackdropHost
import io.github.neoruaa.glasmio.glass.GlassSurface
import io.github.neoruaa.glasmio.core.NavigationGlassMaterial
import io.github.neoruaa.glasmio.ui.GlasmioButton
import io.github.neoruaa.glasmio.ui.GlasmioGroupedList
import io.github.neoruaa.glasmio.ui.GlasmioListRow
import io.github.neoruaa.glasmio.ui.GlasmioSegmentedControl
import ru.apokali4.konspekt.data.LibraryStore
import ru.apokali4.konspekt.data.Material
import ru.apokali4.konspekt.data.StudyEntry

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = LibraryStore(this)
        setContent { KonspektApp(store) }
    }
}

private enum class Page(val key: String, val title: String) {
    HOME("home", "Главная"), COURSES("courses", "Курсы"), STUDY("study", "Обучение"), SETTINGS("settings", "Настройки")
}

@Composable
private fun KonspektApp(store: LibraryStore) {
    var page by remember { mutableStateOf(Page.HOME) }
    var materials by remember { mutableStateOf(store.all()) }
    var selected by remember { mutableStateOf<Material?>(null) }
    var entryIndex by remember { mutableIntStateOf(0) }
    var answerVisible by remember { mutableStateOf(false) }
    var importMessage by remember { mutableStateOf("Библиотека хранится локально на устройстве") }

    val importDb = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { store.importDatabase(uri); materials = store.all() }
                .onSuccess { importMessage = "Импортировано материалов: $it" }
                .onFailure { importMessage = it.message ?: "Ошибка импорта базы" }
        }
    }

    val importStudyApk = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { store.importStudyApk(uri) }
                .onSuccess { count ->
                    materials = store.all()
                    importMessage = "Импортировано вопросов: $count"
                }
                .onFailure { importMessage = it.message ?: "Ошибка импорта учебного APK" }
        }
    }
    GlasmioTheme {
        val colors = GlasmioTheme.colors
        GlasmioBackdropHost(
            modifier = Modifier.fillMaxSize(),
            sampledContent = {
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(colors.groupedBackground, colors.accent.copy(alpha = 0.10f), colors.groupedBackground))))
            },
            overlayContent = {
                Scaffold(
                    containerColor = androidx.compose.ui.graphics.Color.Transparent,
                    bottomBar = {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp)) {
                            GlasmioSegmentedControl(
                                items = Page.entries.map { it.key to it.title },
                                selected = page.key,
                                onSelected = { key -> page = Page.entries.first { it.key == key } },
                                modifier = Modifier.fillMaxWidth(),
                                height = 58.dp,
                            )
                        }
                    }
                ) { insets ->
                    Column(Modifier.fillMaxSize().padding(insets).padding(horizontal = 18.dp)) {
                        Spacer(Modifier.height(18.dp))
                        Text("КОНСПЕКТ", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                        when (page) {
                            Page.HOME -> HomeScreen(materials, onOpen = { selected = it; page = Page.STUDY })
                            Page.COURSES -> CoursesScreen(materials, onOpen = { selected = it; page = Page.STUDY })
                            Page.STUDY -> StudyScreen(
                                material = selected ?: materials.firstOrNull(),
                                index = entryIndex,
                                answerVisible = answerVisible,
                                onReveal = { answerVisible = !answerVisible },
                                onNext = { entryIndex++; answerVisible = false },
                                onBack = { selected = null; page = Page.COURSES },
                                onSave = { material, mode, total, correct -> store.saveSession(material.id, mode, total, correct) },
                            )
                            Page.SETTINGS -> SettingsScreen(
                                message = importMessage,
                                onImportStudyApk = { importStudyApk.launch(arrayOf("application/vnd.android.package-archive", "application/octet-stream", "*/*")) },
                                onImportDb = { importDb.launch(arrayOf("application/octet-stream", "application/x-sqlite3", "*/*")) },
                            )
                        }
                    }
                }
            }
        )
    }
}

@Composable
private fun HomeScreen(materials: List<Material>, onOpen: (Material) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(top = 22.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item {
            Text("Твоя учебная библиотека", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("Материалы, повторение и прогресс в одном месте.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item { SummaryPanel(materials.size) }
        item { Text("Продолжить обучение", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold) }
        items(materials.take(3), key = { it.id }) { MaterialTile(it, onOpen) }
        if (materials.isEmpty()) item { EmptyLibrary() }
    }
}

@Composable
private fun CoursesScreen(materials: List<Material>, onOpen: (Material) -> Unit) {
    val courses = materials.groupBy { it.course }
    LazyColumn(contentPadding = PaddingValues(top = 22.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Мои курсы", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold) }
        item { Text("Материалы сгруппированы по учебным курсам.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        courses.forEach { (course, items) ->
            item(key = course) {
                GlasmioGroupedList {
                    GlasmioListRow(course, subtitle = "${items.size} материал(ов)", showTopSeparator = false)
                }
            }
            items(items, key = { it.id }) { MaterialTile(it, onOpen) }
        }
        if (materials.isEmpty()) item { EmptyLibrary() }
    }
}

@Composable
private fun SummaryPanel(count: Int) {
    GlassSurface(modifier = Modifier.fillMaxWidth(), material = NavigationGlassMaterial.RegularMedium) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 8.dp)) {
            Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                Text("Учебные материалы", style = MaterialTheme.typography.titleMedium)
                Text(count.toString(), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider()
            Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                Text("Режимы", style = MaterialTheme.typography.titleMedium)
                Text("Карточки · Экзамен · Практика", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider()
            Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                Text("Хранение", style = MaterialTheme.typography.titleMedium)
                Text("Локальная база SQLite", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun MaterialTile(material: Material, onOpen: (Material) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GlassSurface(modifier = Modifier.fillMaxWidth(), material = NavigationGlassMaterial.RegularMedium) {
            Column(Modifier.padding(18.dp)) {
                Text(material.title, style = MaterialTheme.typography.titleMedium)
                Text("${material.questions.size} вопросов · ${material.practice.size} заданий · ${material.glossary.size} терминов", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        GlasmioButton(onClick = { onOpen(material) }, modifier = Modifier.fillMaxWidth()) { Text("Открыть материал") }
    }
}

@Composable
private fun StudyScreen(
    material: Material?, index: Int, answerVisible: Boolean,
    onReveal: () -> Unit, onNext: () -> Unit, onBack: () -> Unit,
    onSave: (Material, String, Int, Int) -> Unit,
) {
    if (material == null) {
        EmptyLibrary()
        return
    }
    var kind by remember(material.id) { mutableStateOf("Конспект") }
    val entries = when (kind) {
        "Практика" -> material.practice
        else -> material.questions
    }
    val entry = entries.getOrNull(index.coerceAtMost((entries.size - 1).coerceAtLeast(0)))
    Column(Modifier.fillMaxSize().padding(top = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        GlasmioButton(onClick = onBack) { Text("← Курсы") }
        Text(material.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        GlasmioSegmentedControl(
            items = listOf("Конспект" to "Конспект", "Практика" to "Практика", "Словарь" to "Словарь"),
            selected = kind, onSelected = { kind = it }, modifier = Modifier.fillMaxWidth(), height = 46.dp,
        )
        if (kind == "Словарь") {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(material.glossary.entries.toList()) { (term, definition) ->
                    GlasmioGroupedList { GlasmioListRow(term, subtitle = definition, showTopSeparator = false) }
                }
            }
        } else if (entry == null) {
            Text("В этом разделе пока нет записей.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
            Text("${index + 1} / ${entries.size}", color = MaterialTheme.colorScheme.secondary)
            GlasmioGroupedList {
                GlasmioListRow("Вопрос", subtitle = entry.question, showTopSeparator = false)
                if (answerVisible) GlasmioListRow("Ответ", subtitle = entry.answer + if (entry.recipe.isNotBlank()) "\n\nЛатинский рецепт: ${entry.recipe}" else "")
            }
            GlasmioButton(onClick = onReveal, modifier = Modifier.fillMaxWidth()) { Text(if (answerVisible) "Скрыть ответ" else "Показать ответ") }
            GlasmioButton(onClick = {
                if (index + 1 >= entries.size) onSave(material, kind, entries.size, 0)
                onNext()
            }, modifier = Modifier.fillMaxWidth()) { Text("Следующая карточка") }
        }
    }
}

@Composable
private fun SettingsScreen(message: String, onImportStudyApk: () -> Unit, onImportDb: () -> Unit) {
    LazyColumn(contentPadding = PaddingValues(top = 22.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Text("Настройки", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold) }
        item { Text("Оформление следует системной теме Android.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item { Text("Данные и библиотека", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold) }
        item { GlasmioButton(onClick = onImportStudyApk, modifier = Modifier.fillMaxWidth()) { Text("Импортировать учебный APK") } }
        item { GlasmioButton(onClick = onImportDb, modifier = Modifier.fillMaxWidth()) { Text("Перенести базу из старой версии") } }
        item { Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item { Text("Данные остаются на устройстве. Сервер, аккаунт и облачная синхронизация не требуются.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun EmptyLibrary() {
    GlassSurface(modifier = Modifier.fillMaxWidth(), material = NavigationGlassMaterial.RegularMedium) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Библиотека пока пуста", style = MaterialTheme.typography.titleMedium)
            Text("Импортируй базу из старой версии или добавь учебный файл.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
