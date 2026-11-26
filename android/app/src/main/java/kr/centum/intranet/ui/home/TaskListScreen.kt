package kr.centum.intranet.ui.home

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kr.centum.intranet.core.auth.Me
import kr.centum.intranet.data.Task
import kr.centum.intranet.ui.OfficeViewModel
import kr.centum.intranet.ui.theme.Centum

/** 업무 과제: 내 차례 + 내가 승인할 것. 기한이 빠른 순. */
@Composable
fun TaskListScreen(vm: OfficeViewModel, me: Me) {
    val tasks by vm.tasks.collectAsStateWithLifecycle()
    val byDue = compareBy<Task>({ it.due.ifEmpty { "9999" } }, { -it.updatedAt })
    val mine = tasks.filter { it.myTurn(me.uid) }.sortedWith(byDue)
    val approve = tasks.filter { it.toApprove(me.uid) }.sortedWith(byDue)
    LazyColumn(Modifier.fillMaxSize()) {
        item { Header("내 차례 ${mine.size}") }
        items(mine, key = { "m" + it.id }) { Row(it, vm) }
        item { Header("내가 승인할 업무 ${approve.size}") }
        items(approve, key = { "a" + it.id }) { Row(it, vm) }
    }
}

@Composable private fun Header(t: String) =
    Text(t, Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

@Composable private fun Row(t: Task, vm: OfficeViewModel) {
    ListItem(
        headlineContent = { Text(t.title) },
        supportingContent = { Text("${t.statusLabel} · ${t.priLabel} · 맡긴 사람 ${vm.nameOf(t.by)}", color = Centum.Muted) },
        trailingContent = { if (t.due.isNotEmpty()) Text(t.due.substring(5), color = if (t.pri == "high") Centum.Danger else Centum.Ink) },
    )
    HorizontalDivider(color = Centum.Line)
}
