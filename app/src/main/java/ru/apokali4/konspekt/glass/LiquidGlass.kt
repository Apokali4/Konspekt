@file:SuppressLint("NewApi")

package ru.apokali4.konspekt.glass
import android.annotation.SuppressLint
import android.app.ActivityManager
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

/*
 * Зависимости: Compose BOM 2024.12.01+ (GraphicsLayer.record), minSdk 31.
 *
 * Что внутри:
 *  - GlassStyle: тема-зависимые цвета (светлая/тёмная), ничего белого не зашито в шейдер
 *  - Глубина: двухслойная внешняя тень + внутренний объём (свет сверху-слева, тень снизу-справа)
 *  - Интерактив: пружинное нажатие, "желе" при отпускании, блик под пальцем, опциональный drag с резинкой
 *  - Фон-координаты считаются относительно Host (localPositionOf), а не корня экрана
 *  - Качество: HIGH / BALANCED / LITE, авто-выбор + оверлей с фреймтаймом
 */

// ───────────────────────── Стиль (тема) ─────────────────────────

@Immutable
data class GlassStyle(
    val tint: Color,
    val tintStrength: Float,
    val saturation: Float,
    val rim: Color,
    val rimStrength: Float,
    val innerShadow: Color,
    val innerShadowStrength: Float,
    val shadow: Color,
    val shadowStrength: Float,
) {
    companion object {
        val Light = GlassStyle(
            tint = Color(0xFFF5F5F2), tintStrength = 0.012f, saturation = 1.0f,
            rim = Color(0xFFFFFFFF), rimStrength = 0.18f,
            innerShadow = Color(0xFF465057), innerShadowStrength = 0.018f,
            shadow = Color(0xFF30383D), shadowStrength = 0.055f,
        )
        val Dark = GlassStyle(
            tint = Color(0xFFE8E9E8), tintStrength = 0.012f, saturation = 1.0f,
            rim = Color(0xFFF7F8F8), rimStrength = 0.20f,
            innerShadow = Color(0xFF080B0D), innerShadowStrength = 0.085f,
            shadow = Color.Black, shadowStrength = 0.18f,
        )
    }
}

@Composable
fun rememberGlassStyle(dark: Boolean = isSystemInDarkTheme()): GlassStyle =
    remember(dark) { if (dark) GlassStyle.Dark else GlassStyle.Light }

// ───────────────────────── Качество ─────────────────────────

/** Уровень выраженности фаски стекла. */
enum class GlassEdge {
    /** Без фаски и внешней тени. */
    None,
    /** Мягкий объём без нарисованной обводки. */
    Soft,
    /** Полная фаска и тонкий контур. */
    Full,
}

enum class GlassQuality {
    /** Блюр + шейдер, 3 выборки (хроматическая аберрация). */
    HIGH,
    /** Блюр + шейдер, 1 выборка. Заметно дешевле по фрагментам. */
    BALANCED,
    /** Только блюр + тинт, без AGSL. Для API < 33 и слабого железа. */
    LITE,
}

@Composable
fun rememberGlassQuality(): GlassQuality {
    val ctx = LocalContext.current
    return remember {
        val am = ctx.getSystemService(ActivityManager::class.java)
        when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU -> GlassQuality.LITE
            am?.isLowRamDevice == true -> GlassQuality.LITE
            else -> GlassQuality.HIGH
        }
    }
}

// ───────────────────────── Backdrop / Host ─────────────────────────

@Stable
class GlassBackdrop internal constructor(internal val layer: GraphicsLayer) {
    /** Координаты Host. Позиция панели считается относительно НИХ, не относительно корня. */
    internal var hostCoords by mutableStateOf<LayoutCoordinates?>(null)
}

@Composable
fun LiquidGlassHost(
    modifier: Modifier = Modifier,
    background: @Composable () -> Unit,
    glass: @Composable BoxScope.(GlassBackdrop) -> Unit,
) {
    val layer = rememberGraphicsLayer()
    val backdrop = remember(layer) { GlassBackdrop(layer) }
    Box(modifier.onGloballyPositioned { backdrop.hostCoords = it }) {
        Box(
            Modifier
                .matchParentSize()
                .drawWithContent {
                    layer.record { this@drawWithContent.drawContent() }
                    drawLayer(layer)
                }
        ) { background() }
        glass(backdrop)
    }
}

// Размер слоя включает bleed с обеих сторон, чтобы шейдер видел фон за краем панели.
internal fun lensLayerExtent(panelExtent: Int, bleed: Int): Int = panelExtent + 2 * bleed

// ───────────────────────── Панель ─────────────────────────

@Composable
fun LiquidGlassPanel(
    backdrop: GlassBackdrop,
    modifier: Modifier = Modifier,
    style: GlassStyle = rememberGlassStyle(),
    quality: GlassQuality = rememberGlassQuality(),
    cornerRadius: Dp = 32.dp,
    blurRadius: Dp = 3.dp,
    refraction: Dp = 30.dp,
    magnification: Float = 1.16f,
    bezel: Dp = 30.dp,
    chroma: Float = 0f,
    edge: GlassEdge = GlassEdge.Soft,
    onClick: (() -> Unit)? = null,
    draggable: Boolean = false,
    content: @Composable BoxScope.() -> Unit = {},
) {
    val density = LocalDensity.current
    val shape = RoundedCornerShape(cornerRadius)

    // px-значения считаем один раз, не в каждом кадре
    val radiusPx = with(density) { cornerRadius.toPx() }
    val blurPx = with(density) { blurRadius.toPx() }
    val refractionPx = with(density) { refraction.toPx() }
    val bezelPx = with(density) { bezel.toPx() }
    // запас вокруг панели: блюр и преломление должны видеть фон ЗА краем, а не размазанный клэмп
    val bleedPx = refractionPx * 1.35f + blurPx * 2f
    val innerSpreadPx = with(density) { 5.dp.toPx() }
    val shiftX = with(density) { 1.5.dp.toPx() }
    val shiftY = with(density) { 2.dp.toPx() }
    // Soft keeps the optical lens intact; only the contour and edge shading are restrained.
    val edgeLight = when (edge) {
        GlassEdge.None -> 0f
        GlassEdge.Soft -> GlassTuning.softEdgeLight
        GlassEdge.Full -> 1f
    }

    val blur = remember(blurPx) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurPx > 0f)
            RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)
        else null
    }
    val glassShader = remember(quality) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && quality != GlassQuality.LITE)
            GlassShader(highQuality = quality == GlassQuality.HIGH)
        else null
    }
    val shadowPaint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }

    // интерактив
    val scope = rememberCoroutineScope()
    val press = remember { Animatable(0f) }
    val drag = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    var touch by remember { mutableStateOf(Offset.Zero) }

    // позиция
    var selfCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var moveTick by remember { mutableIntStateOf(0) }

    val interactive = onClick != null || draggable
    val gesture = if (!interactive) Modifier else Modifier.pointerInput(onClick, draggable) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            touch = down.position
            scope.launch { press.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 420f)) }
            var moved = false
            var tapped = false
            var draggedByUs = false
            var acc = Offset.Zero
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Final)
                val ch = event.changes.firstOrNull { it.id == down.id } ?: break
                if (ch.isConsumed && !draggedByUs) break // родительский LazyColumn забрал вертикальный скролл
                touch = ch.position
                if (!moved && (ch.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                    moved = true
                }
                if (draggable && moved) {
                    draggedByUs = true
                    acc += ch.positionChange() * 0.55f // резинка
                    val target = acc
                    scope.launch { drag.snapTo(target) }
                    ch.consume()
                }
                if (!ch.pressed) {
                    tapped = !moved
                    break
                }
            }
            if (tapped) onClick?.invoke()
            // отпускание: пружина с перелётом, получается "желе"
            scope.launch { press.animateTo(0f, spring(dampingRatio = 0.35f, stiffness = 200f)) }
            if (draggable) scope.launch {
                drag.animateTo(Offset.Zero, spring(dampingRatio = 0.5f, stiffness = 160f))
            }
        }
    }

    Box(
        modifier
            .onGloballyPositioned { selfCoords = it; moveTick++ }
            .then(gesture),
        propagateMinConstraints = true,
    ) {
        Box(
            Modifier
                .graphicsLayer {
                    val s = 1f + 0.07f * press.value
                    scaleX = s
                    scaleY = s
                    translationX = drag.value.x
                    translationY = drag.value.y
                }
                .drawBehind {
                    // Soft оставляет только едва заметную широкую тень. None не рисует её вовсе.
                    if (edge == GlassEdge.Soft) {
                        glassShadow(
                            shadowPaint, radiusPx,
                            style.shadow.copy(alpha = style.shadowStrength * GlassTuning.softShadowScale),
                            blur = 14.dp.toPx(), dy = 2.5.dp.toPx(),
                        )
                    } else if (edge == GlassEdge.Full) {
                        glassShadow(
                            shadowPaint, radiusPx,
                            style.shadow.copy(alpha = style.shadowStrength * 0.28f),
                            blur = 22.dp.toPx(), dy = 8.dp.toPx(),
                        )
                        glassShadow(
                            shadowPaint, radiusPx,
                            style.shadow.copy(alpha = style.shadowStrength * 0.08f),
                            blur = 3.dp.toPx(), dy = 1.dp.toPx(),
                        )
                    }
                }
        ) {
            // стекло (обрезаем по форме; слой внутри больше панели на bleed)
            Box(Modifier.matchParentSize().clip(shape)) {
                Box(
                    Modifier
                        .matchParentSize()
                        .graphicsLayer {
                            // этот блок перезапускается только при смене press/touch/размера, без рекомпозиции
                            renderEffect = when {
                                glassShader != null -> {
                                    val panelW = size.width - 2f * bleedPx
                                    val panelH = size.height - 2f * bleedPx
                                    glassShader.build(
                                        inner = blur,
                                        panelW = panelW, panelH = panelH,
                                        radius = min(radiusPx, min(panelW, panelH) / 2f),
                                        bleed = bleedPx, bezel = bezelPx,
                                        refraction = refractionPx, magnification = magnification, chroma = chroma,
                                        style = style,
                                        innerSpread = innerSpreadPx, shiftX = shiftX, shiftY = shiftY,
                                        edgeLight = edgeLight,
                                        press = max(press.value, 0f),
                                        touchX = touch.x, touchY = touch.y,
                                    ).asComposeRenderEffect()
                                }
                                blur != null -> blur.asComposeRenderEffect()
                                else -> null
                            }
                        }
                        .drawBehind {
                            @Suppress("UNUSED_VARIABLE") val tickRead = moveTick // подписка на сдвиг панели
                            val host = backdrop.hostCoords
                            val self = selfCoords
                            val base =
                                if (host != null && host.isAttached && self != null && self.isAttached)
                                    host.localPositionOf(self, Offset.Zero)
                                else Offset.Zero
                            // drag уже двигает всю панель слоем, значит фон надо сдвинуть в обратную сторону
                            val p = base + drag.value
                            translate(left = bleedPx - p.x, top = bleedPx - p.y) {
                                drawLayer(backdrop.layer)
                            }
                            if (glassShader == null) {
                                drawRect(style.tint.copy(alpha = style.tintStrength + 0.08f))
                            }
                        }
                        // Exact demo geometry: expand the rendered layer AFTER the effect modifier.
                        .layout { measurable, constraints ->
                            val b = bleedPx.roundToInt()
                            val w = constraints.maxWidth
                            val h = constraints.maxHeight
                            val placeable = measurable.measure(
                                Constraints.fixed(lensLayerExtent(w, b), lensLayerExtent(h, b))
                            )
                            layout(w, h) { placeable.place(-b, -b) }
                        }
                )
            }

            // Full keeps the pronounced contour; Soft gets one restrained hairline.
            if (edge != GlassEdge.None) {
                Box(
                    Modifier
                        .matchParentSize()
                        .drawBehind {
                            val soft = edge == GlassEdge.Soft
                            val sw = (if (soft) GlassTuning.softContourWidth else 0.75.dp).toPx()
                            val topAlpha = if (soft) GlassTuning.softContourTopAlpha else 0.22f
                            val midAlpha = if (soft) GlassTuning.softContourMidAlpha else 0.06f
                            val lowAlpha = if (soft) GlassTuning.softContourBottomAlpha else 0.10f
                            drawRoundRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        style.rim.copy(alpha = topAlpha * style.rimStrength),
                                        style.rim.copy(alpha = midAlpha * style.rimStrength),
                                        style.rim.copy(alpha = lowAlpha * style.rimStrength),
                                    ),
                                    startY = 0f,
                                    endY = size.height,
                                ),
                                topLeft = Offset(sw / 2f, sw / 2f),
                                size = androidx.compose.ui.geometry.Size(size.width - sw, size.height - sw),
                                cornerRadius = CornerRadius(max(radiusPx - sw / 2f, 0f)),
                                style = Stroke(sw),
                            )
                        }
                )
            }

            content()
        }
    }
}

private fun DrawScope.glassShadow(
    paint: android.graphics.Paint,
    radius: Float,
    color: Color,
    blur: Float,
    dy: Float,
) {
    val path = Path().apply {
        addRoundRect(RoundRect(0f, 0f, size.width, size.height, CornerRadius(radius)))
    }
    // внутри формы тень вырезаем, иначе она просвечивает сквозь стекло
    clipPath(path, ClipOp.Difference) {
        paint.color = color.toArgb()
        paint.setShadowLayer(blur, 0f, dy, color.toArgb())
        drawContext.canvas.nativeCanvas.drawRoundRect(
            0f, 0f, size.width, size.height, radius, radius, paint
        )
    }
}

// ───────────────────────── AGSL ─────────────────────────

private const val TAPS_HIGH = """
    float3 col = float3(
        content.eval(clamp(sourceCoord + off * chroma, float2(0.0), hi)).r,
        content.eval(clamp(sourceCoord, float2(0.0), hi)).g,
        content.eval(clamp(sourceCoord - off * chroma, float2(0.0), hi)).b
    );
"""

private const val TAPS_LITE = """
    float3 col = content.eval(clamp(sourceCoord, float2(0.0), hi)).rgb;
"""

private fun glassAgsl(highQuality: Boolean): String = """
uniform shader content;
uniform float2 size;        // размер панели, px
uniform float radius;
uniform float bleed;        // запас вокруг панели в слое, px
uniform float bezel;        // ширина изогнутого края, px
uniform float refraction;   // сила преломления, px
uniform float magnification; // увеличение изображения внутри выпуклой линзы
uniform float chroma;
uniform float saturation;
uniform float4 tint;        // rgb + сила
uniform float4 rim;         // rgb + сила
uniform float4 innerShade;  // rgb + сила
uniform float innerSpread;
uniform float edgeLight;
uniform float2 shift;       // сдвиг для внутреннего объёма
uniform float2 touch;       // точка касания в координатах панели
uniform float press;        // 0..1

float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}

// аналитический градиент SDF: дешевле, чем 4 лишних вызова sdRoundBox
float2 sdGrad(float2 p, float2 b, float r) {
    float2 s = sign(p);
    float2 q = abs(p) - b + r;
    if (q.x > 0.0 || q.y > 0.0) {
        return s * normalize(max(q, 0.0) + float2(1e-5));
    }
    return q.x > q.y ? float2(s.x, 0.0) : float2(0.0, s.y);
}

half4 main(float2 coord) {
    float2 hs = size * 0.5;
    float2 p = coord - float2(bleed) - hs;
    float d = sdRoundBox(p, hs, radius);
    float2 n = sdGrad(p, hs, radius);

    float t = clamp(-d / bezel, 0.0, 1.0);
    float u = 1.0 - t;
    float bend = u * u * u * refraction * (1.0 + 0.35 * press);
    // семплим наружу: на ободке видно сжатый фон за краем (поэтому нужен bleed)
    float2 off = n * bend;
    float lens = smoothstep(0.0, max(bezel, 1.0), -d);
    float mag = mix(1.0, max(magnification, 1.0), lens);
    float2 sourceCoord = coord + (p / mag - p) + off;
    float2 hi = size + float2(2.0 * bleed) - float2(1.0);

    //TAPS

    // тинт и насыщенность: цвета из темы, никакого жёсткого белого
    col = mix(col, tint.rgb, tint.a);
    float luma = dot(col, float3(0.299, 0.587, 0.114));
    col = mix(float3(luma), col, saturation);

    // объём: тень снизу-справа, свет сверху-слева
    float dShade = sdRoundBox(p + shift, hs, radius);
    float shade = smoothstep(-innerSpread, 0.0, dShade);
    col = mix(col, innerShade.rgb, shade * innerShade.a * edgeLight);

    float dLight = sdRoundBox(p - shift, hs, radius);
    float lightAmt = smoothstep(-innerSpread * 0.6, 0.0, dLight);
    col += rim.rgb * lightAmt * rim.a * 0.24 * edgeLight;

    // зеркальный блик по ободку
    float2 lightDir = normalize(float2(-0.55, -0.83));
    float u2 = u * u;
    float spec = (u2 * u2) * (0.35 + 0.65 * max(dot(n, lightDir), 0.0));
    float back = (u2 * u2) * 0.25 * max(dot(n, -lightDir), 0.0);
    col += rim.rgb * (spec + back) * rim.a * edgeLight;

    // блик под пальцем
    float sg = 0.5 * min(size.x, size.y);
    float2 dt = (coord - float2(bleed)) - touch;
    float glow = exp(-dot(dt, dt) / (2.0 * sg * sg));


    return half4(half3(clamp(col, 0.0, 1.0)), 1.0);
}
""".replace("//TAPS", if (highQuality) TAPS_HIGH else TAPS_LITE)

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class GlassShader(highQuality: Boolean) {
    private val shader = RuntimeShader(glassAgsl(highQuality))

    @SuppressLint("NewApi")
    fun build(
        inner: RenderEffect?,
        panelW: Float, panelH: Float,
        radius: Float, bleed: Float, bezel: Float,
        refraction: Float, magnification: Float, chroma: Float,
        style: GlassStyle,
        innerSpread: Float, shiftX: Float, shiftY: Float,
        edgeLight: Float,
        press: Float, touchX: Float, touchY: Float,
    ): RenderEffect {
        shader.setFloatUniform("size", panelW, panelH)
        shader.setFloatUniform("radius", radius)
        shader.setFloatUniform("bleed", bleed)
        shader.setFloatUniform("bezel", bezel)
        shader.setFloatUniform("refraction", refraction)
        shader.setFloatUniform("magnification", magnification)
        shader.setFloatUniform("chroma", chroma)
        shader.setFloatUniform("saturation", style.saturation)
        shader.setFloatUniform("edgeLight", edgeLight)
        style.tint.let { shader.setFloatUniform("tint", it.red, it.green, it.blue, style.tintStrength) }
        style.rim.let { shader.setFloatUniform("rim", it.red, it.green, it.blue, style.rimStrength) }
        style.innerShadow.let {
            shader.setFloatUniform("innerShade", it.red, it.green, it.blue, style.innerShadowStrength)
        }
        shader.setFloatUniform("innerSpread", innerSpread)
        shader.setFloatUniform("shift", shiftX, shiftY)
        shader.setFloatUniform("touch", touchX, touchY)
        shader.setFloatUniform("press", press)
        val opticalEffect = RenderEffect.createRuntimeShaderEffect(shader, "content")
        return if (inner == null) opticalEffect else RenderEffect.createChainEffect(opticalEffect, inner)
    }
}

// ───────────────────────── Проверка перформанса ─────────────────────────

/**
 * Оверлей с интервалами между кадрами. Меряет именно джанк (пропущенные vsync),
 * а не чистое время GPU. Для GPU-цифр смотри Perfetto / gfxinfo (команды в конце файла).
 */
@Composable
fun GlassFrameStats(modifier: Modifier = Modifier, dark: Boolean = isSystemInDarkTheme()) {
    var text by remember { mutableStateOf("…") }
    LaunchedEffect(Unit) {
        val n = 120
        val samples = LongArray(n)
        var i = 0
        var last = 0L
        while (true) {
            val now = withFrameNanos { it }
            if (last != 0L) {
                samples[i % n] = now - last
                i++
                if (i % 30 == 0) {
                    val cnt = min(i, n)
                    var sum = 0L
                    var worst = 0L
                    for (k in 0 until cnt) { sum += samples[k]; worst = max(worst, samples[k]) }
                    text = "avg %.1f ms · worst %.1f ms".format(sum / cnt / 1e6, worst / 1e6)
                }
            }
            last = now
        }
    }
    Text(
        text,
        color = if (dark) Color(0xFFB8FFD0) else Color(0xFF0B3B1E),
        fontSize = 12.sp,
        modifier = modifier
            .background(Color.Black.copy(alpha = if (dark) 0.35f else 0.12f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

// ───────────────────────── Демо ─────────────────────────

@Composable
fun LiquidGlassDemo() {
    val dark = isSystemInDarkTheme()
    val textColor = if (dark) Color.White else Color(0xFF0B1B3A)
    var count by remember { mutableIntStateOf(0) }

    Box(Modifier.fillMaxSize()) {
        LiquidGlassHost(
            modifier = Modifier.fillMaxSize(),
            background = {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.linearGradient(
                                if (dark) listOf(Color(0xFF0B1220), Color(0xFF1B2B4A), Color(0xFF3B1F6B))
                                else listOf(Color(0xFFBFE3FF), Color(0xFFFFD9E8), Color(0xFFFFF1B8))
                            )
                        )
                ) {
                    Box(Modifier.offset(40.dp, 120.dp).size(180.dp).background(Color(0xFFFF4E50), CircleShape))
                    Box(Modifier.offset(200.dp, 360.dp).size(220.dp).background(Color(0xFFF9D423), CircleShape))
                    Box(Modifier.offset(30.dp, 560.dp).size(160.dp).background(Color(0xFF00F5A0), CircleShape))
                    Text(
                        "Жидкое стекло",
                        color = textColor, fontSize = 40.sp, fontWeight = FontWeight.Black,
                        modifier = Modifier.padding(start = 24.dp, top = 280.dp),
                    )
                }
            },
            glass = { backdrop ->
                LiquidGlassPanel(
                    backdrop = backdrop,
                    modifier = Modifier.align(Alignment.Center).size(300.dp, 150.dp),
                    draggable = true, // тяни пальцем, отпусти и посмотри на пружину
                ) {
                    Text(
                        "Liquid Glass", color = textColor, fontSize = 24.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
                LiquidGlassPanel(
                    backdrop = backdrop,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp),
                    cornerRadius = 28.dp,
                    onClick = { count++ },
                ) {
                    Text(
                        "Нажато: $count", color = textColor, fontSize = 18.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 28.dp, vertical = 16.dp),
                    )
                }
            },
        )
        GlassFrameStats(Modifier.align(Alignment.TopStart).padding(16.dp))
    }
}

/*
 * ── Как мерить по-настоящему ──
 *
 * 1) Кадры из adb (на включённом экране с анимацией, пока тянешь панель):
 *    adb shell dumpsys gfxinfo <package> reset
 *    ...потыкай/потяни стекло 10-15 секунд...
 *    adb shell dumpsys gfxinfo <package>
 *    Смотри "Janky frames" и 90th/95th/99th percentile.
 *
 * 2) Perfetto / Android Studio Profiler -> System Trace: ищи RenderThread и GPU completion.
 *
 * 3) Macrobenchmark (FrameTimingMetric):
 *    @Test fun glassScroll() = rule.measureRepeated(
 *        packageName = "com.example.app",
 *        metrics = listOf(FrameTimingMetric()),
 *        iterations = 10,
 *        startupMode = StartupMode.WARM,
 *    ) {
 *        startActivityAndWait()
 *        device.findObject(By.desc("glass")).drag(Point(500, 1200))
 *    }
 *    Сравни HIGH vs BALANCED vs LITE на своём телефоне, цифры решают, а не мои слова.
 */

// ───────────────────────── Двухуровневая сцена ─────────────────────────

/**
 * Два независимых backdrop-слоя:
 * wallpaperBackdrop видит только обои и используется карточками;
 * sceneBackdrop видит обои вместе с контентом и используется плавающими панелями.
 */
@Composable
fun LiquidGlassSceneHost(
    modifier: Modifier = Modifier,
    wallpaper: @Composable () -> Unit,
    content: @Composable BoxScope.(wallpaperBackdrop: GlassBackdrop) -> Unit,
    chrome: @Composable BoxScope.(sceneBackdrop: GlassBackdrop) -> Unit,
) {
    val baseLayer = rememberGraphicsLayer()
    val sceneLayer = rememberGraphicsLayer()
    val base = remember(baseLayer) { GlassBackdrop(baseLayer) }
    val scene = remember(sceneLayer) { GlassBackdrop(sceneLayer) }

    Box(modifier.onGloballyPositioned {
        base.hostCoords = it
        scene.hostCoords = it
    }) {
        Box(
            Modifier.matchParentSize().drawWithContent {
                sceneLayer.record { this@drawWithContent.drawContent() }
                drawLayer(sceneLayer)
            }
        ) {
            Box(
                Modifier.matchParentSize().drawWithContent {
                    baseLayer.record { this@drawWithContent.drawContent() }
                    drawLayer(baseLayer)
                }
            ) { wallpaper() }
            Box(Modifier.matchParentSize()) { content(base) }
        }
        chrome(scene)
    }
}
