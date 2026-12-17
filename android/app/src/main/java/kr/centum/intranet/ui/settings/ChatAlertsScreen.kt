package kr.centum.intranet.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import kr.centum.intranet.ui.OfficeViewModel
import kr.centum.intranet.ui.theme.Centum

/** 대화별 알림: 대화마다 기본값을 따르거나, 모든 메시지 / 언급만 / 끄기로 따로 정한다 */
@Composable
fun ChatAlertsScreen(vm: OfficeViewModel) {
    val p by vm.prefs.collectAsStateWithLifecycle()
    val convs by vm.conversations.collectAsStateWithLifecycle()
    var q by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<Conversation?>(null) }

    // 따로 정한 대화를 위로
    val list = convs.filter { q.isBlank() || it.title.contains(q.trim(), ignoreCase = true) }
        .sortedByDescending { it.key in p.chatOverride }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            q, { q = it }, Modifier.fillMaxWidth().padding(16.dp),
            placeholder = { Text("대화 이름으로 찾기") }, singleLine = true,
        )
        Text(
            "채널과 톡방은 메신저 목록에 붙는 대로 여기에도 나옵니다.",
            Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall, color = Centum.Muted,
        )
        LazyColumn {
            items(list, key = { it.key }) { c ->
                val t = ConvType.of(c.key) ?: ConvType.DM
                val own = p.chatOverride[c.key]
                val mode = p.modeFor(c.key)
                ListItem(
                    modifier = Modifier.clickable { editing = c },
                    leadingContent = { Icon(modeIcon(mode), null, tint = if (mode == ChatMode.OFF) Centum.Muted else Centum.Ink) },
                    headlineContent = { Text(c.title, fontWeight = if (own != null) FontWeight.SemiBold else FontWeight.Normal) },
                    supportingContent = {
                        Text(
                            "${t.label} · " + if (own != null) mode.label else "기본값(${mode.label})",
                            color = if (own != null) Centum.ApricotDeep else Centum.Muted,
                        )
                    },
                )
                HorizontalDivider(color = Centum.Line)
            }
        }
    }

    editing?.let { c -> ChatModeDialog(c, p, onDismiss = { editing = null }) { m -> vm.setChatMode(c.key, m); editing = null } }
}

fun modeIcon(m: ChatMode): ImageVector = when (m) {
    ChatMode.ALL -> Icons.Outlined.Notifications
    ChatMode.MENTION -> Icons.Outlined.AlternateEmail
    ChatMode.OFF -> Icons.Outlined.NotificationsOff
}

/** 대화 하나의 알림 고르기. null을 고르면 따로 정한 것을 지우고 종류별 기본값을 따른다. */
@Composable
fun ChatModeDialog(c: Conversation, p: NotifyPrefs, onDismiss: () -> Unit, onPick: (ChatMode?) -> Unit) {
    val t = ConvType.of(c.key) ?: ConvType.DM
    val cur = p.chatOverride[c.key]
    val options: List<Pair<ChatMode?, String>> =
        listOf<Pair<ChatMode?, String>>(null to "기본값 따르기 (${t.label}: ${p.defaultFor(t).label})") +
            modesFor(t).map { it to it.label }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(c.title) },
        text = {
            Column {
                options.forEach { (m, label) ->
                    ListItem(
                        modifier = Modifier.selectable(selected = cur == m, role = Role.RadioButton) { onPick(m) },
                        leadingContent = { RadioButton(selected = cur == m, onClick = null) },
                        headlineContent = { Text(label) },
                        supportingContent = if (m == ChatMode.MENTION) ({ Text("언급: ${t.mentionNote}", color = Centum.Muted) }) else null,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("닫기") } },
    )
}
