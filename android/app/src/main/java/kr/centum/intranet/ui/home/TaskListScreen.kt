package kr.centum.intranet.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kr.centum.intranet.core.auth.Me
import kr.centum.intranet.data.Task
import kr.centum.intranet.ui.AppHeader
import kr.centum.intranet.ui.LogoutButton
import kr.centum.intranet.ui.OfficeViewModel
import kr.centum.intranet.ui.Tag
import kr.centum.intranet.ui.dayTime
import kr.centum.intranet.ui.iGa
import kr.centum.intranet.ui.theme.Centum

/** 오른쪽 기한 표시(시안): 오늘 · 내일 · N일 지남 · M월 d일 · 기한 없음 */
private fun dueOf(t: Task, today: LocalDate): Pair<String, Color> {
    val d = runCatching { LocalDate.parse(t.due) }.getOrNull() ?: return "기한 없음" to Centum.Muted
    val gap = ChronoUnit.DAYS.between(today, d)
    return when {
        gap < 0 -> "${-gap}일 지남" to Centum.Danger
        gap == 0L -> "오늘" to (if (t.pri == "high") Centum.Danger else Centum.Warn)
        gap == 1L -> "내일" to Centum.Warn
        d.year == today.year -> "${d.monthValue}월 ${d.dayOfMonth}일" to Centum.Ink2
        else -> "${d.year}.${d.monthValue}.${d.dayOfMonth}" to Centum.Ink2
    }
}

/** 업무(시안 Tasks): 내 차례(기한이 빠른 순) · 내가 승인할 업무 */
@Composable
fun TaskListScreen(vm: OfficeViewModel, me: Me, onSignOut: () -> Unit) {
    val tasks by vm.tasks.collectAsStateWithLifecycle()
    val today = LocalDate.now()
    val byDue = compareBy<Task>({ it.due.ifEmpty { "9999" } }, { -it.updatedAt })
    val mine = tasks.filter { it.myTurn(me.uid) }.sortedWith(byDue)
    val approve = tasks.filter { it.toApprove(me.uid) }.sortedByDescending { it.reqAt }

    Column(Modifier.fillMaxSize()) {
        AppHeader("업무") { LogoutButton(onSignOut) }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Title("내 차례", "${mine.size} · 기한이 빠른 순")
                if (mine.isEmpty()) Empty("지금 내 차례인 업무가 없습니다.")
                else Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).border(1.dp, Centum.Line, RoundedCornerShape(16.dp))) {
                    mine.forEachIndexed { i, t ->
                        if (i > 0) HorizontalDivider(color = Centum.Line)
                        val (due, dueColor) = dueOf(t, today)
                        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    if (t.pri == "high") Tag("긴급", Centum.DangerSoft, Centum.Danger)
                                    else if (t.status == "new") Tag("새로 받음", Centum.NavySoft, Centum.Navy)
                                    Text(
                                        t.title, fontSize = 15.sp, fontWeight = if (t.pri == "low") FontWeight.Medium else FontWeight.Bold,
                                        color = Centum.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                val from = when (t.by) { null -> null; me.uid -> "내가 만든 업무"; else -> "${iGa(vm.nameOf(t.by))} ${if (t.status == "new") "넘김" else "맡김"}" }
                                Text(
                                    listOfNotNull(t.statusLabel, from, if (t.pri == "low") "낮음" else null).joinToString(" · "),
                                    fontSize = 13.sp, color = Centum.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(due, fontSize = 13.sp, color = dueColor, fontWeight = if (dueColor == Centum.Danger || dueColor == Centum.Warn) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Title("내가 승인할 업무", "${approve.size}")
                if (approve.isEmpty()) Empty("확인 요청이 온 업무가 없습니다.")
                approve.forEach { t ->
                    Column(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Centum.Cream).border(1.dp, Centum.Gold, RoundedCornerShape(16.dp))
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(t.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Centum.Ink)
                        val who = (t.reqBy ?: t.cur)?.let { if (it == me.uid) "내가" else iGa(vm.nameOf(it)) }
                        Text(
                            listOfNotNull(who?.let { "$it 확인 요청" } ?: "확인 요청", if (t.reqAt > 0) dayTime(t.reqAt) else null).joinToString(" · "),
                            fontSize = 13.sp, color = Centum.Muted,
                        )
                    }
                }
                if (approve.isNotEmpty()) Text("승인과 반려는 인트라넷(웹)에서 합니다.", fontSize = 13.sp, color = Centum.Muted)
            }
        }
    }
}

@Composable
private fun Title(t: String, n: String) = Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(t, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Centum.Ink)
    Text(n, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Centum.Muted)
}

@Composable
private fun Empty(t: String) = Text(
    t, Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).border(1.dp, Centum.Line, RoundedCornerShape(16.dp)).padding(16.dp),
    fontSize = 14.sp, color = Centum.Muted,
)
