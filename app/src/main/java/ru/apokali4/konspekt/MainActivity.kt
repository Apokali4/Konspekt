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
import kotlinx.coroutines.delay
import kotlin.random.Random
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
    var importMessage by remember { mutableStateOf("") }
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
                    Box(Modifier.fillMaxSize().background(Brush.linearGradient(
                        if (darkTheme) listOf(
                            androidx.compose.ui.graphics.Color(0xFF17191F),
                            androidx.compose.ui.graphics.Color(0xFF292632),
                            androidx.compose.ui.graphics.Color(0xFF1D302E),
                            androidx.compose.ui.graphics.Color(0xFF17191F)
                        ) else listOf(
                            colors.groupedBackground,
                            androidx.compose.ui.graphics.Color(0xFFE9E2F5).copy(alpha = 0.72f),
                            androidx.compose.ui.graphics.Color(0xFFE1F0EA).copy(alpha = 0.60f),
                            colors.groupedBackground
                        )
                    )))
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
                                darkTheme = darkTheme,
                                onDarkThemeChange = {
                                    darkTheme = it
                                    preferences.edit().putBoolean("dark_theme", it).apply()
                                },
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
                Text("Полный конспект · Тест из 4 вариантов · Словарь", color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    var expandedQuestion by remember(material.id) { mutableStateOf<String?>(null) }
    val entries = material.questions
    var quizIndex by remember(material.id) { mutableIntStateOf(0) }
    var quizSelected by remember(material.id) { mutableStateOf<String?>(null) }
    var quizCorrect by remember(material.id) { mutableIntStateOf(0) }
    var quizStarted by remember(material.id) { mutableStateOf(false) }
    var quizSeed by remember(material.id) { mutableIntStateOf(0) }
    var selectedQuizNumbers by remember(material.id) { mutableStateOf(entries.map { it.number }.toSet()) }
    val quiz = remember(material.id, entries, selectedQuizNumbers, quizSeed) {
        QuizGenerator.create(entries, selectedQuizNumbers, Random(quizSeed))
    }
    val glossary = material.glossary.entries.filter { search.isBlank() || it.key.contains(search, true) || it.value.contains(search, true) }.sortedBy { it.key.lowercase() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            GlasmioButton(onClick = onBack) { Text("‹  Назад") }
            Spacer(Modifier.width(12.dp))
            Text(material.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
        }
        GlasmioSegmentedControl(items = listOf("Конспект" to "Конспект", "Тест" to "Тест", "Словарь" to "Словарь"), selected = kind, onSelected = { kind = it; search = ""; expandedQuestion = null; quizIndex = 0; quizSelected = null; quizCorrect = 0; quizStarted = false }, modifier = Modifier.fillMaxWidth(), height = 46.dp)
        when (kind) {
            "Словарь" -> LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { OutlinedTextField(value = search, onValueChange = { search = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Поиск термина") }, singleLine = true) }
                item { Text("${glossary.size} терминов", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (glossary.isEmpty()) item { GlassSurface(Modifier.fillMaxWidth()) { Text("В этом материале пока нет словаря.", Modifier.padding(18.dp), color = MaterialTheme.colorScheme.onSurface) } }
                items(glossary, key = { it.key }) { (term, definition) ->
                    GlassSurface(Modifier.fillMaxWidth()) { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(term, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                        Text(definition, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                    } }
                }
            }
            "Тест" -> QuizScreen(
                allQuestions = entries,
                questions = quiz,
                selectedNumbers = selectedQuizNumbers,
                started = quizStarted,
                index = quizIndex,
                selected = quizSelected,
                correct = quizCorrect,
                onToggleQuestion = { number ->
                    selectedQuizNumbers = if (number in selectedQuizNumbers) selectedQuizNumbers - number else selectedQuizNumbers + number
                },
                onSelectAll = { selectedQuizNumbers = entries.map { it.number }.toSet() },
                onClearSelection = { selectedQuizNumbers = emptySet() },
                onStart = { quizSeed++; quizIndex = 0; quizSelected = null; quizCorrect = 0; quizStarted = true },
                onAnswer = { answer -> if (quizSelected == null) { quizSelected = answer; if (answer == quiz.getOrNull(quizIndex)?.correctAnswer) quizCorrect++ } },
                onNext = { if (quizIndex + 1 < quiz.size) { quizIndex++; quizSelected = null } else { quizIndex = quiz.size; quizSelected = null } },
                onRestart = { quizSeed++; quizIndex = 0; quizSelected = null; quizCorrect = 0 },
                onEditSelection = { quizStarted = false; quizIndex = 0; quizSelected = null; quizCorrect = 0 }
            )
            else -> LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { Text("${entries.size} вопросов · нажми на вопрос, чтобы раскрыть полный ответ", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(entries, key = { it.id }) { question ->
                    val expanded = expandedQuestion == question.id
                    GlassSurface(Modifier.fillMaxWidth()) { Column(Modifier.fillMaxWidth().clickable { expandedQuestion = if (expanded) null else question.id }.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            Text("Вопрос ${question.number}", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.weight(1f))
                            Text(if (expanded) "−" else "+", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                        }
                        Text(question.question, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                        if (question.illustration.isNotBlank()) QuestionIllustration(question.illustration)
                        if (expanded) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Text("Ответ и объяснение", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                            Text(question.answer + if (question.recipe.isNotBlank()) "\n\nЛатинский рецепт: ${question.recipe}" else "", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                        }
                    } }
                }
            }
        }
    }
}

@Composable
private fun QuizScreen(
    allQuestions: List<StudyEntry>,
    questions: List<QuizQuestion>,
    selectedNumbers: Set<String>,
    started: Boolean,
    index: Int,
    selected: String?,
    correct: Int,
    onToggleQuestion: (String) -> Unit,
    onSelectAll: () -> Unit,
    onClearSelection: () -> Unit,
    onStart: () -> Unit,
    onAnswer: (String) -> Unit,
    onNext: () -> Unit,
    onRestart: () -> Unit,
    onEditSelection: () -> Unit
) {
    if (!started) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                GlassSurface(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Настройка теста", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        Text("Выбери вопросы. В тест они попадут в случайном порядке.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text("Выбрано: ${selectedNumbers.size} из ${allQuestions.size}", fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            GlasmioButton(onClick = onSelectAll, modifier = Modifier.weight(1f)) { Text("Выбрать все") }
                            GlasmioButton(onClick = onClearSelection, modifier = Modifier.weight(1f)) { Text("Снять выбор") }
                        }
                    }
                }
            }
            items(allQuestions, key = { it.id }) { question ->
                GlassSurface(Modifier.fillMaxWidth().clickable { onToggleQuestion(question.number) }) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Checkbox(checked = question.number in selectedNumbers, onCheckedChange = { onToggleQuestion(question.number) })
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Вопрос ${question.number}", fontWeight = FontWeight.SemiBold)
                            Text(question.question, style = MaterialTheme.typography.bodyMedium, maxLines = 2, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
            item {
                GlasmioButton(onClick = { if (selectedNumbers.size >= 4) onStart() }, modifier = Modifier.fillMaxWidth()) {
                    Text("Начать тест · ${selectedNumbers.size}")
                }
                if (selectedNumbers.size < 4) Text("Для теста выбери минимум четыре вопроса.", color = MaterialTheme.colorScheme.error)
            }
        }
        return
    }

    if (questions.isEmpty()) {
        GlassSurface(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Не удалось собрать тест из выбранных вопросов.")
                GlasmioButton(onClick = onEditSelection, modifier = Modifier.fillMaxWidth()) { Text("Изменить выбор") }
            }
        }
        return
    }

    if (index >= questions.size) {
        GlassSurface(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Тест завершён", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("Правильных ответов: $correct из ${questions.size}", style = MaterialTheme.typography.titleLarge)
                Text("Вопросы были перемешаны случайным образом.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                GlasmioButton(onClick = onRestart, modifier = Modifier.fillMaxWidth()) { Text("Перемешать и повторить") }
                GlasmioButton(onClick = onEditSelection, modifier = Modifier.fillMaxWidth()) { Text("Изменить список вопросов") }
            }
        }
        return
    }

    LaunchedEffect(selected, index) {
        if (selected != null) {
            delay(700)
            onNext()
        }
    }

    val item = questions[index]
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 12.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("Вопрос ${index + 1} из ${questions.size}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                Text("Верно: $correct", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            }
        }
        item {
            GlassSurface(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text(item.source.question, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    item.options.forEachIndexed { optionIndex, option ->
                        val isCorrect = option == item.correctAnswer
                        val isSelected = selected == option
                        GlassSurface(Modifier.fillMaxWidth().clickable(enabled = selected == null) { onAnswer(option) }) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 9.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                Text(listOf("А", "Б", "В", "Г")[optionIndex], fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                Text(option, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                        if (selected != null && isCorrect) Text("✓ Правильный ответ", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        else if (selected != null && isSelected && !isCorrect) Text("✕ Неверно", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                    if (selected != null) Text("Следующий вопрос…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
private fun SettingsScreen(message: String, darkTheme: Boolean, onDarkThemeChange: (Boolean) -> Unit, onAddFile: () -> Unit) {
    LazyColumn(contentPadding = PaddingValues(top = 22.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Text("Настройки", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface) }
        item { Text("Оформление", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold) }
        item {
            GlassSurface(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("Тёмная тема", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                        Text("Тёмное стекло и светлый текст", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = darkTheme, onCheckedChange = onDarkThemeChange)
                }
            }
        }
        item { Text("Библиотека материалов", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold) }
        item { Text("Добавляй конспекты и учебные материалы. Каждый файл появится отдельной карточкой в библиотеке.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item { GlasmioButton(onClick = onAddFile, modifier = Modifier.fillMaxWidth()) { Text("＋  Добавить файл") } }
        if (message.isNotBlank()) item { Text(message, color = MaterialTheme.colorScheme.onSurface) }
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
