package ru.apokali4.konspekt

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.GlasmioBackdropHost
import io.github.neoruaa.glasmio.glass.GlassSurface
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
    var importMessage by remember { mutableStateOf("Библиотека хранится локально на устройстве") }
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("konspekt_settings", android.content.Context.MODE_PRIVATE) }
    var darkTheme by remember { mutableStateOf(preferences.getBoolean("dark_theme", false)) }
    BackHandler(enabled = page == Page.STUDY) { selected = null; page = Page.COURSES }

    val importFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { store.importStudyFile(uri); materials = store.all() }
                .onSuccess { importMessage = "Файл добавлен в библиотеку. Материалов: $it" }
                .onFailure { importMessage = it.message ?: "Не удалось добавить файл" }
        }
    }

    GlasmioTheme(isDark = darkTheme) {
        val colors = GlasmioTheme.colors
        GlasmioBackdropHost(
            modifier = Modifier.fillMaxSize(),
            sampledContent = {
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(
                        colors.groupedBackground,
                        androidx.compose.ui.graphics.Color(0xFFE9E2F5).copy(alpha = 0.72f),
                        androidx.compose.ui.graphics.Color(0xFFE1F0EA).copy(alpha = 0.60f),
                        colors.groupedBackground
                    ))))
                    Box(Modifier.offset(x = (-90).dp, y = 110.dp).size(250.dp)
                        .background(Brush.radialGradient(listOf(androidx.compose.ui.graphics.Color(0xFFB7A2E8).copy(alpha = 0.48f), androidx.compose.ui.graphics.Color.Transparent))))
                    Box(Modifier.offset(x = 210.dp, y = 380.dp).size(280.dp)
                        .background(Brush.radialGradient(listOf(androidx.compose.ui.graphics.Color(0xFF8FD6C5).copy(alpha = 0.40f), androidx.compose.ui.graphics.Color.Transparent))))
                    Box(Modifier.offset(x = 40.dp, y = 760.dp).size(260.dp)
                        .background(Brush.radialGradient(listOf(androidx.compose.ui.graphics.Color(0xFFF1C6A7).copy(alpha = 0.34f), androidx.compose.ui.graphics.Color.Transparent))))
                }
            },
            overlayContent = {
                Scaffold(
                    containerColor = androidx.compose.ui.graphics.Color.Transparent,
                    bottomBar = {
                        if (page != Page.STUDY) {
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
                    }
                ) { insets ->
                    Column(Modifier.fillMaxSize().padding(insets).padding(horizontal = 18.dp)) {
                        if (page != Page.STUDY) {
                            Spacer(Modifier.height(12.dp))
                            Text("КОНСПЕКТ", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
                        }
                        when (page) {
                            Page.HOME -> HomeScreen(materials, onOpen = { selected = it; page = Page.STUDY })
                            Page.COURSES -> CoursesScreen(materials, onOpen = { selected = it; page = Page.STUDY })
                            Page.STUDY -> StudyScreen(
                                material = selected ?: materials.firstOrNull(),
                                onBack = { selected = null; page = Page.COURSES },
                            )
                            Page.SETTINGS -> SettingsScreen(
                                message = importMessage,
                                onAddFile = { importFile.launch(arrayOf("*/*")) },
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
    LazyColumn(contentPadding = PaddingValues(top = 28.dp, bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item {
            Text("Твоя учебная библиотека", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("Все материалы и конспекты в одном месте.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item { Text("Мои материалы", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold) }
        items(materials, key = { it.id }) { MaterialTile(it, onOpen) }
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
    GlassSurface(modifier = Modifier.fillMaxWidth()) {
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
        GlassSurface(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp)) {
                Text(material.title, style = MaterialTheme.typography.titleMedium)
                Text("${material.questions.size} вопросов · ${material.practice.size} заданий · ${material.glossary.size} терминов", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        GlasmioButton(onClick = { onOpen(material) }, modifier = Modifier.fillMaxWidth()) { Text("Открыть материал") }
    }
}

@Composable
private fun StudyScreen(material: Material?, onBack: () -> Unit) {
    if (material == null) { EmptyLibrary(); return }
    var kind by remember(material.id) { mutableStateOf("Конспект") }
    var search by remember(material.id) { mutableStateOf("") }
    val entries = when (kind) { "Практика" -> material.practice; else -> material.questions }
    val glossary = material.glossary.entries.filter {
        search.isBlank() || it.key.contains(search, true) || it.value.contains(search, true)
    }.sortedBy { it.key.lowercase() }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                GlasmioButton(onClick = onBack) { Text("‹") }
                Spacer(Modifier.width(12.dp))
                Text(material.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            }
        }
        item {
            GlasmioSegmentedControl(
                items = listOf("Конспект" to "Конспект", "Практика" to "Практика", "Словарь" to "Словарь"),
                selected = kind, onSelected = { kind = it; search = "" },
                modifier = Modifier.fillMaxWidth(), height = 48.dp
            )
        }
        when (kind) {
            "Словарь" -> {
                item {
                    OutlinedTextField(
                        value = search, onValueChange = { search = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Поиск термина") },
                        singleLine = true
                    )
                }
                item { Text("${glossary.size} терминов", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (glossary.isEmpty()) item {
                    GlassSurface(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(18.dp)) {
                            Text("Словарь не найден", style = MaterialTheme.typography.titleMedium)
                            Text("Встроенный словарь будет восстановлен из исходного учебного материала.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                items(glossary, key = { it.key }) { (term, definition) ->
                    GlassSurface(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(term, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                            Text(definition, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            "Практика" -> {
                item { Text("${entries.size} практических заданий", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(entries, key = { it.id }) { task ->
                    GlassSurface(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Задание ${task.number}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            Text(task.question, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Medium)
                            HorizontalDivider()
                            Text("Разбор и ответ", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(task.answer, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            else -> {
                item { Text(if (entries.isEmpty()) "Материал" else "${entries.size} вопросов · полный конспект", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (entries.isEmpty() && material.sourceText.isNotBlank()) {
                    item {
                        GlassSurface(modifier = Modifier.fillMaxWidth()) {
                            Text(material.sourceText, modifier = Modifier.fillMaxWidth().padding(18.dp), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
                items(entries, key = { it.id }) { question ->
                    GlassSurface(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("ВОПРОС ${question.number}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                            if (question.illustration.isNotBlank()) QuestionIllustration(question.illustration)
                            Text(question.question, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f))
                            Text("ОТВЕТ И ОБЪЯСНЕНИЕ", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            Text(
                                question.answer + if (question.recipe.isNotBlank()) "\n\nЛатинский рецепт: ${question.recipe}" else "",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuestionIllustration(assetName: String) {
    val context = LocalContext.current
    val image = remember(assetName) {
        runCatching {
            context.assets.open("servier-assets/$assetName").use { stream ->
                BitmapFactory.decodeStream(stream)?.asImageBitmap()
            }
        }.getOrNull()
    }
    if (image != null) {
        Image(
            bitmap = image,
            contentDescription = "Иллюстрация к вопросу",
            modifier = Modifier.fillMaxWidth().heightIn(max = 190.dp),
            contentScale = ContentScale.Fit
        )
    }
}

@Composable
private fun SettingsScreen(message: String, onAddFile: () -> Unit) {
    LazyColumn(contentPadding = PaddingValues(top = 22.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Text("Настройки", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface) }
        item { Text("Оформление следует системной теме Android.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item { Text("Библиотека материалов", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold) }
        item { Text("Добавляй конспекты, тесты и учебные файлы. Каждый файл появится отдельным материалом в библиотеке.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item { GlasmioButton(onClick = onAddFile, modifier = Modifier.fillMaxWidth()) { Text("＋  Добавить файл") } }
        item { Text("Поддерживаются TXT, Markdown, CSV, HTML, JSON и XML. Файлы хранятся локально на устройстве.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item { Text(message, color = MaterialTheme.colorScheme.onSurface) }
    }
}

@Composable
private fun EmptyLibrary() {
    GlassSurface(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Библиотека пока пуста", style = MaterialTheme.typography.titleMedium)
            Text("Встроенные учебные материалы появятся здесь автоматически.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
