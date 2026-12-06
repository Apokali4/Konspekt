package ru.apokali4.konspekt
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
@Composable
internal fun TitleSplashScreen(isDark: Boolean, onFinished: () -> Unit) {
 val transition=rememberInfiniteTransition(label="title-splash")
 val glow by transition.animateFloat(0.48f,0.95f,infiniteRepeatable(tween(1500,easing=FastOutSlowInEasing),RepeatMode.Reverse),label="title-glow")
 val floatY by transition.animateFloat(-5f,5f,infiniteRepeatable(tween(2100,easing=FastOutSlowInEasing),RepeatMode.Reverse),label="title-float")
 LaunchedEffect(Unit){delay(1900);onFinished()}
 val bg=if(isDark) listOf(Color(0xFF07131F),Color(0xFF142B3B),Color(0xFF202C43)) else listOf(Color(0xFFE6F0F5),Color(0xFFDCE8F0),Color(0xFFF0EAF5))
 val accent=if(isDark) Color(0xFF72E0E2) else Color(0xFF168F98)
 val fg=if(isDark) Color(0xFFF0F7FA) else Color(0xFF243743)
 Box(Modifier.fillMaxSize().background(Brush.linearGradient(bg)),contentAlignment=Alignment.Center){
  Box(Modifier.align(Alignment.Center).size(330.dp).background(Brush.radialGradient(listOf(accent.copy(alpha=glow*0.34f),Color.Transparent)),CircleShape))
  Box(Modifier.align(Alignment.TopEnd).size(220.dp).background(Brush.radialGradient(listOf(Color(0xFF8A78D8).copy(alpha=0.18f),Color.Transparent)),CircleShape))
  Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
   Image(painterResource(R.drawable.ic_splash_book),"Открытый конспект",Modifier.size(248.dp,210.dp).graphicsLayer{translationY=floatY.dp.toPx();scaleX=1f+glow*0.012f;scaleY=1f+glow*0.012f})
   Spacer(Modifier.height(24.dp));Text("Конспект 2.0",color=fg,fontSize=32.sp,fontWeight=FontWeight.Bold,letterSpacing=0.3.sp)
   Spacer(Modifier.height(9.dp));Text("Учись · Повторяй · Закрепляй",color=if(isDark) Color(0xFFB7CDD7) else Color(0xFF607782),fontSize=14.sp)
  }
 }
}