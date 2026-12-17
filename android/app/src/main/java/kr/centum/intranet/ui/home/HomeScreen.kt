package kr.centum.intranet.ui.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kr.centum.intranet.R
import kr.centum.intranet.core.auth.Me
import kr.centum.intranet.data.ConsultGroup
import kr.centum.intranet.ui.LogoutButton
import kr.centum.intranet.ui.OfficeViewModel
import kr.centum.intranet.ui.Tag
import kr.centum.intranet.ui.iGa
import kr.centum.intranet.ui.theme.Centum

private val todayFmt = DateTimeFormatter.ofPattern("M월 d일 EEEE", Locale.KOREAN)

/** 오늘 일정 한 줄: 시각(또는 「오늘」) · 표시 · 제목 · 설명 */
private data class Plan(val time: String, val timeColor: Color, val tag: String, val tagBg: Color, val tagFg: Color, val title: String, val sub: String, val sort: String, val go: String)

/** 홈 「오늘」(시안 Main): 요약 카드 셋 · 오늘 일정 · 승인할 업무 */
@Composable
fun HomeScreen(vm: OfficeViewModel, me: Me, onSignOut: () -> Unit, go: (String) -> Unit, open: (String) -> Unit) {
    val consults by vm.consults.collectAsStateWithLifecycle()
    val tasks by vm.tasks.collectAsStateWithLifecycle()
    val chats by vm.chats.collectAsStateWithLifecycle()
    val today = LocalDate.now()
    val todayS = today.toString()

    val newC = consults.filter { it.group == ConsultGroup.NEW }
    val lateC = newC.count { it.late }
    val myTurn = tasks.filter { it.myTurn(me.uid) }
    val overdue = myTurn.count { it.due.isNotEmpty() && it.due < todayS }
    val dueToday = myTurn.count { it.due == todayS }
    val approve = tasks.filter { it.toApprove(me.uid) }
    val c = chats
    val unreadBy = if (c == null) emptyList() else listOf(
        "개인" to c.people.count { it.unread }, "업무방" to c.cases.count { it.unread },
        "채널" to c.channels.count { it.unread }, "톡방" to c.rooms.count { it.unread },
    ).filter { it.second > 0 }.sortedByDescending { it.second }
    val unread = unreadBy.sumOf { it.second }

    fun who(uid: String?) = if (uid == me.uid) "나" else vm.nameOf(uid)
    // 오늘 일정: 오늘 상담 예약(사무소 전체) + 오늘까지인 내 업무
    val plans = buildList {
        consults.filter { it.group == ConsultGroup.SCHED && it.apptDate == todayS }.forEach { x ->
            val mode = when (x.apptMode) { "phone" -> "전화 상담 예약"; "visit" -> "방문 상담 예약"; else -> "상담 예약" }
            add(Plan(x.apptTime ?: "오늘", Centum.Navy, "상담", Centum.GoldSoft, Centum.GoldDeep, "${x.name} · $mode", "담당 ${who(x.owner)}", "1" + (x.apptTime ?: "99"), "consult/${x.id}"))
        }
        myTurn.filter { it.due.isNotEmpty() && it.due <= todayS }.forEach { t ->
            val late = t.due < todayS
            add(Plan(if (late) "지남" else "오늘", if (late) Centum.Danger else Centum.Warn, "기한", Centum.WarnSoft, Centum.WarnInk, t.title,
                t.statusLabel + (if (t.by != null && t.by != me.uid) " · ${iGa(vm.nameOf(t.by))} 맡김" else ""), "2" + t.due, "tasks"))
        }
    }.sortedBy { it.sort }

    Column(Modifier.fillMaxSize()) {
        // 맨 위: 사무소 표시와 로그아웃(시안의 종 단추 자리. 알림함 화면은 아직 없다)
        Row(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(start = 20.dp, end = 8.dp, top = 14.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(painterResource(R.drawable.logo_c), "센텀 법무사 사무소", Modifier.width(62.dp).height(28.dp), contentScale = ContentScale.Fit)
            Box(Modifier.weight(1f))
            LogoutButton(onSignOut)
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(today.format(todayFmt), fontSize = 13.sp, color = Centum.Muted)
                Text("${me.name}님, 오늘 챙길 일", fontSize = 23.sp, lineHeight = 31.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.46).sp, color = Centum.Ink)
            }

            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Card(
                    "새 상담", newC.size,
                    sub = if (lateC > 0) "${lateC}건 24시간 지남" else if (newC.isEmpty()) "새로 온 상담 없음" else "확인해 주세요",
                    navy = true, onClick = { go("consult") },
                )
                Card(
                    "안 읽은 대화", unread,
                    sub = if (c == null) "불러오는 중" else if (unread == 0) "모두 읽음" else unreadBy.take(2).joinToString(" · ") { "${it.first} ${it.second}" },
                    onClick = { go("chat") },
                )
                Card(
                    "내 차례 업무", myTurn.size,
                    sub = when { overdue > 0 -> "기한 지남 $overdue"; dueToday > 0 -> "오늘 기한 $dueToday"; else -> "급한 기한 없음" },
                    subColor = when { overdue > 0 -> Centum.Danger; dueToday > 0 -> Centum.Warn; else -> Centum.Muted },
                    onClick = { go("tasks") },
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("오늘 일정", Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Centum.Ink)
                    Text("${plans.size}건", fontSize = 13.sp, color = Centum.Muted)
                }
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).border(1.dp, Centum.Line, RoundedCornerShape(16.dp))) {
                    if (plans.isEmpty()) Text(
                        "오늘 잡힌 상담 예약이나 기한이 된 내 업무가 없습니다.", Modifier.padding(16.dp), fontSize = 14.sp, color = Centum.Muted,
                    )
                    plans.forEachIndexed { i, p ->
                        if (i > 0) HorizontalDivider(color = Centum.Line)
                        Row(
                            Modifier.fillMaxWidth().clickable { if (p.go.contains('/')) open(p.go) else go(p.go) }.padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Text(p.time, Modifier.width(44.dp), fontSize = 15.sp, fontWeight = FontWeight.Bold, color = p.timeColor)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Tag(p.tag, p.tagBg, p.tagFg)
                                    Text(p.title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Centum.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Text(p.sub, fontSize = 13.sp, color = Centum.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            if (approve.isNotEmpty()) Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Centum.Cream).border(1.dp, Centum.Gold, RoundedCornerShape(16.dp))
                    .clickable { go("tasks") }.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(Modifier.size(36.dp).clip(CircleShape).background(Centum.Navy), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Check, null, Modifier.size(20.dp), tint = Centum.Gold)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("승인할 업무 ${approve.size}건", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Centum.Ink)
                    Text("확인 요청이 와 있습니다", fontSize = 13.sp, color = Centum.Muted)
                }
                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = Centum.Muted)
            }
        }
    }
}

/** 요약 카드(시안): 이름 · 큰 숫자 · 한 줄 설명. 새 상담만 남색 */
@Composable
private fun RowScope.Card(label: String, n: Int, sub: String, navy: Boolean = false, subColor: Color = Centum.Muted, onClick: () -> Unit) {
    Column(
        Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(16.dp)).background(if (navy) Centum.Navy else Centum.Sand)
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 14.dp)
            .clearAndSetSemantics { contentDescription = "$label ${n}건, $sub" },
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = if (navy) Centum.Gold else Centum.Muted, maxLines = 1)
        Text("$n", fontSize = 30.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold, color = if (navy) Centum.Paper else Centum.Navy)
        Text(sub, fontSize = 12.sp, lineHeight = 16.sp, color = if (navy) Centum.OnNavyMuted else subColor, fontWeight = if (!navy && subColor != Centum.Muted) FontWeight.Medium else FontWeight.Normal)
    }
}
