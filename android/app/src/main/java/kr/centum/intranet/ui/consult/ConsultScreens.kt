package kr.centum.intranet.ui.consult

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kr.centum.intranet.core.auth.Me
import kr.centum.intranet.data.Consult
import kr.centum.intranet.data.ConsultGroup
import kr.centum.intranet.data.SheetSummary
import kr.centum.intranet.ui.AppHeader
import kr.centum.intranet.ui.BackHeader
import kr.centum.intranet.ui.EmptyNote
import kr.centum.intranet.ui.LogoutButton
import kr.centum.intranet.ui.OfficeViewModel
import kr.centum.intranet.ui.PillTab
import kr.centum.intranet.ui.SearchHeader
import kr.centum.intranet.ui.Tag
import kr.centum.intranet.ui.dayTime
import kr.centum.intranet.ui.manwon
import kr.centum.intranet.ui.theme.Centum

private fun Consult.ownerText(me: String, vm: OfficeViewModel) = when (owner) { null -> "담당 없음"; me -> "담당 나"; else -> "담당 " + vm.nameOf(owner) }

private fun Consult.apptText() = apptDate?.let { d ->
    listOfNotNull(d.substring(5).replace('-', '/'), apptTime, when (apptMode) { "phone" -> "전화"; "visit" -> "방문"; else -> null }).joinToString(" ")
}

private fun squash(s: String) = s.replace(" ", "").replace("-", "").lowercase()

/** 상담 접수함(시안 Consult): 묶음 칩 · 이름과 받은 때 · 남긴 말 · 경로·연락 희망·담당 */
@Composable
fun ConsultListScreen(vm: OfficeViewModel, me: Me, onSignOut: () -> Unit, open: (String) -> Unit) {
    val all by vm.consults.collectAsStateWithLifecycle()
    var group by rememberSaveable { mutableStateOf(ConsultGroup.NEW) }
    var finding by rememberSaveable { mutableStateOf(false) }
    var q by rememberSaveable { mutableStateOf("") }
    BackHandler(finding) { finding = false; q = "" }
    val query = squash(q)

    Column(Modifier.fillMaxSize()) {
        if (finding) SearchHeader(q, { q = it }, "이름·전화번호·남긴 말로 찾기") { finding = false; q = "" }
        else AppHeader("상담") {
            IconButton(onClick = { finding = true }) { Icon(Icons.Outlined.Search, "상담 찾기", tint = Centum.Ink) }
            LogoutButton(onSignOut)
        }
        if (query.isEmpty()) Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(ConsultGroup.NEW, ConsultGroup.SCHED, ConsultGroup.DONE).forEach { g ->
                PillTab("${g.label} ${all.count { it.group == g }}", group == g) { group = g }
            }
        } else Spacer(Modifier.height(8.dp))
        val list = if (query.isNotEmpty()) all.filter { c -> listOf(c.name, c.phone, c.message).any { squash(it).contains(query) } }
        else all.filter { it.group == group }
        HorizontalDivider(color = Centum.Line)
        if (list.isEmpty()) EmptyNote(if (query.isNotEmpty()) "찾는 상담이 없습니다." else "${group.label}이 없습니다.")
        else LazyColumn(Modifier.fillMaxSize()) {
            items(list, key = { it.id }) { c ->
                Column(
                    Modifier.fillMaxWidth().background(if (c.late) Centum.LateRow else Centum.Paper).clickable { open(c.id) }
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(c.name, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Centum.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        if (c.late) Tag("24시간 지남", Centum.WarnSoft, Centum.WarnInk, size = 12)
                        if (query.isNotEmpty()) Tag(c.group.label, Centum.NavySoft, Centum.Navy, size = 12)
                        Spacer(Modifier.weight(1f))
                        Text(dayTime(c.receivedAt), fontSize = 13.sp, color = Centum.Muted)
                    }
                    if (c.message.isNotBlank()) Text(c.message, fontSize = 14.sp, lineHeight = 21.sp, color = Centum.Ink2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    val owner = c.ownerText(me.uid, vm)
                    Text(
                        buildAnnotatedString {
                            val parts = listOfNotNull(c.apptText()?.let { "예약 $it" }, c.via.ifBlank { null }, c.pref.ifBlank { null })
                            parts.forEach { append(it); append(" · ") }
                            if (c.owner == null) withStyle(SpanStyle(color = Centum.Danger, fontWeight = FontWeight.Medium)) { append(owner) } else append(owner)
                        },
                        fontSize = 13.sp, color = Centum.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                HorizontalDivider(color = Centum.Line)
            }
            item(key = "note") {
                Text(
                    "받은 지 24시간이 지난 새 상담에는 표시가 붙습니다. 담당 지정과 완료 처리는 인트라넷(웹)에서 합니다.",
                    Modifier.padding(horizontal = 20.dp, vertical = 16.dp), fontSize = 13.sp, lineHeight = 21.sp, color = Centum.Muted,
                )
            }
        }
    }
}

/** 상담 상세(시안 ConsultDetail): 이름과 표시 · 바로 하기 셋 · 연락처 · 남긴 내용 · 기록지 요약 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConsultDetailScreen(vm: OfficeViewModel, me: Me, id: String, back: () -> Unit) {
    val all by vm.consults.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        BackHeader("상담 상세", back)
        val c = all.firstOrNull { it.id == id } ?: run { EmptyNote("상담을 찾을 수 없습니다(지워졌을 수 있습니다)."); return@Column }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(c.name, fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.52).sp, color = Centum.Ink)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BigTag(c.group.label, Centum.NavySoft, Centum.Navy)
                    if (c.late) BigTag("24시간 지남", Centum.WarnSoft, Centum.WarnInk)
                    BigTag(c.ownerText(me.uid, vm), Centum.Sand, Centum.Ink2, bold = false)
                }
            }

            val phone = c.phone.filter { it.isDigit() || it == '+' }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Quick("전화 걸기", Icons.Outlined.Call, primary = true, enabled = phone.isNotEmpty()) {
                    ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$phone")))
                }
                Quick("문자", Icons.AutoMirrored.Outlined.Chat, enabled = phone.isNotEmpty()) {
                    runCatching { ctx.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$phone"))) }
                        .onFailure { Toast.makeText(ctx, "문자 앱을 열 수 없습니다.", Toast.LENGTH_SHORT).show() }
                }
                Quick("번호 복사", Icons.Outlined.ContentCopy, enabled = c.phone.isNotBlank()) {
                    ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("연락처", c.phone))
                    Toast.makeText(ctx, "연락처를 복사했습니다.", Toast.LENGTH_SHORT).show()
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Info("연락처", c.phone.ifBlank { "-" }, strong = true)
                if (c.email.isNotBlank()) Info("이메일", c.email)
                Info("받은 시각", listOf(dayTime(c.receivedAt), c.via).filter { it.isNotBlank() }.joinToString(" · "))
                if (c.pref.isNotBlank()) Info("연락 희망", c.pref)
                c.apptText()?.let { Info("상담 예약", it) }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("남긴 내용", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Centum.Muted)
                Text(
                    c.message.ifBlank { "남긴 내용이 없습니다." },
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Centum.Sand).padding(horizontal = 16.dp, vertical = 14.dp),
                    fontSize = 15.sp, lineHeight = 25.sp, color = if (c.message.isBlank()) Centum.Muted else Centum.Ink,
                )
            }
            if (c.memo.isNotBlank()) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("메모", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Centum.Muted)
                Text(c.memo, fontSize = 15.sp, lineHeight = 25.sp, color = Centum.Ink)
            }

            SheetSummary.of(c.sheet)?.let { s ->
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).border(1.dp, Centum.Line, RoundedCornerShape(16.dp)).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text("채무 · 재산 · 소득", Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Centum.Ink)
                        Text("상담 기록지", fontSize = 12.sp, color = Centum.Muted)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Figure("채무 합계", manwon(s.debt))
                        Figure("재산 합계", manwon(s.assets))
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Figure("월 소득", manwon(s.monthlyIncome))
                        Figure("가용소득", "월 " + manwon(s.available), Centum.Navy)
                    }
                    Text(
                        listOfNotNull(s.months?.let { "변제 기간 ${it}개월" }, "기록지 수정은 인트라넷에서").joinToString(" · "),
                        fontSize = 13.sp, color = Centum.Muted,
                    )
                }
            }
        }
        // 시안의 「연락 완료」「상담 예약」 단추 자리: 앱은 아직 상담을 고치지 않는다
        HorizontalDivider(color = Centum.Line)
        Text(
            "담당 지정 · 연락 완료 · 상담 예약은 인트라넷(웹)에서 합니다.",
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), fontSize = 13.sp, color = Centum.Muted,
        )
    }
}

@Composable
private fun BigTag(text: String, bg: Color, fg: Color, bold: Boolean = true) = Text(
    text, Modifier.clip(RoundedCornerShape(8.dp)).background(bg).padding(horizontal = 10.dp, vertical = 3.dp),
    color = fg, fontSize = 13.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
)

@Composable
private fun RowScope.Quick(label: String, icon: ImageVector, primary: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val fg = when { !enabled -> Centum.Faint; primary -> Centum.Paper; else -> Centum.Ink }
    Column(
        Modifier.weight(1f).height(68.dp).clip(shape)
            .background(if (primary && enabled) Centum.Navy else Centum.Paper)
            .then(if (primary && enabled) Modifier else Modifier.border(1.dp, Centum.Border, shape))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Icon(icon, null, Modifier.size(22.dp), tint = fg)
        Text(label, fontSize = 13.sp, fontWeight = if (primary) FontWeight.Bold else FontWeight.Medium, color = fg)
    }
}

@Composable
private fun Info(label: String, value: String, strong: Boolean = false) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Text(label, Modifier.width(84.dp), fontSize = 14.sp, color = Centum.Muted)
    Text(value, Modifier.weight(1f), fontSize = 15.sp, fontWeight = if (strong) FontWeight.Medium else FontWeight.Normal, color = Centum.Ink)
}

@Composable
private fun RowScope.Figure(label: String, value: String, color: Color = Centum.Ink) = Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
    Text(label, fontSize = 13.sp, color = Centum.Muted)
    Text(value, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = color)
}
