package kr.centum.intranet.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * 「센텀 업무 앱 화면」 시안의 색. 남색(Navy)이 바탕 색, 금색(Gold)이 강조 색이다.
 * 밝은 화면 하나로 고정(웹 인트라넷과 같다).
 */
object Centum {
    val Paper = Color(0xFFFFFFFF)
    val Ink = Color(0xFF15120F)
    val Ink2 = Color(0xFF3B352F)
    val Muted = Color(0xFF5C544D) // 흐린 글자(시각·설명)
    val Faint = Color(0xFF8A817A) // 입력칸 안내 글자
    val Line = Color(0xFFECE7E1) // 구분선
    val Border = Color(0xFFD9D2CA) // 입력칸·칩 테두리
    val Sand = Color(0xFFF6F4F1) // 대화방 바탕, 옅은 카드
    val Chip = Color(0xFFEBE6E0) // 날짜 표시
    val Navy = Color(0xFF14223F)
    val NavyDeep = Color(0xFF0B1530)
    val NavySoft = Color(0xFFE7EBF3)
    val Gold = Color(0xFFE3C27C)
    val GoldMid = Color(0xFF8A6420) // 자물쇠 표시
    val GoldDeep = Color(0xFF6B4E17)
    val GoldSoft = Color(0xFFF5ECD9)
    val Cream = Color(0xFFFBF6EC)
    val Ok = Color(0xFF2F6B4F)
    val Danger = Color(0xFFA3352B)
    val Warn = Color(0xFF9A5B12)
    val WarnSoft = Color(0xFFFFF3E0) // 「24시간 지남」「기한」 표시 바탕
    val WarnInk = Color(0xFF8A4F0C)
    val LateRow = Color(0xFFFFFAF2) // 늦은 상담 줄 바탕
    val DangerSoft = Color(0xFFF9E9E6) // 「긴급」 표시 바탕
    val OnNavyMuted = Color(0xFFD6DBE6) // 남색 카드 위 흐린 글자
}

private val colors = lightColorScheme(
    primary = Centum.Navy,
    onPrimary = Centum.Paper,
    primaryContainer = Centum.NavySoft,
    onPrimaryContainer = Centum.Navy,
    secondary = Centum.GoldDeep,
    onSecondary = Centum.Paper,
    secondaryContainer = Centum.GoldSoft,
    onSecondaryContainer = Centum.GoldDeep,
    tertiary = Centum.Gold,
    background = Centum.Paper,
    onBackground = Centum.Ink,
    surface = Centum.Paper,
    onSurface = Centum.Ink,
    surfaceVariant = Centum.Sand,
    onSurfaceVariant = Centum.Muted,
    surfaceContainerLowest = Centum.Paper,
    surfaceContainerLow = Centum.Paper,
    surfaceContainer = Centum.Paper,
    surfaceContainerHigh = Centum.Paper,
    surfaceContainerHighest = Centum.Sand,
    outline = Centum.Border,
    outlineVariant = Centum.Line,
    error = Centum.Danger,
)

@Composable
fun CentumTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = Typography(), content = content)
}
