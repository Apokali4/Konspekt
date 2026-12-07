package ru.apokali4.konspekt.glass

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Единые параметры материалов стекла для экранов приложения. */
object GlassTuning {
    // Единый материал из переданного Liquid Glass UI: мягкая кромка, без тяжёлого блюра.
    val edge = GlassEdge.Soft
    val cardBlur = 3.dp
    val cardRefraction = 8.dp
    const val cardTintStrength = 0.14f

    // Хром-панели используют умеренную линзу, без чёрных полумесяцев по краям.
    val chromeBlur = 0.dp
    val chromeRefraction = 8.dp
    const val chromeMagnification = 1.16f

    // Контент списка не должен прокручиваться под плавающими панелями.
    val studyTopContentInset = 132.dp
    val studyBottomContentInset = 144.dp

    const val lightChromeTintStrength = 0.0f
    const val darkChromeTintStrength = 0.0f

    // Широкая зона преломления делает переход плавным, а не превращает край в чёрный ободок.
    val cardBezel = 16.dp
    val chromeBezel = 16.dp
    val lensBezel = 22.dp
    const val softEdgeLight = 0.06f
    const val softShadowScale = 0.035f
    const val softContourTopAlpha = 0.06f
    const val softContourMidAlpha = 0.02f
    const val softContourBottomAlpha = 0.025f
    val softContourWidth = 0.35.dp
}

/*
 * Готовый UI-набор "Конспект" на жидком стекле.
 * Сменить package на свой (в обоих файлах), положить рядом с остальным кодом.
 *
 * Быстрый тест, MainActivity:
 *
 *   override fun onCreate(savedInstanceState: Bundle?) {
 *       super.onCreate(savedInstanceState)
 *       enableEdgeToEdge()                       // нужно, чтобы стекло шло под системные панели
 *       setContent { KonspektGlassSample() }
 *   }
 *
 * Свои данные: KonspektGlassHome(notes = ..., onNoteClick = ..., onAddNote = ..., ...)
 */

// ───────────────────────── Модели ─────────────────────────

data class NoteUi(val id: Long, val title: String, val preview: String, val date: String)

enum class KonspektTab(val label: String, val icon: ImageVector) {
    Notes("Заметки", Icons.Default.Edit),
    Search("Поиск", Icons.Default.Search),
    Favorites("Избранное", Icons.Default.Star),
    Settings("Настройки", Icons.Default.Settings),
}

@Composable
private fun glassContentColor(): Color =
    if (isSystemInDarkTheme()) Color.White else Color(0xFF0B1B3A)

private fun GlassQuality.lighter(): GlassQuality =
    if (this == GlassQuality.HIGH) GlassQuality.BALANCED else this

// ───────────────────────── Экран ─────────────────────────

@Composable
fun KonspektGlassHome(
    notes: List<NoteUi>,
    selectedTab: KonspektTab,
    onTabSelected: (KonspektTab) -> Unit,
    onNoteClick: (NoteUi) -> Unit,
    onAddNote: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val quality = rememberGlassQuality()

    LiquidGlassHost(
        modifier = modifier.fillMaxSize(),
        background = { NotesBackground(notes, onNoteClick) },
    ) { backdrop ->
        GlassTopBar(
            backdrop = backdrop,
            title = "Конспект",
            quality = quality,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 8.dp),
        )
        GlassFab(
            backdrop = backdrop,
            onClick = onAddNote,
            quality = quality,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 24.dp, bottom = 108.dp),
        )
        GlassBottomBar(
            backdrop = backdrop,
            tabs = KonspektTab.values().toList(),
            selected = selectedTab,
            onSelect = onTabSelected,
            quality = quality,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
        )
    }
}

// ───────────────────────── Фон: то, что стекло преломляет ─────────────────────────

private val cardPalette = listOf(
    Color(0xFFFF6B6B) to Color(0xFFFF8E53),
    Color(0xFF4FACFE) to Color(0xFF00F2FE),
    Color(0xFF43E97B) to Color(0xFF38F9D7),
    Color(0xFFA18CD1) to Color(0xFFFBC2EB),
    Color(0xFFF6D365) to Color(0xFFFDA085),
)

@Composable
private fun NotesBackground(notes: List<NoteUi>, onNoteClick: (NoteUi) -> Unit) {
    val dark = isSystemInDarkTheme()
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    if (dark) listOf(Color(0xFF0B1220), Color(0xFF16233F), Color(0xFF2B1A55))
                    else listOf(Color(0xFFCDE8FF), Color(0xFFFFE0EE), Color(0xFFFFF4C2))
                )
            )
    ) {
        // цветные пятна, чтобы стеклу было что искажать даже между карточками
        Box(
            Modifier.offset(x = (-60).dp, y = 160.dp).size(280.dp)
                .background(Brush.radialGradient(listOf(Color(0xFFFF5E8A).copy(alpha = 0.55f), Color.Transparent)), CircleShape)
        )
        Box(
            Modifier.align(Alignment.CenterEnd).offset(x = 90.dp, y = 120.dp).size(320.dp)
                .background(Brush.radialGradient(listOf(Color(0xFF3DD6FF).copy(alpha = 0.50f), Color.Transparent)), CircleShape)
        )
        Box(
            Modifier.align(Alignment.BottomStart).offset(x = (-40).dp, y = (-60).dp).size(300.dp)
                .background(Brush.radialGradient(listOf(Color(0xFF7CFFB2).copy(alpha = 0.45f), Color.Transparent)), CircleShape)
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp, end = 20.dp,
                top = topInset + 88.dp,
                bottom = 200.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(notes, key = { it.id }) { note ->
                NoteCard(note, cardPalette[(note.id % cardPalette.size).toInt()], onNoteClick)
            }
        }
    }
}

@Composable
private fun NoteCard(note: NoteUi, colors: Pair<Color, Color>, onClick: (NoteUi) -> Unit) {
    val ink = Color(0xFF0F172A)
    Column(
        Modifier
            .fillMaxWidth()
            .background(Brush.linearGradient(listOf(colors.first, colors.second)), RoundedCornerShape(26.dp))
            .clickable { onClick(note) }
            .padding(20.dp)
    ) {
        Text(
            note.title, color = ink, fontSize = 20.sp, fontWeight = FontWeight.Bold,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            note.preview, color = ink.copy(alpha = 0.75f), fontSize = 14.sp,
            maxLines = 3, overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(12.dp))
        Text(note.date, color = ink.copy(alpha = 0.55f), fontSize = 12.sp)
    }
}

// ───────────────────────── Стеклянные элементы ─────────────────────────

@Composable
fun GlassTopBar(
    backdrop: GlassBackdrop,
    title: String,
    quality: GlassQuality,
    modifier: Modifier = Modifier,
) {
    LiquidGlassPanel(
        backdrop = backdrop,
        modifier = modifier,
        quality = quality.lighter(),
        cornerRadius = 26.dp,
        blurRadius = 2.dp,
        refraction = 20.dp,
        bezel = 20.dp,
    ) {
        Text(
            title, color = glassContentColor(), fontSize = 20.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 32.dp, vertical = 14.dp),
        )
    }
}

@Composable
fun GlassFab(
    backdrop: GlassBackdrop,
    onClick: () -> Unit,
    quality: GlassQuality,
    modifier: Modifier = Modifier,
) {
    LiquidGlassPanel(
        backdrop = backdrop,
        modifier = modifier.size(68.dp),
        quality = quality,
        cornerRadius = 34.dp,
        refraction = 26.dp,
        bezel = 26.dp,
        onClick = onClick,
    ) {
        Icon(
            Icons.Default.Add, contentDescription = "Новая заметка",
            tint = glassContentColor(), modifier = Modifier.align(Alignment.Center).size(30.dp),
        )
    }
}

@Composable
fun GlassBottomBar(
    backdrop: GlassBackdrop,
    tabs: List<KonspektTab>,
    selected: KonspektTab,
    onSelect: (KonspektTab) -> Unit,
    quality: GlassQuality,
    modifier: Modifier = Modifier,
) {
    val onGlass = glassContentColor()

    LiquidGlassPanel(
        backdrop = backdrop,
        modifier = modifier.fillMaxWidth().height(76.dp),
        quality = quality,
        cornerRadius = 38.dp,
    ) {
        BoxWithConstraints(Modifier.matchParentSize().padding(6.dp)) {
            val tabW = maxWidth / tabs.size
            val x by animateDpAsState(
                targetValue = tabW * tabs.indexOf(selected),
                animationSpec = spring(dampingRatio = 0.62f, stiffness = 320f),
                label = "glassTabX",
            )

            // активная вкладка = вторая линза, которая переезжает по пружине
            LiquidGlassPanel(
                backdrop = backdrop,
                modifier = Modifier.offset(x = x).width(tabW).fillMaxHeight(),
                quality = quality.lighter(),
                cornerRadius = 32.dp,
                blurRadius = 0.dp,
                refraction = 14.dp,
                bezel = 16.dp,
            )

            Row(Modifier.matchParentSize()) {
                tabs.forEach { tab ->
                    val active = tab == selected
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) { onSelect(tab) },
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(
                            tab.icon, contentDescription = tab.label,
                            tint = onGlass.copy(alpha = if (active) 1f else 0.62f),
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            tab.label, color = onGlass.copy(alpha = if (active) 1f else 0.62f),
                            fontSize = 11.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

// ───────────────────────── Пример для проверки ─────────────────────────

@Composable
fun KonspektGlassSample() {
    var tab by remember { mutableStateOf(KonspektTab.Notes) }
    val notes = remember {
        listOf(
            NoteUi(0, "Лекция по матану", "Пределы, непрерывность, теорема Вейерштрасса. Не забыть разобрать пример с эпсилон-дельта.", "Сегодня"),
            NoteUi(1, "Список покупок", "Молоко, гречка, кофе, батарейки АА, зарядка для часов.", "Вчера"),
            NoteUi(2, "Идеи для проекта", "Сделать жидкое стекло на нижней панели, потом карточки, потом анимации перехода между экранами.", "3 дня назад"),
            NoteUi(3, "Книги", "Прочитать: Clean Architecture, Kotlin in Action, Designing Data-Intensive Applications.", "На прошлой неделе"),
            NoteUi(4, "План тренировок", "Пн: грудь, Ср: спина, Пт: ноги. Не пропускать растяжку.", "На прошлой неделе"),
            NoteUi(5, "Конспект по сетям", "OSI, TCP vs UDP, как работает DNS, что такое NAT и почему он всех бесит.", "2 недели назад"),
            NoteUi(6, "Подарок на ДР", "Наушники, книга или сертификат. Спросить у друзей до пятницы.", "2 недели назад"),
            NoteUi(7, "Compose заметки", "remember, derivedStateOf, graphicsLayer, RenderEffect: что где использовать.", "Месяц назад"),
        )
    }

    KonspektGlassHome(
        notes = notes,
        selectedTab = tab,
        onTabSelected = { tab = it },
        onNoteClick = { /* открыть заметку */ },
        onAddNote = { /* создать заметку */ },
    )
}