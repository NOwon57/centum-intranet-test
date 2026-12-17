package kr.centum.intranet.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kr.centum.intranet.ui.theme.Centum

private val zone = ZoneId.systemDefault()
private val hm = DateTimeFormatter.ofPattern("HH:mm")
private val md = DateTimeFormatter.ofPattern("M월 d일")
private val ymd = DateTimeFormatter.ofPattern("yyyy.M.d")

/** 오늘이면 시:분, 아니면 M월 d일 */
fun shortTime(ms: Long): String {
    if (ms <= 0) return ""
    val t = Instant.ofEpochMilli(ms).atZone(zone)
    return if (t.toLocalDate() == LocalDate.now(zone)) t.format(hm) else t.format(md)
}

/** 목록용(시안): 오늘 10:42 · 어제 · 11월 24일 · 다른 해는 2025.11.24 */
fun listTime(ms: Long): String {
    if (ms <= 0) return ""
    val t = Instant.ofEpochMilli(ms).atZone(zone); val d = t.toLocalDate(); val today = LocalDate.now(zone)
    return when {
        d == today -> t.format(hm)
        d == today.minusDays(1) -> "어제"
        d.year == today.year -> t.format(md)
        else -> t.format(ymd)
    }
}

/** 상담 목록·상세용(시안): 오늘 09:12 · 어제 15:20 · 12월 10일 15:20 · 다른 해는 2025.12.10 */
fun dayTime(ms: Long): String {
    if (ms <= 0) return ""
    val t = Instant.ofEpochMilli(ms).atZone(zone); val d = t.toLocalDate(); val today = LocalDate.now(zone)
    return when {
        d == today -> t.format(hm)
        d == today.minusDays(1) -> "어제 " + t.format(hm)
        d.year == today.year -> t.format(md) + " " + t.format(hm)
        else -> t.format(ymd)
    }
}

fun won(n: Long): String = NumberFormat.getNumberInstance(Locale.KOREA).format(n) + "원"

/** 기록지 요약용(시안 「8,420만 원」): 만 원 단위로 반올림, 만 원이 안 되면 원 단위 */
fun manwon(n: Long): String {
    if (n > -10_000 && n < 10_000) return won(n)
    val m = Math.round(n / 10_000.0)
    return NumberFormat.getNumberInstance(Locale.KOREA).format(m) + "만 원"
}

/** 이름 뒤 「이/가」(받침이 있으면 이) */
fun iGa(name: String): String {
    val c = name.lastOrNull() ?: return name
    return if (c in '가'..'힣' && (c - '가') % 28 != 0) name + "이" else name + "가"
}

/** 작은 표시(시안의 「긴급」「24시간 지남」「상담」 같은 것) */
@Composable
fun Tag(text: String, bg: Color, fg: Color, size: Int = 11, bold: Boolean = true) {
    Text(
        text, Modifier.clip(RoundedCornerShape(6.dp)).background(bg).padding(horizontal = 7.dp, vertical = 1.dp),
        color = fg, fontSize = size.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium, maxLines = 1,
    )
}

/** 묶음 고르기 칩(시안): 고른 것은 남색, 아닌 것은 흰 바탕에 테두리 */
@Composable
fun PillTab(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.height(38.dp).clip(RoundedCornerShape(19.dp))
            .background(if (selected) Centum.Navy else Centum.Paper)
            .border(1.dp, if (selected) Centum.Navy else Centum.Border, RoundedCornerShape(19.dp))
            .selectable(selected = selected, onClick = onClick, role = Role.Tab)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (selected) Centum.Paper else Centum.Ink2, fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
    }
}

/** 하위 화면 맨 위(시안 상담 상세): 뒤로 단추와 작은 제목 */
@Composable
fun BackHeader(title: String, back: () -> Unit, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(start = 4.dp, end = 8.dp, top = 10.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = back) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "뒤로", Modifier.size(30.dp), tint = Centum.Ink) }
        Text(title, Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Centum.Ink2)
        actions()
    }
}

/** 찾기 줄: 뒤로(찾기 닫기) · 찾을 말 */
@Composable
fun SearchHeader(q: String, onQ: (String) -> Unit, hint: String, close: () -> Unit) {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
    Row(
        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(start = 4.dp, end = 12.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = close) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "찾기 닫기", Modifier.size(30.dp), tint = Centum.Ink) }
        TextField(
            value = q, onValueChange = { onQ(it.take(40)) }, singleLine = true,
            placeholder = { Text(hint, color = Centum.Faint) },
            modifier = Modifier.weight(1f).focusRequester(fr),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Centum.Navy, unfocusedIndicatorColor = Centum.Border,
            ),
        )
    }
}

@Composable
fun EmptyNote(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, color = Centum.Muted, style = MaterialTheme.typography.bodyMedium)
    }
}

/** 탭 화면 맨 위(시안): 왼쪽에 큰 제목, 오른쪽에 단추들 */
@Composable
fun AppHeader(title: String, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(start = 20.dp, end = 8.dp, top = 14.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.44).sp, color = Centum.Ink)
        actions()
    }
}

/** 로그아웃 단추. 잘못 눌러도 바로 나가지 않게 한 번 묻는다. */
@Composable
fun LogoutButton(onSignOut: () -> Unit) {
    var ask by remember { mutableStateOf(false) }
    IconButton(onClick = { ask = true }) { Icon(Icons.AutoMirrored.Outlined.Logout, "로그아웃", tint = Centum.Ink2) }
    if (ask) AlertDialog(
        onDismissRequest = { ask = false },
        title = { Text("로그아웃할까요?") },
        text = { Text("이 휴대폰에서만 로그아웃됩니다. 다시 쓰려면 아이디와 비밀번호를 넣어야 합니다.") },
        confirmButton = { TextButton(onClick = { ask = false; onSignOut() }) { Text("로그아웃", color = Centum.Danger) } },
        dismissButton = { TextButton(onClick = { ask = false }) { Text("취소") } },
    )
}
