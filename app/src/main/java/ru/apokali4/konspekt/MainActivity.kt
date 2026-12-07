package ru.apokali4.konspekt

import android.os.Bundle
import androidx.activity.ComponentActivity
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
import androidx.compose.runtime.*
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.Stroke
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
import io.github.itshedimisawi.vitro.Glass
import io.github.itshedimisawi.vitro.GlassBackdrop
import io.github.itshedimisawi.vitro.LocalGlassDarkTheme
import io.github.itshedimisawi.vitro.glassBackdrop
import io.github.itshedimisawi.vitro.glassEffect
import io.github.itshedimisawi.vitro.rememberGlassBackdrop
import ru.apokali4.konspekt.data.LibraryStore
import ru.apokali4.konspekt.data.Material
import ru.apokali4.konspekt.data.StudyEntry

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
    error("Vitro glass backdrop is not provided")
}

private enum class Page(val key: String, val title: String) {
    HOME("home", "Главная"), STUDY("study", "Обучение"), SETTINGS("settings", "Настройки")
}

@Composable
private fun KonspektApp() {
    val context = LocalContext.current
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

    val appAccent = if (darkTheme) Color(0xFF79DCE0) else Color(0xFF168F98)
    val appColorScheme = remember(darkTheme, appAccent) {
        if (darkTheme) darkColorScheme(
            primary = appAccent,
            onPrimary = Color(0xFF17212D),
            background = Color(0xFF101923),
            surface = Color(0xFF263442),
            onSurface = Color(0xFFF4F6F8),
            onSurfaceVariant = Color(0xFFB8C2CC),
            outlineVariant = Color(0xFF637282),
        ) else lightColorScheme(
            primary = appAccent,
            onPrimary = Color.White,
            background = Color(0xFFF0E8DA),
            surface = Color(0xFFF7F1E6),
            onSurface = Color(0xFF302A24),
            onSurfaceVariant = Color(0xFF756A5D),
            outlineVariant = Color(0xFFD4C7B4),
        )
    }

    val backdrop = rememberGlassBackdrop()
    MaterialTheme(colorScheme = appColorScheme) {
        CompositionLocalProvider(
            LocalGlassBackdrop provides backdrop,
            LocalGlassDarkTheme provides darkTheme,
            LocalContentColor provides appColorScheme.onSurface
        ) {
            LiquidGlassHost(
                backdrop = backdrop,
                modifier = Modifier.fillMaxSize(),
                background = {
                    Box(
                        Modifier.fillMaxSize().background(
                            Brush.linearGradient(
                                if (darkTheme) listOf(
                                    Color(0xFF07111D), Color(0xFF18344A), Color(0xFF263B50), Color(0xFF091522)
                                ) else listOf(
                                    Color(0xFFDCEAF2), Color(0xFFB8D0E0), Color(0xFFE8DDF0), Color(0xFFD4E4EA)
                                )
                            )
                        )
                    ) {
                        Box(Modifier.align(Alignment.TopEnd).offset(x = 92.dp, y = 100.dp).size(330.dp).background(
                            Brush.radialGradient(
                                if (darkTheme) listOf(Color(0xFF55B9F2).copy(alpha = 0.82f), Color(0xFF3577B8).copy(alpha = 0.24f), Color.Transparent)
                                else listOf(Color(0xFF55B9E8).copy(alpha = 0.72f), Color(0xFF55B9E8).copy(alpha = 0.18f), Color.Transparent)
                            ), CircleShape
                        ))
                        Box(Modifier.align(Alignment.BottomStart).offset(x = (-105).dp, y = (-135).dp).size(370.dp).background(
                            Brush.radialGradient(
                                if (darkTheme) listOf(Color(0xFF8A78D8).copy(alpha = 0.68f), Color(0xFF536DAA).copy(alpha = 0.20f), Color.Transparent)
                                else listOf(Color(0xFFB58BE0).copy(alpha = 0.66f), Color(0xFFB58BE0).copy(alpha = 0.16f), Color.Transparent)
                            ), CircleShape
                        ))
                        Box(Modifier.align(Alignment.CenterEnd).offset(x = 120.dp, y = 10.dp).size(250.dp).background(
                            Brush.radialGradient(
                                if (darkTheme) listOf(Color(0xFF2C9B9A).copy(alpha = 0.42f), Color.Transparent)
                                else listOf(Color(0xFF62BDAE).copy(alpha = 0.42f), Color.Transparent)
                            ), CircleShape
                        ))
                        Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 18.dp)) {
                            if (page != Page.STUDY) {
                                Spacer(Modifier.height(12.dp))
                                Text("КОНСПЕКТ", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
                            }
                            Box(Modifier.weight(1f).fillMaxWidth()) {
                                when (page) {
                                    Page.HOME -> HomeScreen(materials, onOpen = { selected = it; page = Page.STUDY })
                                    Page.STUDY -> StudyScreen(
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
                                    )
                                }
                            }
                        }
                    }
                },
                glass = {
                    if (page == Page.STUDY) {
                        Column(
                            Modifier.align(Alignment.TopCenter).zIndex(30f)
                                .fillMaxWidth().statusBarsPadding()
                                .padding(horizontal = 18.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                                GlassActionButton(
                                    onClick = { selected = null; page = Page.HOME },
                                    modifier = Modifier.size(44.dp)
                                ) { Text("‹", fontSize = 32.sp, fontWeight = FontWeight.Normal, lineHeight = 32.sp) }
                                GlassSegmentedControl(
                                    items = listOf("Конспект" to "Конспект", "Практика" to "Практика", "Тест" to "Тест", "Словарь" to "Словарь"),
                                    selected = studyKind,
                                    onSelected = { studyKind = it; studySearch = "" },
                                    modifier = Modifier.weight(1f),
                                    height = 48.dp
                                )
                            }
                            Row(
                                Modifier.fillMaxWidth(0.58f).align(Alignment.CenterHorizontally).height(48.dp)
                                    .glassEffect(backdrop, appGlassMaterial(darkTheme, strong = false), RoundedCornerShape(999.dp))
                                    .customGlassRim(darkTheme, 999.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                    if (studySearch.isEmpty()) Text("Поиск...", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    BasicTextField(
                                        value = studySearch,
                                        onValueChange = { studySearch = it },
                                        modifier = Modifier.fillMaxWidth(),
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface)
                                    )
                                }
                                if (studySearch.isNotEmpty()) {
                                    Text("×", modifier = Modifier.clickable { studySearch = "" }, fontSize = 22.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                } else {
                                    Icon(Icons.Default.Search, contentDescription = "Поиск", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                    GlassSegmentedControl(
                        items = Page.entries.map { it.key to it.title }, selected = page.key,
                        onSelected = { key -> page = Page.entries.first { it.key == key } },
                        modifier = Modifier.align(Alignment.BottomCenter).zIndex(30f).fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp).navigationBarsPadding(),
                        height = 58.dp
                    )
                }
            )
        }
    }
}

@Composable
private fun LiquidGlassHost(
    backdrop: GlassBackdrop,
    modifier: Modifier = Modifier,
    background: @Composable BoxScope.() -> Unit,
    glass: @Composable BoxScope.() -> Unit
) {
    Box(modifier) {
        // Capture only the full-screen content. Floating controls are drawn afterwards
        // and therefore never get baked into their own backdrop.
        Box(Modifier.matchParentSize().glassBackdrop(backdrop), content = background)
        glass()
    }
}

@Composable
private fun appGlassMaterial(dark: Boolean, strong: Boolean): Glass =
    Glass.Regular.copy(
        // Balanced optical glass: preserve background detail without the heavy blue/rainbow fringe.
        // Keep the original crisp floating-panel optics: low blur, strong refraction,
        // almost no tint, so the captured background remains clearly visible.
        blurRadius = if (strong) 17.dp else 13.dp,
        refractionHeight = if (strong) 58.dp else 46.dp,
        refractionAmount = if (strong) 52.dp else 40.dp,
        dispersion = if (strong) 0.022f else 0.015f,
        magnification = if (strong) 1.10f else 1.075f,
        saturation = 1.12f,
        brightness = 0.035f,
        dimming = if (dark) 0.0075f else 0.0036f,
        tint = if (dark) Color(0xFFB8C8D6).copy(alpha = if (strong) 0.0075f else 0.0036f)
            else Color(0xFFFFFCF4).copy(alpha = if (strong) 0.0165f else 0.009f),
        highlightIntensity = 0.88f,
        shadowRadius = if (strong) 26.dp else 20.dp,
        shadowOffset = 8.dp,
        shadowOpacity = if (strong) 0.30f else 0.22f
    )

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
    val dark = LocalGlassDarkTheme.current ?: false
    val backdrop = LocalGlassBackdrop.current
    val shape = RoundedCornerShape(28.dp)
    // Inner question/material panels use the SAME near-clear material as the
    // floating navigation rail. Do not frost or whiten the content backdrop.
    val cardColor = if (dark) Color(0xFF142638).copy(alpha = 0.035f) else Color(0xFFF4F8FC).copy(alpha = 0.045f)
    Box(
        modifier.fillMaxWidth()
            .clip(shape)
            .background(cardColor)
            .glassEffect(backdrop, appGlassMaterial(dark, strong = false), shape)
            .customGlassRim(dark, 28.dp)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = if (dark) 0.50f else 0.58f), shape)
    ) {
        CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            Box(Modifier.fillMaxWidth()) { content() }
        }
    }
}

@Composable
private fun Modifier.customGlassRim(dark: Boolean, corner: androidx.compose.ui.unit.Dp): Modifier {
    val transition = rememberInfiniteTransition(label = "custom-glass-light")
    val sweep = transition.animateFloat(
        initialValue = -0.65f,
        targetValue = 1.65f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 6200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "glass-highlight-sweep"
    )
    val radiusColor = if (dark) Color.White.copy(alpha = 0.62f) else Color.White.copy(alpha = 0.96f)
    val lowerRim = if (dark) Color(0xFF9BC9E8).copy(alpha = 0.48f) else Color(0xFF5A9FC4).copy(alpha = 0.58f)
    val glassFill = if (dark) {
        listOf(
            Color(0xFF78C9F5).copy(alpha = 0.15f),
            Color(0xFF173B58).copy(alpha = 0.10f),
            Color(0xFFB5E5FF).copy(alpha = 0.13f)
        )
    } else {
        listOf(
            Color(0xFFFFFFFF).copy(alpha = 0.20f),
            Color(0xFFEAF7FF).copy(alpha = 0.12f),
            Color(0xFFFFFFFF).copy(alpha = 0.17f)
        )
    }
    return this.drawWithContent {
        val radius = corner.toPx()
        val shapeRadius = androidx.compose.ui.geometry.CornerRadius(radius)

        // A visible translucent glass body remains even if the device's backdrop
        // sampling is weak or unsupported. The backdrop effect underneath adds optics.
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = glassFill,
                start = androidx.compose.ui.geometry.Offset(0f, 0f),
                end = androidx.compose.ui.geometry.Offset(size.width, size.height)
            ),
            cornerRadius = shapeRadius
        )
        drawContent()

        val stroke = (1.25f * density).coerceAtLeast(1f)
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(radiusColor, lowerRim, Color.Transparent, lowerRim, radiusColor.copy(alpha = 0.72f)),
                start = androidx.compose.ui.geometry.Offset(0f, 0f),
                end = androidx.compose.ui.geometry.Offset(size.width, size.height)
            ),
            cornerRadius = shapeRadius,
            style = Stroke(width = stroke)
        )

        // Broad, soft specular reflection travelling across the glass face.
        val x = size.width * sweep.value
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(
                    Color.Transparent,
                    (if (dark) Color(0xFFBFE8FF) else Color(0xFF6CBDE8)).copy(alpha = if (dark) 0.16f else 0.14f),
                    Color.White.copy(alpha = if (dark) 0.08f else 0.07f),
                    Color.Transparent
                ),
                start = androidx.compose.ui.geometry.Offset(x - size.width * 0.38f, 0f),
                end = androidx.compose.ui.geometry.Offset(x + size.width * 0.38f, size.height)
            ),
            cornerRadius = shapeRadius
        )
        drawRoundRect(
            color = radiusColor.copy(alpha = if (dark) 0.26f else 0.34f),
            topLeft = androidx.compose.ui.geometry.Offset(stroke * 1.5f, stroke * 1.5f),
            size = androidx.compose.ui.geometry.Size(
                (size.width - stroke * 3f).coerceAtLeast(0f),
                (size.height - stroke * 3f).coerceAtLeast(0f)
            ),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius((radius - stroke).coerceAtLeast(0f)),
            style = Stroke(width = stroke * 0.55f)
        )
    }
}
@Composable
private fun GlassActionButton(onClick: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val dark = LocalGlassDarkTheme.current ?: false
    val backdrop = LocalGlassBackdrop.current
    val shape = RoundedCornerShape(999.dp)
    // Keep the pointer target OUTSIDE the optical drawing modifiers. This prevents
    // backdrop/effect layers from swallowing taps on some Compose/device combinations.
    Box(
        modifier = modifier
            .glassEffect(backdrop, appGlassMaterial(dark, strong = true), shape)
            .customGlassRim(dark, 999.dp)
            .clip(shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
            content()
        }
    }
}

@Composable
private fun GlassSegmentedControl(
    items: List<Pair<String, String>>,
    selected: String,
    onSelected: (String) -> Unit,
    modifier: Modifier = Modifier,
    height: androidx.compose.ui.unit.Dp = 48.dp
) {
    val dark = LocalGlassDarkTheme.current ?: false
    val backdrop = LocalGlassBackdrop.current
    val railShape = RoundedCornerShape(999.dp)
    Box(modifier.fillMaxWidth().height(height)) {
        // The rail is visual only. It never owns a pointer target.
        Box(
            Modifier.matchParentSize()
                .glassEffect(backdrop, appGlassMaterial(dark, strong = false), railShape)
                .customGlassRim(dark, 999.dp)
                .clip(railShape)
        )
        Row(
            Modifier.fillMaxSize().padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { (key, label) ->
                val isSelected = selected == key
                val segmentShape = RoundedCornerShape(999.dp)
                Box(
                    modifier = Modifier.weight(1f).fillMaxHeight()
                        .clip(segmentShape)
                        .then(
                            if (isSelected) Modifier
                                .glassEffect(backdrop, appGlassMaterial(dark, strong = true), segmentShape)
                                .customGlassRim(dark, 999.dp)
                            else Modifier
                        )
                        // clickable is deliberately last, above every drawing/effect modifier.
                        .clickable(onClick = { onSelected(key) }),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label,
                        color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = if (items.size >= 4) 11.sp else 13.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false
                    )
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
        Button(onClick = { onOpen(material) }, modifier = Modifier.fillMaxWidth()) { Text("Открыть материал") }
    }
}

@Composable
private fun StudyScreen(
    material: Material?,
    store: LibraryStore?,
    kind: String,
    search: String,
    onSearchChange: (String) -> Unit
) {
    if (material == null) { EmptyLibrary(); return }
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
                contentPadding = PaddingValues(top = 122.dp, bottom = 112.dp),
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
                                Text(term, fontWeight = FontWeight.SemiBold)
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
                contentPadding = PaddingValues(top = 126.dp, bottom = 112.dp),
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
            }            "Словарь" -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 126.dp, bottom = 112.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item { OutlinedTextField(value = search, onValueChange = onSearchChange, modifier = Modifier.fillMaxWidth(), placeholder = { Text("Поиск термина") }, singleLine = true) }
                item { Text("${glossary.size} терминов", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                if (glossary.isEmpty()) item { UltraGlassSurface(Modifier.fillMaxWidth()) { Text("В этом материале пока нет словаря.", Modifier.padding(18.dp), color = MaterialTheme.colorScheme.onSurface) } }
                items(glossary, key = { it.key }) { (term, definition) ->
                    UltraGlassSurface(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(term, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                            Text(definition, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
            "Тест" -> QuizScreen(
                modifier = Modifier.fillMaxSize().padding(top = 126.dp),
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
                contentPadding = PaddingValues(top = 126.dp, bottom = 112.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (material.sourceText.isNotBlank() && material.sourceText != "Встроенный учебный материал") {
                    item(key = "imported-source-text") {
                        UltraGlassSurface(Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("Содержимое файла", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                SelectionContainer {
                                    Text(material.sourceText, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                                }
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
        contentPadding = PaddingValues(top = 126.dp, bottom = 112.dp),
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
private fun SettingsScreen(message: String, themeMode: String, onThemeModeChange: (String) -> Unit, onAddFile: () -> Unit) {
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
        item { Text("Библиотека материалов", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface) }
        item { Text("Добавляй конспекты и учебные материалы. Каждый файл появится отдельной карточкой в библиотеке.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        item { Button(onClick = onAddFile, modifier = Modifier.fillMaxWidth()) { Text("＋  Добавить файл") } }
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