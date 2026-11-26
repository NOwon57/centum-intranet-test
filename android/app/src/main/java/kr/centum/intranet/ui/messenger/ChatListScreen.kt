package kr.centum.intranet.ui.messenger

import androidx.compose.foundation.layout.Column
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

/** 대화 목록(1차: 개인 대화·사건방). 대화 화면과 채널·톡방은 다음 단계. */
@Composable
fun ChatListScreen(vm: OfficeViewModel) {
    val list by vm.conversations.collectAsStateWithLifecycle()
    if (list.isEmpty()) { EmptyNote("대화가 없습니다."); return }
    LazyColumn(Modifier.fillMaxSize()) {
        items(list, key = { it.key }) { c ->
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
    }
}
