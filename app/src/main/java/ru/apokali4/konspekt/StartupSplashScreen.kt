package ru.apokali4.konspekt

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun StartupSplashScreen(step: Int, isDark: Boolean) {
    val transition = rememberInfiniteTransition(label = "book-loading")
    val pageTurn by transition.animateFloat(
        initialValue = 0f,
        targetValue = 156f,
        animationSpec = infiniteRepeatable(
            animation = tween(1150, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "page-turn"
    )
    val glow by transition.animateFloat(
        initialValue = 0.55f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(1350, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glow-pulse"
    )
    val floatY by transition.animateFloat(
        initialValue = -4f,
        targetValue = 4f,
        animationSpec = infiniteRepeatable(
            animation = tween(1700, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "book-float"
    )
    val targetProgress = when (step) {
        0 -> 0.16f
        1 -> 0.62f
        else -> 0.94f
    }
    val progress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = tween(500, easing = FastOutSlowInEasing),
        label = "startup-progress"
    )
    val status = when (step) {
        0 -> "Запуск приложения…"
        1 -> "Загружаем библиотеку…"
        else -> "Подготавливаем материалы…"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    if (isDark) listOf(Color(0xFF0B1118), Color(0xFF1C2935), Color(0xFF334451)) else listOf(Color(0xFFE9E0D0), Color(0xFFF5F0E6), Color(0xFFF8F4EB))
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(310.dp)
                .background(
                    Brush.radialGradient(
                        listOf(Color(0x88B8A58A).copy(alpha = glow * 0.72f), Color.Transparent)
                    ),
                    RoundedCornerShape(50)
                )
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 38.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Row(
                modifier = Modifier
                    .width(190.dp)
                    .height(126.dp)
                    .offset(y = floatY.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .graphicsLayer {
                            rotationY = -7f
                            transformOrigin = TransformOrigin(1f, 0.5f)
                        }
                        .background(
                            Brush.linearGradient(listOf(Color(0xFFFFF8EE), Color(0xFFB8A58A))),
                            RoundedCornerShape(topStart = 30.dp, bottomStart = 9.dp)
                        )
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .graphicsLayer {
                            rotationY = pageTurn
                            transformOrigin = TransformOrigin(0f, 0.5f)
                            cameraDistance = 18f * density
                        }
                        .background(
                            Brush.linearGradient(listOf(Color(0xFFFFFCF5), Color(0xFFD4C3A8))),
                            RoundedCornerShape(topEnd = 30.dp, bottomEnd = 9.dp)
                        )
                )
            }
            Spacer(Modifier.height(38.dp))
            Text(
                text = "Конспект",
                color = if (isDark) Color(0xFFF0F3F5) else Color(0xFF302B24),
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.2.sp
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Учись · Повторяй · Закрепляй",
                color = if (isDark) Color(0xFFB5C0C9) else Color(0xFF6F665A),
                fontSize = 14.sp
            )
            Spacer(Modifier.height(42.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .background(if (isDark) Color(0xFF435463) else Color(0xFFD0C5B5), RoundedCornerShape(50))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .background(
                            Brush.horizontalGradient(listOf(Color(0xFF9A8467), Color(0xFFD7C7AD))),
                            RoundedCornerShape(50)
                        )
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(status, color = if (isDark) Color(0xFFDCE3E8) else Color(0xFF6F665A), fontSize = 14.sp)
            Spacer(Modifier.height(28.dp))
            val labels = listOf("Запуск приложения", "Загрузка библиотеки", "Подготовка интерфейса")
            labels.forEachIndexed { index, label ->
                val done = step > index
                val active = step == index
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (done) "✓" else if (active) "◌" else "·",
                        color = if (done) Color(0xFF69E58C) else Color(0xFFB8A58A),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = label,
                        color = if (active || done) { if (isDark) Color(0xFFF0F3F5) else Color(0xFF302B24) } else Color(0xFF8A8175),
                        fontSize = 14.sp
                    )
                }
            }
        }
    }
}
