package kr.centum.intranet.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import kr.centum.intranet.core.auth.Me
import kr.centum.intranet.data.ConsultGroup
import kr.centum.intranet.ui.OfficeViewModel
import kr.centum.intranet.ui.theme.Centum

/** 홈 "오늘": 지금 챙겨야 할 것만 숫자로. 누르면 그 탭으로 간다. */
@Composable
fun HomeScreen(vm: OfficeViewModel, me: Me, go: (String) -> Unit) {
    val consults by vm.consults.collectAsStateWithLifecycle()
    val tasks by vm.tasks.collectAsStateWithLifecycle()
    val chats by vm.chats.collectAsStateWithLifecycle()
    val today = LocalDate.now().toString()

    val newC = consults.filter { it.group == ConsultGroup.NEW }
    val todayAppt = consults.filter { it.group == ConsultGroup.SCHED && it.apptDate == today && it.owner == me.uid }
    val myTurn = tasks.filter { it.myTurn(me.uid) }
    val dueSoon = myTurn.filter { it.due.isNotEmpty() && it.due <= LocalDate.now().plusDays(1).toString() }
    val approve = tasks.filter { it.toApprove(me.uid) }
    val unread = chats?.people?.count { it.unread } ?: 0

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("${me.name}님, 오늘 챙길 일", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Stat("새 상담", newC.size, if (newC.any { it.late }) "24시간 넘은 상담 ${newC.count { it.late }}건" else null) { go("consult") }
        Stat("오늘 내 상담 예약", todayAppt.size, null) { go("consult") }
        Stat("내 차례 업무", myTurn.size, if (dueSoon.isNotEmpty()) "오늘·내일 기한 ${dueSoon.size}건" else null) { go("tasks") }
        Stat("내가 승인할 업무", approve.size, null) { go("tasks") }
        Stat("안 읽은 개인 대화", unread, null) { go("chat") }
    }
}

@Composable
private fun Stat(label: String, n: Int, warn: String?, onClick: () -> Unit) {
    Card(
        Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = if (n > 0) Centum.ApricotSoft else Centum.Paper),
        border = androidx.compose.foundation.BorderStroke(1.dp, Centum.Line),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.titleMedium)
                warn?.let { Text(it, color = Centum.Warn, style = MaterialTheme.typography.bodySmall) }
            }
            Text("$n", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = if (n > 0) Centum.ApricotDeep else Centum.Muted)
        }
    }
}
