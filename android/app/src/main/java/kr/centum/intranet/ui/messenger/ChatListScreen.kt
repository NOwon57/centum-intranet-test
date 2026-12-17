package kr.centum.intranet.ui.messenger

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import kr.centum.intranet.data.Conversation
import kr.centum.intranet.settings.ChatMode
import kr.centum.intranet.ui.settings.ChatModeDialog
import kr.centum.intranet.ui.settings.modeIcon
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kr.centum.intranet.ui.EmptyNote
import kr.centum.intranet.ui.OfficeViewModel
import kr.centum.intranet.ui.shortTime
import kr.centum.intranet.ui.theme.Centum

/** 대화 목록(1차: 개인 대화·사건방). 대화 화면과 채널·톡방은 다음 단계. 길게 누르면 그 대화의 알림을 정한다. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ChatListScreen(vm: OfficeViewModel) {
    val list by vm.conversations.collectAsStateWithLifecycle()
    val p by vm.prefs.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Conversation?>(null) }
    editing?.let { c -> ChatModeDialog(c, p, onDismiss = { editing = null }) { m -> vm.setChatMode(c.key, m); editing = null } }
    if (list.isEmpty()) { EmptyNote("대화가 없습니다."); return }
    LazyColumn(Modifier.fillMaxSize()) {
        items(list, key = { it.key }) { c ->
            val mode = p.modeFor(c.key)
            ListItem(
                modifier = Modifier.combinedClickable(onClick = {}, onLongClickLabel = "알림 설정", onLongClick = { editing = c }),
                headlineContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(c.title, fontWeight = if (c.unread) FontWeight.Bold else FontWeight.Normal)
                        if (mode != ChatMode.ALL) Icon(modeIcon(mode), mode.label, Modifier.padding(start = 6.dp).size(16.dp), tint = Centum.Muted)
                    }
                },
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
    }
}
