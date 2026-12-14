package kr.centum.intranet.ui.messenger

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Badge
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kr.centum.intranet.data.Conversation
import kr.centum.intranet.ui.EmptyNote
import kr.centum.intranet.ui.OfficeViewModel
import kr.centum.intranet.ui.shortTime
import kr.centum.intranet.ui.theme.Centum

/** 대화 목록(1차: 개인 대화·사건방). 웹처럼 개인 대화에는 등록된 직원이 모두 나온다. 대화 화면과 채널·톡방은 다음 단계. */
@Composable
fun ChatListScreen(vm: OfficeViewModel) {
    val chats by vm.chats.collectAsStateWithLifecycle()
    val c = chats ?: run { EmptyNote("불러오는 중…"); return }
    LazyColumn(Modifier.fillMaxSize()) {
        section("개인 대화")
        if (c.people.isEmpty()) item { Note("등록된 다른 직원이 없습니다.") }
        items(c.people, key = { it.key }) { ChatRow(it) }
        if (c.rooms.isNotEmpty()) {
            section("사건방")
            items(c.rooms, key = { it.key }) { ChatRow(it) }
        }
    }
}

private fun LazyListScope.section(label: String) = item(key = "label:$label") {
    Text(
        label,
        Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
        style = MaterialTheme.typography.labelLarge,
        color = Centum.Muted,
    )
}

@Composable
private fun Note(text: String) =
    Text(text, Modifier.padding(horizontal = 16.dp, vertical = 12.dp), color = Centum.Muted, style = MaterialTheme.typography.bodyMedium)

@Composable
private fun ChatRow(c: Conversation) {
    ListItem(
        headlineContent = { Text(c.title, fontWeight = if (c.unread) FontWeight.Bold else FontWeight.Normal) },
        supportingContent = { Text(c.preview, maxLines = 1, overflow = TextOverflow.Ellipsis, color = Centum.Muted) },
        trailingContent = {
            Column {
                Text(shortTime(c.lastAt), style = MaterialTheme.typography.bodySmall, color = Centum.Muted)
                if (c.unread) Badge(containerColor = Centum.ApricotDeep) { Text("N") }
            }
        },
    )
    HorizontalDivider(color = Centum.Line)
}
