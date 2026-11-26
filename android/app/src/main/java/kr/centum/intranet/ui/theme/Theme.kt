package kr.centum.intranet.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** 웹 인트라넷과 같은 색(index.html :root). 웹이 밝은 화면 하나로 고정이라 앱도 우선 밝은 화면만 쓴다. */
object Centum {
    val Paper = Color(0xFFFFFFFF)
    val Ink = Color(0xFF15120F)
    val Ink2 = Color(0xFF3B352F)
    val Muted = Color(0xFF5C544D) // 인트라넷 화면에서 쓰는 한 단계 진한 흐린 글자
    val Line = Color(0xFFE9E1D9)
    val Apricot = Color(0xFFF4BE9A)
    val ApricotSoft = Color(0xFFFCF1E8)
    val ApricotDeep = Color(0xFFA4551F)
    val Ok = Color(0xFF2F6B4F)
    val Danger = Color(0xFFA3352B)
    val Warn = Color(0xFF9A5B12)
}

private val colors = lightColorScheme(
    primary = Centum.Ink,
    onPrimary = Centum.Paper,
    secondary = Centum.ApricotDeep,
    onSecondary = Centum.Paper,
    secondaryContainer = Centum.ApricotSoft,
    onSecondaryContainer = Centum.Ink,
    background = Centum.Paper,
    onBackground = Centum.Ink,
    surface = Centum.Paper,
    onSurface = Centum.Ink,
    surfaceVariant = Centum.ApricotSoft,
    onSurfaceVariant = Centum.Muted,
    outline = Centum.Line,
    error = Centum.Danger,
)

@Composable
fun CentumTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = Typography(), content = content)
}
