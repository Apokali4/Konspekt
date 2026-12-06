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
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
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
                    if (isDark) listOf(Color(0xFF07131F), Color(0xFF173344), Color(0xFF245064)) else listOf(Color(0xFFE6F0F5), Color(0xFFDCE8F0), Color(0xFFF0EAF5))
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(310.dp)
                .background(
                    Brush.radialGradient(
                        listOf(Color(0x8872E0E2).copy(alpha = glow * 0.72f), Color.Transparent)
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
            Image(
                painter = painterResource(id = R.drawable.ic_splash_book),
                contentDescription = "Открытая книга",
                modifier = Modifier
                    .size(width = 220.dp, height = 190.dp)
                    .offset(y = floatY.dp)
                    .graphicsLayer {
                        rotationY = (pageTurn * 0.035f) - 2.5f
                        rotationZ = -1.5f
                        cameraDistance = 22f * density
                    }
            )
            Spacer(Modifier.height(38.dp))
            Text(
                text = "Конспект 2.0",
                color = if (isDark) Color(0xFFF0F3F5) else Color(0xFF243743),
                fontSize = 34.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.2.sp
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Учись · Повторяй · Закрепляй",
                color = if (isDark) Color(0xFFB5C0C9) else Color(0xFF607782),
                fontSize = 14.sp
            )
            Spacer(Modifier.height(42.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .background(if (isDark) Color(0xFF294858) else Color(0xFFC5D9DF), RoundedCornerShape(50))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(progress.coerceIn(0f, 1f))
                        .fillMaxHeight()
                        .background(
                            Brush.horizontalGradient(listOf(Color(0xFF168F98), Color(0xFF72D8D8))),
                            RoundedCornerShape(50)
                        )
                )
            }
            Spacer(Modifier.height(14.dp))
            Text(status, color = if (isDark) Color(0xFFDCE3E8) else Color(0xFF607782), fontSize = 14.sp)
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
                        color = if (done) Color(0xFF69E58C) else Color(0xFF59C9CD),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = label,
                        color = if (active || done) { if (isDark) Color(0xFFF0F3F5) else Color(0xFF243743) } else Color(0xFF80949C),
                        fontSize = 14.sp
                    )
                }
            }
        }
    }
}
