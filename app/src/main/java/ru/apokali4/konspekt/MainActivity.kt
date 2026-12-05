package ru.apokali4.konspekt

import android.os.Bundle
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.graphics.BitmapFactory
import android.util.LruCache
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.random.Random
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.GlassAppearance
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.neoruaa.glasmio.core.glasmioColorScheme
import io.github.neoruaa.glasmio.glass.GlasmioBackdropHost
import io.github.neoruaa.glasmio.glass.GlassSurface
import io.github.neoruaa.glasmio.glass.NavigationGlassMaterial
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

private object IllustrationBitmapCache {
    private val cache = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 8).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    fun get(name: String): Bitmap? = cache.get(name)
    fun put(name: String, bitmap: Bitmap) { cache.put(name, bitmap) }
}

private enum class Page(val key: String, val title: String) {
    HOME("home", "Главная"), STUDY("study", "Обучение"), SETTINGS("settings", "Настройки")
}

@Composable
private fun KonspektApp(store: LibraryStore) {
    var page by remember { mutableStateOf(Page.HOME) }
    var materials by remember { mutableStateOf<List<Material>>(emptyList()) }
    var startupStep by remember { mutableIntStateOf(0) }
    var startupComplete by remember { mutableStateOf(false) }
    val startupStartedAt = remember { android.os.SystemClock.elapsedRealtime() }

    LaunchedEffect(store) {
        startupStep = 1
        val loadedMaterials = withContext(Dispatchers.IO) { store.all() }
        materials = loadedMaterials
        startupStep = 2

        // Даем пользователю время заметить заставку и этап подготовки материалов.
        delay(2_500)
        val splashElapsed = android.os.SystemClock.elapsedRealtime() - startupStartedAt
        val minimumSplashDuration = 4_000L
        if (splashElapsed < minimumSplashDuration) {
            delay(minimumSplashDuration - splashElapsed)
        }
        startupComplete = true
    }
    var selected by remember { mutableStateOf<Material?>(null) }
    var importMessage by remember { mutableStateOf("") }
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("konspekt_settings", android.content.Context.MODE_PRIVATE) }
    var themeMode by remember { mutableStateOf(preferences.getString("theme_mode", "system") ?: "system") }
    val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
    val darkTheme = when (themeMode) {
        "dark" -> true
        "light" -> false
        else -> systemDark
    }
    BackHandler(enabled = page == Page.STUDY) { selected = null; page = Page.HOME }

    val importFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { store.importStudyFile(uri); materials = store.all() }
                .onSuccess { importMessage = "Файл добавлен в библиотеку. Материалов: $it" }
                .onFailure { importMessage = it.message ?: "Не удалось добавить файл" }
        }
    }

    if (!startupComplete) {
        StartupSplashScreen(step = startupStep, isDark = darkTheme)
        return
    }

    val appAccent = if (darkTheme) Color(0xFFC5A77E) else Color(0xFF8C6D48)
    val appGlassColors = remember(darkTheme, appAccent) {
        defaultGlassColors(darkTheme, appAccent).let { palette ->
            if (darkTheme) palette else palette.copy(
                container = Color(0xFFE9E0D0).copy(alpha = 0.72f),
                prominentContainer = Color(0xFF8C6D48).copy(alpha = 0.84f),
                subtleStroke = Color(0xFFB8A58B).copy(alpha = 0.58f),
                groupedBackground = Color(0xFFF0E8DA),
                elevatedBackground = Color(0xFFF7F1E6),
                separator = Color(0xFFD4C7B4),
            )
        }
    }
    val appColorScheme = remember(darkTheme, appAccent) {
        glasmioColorScheme(darkTheme, appAccent).let { scheme ->
            if (darkTheme) scheme else scheme.copy(
                primary = appAccent,
                onPrimary = Color.White,
                background = Color(0xFFF0E8DA),
                surface = Color(0xFFF7F1E6),
                surfaceVariant = Color(0xFFE7DDCD),
                outlineVariant = Color(0xFFD4C7B4),
            )
        }
    }

    GlasmioTheme(
        isDark = darkTheme,
        colorScheme = appColorScheme,
        colors = appGlassColors,
        appearance = GlassAppearance(
            liquidGlassEnabled = true,
            reduceTransparency = false,
            adaptiveColorScheme = true,
            glassDiffusion = 0.06f,
        ),
    ) {
        val colors = GlasmioTheme.colors
        val ambientMotion = rememberInfiniteTransition(label = "ambient-glass-motion")
        val driftX by ambientMotion.animateFloat(
            initialValue = -96f,
            targetValue = 112f,
            animationSpec = infiniteRepeatable(tween(18_000, easing = LinearEasing), repeatMode = RepeatMode.Reverse),
            label = "ambient-drift-x"
        )
        val driftY by ambientMotion.animateFloat(
            initialValue = 86f,
            targetValue = -104f,
            animationSpec = infiniteRepeatable(tween(23_000, easing = LinearEasing), repeatMode = RepeatMode.Reverse),
            label = "ambient-drift-y"
        )
        val lightSweep by ambientMotion.animateFloat(
            initialValue = -22f,
            targetValue = 22f,
            animationSpec = infiniteRepeatable(tween(14_000, easing = LinearEasing), repeatMode = RepeatMode.Reverse),
            label = "ambient-light-sweep"
        )
        GlasmioBackdropHost(
            modifier = Modifier.fillMaxSize(),
            sampledContent = {
                Box(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().background(Brush.linearGradient(
                        if (darkTheme) listOf(
                            Color(0xFF080D14),
                            Color(0xFF17212D),
                            Color(0xFF202C39),
                            Color(0xFF0A111A)
                        ) else listOf(
                            Color(0xFFE9E0D0),
                            Color(0xFFD8CBB7).copy(alpha = 0.88f),
                            Color(0xFFF3EBDD).copy(alpha = 0.78f),
                            Color(0xFFE9E0D0)
                        )
                    )))
                    // Медленные световые объёмы создают параллакс за стеклянными поверхностями.
                    val density = androidx.compose.ui.platform.LocalDensity.current.density
                    Box(Modifier.graphicsLayer {
                        translationX = (-90f + driftX) * density
                        translationY = (110f + driftY) * density
                    }.size(270.dp).background(Brush.radialGradient(listOf(Color(0xFFB9D2E8).copy(alpha = 0.46f), Color.Transparent))))
                    Box(Modifier.graphicsLayer {
                        translationX = (205f - driftX * 0.72f) * density
                        translationY = (370f - driftY * 0.8f) * density
                    }.size(310.dp).background(Brush.radialGradient(listOf(Color(0xFF6E9DBB).copy(alpha = 0.34f), Color.Transparent))))
                    Box(Modifier.graphicsLayer {
                        translationX = (35f + driftX * 0.48f) * density
                        translationY = (750f - driftY) * density
                    }.size(280.dp).background(Brush.radialGradient(listOf(Color(0xFFCBD9E5).copy(alpha = 0.28f), Color.Transparent))))
                    // Transformations run on graphics layers, not through full Compose recomposition.
                    Box(Modifier.graphicsLayer {
                        translationX = (250f - driftX * 0.55f) * density
                        translationY = (170f + driftY * 0.65f) * density
                        rotationZ = lightSweep
                    }.size(190.dp).background(
                        Brush.radialGradient(listOf(Color.Transparent, Color(0x66E5F2FC), Color.Transparent)),
                        shape = androidx.compose.foundation.shape.CircleShape
                    ))
                    Box(Modifier.graphicsLayer {
                        translationX = (250f + driftX * 0.35f) * density
                        translationY = (610f - driftY * 0.5f) * density
                        rotationZ = -lightSweep
                    }.size(118.dp).background(
                        Brush.radialGradient(listOf(Color.Transparent, Color(0x44D8E9F7), Color.Transparent)),
                        shape = androidx.compose.foundation.shape.CircleShape
                    ))
                    Box(Modifier.graphicsLayer {
                        translationX = driftX * 1.4f * density
                        translationY = (285f + driftY * 0.4f) * density
                        rotationZ = -18f + lightSweep * 0.25f
                    }.width(230.dp).height(2.dp)
                        .background(Brush.horizontalGradient(listOf(Color.Transparent, Color(0x55FFFFFF), Color(0x22D8E9F7), Color.Transparent))))
                    Box(Modifier.graphicsLayer {
                        translationX = (190f - driftX) * density
                        translationY = (835f + driftY * 0.3f) * density
                        rotationZ = 14f - lightSweep * 0.2f
                    }.width(180.dp).height(1.dp)
                        .background(Brush.horizontalGradient(listOf(Color.Transparent, Color(0x55E5F2FC), Color.Transparent))))
                }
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
                        if (page != Page.STUDY) {
                            Spacer(Modifier.height(12.dp))
                            Text("КОНСПЕКТ", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
                        }
                        when (page) {
                            Page.HOME -> HomeScreen(materials, onOpen = { selected = it; page = Page.STUDY })
                            Page.STUDY -> StudyScreen(
                                material = selected ?: materials.firstOrNull(),
                                onBack = { selected = null; page = Page.HOME },
                            )
                            Page.SETTINGS -> SettingsScreen(
                                message = importMessage,
                                themeMode = themeMode,
                                onThemeModeChange = {
                                    themeMode = it
                                    preferences.edit().putString("theme_mode", it).apply()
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
private fun UltraGlassSurface(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    UltraGlassSurfaceFrame(modifier = modifier, content = content)
}

@Composable
private fun UltraGlassSurfaceFrame(
    modifier: Modifier,
    content: @Composable () -> Unit
) {
    val shape = RoundedCornerShape(28.dp)
    GlassSurface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        // Let Glasmio use its measured native optical profile. Explicit refraction
        // dimensions switch away from that profile and made the previous glass look flat.
        material = NavigationGlassMaterial.Clear,
        opticalHighlightBoost = 0.34f,
        preserveBackdropColors = true,
        frostRadius = 0.75.dp,
        sampleBackdrop = true,
    ) {
        Box(Modifier.fillMaxWidth()) {
            content()
        }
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
private fun SummaryPanel(count: Int) {
    UltraGlassSurface(modifier = Modifier.fillMaxWidth()) {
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
        UltraGlassSurface(modifier = Modifier.fillMaxWidth()) {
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
    var quizSeed by remember(material.id) { mutableIntStateOf(0) }
    val quiz = remember(material.id, entries, quizSeed) {
        QuizGenerator.create(entries, random = Random(quizSeed))
    }
    val glossary = material.glossary.entries.filter { search.isBlank() || it.key.contains(search, true) || it.value.contains(search, true) }.sortedBy { it.key.lowercase() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            GlasmioButton(onClick = onBack) { Text("‹  Назад") }
            Spacer(Modifier.width(12.dp))
            Text(material.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface, maxLines = 1)
        }
        GlasmioSegmentedControl(items = listOf("Конспект" to "Конспект", "Практика" to "Практика", "Тест" to "Тест", "Словарь" to "Словарь"), selected = kind, onSelected = { kind = it; search = ""; expandedQuestion = null; quizIndex = 0; quizSelected = null; quizCorrect = 0; quizSeed++ }, modifier = Modifier.fillMaxWidth(), height = 46.dp)
        when (kind) {
            "Практика" -> LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Text(
                        "${material.practice.size} практических заданий · рецепты на латинском языке",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (material.practice.isEmpty()) {
                    item {
                        UltraGlassSurface(Modifier.fillMaxWidth()) {
                            Text("Практические задания пока отсутствуют.", Modifier.padding(18.dp))
                        }
                    }
                }
                items(material.practice, key = { it.id }) { task ->
                    UltraGlassSurface(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.fillMaxWidth().padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                "Практическое задание №${task.number}",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(task.answer, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Text(
                                "Рецепт на латинском",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                task.recipe,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
            "Словарь" -> LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { OutlinedTextField(value = search, onValueChange = { search = it }, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Поиск термина") }, singleLine = true) }
                item { Text("${glossary.size} терминов", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (glossary.isEmpty()) item { UltraGlassSurface(Modifier.fillMaxWidth()) { Text("В этом материале пока нет словаря.", Modifier.padding(18.dp), color = MaterialTheme.colorScheme.onSurface) } }
                items(glossary, key = { it.key }) { (term, definition) ->
                    UltraGlassSurface(Modifier.fillMaxWidth()) { Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(term, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                        Text(definition, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                    } }
                }
            }
            "Тест" -> QuizScreen(
                modifier = Modifier.weight(1f),
                questions = quiz,
                index = quizIndex,
                selected = quizSelected,
                correct = quizCorrect,
                onAnswer = { answer -> if (quizSelected == null) { quizSelected = answer; if (answer == quiz.getOrNull(quizIndex)?.correctAnswer) quizCorrect++ } },
                onNext = { if (quizIndex + 1 < quiz.size) { quizIndex++; quizSelected = null } else { quizIndex = quiz.size; quizSelected = null } },
                onRestart = { quizSeed++; quizIndex = 0; quizSelected = null; quizCorrect = 0 }
            )
            else -> LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(top = 12.dp, bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { Text("${entries.size} вопросов · нажми на вопрос, чтобы раскрыть полный ответ", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(entries, key = { it.id }) { question ->
                    val expanded = expandedQuestion == question.id
                    UltraGlassSurface(Modifier.fillMaxWidth()) { Column(Modifier.fillMaxWidth().clickable { expandedQuestion = if (expanded) null else question.id }.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
    modifier: Modifier = Modifier,
    questions: List<QuizQuestion>,
    index: Int,
    selected: String?,
    correct: Int,
    onAnswer: (String) -> Unit,
    onNext: () -> Unit,
    onRestart: () -> Unit
) {
    if (questions.isEmpty()) {
        UltraGlassSurface(Modifier.fillMaxWidth()) { Text("Недостаточно вопросов с вариантами ответов.", Modifier.padding(18.dp)) }
        return
    }
    if (index >= questions.size) {
        UltraGlassSurface(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Тест завершён", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("Правильных ответов: $correct из ${questions.size}", style = MaterialTheme.typography.titleLarge)
                GlasmioButton(onClick = onRestart, modifier = Modifier.fillMaxWidth()) { Text("Перемешать и повторить") }
            }
        }
        return
    }
    LaunchedEffect(selected, index) { if (selected != null) { delay(700); onNext() } }
    val item = questions[index]
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(top = 8.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("Вопрос ${index + 1} из ${questions.size}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                Text("Верно: $correct", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            }
        }
        item {
            UltraGlassSurface(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        item.source.question,
                        modifier = Modifier.fillMaxWidth(),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    item.options.forEachIndexed { optionIndex, option ->
                        val isCorrect = option == item.correctAnswer
                        val isSelected = selected == option
                        UltraGlassSurface(
                            Modifier.fillMaxWidth()
                                .clickable(enabled = selected == null) { onAnswer(option) }
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                            ) {
                                Text(
                                    listOf("А", "Б", "В", "Г")[optionIndex],
                                    modifier = Modifier.width(28.dp),
                                    fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    option,
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    softWrap = true
                                )
                            }
                        }
                        if (selected != null && isCorrect) {
                            Text("✓ Правильный ответ", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                        } else if (selected != null && isSelected && !isCorrect) {
                            Text("✕ Неверно", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                        }
                    }
                    if (selected != null) {
                        Text("Следующий вопрос…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun QuestionIllustration(assetName: String) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(initialValue = null, assetName) {
        value = withContext(Dispatchers.IO) {
            IllustrationBitmapCache.get(assetName) ?: runCatching {
                context.assets.open("servier-assets/$assetName").use { stream ->
                    BitmapFactory.decodeStream(stream)?.also { IllustrationBitmapCache.put(assetName, it) }
                }
            }.getOrNull()
        }
    }
    val image = remember(bitmap) { bitmap?.asImageBitmap() }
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
private fun SettingsScreen(message: String, themeMode: String, onThemeModeChange: (String) -> Unit, onAddFile: () -> Unit) {
    LazyColumn(contentPadding = PaddingValues(top = 22.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Text("Настройки", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface) }
        item { Text("Оформление", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold) }
        item {
            UltraGlassSurface(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Режим оформления", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    Text("Выбери оформление приложения", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    GlasmioSegmentedControl(
                        items = listOf("light" to "Светлая", "dark" to "Тёмная", "system" to "Системная"),
                        selected = themeMode,
                        onSelected = onThemeModeChange,
                        modifier = Modifier.fillMaxWidth(),
                        height = 48.dp
                    )
                }
            }
        }
        item { Text("Библиотека материалов", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold) }
        item { Text("Добавляй конспекты и учебные материалы. Каждый файл появится отдельной карточкой в библиотеке.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item { GlasmioButton(onClick = onAddFile, modifier = Modifier.fillMaxWidth()) { Text("＋  Добавить файл") } }
        if (message.isNotBlank()) item { Text(message, color = MaterialTheme.colorScheme.onSurface) }
        item { Text("О приложении", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold) }
        item {
            UltraGlassSurface(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Конспект", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("Версия приложения: ${ru.apokali4.konspekt.BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium)
                    Text("Номер сборки: ${ru.apokali4.konspekt.BuildConfig.VERSION_CODE}", style = MaterialTheme.typography.bodyMedium)
                    HorizontalDivider()
                    Text("Спасибо, что используешь «Конспект»!", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun EmptyLibrary() {
    UltraGlassSurface(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Библиотека пока пуста", style = MaterialTheme.typography.titleMedium)
            Text("Встроенные учебные материалы появятся здесь автоматически.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
