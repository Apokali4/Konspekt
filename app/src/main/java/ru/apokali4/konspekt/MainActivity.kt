package ru.apokali4.konspekt

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Stop
import androidx.compose.runtime.*
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.ui.zIndex
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlin.random.Random
import ru.apokali4.konspekt.data.LibraryStore
import ru.apokali4.konspekt.data.Material
import ru.apokali4.konspekt.data.StudyEntry
import ru.apokali4.konspekt.speech.SpeechController
import ru.apokali4.konspekt.speech.buildStudyEntrySpeechText
import ru.apokali4.konspekt.speech.buildLectureSpeechText
import ru.apokali4.konspekt.speech.buildQuizSpeechText
import ru.apokali4.konspekt.speech.buildGlossarySpeechText
import ru.apokali4.konspekt.glass.GlassBackdrop
import ru.apokali4.konspekt.glass.GlassQuality
import ru.apokali4.konspekt.glass.GlassStyle
import ru.apokali4.konspekt.glass.GlassTuning
import ru.apokali4.konspekt.glass.LiquidGlassPanel
import ru.apokali4.konspekt.glass.LiquidGlassHost
import ru.apokali4.konspekt.glass.rememberGlassQuality

/**
 * App adapter: two instances of the uploaded demo host keep wallpaper and page content
 * as separate backdrops, without retaining the previous custom glass renderer.
 */
@Composable
private fun LiquidGlassSceneHost(
    modifier: Modifier = Modifier,
    wallpaper: @Composable () -> Unit,
    content: @Composable BoxScope.(wallpaperBackdrop: GlassBackdrop) -> Unit,
    chrome: @Composable BoxScope.(sceneBackdrop: GlassBackdrop) -> Unit,
) {
    LiquidGlassHost(
        modifier = modifier,
        background = wallpaper,
    ) { wallpaperBackdrop ->
        CompositionLocalProvider(LocalGlassBackdrop provides wallpaperBackdrop) {
            LiquidGlassHost(
                modifier = Modifier.fillMaxSize(),
                background = {
                    Box(Modifier.fillMaxSize()) { content(wallpaperBackdrop) }
                },
                glass = { sceneBackdrop -> chrome(sceneBackdrop) }
            )
        }
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ru.apokali4.konspekt.speech.SpeechDiagnostics.initialize(applicationContext)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            ru.apokali4.konspekt.speech.SpeechDiagnostics.recordFailure("uncaught thread=${thread.name}", error)
            previous?.uncaughtException(thread, error)
        }
        enableEdgeToEdge()
        setContent { KonspektApp() }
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

private val LocalGlassBackdrop = staticCompositionLocalOf<GlassBackdrop> {
    error("Wallpaper glass backdrop is not provided")
}
private val LocalAppDarkTheme = staticCompositionLocalOf { false }

private enum class Page(val key: String, val title: String) {
    HOME("home", "Главная"), STUDY("study", "Обучение"), SETTINGS("settings", "Настройки")
}

@Composable
private fun KonspektApp() {
    val context = LocalContext.current
    val speechController = remember(context) { SpeechController(context.applicationContext) }
    DisposableEffect(speechController) {
        onDispose { speechController.shutdown() }
    }
    var startupError by remember { mutableStateOf<String?>(null) }
    var showTitleSplash by remember { mutableStateOf(true) }
    val store by produceState<LibraryStore?>(initialValue = null, showTitleSplash) {
        if (showTitleSplash) return@produceState
        value = try {
            withContext(Dispatchers.IO) { LibraryStore(context.applicationContext) }
        } catch (failure: kotlinx.coroutines.CancellationException) {
            throw failure
        } catch (failure: Exception) {
            startupError = failure.message ?: "Не удалось создать локальную базу"
            null
        }
    }
    var page by remember { mutableStateOf(Page.HOME) }
    var materials by remember { mutableStateOf<List<Material>>(emptyList()) }
    var startupStep by remember { mutableIntStateOf(0) }
    var startupComplete by remember { mutableStateOf(false) }
    val startupStartedAt = remember { android.os.SystemClock.elapsedRealtime() }

    LaunchedEffect(showTitleSplash, speechController) {
        if (!showTitleSplash) speechController.preload()
    }

    LaunchedEffect(store) {
        val library = store ?: return@LaunchedEffect
        startupStep = 1
        val loadedMaterials = try {
            withContext(Dispatchers.IO) { library.all() }
        } catch (failure: kotlinx.coroutines.CancellationException) {
            throw failure
        } catch (failure: Exception) {
            startupError = failure.message ?: "Не удалось прочитать локальную базу"
            return@LaunchedEffect
        }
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
    var studyKind by remember(selected?.id) { mutableStateOf("Конспект") }
    var studySearch by remember(selected?.id) { mutableStateOf("") }
    var importMessage by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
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
            scope.launch {
                runCatching {
                    val library = checkNotNull(store) { "Библиотека ещё загружается" }
                    val count = withContext(Dispatchers.IO) { library.importStudyFile(uri) }
                    val updatedMaterials = withContext(Dispatchers.IO) { library.all() }
                    updatedMaterials to count
                }.onSuccess { (updatedMaterials, count) ->
                    materials = updatedMaterials
                    importMessage = "Файл добавлен в библиотеку. Материалов: $count"
                }.onFailure {
                    importMessage = it.message ?: "Не удалось добавить файл"
                }
            }
        }
    }

    val importDatabaseFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val library = checkNotNull(store) { "Библиотека ещё загружается" }
                    val count = withContext(Dispatchers.IO) { library.importDatabase(uri) }
                    val updatedMaterials = withContext(Dispatchers.IO) { library.all() }
                    updatedMaterials to count
                }.onSuccess { (updatedMaterials, count) ->
                    materials = updatedMaterials
                    importMessage = "База перенесена. Материалов: $count"
                }.onFailure {
                    importMessage = it.message ?: "Не удалось перенести базу"
                }
            }
        }
    }

    if (showTitleSplash) {
        TitleSplashScreen(isDark = darkTheme, onFinished = { showTitleSplash = false })
        return
    }

    if (startupError != null) {
        Box(Modifier.fillMaxSize().background(if (darkTheme) Color(0xFF101923) else Color(0xFFF0E8DA)), contentAlignment = Alignment.Center) {
            Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Не удалось запустить приложение", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = if (darkTheme) Color(0xFFF4F6F8) else Color(0xFF302A24))
                Text(startupError.orEmpty(), color = if (darkTheme) Color(0xFFB8C2CC) else Color(0xFF756A5D))
            }
        }
        return
    }

    if (!startupComplete || store == null) {
        StartupSplashScreen(step = startupStep, isDark = darkTheme)
        return
    }

    val appAccent = if (darkTheme) Color(0xFF72E0E2) else Color(0xFF168F98)
    val appColorScheme = remember(darkTheme, appAccent) {
        if (darkTheme) darkColorScheme(
            primary = appAccent,
            onPrimary = Color(0xFF102331),
            background = Color(0xFF080D14),
            surface = Color(0xFF17212D),
            onSurface = Color(0xFFF4F8FB),
            onSurfaceVariant = Color(0xFFB8C8D5),
            outlineVariant = Color(0xFF536B79),
        ) else lightColorScheme(
            primary = appAccent,
            onPrimary = Color.White,
            background = Color(0xFFE5ECF2),
            surface = Color(0xFFF5FAFE),
            onSurface = Color(0xFF1C2A36),
            onSurfaceVariant = Color(0xFF64798A),
            outlineVariant = Color(0xFFC9D8E2),
        )
    }

    val glassQuality = rememberGlassQuality()
    MaterialTheme(colorScheme = appColorScheme) {
        LiquidGlassSceneHost(
            modifier = Modifier.fillMaxSize(),
            wallpaper = {
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.linearGradient(
                            if (darkTheme) listOf(
                                Color(0xFF080D14), Color(0xFF17212D), Color(0xFF263746), Color(0xFF11191D)
                            ) else listOf(
                                Color(0xFFE5ECF2), Color(0xFFD4E0E9), Color(0xFFF5F8FA), Color(0xFFE2E9EF)
                            )
                        )
                    )
                ) {
                    Box(Modifier.align(Alignment.TopEnd).offset(x = 92.dp, y = 100.dp).size(330.dp).background(
                        Brush.radialGradient(
                            if (darkTheme) listOf(Color(0xFF79A9C9).copy(alpha = 0.88f), Color(0xFF536F83).copy(alpha = 0.32f), Color.Transparent)
                            else listOf(Color(0xFF79A9C9).copy(alpha = 0.78f), Color(0xFF7895AA).copy(alpha = 0.24f), Color.Transparent)
                        ), CircleShape
                    ))
                    Box(Modifier.align(Alignment.BottomStart).offset(x = (-105).dp, y = (-135).dp).size(370.dp).background(
                        Brush.radialGradient(
                            if (darkTheme) listOf(Color(0xFF72C9CC).copy(alpha = 0.74f), Color(0xFF607D8B).copy(alpha = 0.26f), Color.Transparent)
                            else listOf(Color(0xFF72C9CC).copy(alpha = 0.70f), Color(0xFF9DB8CC).copy(alpha = 0.22f), Color.Transparent)
                        ), CircleShape
                    ))
                    Box(Modifier.align(Alignment.CenterEnd).offset(x = 120.dp, y = 10.dp).size(250.dp).background(
                        Brush.radialGradient(
                            if (darkTheme) listOf(Color(0xFF79A9C9).copy(alpha = 0.52f), Color.Transparent)
                            else listOf(Color(0xFF7895AA).copy(alpha = 0.48f), Color.Transparent)
                        ), CircleShape
                    ))
                }
            },
            content = { wallpaperBackdrop ->
                CompositionLocalProvider(
                    LocalGlassBackdrop provides wallpaperBackdrop,
                    LocalAppDarkTheme provides darkTheme,
                    LocalContentColor provides appColorScheme.onSurface
                ) {
                    Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 18.dp)) {
                        if (page != Page.STUDY) {
                            Spacer(Modifier.height(12.dp))
                            Text("КОНСПЕКТ", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
                        }
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            when (page) {
                                Page.HOME -> HomeScreen(materials, onOpen = { selected = it; page = Page.STUDY })
                                Page.STUDY -> StudyScreen(
                                    speechController = speechController,
                                    material = selected ?: materials.firstOrNull(),
                                    store = store,
                                    kind = studyKind,
                                    search = studySearch,
                                    onSearchChange = { studySearch = it }
                                )
                                Page.SETTINGS -> SettingsScreen(
                                    message = importMessage, themeMode = themeMode,
                                    onThemeModeChange = { themeMode = it; preferences.edit().putString("theme_mode", it).apply() },
                                    onAddFile = { importFile.launch(arrayOf("*/*")) },
                                    onImportDatabase = { importDatabaseFile.launch(arrayOf("*/*")) },
                                    onCopySpeechLog = {
                                        val clipboard = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                                        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Konspekt speech crash log", ru.apokali4.konspekt.speech.SpeechDiagnostics.report()))
                                        android.widget.Toast.makeText(context, "Журнал скопирован", android.widget.Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                        }
                    }
                }
            },
            chrome = { sceneBackdrop ->
                CompositionLocalProvider(LocalAppDarkTheme provides darkTheme) {
                    if (page == Page.STUDY) {
                        Column(
                            Modifier.align(Alignment.TopCenter).zIndex(30f)
                                .fillMaxWidth().statusBarsPadding()
                                .padding(horizontal = 18.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                GlassBackButton(
                                    backdrop = sceneBackdrop,
                                    quality = glassQuality,
                                    modifier = Modifier.size(44.dp),
                                    onClick = { selected = null; page = Page.HOME }
                                )
                                GlassSegmentedControl(
                                    items = listOf("Конспект" to "Конспект", "Практика" to "Практика", "Тест" to "Тест", "Словарь" to "Словарь"),
                                    selected = studyKind,
                                    onSelected = { studyKind = it; studySearch = "" },
                                    modifier = Modifier.weight(1f),
                                    height = 48.dp,
                                    backdrop = sceneBackdrop
                                )
                            }
                            GlassSearchField(
                                backdrop = sceneBackdrop,
                                query = studySearch,
                                onQueryChange = { studySearch = it },
                                quality = glassQuality,
                                modifier = Modifier.fillMaxWidth(0.58f).align(Alignment.CenterHorizontally).height(48.dp)
                            )
                        }
                    }
                    GlassSegmentedControl(
                        items = Page.entries.map { it.key to it.title }, selected = page.key,
                        onSelected = { key -> page = Page.entries.first { it.key == key } },
                        modifier = Modifier.align(Alignment.BottomCenter).zIndex(30f).fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp).navigationBarsPadding(),
                        height = 58.dp,
                        backdrop = sceneBackdrop
                    )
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
private fun SoftGlassSurface(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    UltraGlassSurfaceFrame(modifier = modifier, content = content)
}

@Composable
private fun UltraGlassSurfaceFrame(modifier: Modifier, content: @Composable () -> Unit) {
    val dark = LocalAppDarkTheme.current
    val backdrop = LocalGlassBackdrop.current
    LiquidGlassPanel(
        backdrop = backdrop,
        modifier = modifier.fillMaxWidth(),
        style = if (dark) GlassStyle.Dark else GlassStyle.Light,
        quality = rememberGlassQuality().let { if (it == GlassQuality.HIGH) GlassQuality.BALANCED else it },
        cornerRadius = 28.dp,
        blurRadius = GlassTuning.cardBlur,
        refraction = GlassTuning.cardRefraction,
        bezel = GlassTuning.cardBezel,
        chroma = 0f,
    ) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            Box(Modifier.fillMaxWidth().padding(16.dp)) { content() }
        }
    }
}

@Composable
private fun GlassBackButton(
    backdrop: GlassBackdrop,
    quality: GlassQuality,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val dark = LocalAppDarkTheme.current
    LiquidGlassPanel(
        backdrop = backdrop,
        modifier = modifier,
        style = if (dark) GlassStyle.Dark else GlassStyle.Light,
        quality = quality,
        cornerRadius = 24.dp,
        blurRadius = GlassTuning.chromeBlur,
        refraction = GlassTuning.chromeRefraction,
        bezel = GlassTuning.chromeBezel,
        onClick = onClick
    ) {
        Text("‹", fontSize = 32.sp, fontWeight = FontWeight.Normal, lineHeight = 32.sp,
            color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.align(Alignment.Center))
    }
}

@Composable
private fun GlassSearchField(
    backdrop: GlassBackdrop,
    query: String,
    onQueryChange: (String) -> Unit,
    quality: GlassQuality,
    modifier: Modifier = Modifier
) {
    val dark = LocalAppDarkTheme.current
    LiquidGlassPanel(
        backdrop = backdrop,
        modifier = modifier,
        style = if (dark) GlassStyle.Dark else GlassStyle.Light,
        quality = quality,
        cornerRadius = 28.dp,
        blurRadius = GlassTuning.chromeBlur,
        refraction = GlassTuning.chromeRefraction,
        bezel = GlassTuning.chromeBezel,
    ) {
        Row(Modifier.matchParentSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (query.isEmpty()) Text("Поиск...", color = MaterialTheme.colorScheme.onSurfaceVariant)
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface)
                )
            }
            if (query.isNotEmpty()) {
                Text("×", modifier = Modifier.clickable { onQueryChange("") }, fontSize = 22.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Icon(Icons.Default.Search, contentDescription = "Поиск", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun GlassSegmentedControl(
    items: List<Pair<String, String>>,
    selected: String,
    onSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    height: androidx.compose.ui.unit.Dp = 48.dp,
    backdrop: GlassBackdrop? = null
) {
    val dark = LocalAppDarkTheme.current
    val glassBackdrop = backdrop ?: LocalGlassBackdrop.current
    val quality = rememberGlassQuality()
    val shape = RoundedCornerShape(999.dp)
    val panelStyle = (if (dark) GlassStyle.Dark else GlassStyle.Light).copy(
        tintStrength = if (dark) GlassTuning.darkChromeTintStrength else GlassTuning.lightChromeTintStrength,
        rimStrength = 0f,
        innerShadowStrength = 0f,
        shadowStrength = 0f
    )
    LiquidGlassPanel(
        backdrop = glassBackdrop,
        modifier = modifier.fillMaxWidth().height(height),
        style = panelStyle,
        quality = quality,
        cornerRadius = height / 2,
        blurRadius = GlassTuning.chromeBlur,
        refraction = GlassTuning.chromeRefraction,
        bezel = GlassTuning.chromeBezel,
        chroma = 0f,
    ) {
        BoxWithConstraints(Modifier.matchParentSize().padding(5.dp)) {
            val tabWidth = maxWidth / items.size
            val selectedIndex = items.indexOfFirst { it.first == selected }.coerceAtLeast(0)
            val lensX by animateDpAsState(
                targetValue = tabWidth * selectedIndex,
                animationSpec = spring(dampingRatio = 0.62f, stiffness = 320f),
                label = "konspektSelectedGlassTab"
            )
            // Отдельная линза активной вкладки, как в переданном UI.
            LiquidGlassPanel(
                backdrop = glassBackdrop,
                modifier = Modifier.offset(x = lensX).width(tabWidth).fillMaxHeight(),
                style = panelStyle,
                quality = quality,
                cornerRadius = height / 2 - 5.dp,
                blurRadius = 0.dp,
                refraction = GlassTuning.chromeRefraction,
                bezel = 14.dp,
                chroma = 0f,
            )
            Row(Modifier.matchParentSize(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                items.forEach { (key, label) ->
                    val active = selected == key
                    Box(
                        Modifier.weight(1f).fillMaxHeight()
                            .clip(shape)
                            .clickable { onSelected(key) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            label,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (active) 1f else 0.78f),
                            fontSize = if (items.size >= 4) 12.sp else 14.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeScreen(materials: List<Material>, onOpen: (Material) -> Unit) {
    LazyColumn(contentPadding = PaddingValues(top = 28.dp, bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        item {
            Text("Твоя учебная библиотека", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(8.dp))
            Text("Все материалы и конспекты в одном месте.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        item { Text("Мои материалы", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface) }
        items(materials.sortedBy { when (it.id) { "bundled-pharmacology" -> 0; "bundled-children-health" -> 1; else -> 2 } }, key = { it.id }) { MaterialTile(it, onOpen) }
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
        Button(onClick = { onOpen(material) }, modifier = Modifier.fillMaxWidth()) { Text("Открыть материал") }
    }
}

@Composable
private fun SpeechButton(controller: SpeechController, id: String, text: String) {
    val isActive = controller.activeId == id
    IconButton(onClick = { controller.toggle(id, text) }) {
        if (isActive && controller.loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = MaterialTheme.colorScheme.primary
            )
        } else {
            Icon(
                imageVector = if (isActive) Icons.Filled.Stop else Icons.Filled.VolumeUp,
                contentDescription = when {
                    isActive -> "Остановить озвучку"
                    controller.unavailable -> "Повторить загрузку русского голоса"
                    !controller.ready -> "Скачать русский голос и озвучить"
                    else -> "Озвучить материал"
                },
                tint = when {
                    controller.unavailable -> MaterialTheme.colorScheme.error
                    isActive -> MaterialTheme.colorScheme.primary
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
}

@Composable
private fun StudyScreen(
    speechController: SpeechController,
    material: Material?,
    store: LibraryStore?,
    kind: String,
    search: String,
    onSearchChange: (String) -> Unit
) {
    if (material == null) { EmptyLibrary(); return }
    LaunchedEffect(material.id, kind) { speechController.stop() }
    var expandedQuestion by remember(material.id) { mutableStateOf<String?>(null) }
    val entries = material.questions
    var quizIndex by remember(material.id) { mutableIntStateOf(0) }
    var quizSelected by remember(material.id) { mutableStateOf<String?>(null) }
    var quizCorrect by remember(material.id) { mutableIntStateOf(0) }
    var quizSeed by remember(material.id) { mutableIntStateOf(0) }
    var quizSessionSaved by remember(material.id) { mutableStateOf(false) }
    var quizStartedAt by remember(material.id) { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
    val scope = rememberCoroutineScope()
    val quiz = remember(material.id, entries, quizSeed) { QuizGenerator.create(entries, random = Random(quizSeed)) }
    LaunchedEffect(kind) {
        expandedQuestion = null
        quizIndex = 0
        quizSelected = null
        quizCorrect = 0
        quizSeed++
        quizSessionSaved = false
        if (kind == "Тест") quizStartedAt = android.os.SystemClock.elapsedRealtime()
    }
    val query = search.trim()
    val matches: (String) -> Boolean = { value -> query.isBlank() || value.contains(query, ignoreCase = true) }
    val matchingQuestions = entries.filter { matches(it.question) || matches(it.answer) }
        .filter { query.isNotBlank() && (it.question.contains(query, true) || it.answer.contains(query, true)) }
    val matchingPractice = material.practice.filter { it.question.contains(query, true) || it.answer.contains(query, true) || it.recipe.contains(query, true) }
    val matchingGlossary = material.glossary.entries.filter { it.key.contains(query, true) || it.value.contains(query, true) }
        .sortedBy { it.key.lowercase() }
    val matchingSource = query.isNotBlank() && material.sourceText.contains(query, true)
    val glossary = if (query.isBlank()) material.glossary.entries.sortedBy { it.key.lowercase() } else matchingGlossary

    Box(Modifier.fillMaxSize()) {
        if (query.isNotBlank()) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = GlassTuning.studyTopContentInset, bottom = GlassTuning.studyBottomContentInset),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item { Text("Результаты поиска", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold) }
                if (matchingQuestions.isEmpty() && matchingPractice.isEmpty() && matchingGlossary.isEmpty() && !matchingSource) {
                    item { UltraGlassSurface(Modifier.fillMaxWidth()) { Text("Ничего не найдено по запросу «$query».", Modifier.padding(16.dp)) } }
                }
                if (matchingQuestions.isNotEmpty()) {
                    item { Text("Вопросы и ответы · ${matchingQuestions.size}", color = MaterialTheme.colorScheme.primary) }
                    items(matchingQuestions, key = { "search-question-${it.id}" }) { entry ->
                        UltraGlassSurface(Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Вопрос №${entry.number}", fontWeight = FontWeight.SemiBold)
                                Text(entry.question, color = MaterialTheme.colorScheme.onSurface)
                                Text(entry.answer, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                if (matchingPractice.isNotEmpty()) {
                    item { Text("Практика и рецепты · ${matchingPractice.size}", color = MaterialTheme.colorScheme.primary) }
                    items(matchingPractice, key = { "search-practice-${it.id}" }) { entry ->
                        UltraGlassSurface(Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Практическое задание №${entry.number}", fontWeight = FontWeight.SemiBold)
                                Text(entry.answer, color = MaterialTheme.colorScheme.onSurface)
                                Text(entry.recipe, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                if (matchingGlossary.isNotEmpty()) {
                    item { Text("Словарь · ${matchingGlossary.size}", color = MaterialTheme.colorScheme.primary) }
                    items(matchingGlossary, key = { "search-glossary-${it.key}" }) { (term, definition) ->
                        UltraGlassSurface(Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(term, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                                    SpeechButton(speechController, "glossary-search:$term",
                                        buildGlossarySpeechText(term, definition))
                                }
                                Text(definition, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
                if (matchingSource) {
                    item { Text("Импортированный текст", color = MaterialTheme.colorScheme.primary) }
                    item {
                        val index = material.sourceText.indexOf(query, ignoreCase = true)
                        val from = (index - 180).coerceAtLeast(0)
                        val to = (index + query.length + 300).coerceAtMost(material.sourceText.length)
                        UltraGlassSurface(Modifier.fillMaxWidth()) {
                            Text(material.sourceText.substring(from, to), Modifier.padding(16.dp), color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
        } else when (kind) {
            "Практика" -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = GlassTuning.studyTopContentInset, bottom = GlassTuning.studyBottomContentInset),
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
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "Практическое задание №${task.number}",
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                SpeechButton(speechController, "practice:${task.id}",
                                    buildStudyEntrySpeechText(task.number, task.question, task.answer, task.recipe))
                            }
                            Text(task.answer, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                            if (task.recipe.isNotBlank()) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Text("Рецепт на латинском", style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                                Text(task.recipe, style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
            }            "Словарь" -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = GlassTuning.studyTopContentInset, bottom = GlassTuning.studyBottomContentInset),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item { OutlinedTextField(value = search, onValueChange = onSearchChange, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Поиск термина") }, singleLine = true) }
                item { Text("${glossary.size} терминов", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (glossary.isEmpty()) item { UltraGlassSurface(Modifier.fillMaxWidth()) { Text("В этом материале пока нет словаря.", Modifier.padding(18.dp), color = MaterialTheme.colorScheme.onSurface) } }
                items(glossary, key = { it.key }) { (term, definition) ->
                    UltraGlassSurface(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(term, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                                SpeechButton(speechController, "glossary:$term",
                                    buildGlossarySpeechText(term, definition))
                            }
                            Text(definition, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
            "Тест" -> QuizScreen(
                modifier = Modifier.fillMaxSize().padding(top = 126.dp),
                speechController = speechController,
                questions = quiz, index = quizIndex, selected = quizSelected, correct = quizCorrect,
                onAnswer = { answer ->
                    if (quizSelected == null) {
                        quizSelected = answer
                        if (answer == quiz.getOrNull(quizIndex)?.correctAnswer) quizCorrect++
                    }
                },
                onNext = {
                    if (quizIndex + 1 < quiz.size) {
                        quizIndex++
                        quizSelected = null
                    } else {
                        if (!quizSessionSaved) {
                            quizSessionSaved = true
                            val duration = ((android.os.SystemClock.elapsedRealtime() - quizStartedAt) / 1000L)
                                .coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                            store?.let { library ->
                                scope.launch {
                                    withContext(Dispatchers.IO) {
                                        library.saveSession(material.id, "test", quiz.size, quizCorrect, duration)
                                    }
                                }
                            }
                        }
                        quizIndex = quiz.size
                        quizSelected = null
                    }
                },
                onRestart = {
                    quizSeed++; quizIndex = 0; quizSelected = null; quizCorrect = 0
                    quizSessionSaved = false
                    quizStartedAt = android.os.SystemClock.elapsedRealtime()
                }
            )
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = GlassTuning.studyTopContentInset, bottom = GlassTuning.studyBottomContentInset),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (material.lectures.isNotEmpty()) {
                    items(material.lectures, key = { it.id }) { lecture ->
                        var expanded by remember(material.id, lecture.id) { mutableStateOf(false) }
                        UltraGlassSurface(Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(lecture.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                                    SpeechButton(speechController, "lecture:${lecture.id}", buildLectureSpeechText(lecture.title, lecture.text))
                                    Text(if (expanded) "−" else "+", style = MaterialTheme.typography.titleLarge)
                                }
                                if (expanded) {
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                    SelectionContainer {
                                        Text(lecture.text, style = MaterialTheme.typography.bodyLarge,
                                            color = MaterialTheme.colorScheme.onSurface)
                                    }
                                }
                            }
                        }
                    }
                } else if (material.sourceText.isNotBlank() && material.sourceText != "Встроенный учебный материал") {
                    item(key = "imported-source-text") {
                        UltraGlassSurface(Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Содержимое файла", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                SelectionContainer { Text(material.sourceText, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface) }
                            }
                        }
                    }
                }
                item { Text("${entries.size} вопросов · нажми на вопрос, чтобы раскрыть полный ответ", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                items(entries, key = { it.id }) { question ->
                    val expanded = expandedQuestion == question.id
                    UltraGlassSurface(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().clickable { expandedQuestion = if (expanded) null else question.id }.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("Вопрос ${question.number}", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.weight(1f))
                                SpeechButton(speechController, "question:${question.id}",
                                    buildStudyEntrySpeechText(question.number, question.question, question.answer, question.recipe))
                                Text(if (expanded) "−" else "+", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
                            }
                            Text(question.question, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                            if (question.illustration.isNotBlank()) QuestionIllustration(question.illustration)
                            if (expanded) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Text("Ответ и объяснение", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                                Text(question.answer + if (question.recipe.isNotBlank()) "\n\nЛатинский рецепт: ${question.recipe}" else "", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
            }
        }

        // Floating navigation and search live in the host overlay, not in scroll content.
    }
}
@Composable
private fun QuizScreen(
    modifier: Modifier = Modifier,
    speechController: SpeechController? = null,
    questions: List<QuizQuestion>,
    index: Int,
    selected: String?,
    correct: Int,
    onAnswer: (String) -> Unit,
    onNext: () -> Unit,
    onRestart: () -> Unit,
    autoAdvance: Boolean = true,
    modeTitle: String = "Вопрос",
    finishTitle: String = "Тест завершён",
    nextLabel: String = "Следующий вопрос",
    restartLabel: String = "Перемешать и повторить"
) {
    if (questions.isEmpty()) {
        UltraGlassSurface(Modifier.fillMaxWidth()) { Text("Недостаточно вопросов с вариантами ответов.", Modifier.padding(18.dp)) }
        return
    }
    if (index >= questions.size) {
        UltraGlassSurface(Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(finishTitle, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("Правильных ответов: $correct из ${questions.size}", style = MaterialTheme.typography.titleLarge)
                Button(onClick = onRestart, modifier = Modifier.fillMaxWidth()) { Text(restartLabel) }
            }
        }
        return
    }
    LaunchedEffect(selected, index, autoAdvance) { if (autoAdvance && selected != null) { delay(700); onNext() } }
    val item = questions[index]
    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(top = GlassTuning.studyTopContentInset, bottom = GlassTuning.studyBottomContentInset),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("$modeTitle ${index + 1} из ${questions.size}", color = MaterialTheme.colorScheme.onSurfaceVariant)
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
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            item.source.question,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (speechController != null) {
                            SpeechButton(speechController, "quiz:${item.source.id}",
                                buildQuizSpeechText(item.source.question, item.options))
                        }
                    }
                    item.options.forEachIndexed { optionIndex, option ->
                        val isCorrect = option == item.correctAnswer
                        val isSelected = selected == option
                        UltraGlassSurface(
                            Modifier.fillMaxWidth()
                                .clickable(enabled = selected == null) { onAnswer(option) }
                        ) {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(horizontal = 14.dp, vertical = 12.dp),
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
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    softWrap = true,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Clip
                                )
                            }
                        }
                        if (selected != null && isCorrect) {
                            Text("✓ Правильный ответ", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                        } else if (selected != null && isSelected && !isCorrect) {
                            Text("✕ Неверно", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                        }
                    }
                    if (selected != null && !autoAdvance) {
                        Button(onClick = onNext, modifier = Modifier.fillMaxWidth()) {
                            Text(if (index + 1 == questions.size) "Завершить карточки" else nextLabel)
                        }
                    } else if (selected != null) {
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
private fun SettingsScreen(
    message: String,
    themeMode: String,
    onThemeModeChange: (String) -> Unit,
    onAddFile: () -> Unit,
    onImportDatabase: () -> Unit,
    onCopySpeechLog: () -> Unit
) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 22.dp, bottom = 132.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Text("Настройки", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface) }
        item { Text("Оформление", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface) }
        item {
            SoftGlassSurface(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Режим оформления", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
                    Text("Выбери оформление приложения", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    GlassSegmentedControl(
                        items = listOf("light" to "Светлая", "dark" to "Тёмная", "system" to "Системная"),
                        selected = themeMode,
                        onSelected = onThemeModeChange,
                        modifier = Modifier.fillMaxWidth(),
                        height = 48.dp
                    )
                }
            }
        }
        item {
            Text("Диагностика озвучки", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            Text("После вылета открой этот раздел и скопируй журнал.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = onCopySpeechLog, modifier = Modifier.fillMaxWidth()) { Text("Скопировать журнал сбоя") }
        }
        item { Text("Библиотека материалов", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface) }
        item { Text("Добавляй конспекты и учебные материалы. Каждый файл появится отдельной карточкой в библиотеке.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item { Button(onClick = onAddFile, modifier = Modifier.fillMaxWidth()) { Text("＋  Добавить файл") } }
        item {
            Button(onClick = onImportDatabase, modifier = Modifier.fillMaxWidth()) {
                Text("Перенести базу из старой версии")
            }
        }
        if (message.isNotBlank()) item { Text(message, color = MaterialTheme.colorScheme.onSurface) }
        item { Text("О приложении", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface) }
        item {
            SoftGlassSurface(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Конспект", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("Версия приложения: ${ru.apokali4.konspekt.BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyMedium)
                    Text("Номер сборки: ${ru.apokali4.konspekt.BuildConfig.VERSION_CODE}", style = MaterialTheme.typography.bodyMedium)
                    HorizontalDivider()
                    Text("Спасибо, что используешь «Конспект»!", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("by Apokali4", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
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