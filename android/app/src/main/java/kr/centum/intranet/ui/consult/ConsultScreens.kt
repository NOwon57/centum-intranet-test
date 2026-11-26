package kr.centum.intranet.ui.consult

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material3.AssistChip
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kr.centum.intranet.data.ConsultGroup
import kr.centum.intranet.data.SheetSummary
import kr.centum.intranet.ui.EmptyNote
import kr.centum.intranet.ui.OfficeViewModel
import kr.centum.intranet.ui.shortTime
import kr.centum.intranet.ui.theme.Centum
import kr.centum.intranet.ui.won

@Composable
fun ConsultListScreen(vm: OfficeViewModel, open: (String) -> Unit) {
    val all by vm.consults.collectAsStateWithLifecycle()
    var group by rememberSaveable { mutableStateOf(ConsultGroup.NEW) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(ConsultGroup.NEW, ConsultGroup.SCHED, ConsultGroup.DONE).forEach { g ->
                val n = all.count { it.group == g }
                FilterChip(selected = group == g, onClick = { group = g }, label = { Text("${g.label} $n") })
            }
        }
        val list = all.filter { it.group == group }
        if (list.isEmpty()) EmptyNote("${group.label}이 없습니다.")
        else LazyColumn {
            items(list, key = { it.id }) { c ->
                ListItem(
                    headlineContent = { Text(c.name, fontWeight = FontWeight.SemiBold) },
                    supportingContent = {
                        Text(
                            buildString {
                                append("담당 ").append(vm.nameOf(c.owner))
                                if (c.apptDate != null) append(" · 예약 ").append(c.apptDate).append(' ').append(c.apptTime.orEmpty())
                            },
                            color = Centum.Muted,
                        )
                    },
                    trailingContent = {
                        Column {
                            Text(shortTime(c.receivedAt), style = MaterialTheme.typography.bodySmall, color = Centum.Muted)
                            if (c.late) Text("늦음", color = Centum.Warn, style = MaterialTheme.typography.labelSmall)
                        }
                    },
                    modifier = Modifier.clickable { open(c.id) },
                )
                HorizontalDivider(color = Centum.Line)
            }
        }
    }
}

@Composable
fun ConsultDetailScreen(vm: OfficeViewModel, id: String) {
    val all by vm.consults.collectAsStateWithLifecycle()
    val c = all.firstOrNull { it.id == id } ?: run { EmptyNote("상담을 찾을 수 없습니다(지워졌을 수 있습니다)."); return }
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(c.name, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AssistChip(onClick = {}, label = { Text(c.group.label) })
            AssistChip(onClick = {}, label = { Text("담당 " + vm.nameOf(c.owner)) })
        }
        if (c.phone.isNotBlank()) OutlinedButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + c.phone))) }) {
            Icon(Icons.Outlined.Call, null); Text("  ${c.phone} 전화 걸기")
        }
        Field("받은 시각", shortTime(c.receivedAt))
        if (c.apptDate != null) Field("상담 예약", "${c.apptDate} ${c.apptTime.orEmpty()} · ${if (c.apptMode == "phone") "전화" else "방문"}")
        Field("남긴 내용", c.message.ifBlank { "-" })
        if (c.memo.isNotBlank()) Field("메모", c.memo)
        SheetSummary.of(c.sheet)?.let { s ->
            HorizontalDivider(color = Centum.Line)
            Text("채무·재산·소득", style = MaterialTheme.typography.titleMedium)
            Field("채무 합계", won(s.debt))
            Field("재산 합계", won(s.assets))
            Field("월 소득", won(s.monthlyIncome))
            Field("가용소득", won(s.available))
            s.months?.let { Field("변제 기간", "${it}개월") }
        }
        Text("편집(담당 지정·완료 처리·메모)은 웹과 같은 규칙을 확인한 뒤 붙입니다.", color = Centum.Muted, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun Field(label: String, value: String) {
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Centum.Muted)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}
