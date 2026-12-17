package kr.centum.intranet.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kr.centum.intranet.data.Conversation
import kr.centum.intranet.settings.ChatMode
import kr.centum.intranet.settings.ConvType
import kr.centum.intranet.settings.NotifyPrefs
import kr.centum.intranet.ui.BackHeader
import kr.centum.intranet.ui.EmptyNote
import kr.centum.intranet.ui.OfficeViewModel
import kr.centum.intranet.ui.messenger.plainTitle
import kr.centum.intranet.ui.theme.Centum

/** 대화별 알림: 대화마다 기본값을 따르거나, 모든 메시지 / 언급만 / 끄기로 따로 정한다 */
@Composable
fun ChatAlertsScreen(vm: OfficeViewModel, back: () -> Unit) {
    val p by vm.prefs.collectAsStateWithLifecycle()
    val chats by vm.chats.collectAsStateWithLifecycle()
    val s by vm.messenger.collectAsStateWithLifecycle()
    var q by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<Conversation?>(null) }

    val groups = chats?.let { listOf("채널" to it.channels, "업무방" to it.cases, "톡방" to it.rooms, "개인 대화" to it.people) }.orEmpty()
        .map { (label, l) ->
            label to l.filter { q.isBlank() || plainTitle(it, s).contains(q.trim(), ignoreCase = true) }
                .sortedByDescending { it.key in p.chatOverride } // 따로 정한 대화를 위로
        }
        .filter { it.second.isNotEmpty() }

    Column(Modifier.fillMaxSize().background(Centum.Paper)) {
        BackHeader("대화별 알림", back)
        OutlinedTextField(
            q, { q = it.take(40) }, Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
            placeholder = { Text("대화 이름으로 찾기", color = Centum.Faint) }, singleLine = true, shape = RoundedCornerShape(12.dp),
        )
        if (chats == null) { EmptyNote("대화 목록을 불러오는 중입니다."); return@Column }
        if (groups.isEmpty()) { EmptyNote("찾는 대화가 없습니다."); return@Column }
        LazyColumn(Modifier.fillMaxSize()) {
            groups.forEach { (label, list) ->
                item(key = "h:$label") {
                    Text(label, Modifier.padding(start = 20.dp, top = 16.dp, bottom = 4.dp), fontWeight = FontWeight.Bold, color = Centum.GoldDeep,
                        style = MaterialTheme.typography.titleSmall)
                }
                items(list, key = { it.key }) { c ->
                    val own = p.chatOverride[c.key]
                    val mode = p.modeFor(c.key)
                    ListItem(
                        modifier = Modifier.clickable { editing = c },
                        leadingContent = { Icon(modeIcon(mode), null, tint = if (mode == ChatMode.OFF) Centum.Faint else Centum.Navy) },
                        headlineContent = { Text(plainTitle(c, s), fontWeight = if (own != null) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1) },
                        supportingContent = {
                            Text(if (own != null) mode.label else "기본값 · ${mode.label}", color = if (own != null) Centum.Navy else Centum.Muted)
                        },
                    )
                    HorizontalDivider(Modifier.padding(start = 20.dp), color = Centum.Line)
                }
            }
        }
    }

    editing?.let { c -> ChatModeDialog(c, plainTitle(c, s), p, onDismiss = { editing = null }) { m -> vm.setChatMode(c.key, m); editing = null } }
}

fun modeIcon(m: ChatMode): ImageVector = when (m) {
    ChatMode.ALL -> Icons.Outlined.Notifications
    ChatMode.MENTION -> Icons.Outlined.AlternateEmail
    ChatMode.OFF -> Icons.Outlined.NotificationsOff
}

/** 대화 하나의 알림 고르기. null을 고르면 따로 정한 것을 지우고 종류별 기본값을 따른다. */
@Composable
fun ChatModeDialog(c: Conversation, title: String, p: NotifyPrefs, onDismiss: () -> Unit, onPick: (ChatMode?) -> Unit) {
    val t = ConvType.of(c.key) ?: ConvType.DM
    val cur = p.chatOverride[c.key]
    val options: List<Pair<ChatMode?, String>> =
        listOf<Pair<ChatMode?, String>>(null to "기본값 따르기 (${t.label}: ${p.defaultFor(t).label})") + modesFor(t).map { it to it.label }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Centum.Paper,
        title = { Text(title, maxLines = 1) },
        text = {
            Column {
                options.forEach { (m, label) ->
                    ListItem(
                        modifier = Modifier.selectable(selected = cur == m, role = Role.RadioButton) { onPick(m) },
                        leadingContent = { RadioButton(selected = cur == m, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = Centum.Navy)) },
                        headlineContent = { Text(label) },
                        supportingContent = when {
                            m == ChatMode.MENTION -> ({ Text("언급: ${t.mentionNote}", color = Centum.Muted) })
                            m == ChatMode.OFF && t == ConvType.CHANNEL -> ({ Text("웹과 같이 목록의 새 글 표시도 꺼집니다", color = Centum.Muted) })
                            else -> null
                        },
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("닫기", color = Centum.Navy) } },
    )
}
