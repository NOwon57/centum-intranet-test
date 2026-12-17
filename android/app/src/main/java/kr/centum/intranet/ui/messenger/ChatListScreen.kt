package kr.centum.intranet.ui.messenger

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kr.centum.intranet.data.ChatKind
import kr.centum.intranet.data.ChatRef
import kr.centum.intranet.data.Conversation
import kr.centum.intranet.data.MessengerState
import kr.centum.intranet.ui.AppHeader
import kr.centum.intranet.ui.EmptyNote
import kr.centum.intranet.ui.LogoutButton
import kr.centum.intranet.ui.OfficeViewModel
import kr.centum.intranet.ui.listTime
import kr.centum.intranet.settings.ChatMode
import kr.centum.intranet.ui.settings.ChatModeDialog
import kr.centum.intranet.ui.settings.modeIcon
import kr.centum.intranet.ui.theme.Centum

/** 위쪽 칸(시안): 전체 · 개인 · 업무방 · 채널 · 톡방 */
private enum class Kind(val label: String, val kind: ChatKind?) {
    ALL("전체", null), DM("개인", ChatKind.DM), CASE("업무방", ChatKind.CASE), CHANNEL("채널", ChatKind.CHANNEL), ROOM("톡방", ChatKind.ROOM)
}

/** 대화 목록. 칸을 골라 보고, 찾기로 이름·내용을 거른다. 누르면 대화가 열린다. */
@Composable
fun ChatListScreen(vm: OfficeViewModel, onSignOut: () -> Unit, open: (ChatRef) -> Unit) {
    val chats by vm.chats.collectAsStateWithLifecycle()
    val s by vm.messenger.collectAsStateWithLifecycle()
    var kind by rememberSaveable { mutableStateOf(Kind.ALL) }
    var finding by rememberSaveable { mutableStateOf(false) }
    var q by rememberSaveable { mutableStateOf("") }
    BackHandler(finding) { finding = false; q = "" }
    // 길게 누르면 그 대화의 알림을 정한다(모든 메시지 / 언급만 / 끄기)
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    var editing by remember { mutableStateOf<Conversation?>(null) }
    editing?.let { c -> ChatModeDialog(c, plainTitle(c, s), prefs, onDismiss = { editing = null }) { m -> vm.setChatMode(c.key, m); editing = null } }

    Column(Modifier.fillMaxSize().background(Centum.Paper)) {
        if (finding) {
            val fr = remember { FocusRequester() }
            LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
            Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(start = 4.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { finding = false; q = "" }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "찾기 닫기") }
                TextField(
                    q, { q = it.take(40) }, Modifier.weight(1f).focusRequester(fr), singleLine = true,
                    placeholder = { Text("이름이나 내용으로 찾기 (초성도 됩니다)", color = Centum.Faint) },
                    trailingIcon = { if (q.isNotEmpty()) IconButton(onClick = { q = "" }) { Icon(Icons.Outlined.Close, "지우기") } },
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                        focusedIndicatorColor = Centum.Navy, unfocusedIndicatorColor = Centum.Border,
                    ),
                )
            }
        } else AppHeader("메신저") {
            IconButton(onClick = { finding = true }) { Icon(Icons.Outlined.Search, "대화 검색", tint = Centum.Ink) }
            LogoutButton(onSignOut)
        }

        val c = chats
        if (c == null) { EmptyNote("불러오는 중…"); return@Column }
        val all = c.channels + c.cases + c.rooms + c.people
        val unreadBy = all.filter { it.unread }.groupBy { it.ref.kind }

        // 칸 고르기
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Kind.entries.forEach { k ->
                val on = k == kind
                val dot = k.kind != null && !unreadBy[k.kind].isNullOrEmpty()
                Box(
                    Modifier.height(36.dp).clip(RoundedCornerShape(18.dp))
                        .background(if (on) Centum.Navy else Centum.Paper)
                        .border(1.dp, if (on) Centum.Navy else Centum.Border, RoundedCornerShape(18.dp))
                        .clickable { kind = k }
                        .semantics { role = Role.Tab; selected = on; if (dot) contentDescription = k.label + ", 안 읽은 대화 있음" }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(k.label, fontSize = 14.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, color = if (on) Centum.Paper else Centum.Ink2)
                        if (dot) Box(Modifier.padding(start = 5.dp).size(6.dp).background(Centum.Danger, CircleShape))
                    }
                }
            }
        }

        val shown = remember(c, kind, q) {
            val base = when (kind) {
                Kind.ALL -> all.sortedWith(
                    compareByDescending<Conversation> { it.unread }.thenByDescending { it.lastAt }.thenBy { it.ref.kind.ordinal },
                )
                Kind.DM -> c.people
                Kind.CASE -> c.cases
                Kind.CHANNEL -> c.channels
                Kind.ROOM -> c.rooms
            }
            if (q.isBlank()) base else base.filter { fFind(it.title, q).isNotEmpty() || fFind(it.preview, q).isNotEmpty() }
        }
        if (shown.isEmpty()) {
            EmptyNote(
                when {
                    q.isNotBlank() -> "「$q」에 맞는 대화가 없습니다."
                    kind == Kind.DM -> "등록된 다른 직원이 없습니다."
                    kind == Kind.CASE -> "참여 중인 업무방이 없습니다."
                    kind == Kind.ROOM -> "들어가 있는 톡방이 없습니다."
                    else -> "대화가 없습니다."
                },
            )
            return@Column
        }
        LazyColumn(Modifier.fillMaxSize()) {
            items(shown, key = { it.key }) { ChatRow(it, s, prefs.modeFor(it.key), open, { editing = it }, Modifier.animateItem()) }
            if (shown.any { it.ref.encrypted }) item(key = "e2e") {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 16.dp).clip(RoundedCornerShape(10.dp))
                        .background(Centum.Cream).padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Outlined.Lock, null, Modifier.size(14.dp), tint = Centum.GoldMid)
                    Text("  자물쇠 표시는 종단간 암호화 · 서버도 내용을 볼 수 없습니다", fontSize = 13.sp, color = Centum.Muted)
                }
            }
        }
    }
}

/** 대화 종류마다 다른 얼굴(시안): 개인은 동그란 이름표, 업무방은 가방, 채널은 #, 톡방은 사람들 */
@Composable
internal fun ConvIcon(ref: ChatRef, title: String, s: MessengerState?, size: Dp) {
    val icon = (size.value * 0.46f).dp
    when (ref.kind) {
        ChatKind.DM -> Avatar(title, s?.photos?.get(ref.id), size = size)
        ChatKind.CASE -> Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.29f)).background(Centum.GoldSoft), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.WorkOutline, null, Modifier.size(icon), tint = Centum.GoldDeep)
        }
        ChatKind.CHANNEL -> Box(Modifier.size(size).clip(RoundedCornerShape(size * 0.29f)).background(Centum.NavySoft), contentAlignment = Alignment.Center) {
            val e = s?.channel(ref.id)?.icon.orEmpty()
            if (e.isNotEmpty()) Text(e, fontSize = (size.value * 0.42f).sp) else Icon(Icons.Outlined.Tag, null, Modifier.size(icon), tint = Centum.Navy)
        }
        ChatKind.ROOM -> Box(Modifier.size(size).clip(CircleShape).background(Centum.Sand), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Group, null, Modifier.size(icon), tint = Centum.Ink2)
        }
    }
}

/** 채널은 이름 앞의 「# 」·아이콘을 떼고 보여 준다(아이콘 칸에 이미 있다) */
internal fun plainTitle(c: Conversation, s: MessengerState?): String =
    if (c.ref.kind == ChatKind.CHANNEL) s?.channel(c.ref.id)?.name ?: c.title.removePrefix("# ") else c.title

@Composable
private fun ChatRow(
    c: Conversation, s: MessengerState?, mode: ChatMode, open: (ChatRef) -> Unit, onLong: () -> Unit, modifier: Modifier = Modifier,
) {
    val title = plainTitle(c, s)
    Row(
        modifier.fillMaxWidth().combinedClickable(onClickLabel = "열기", onLongClickLabel = "알림 설정", onLongClick = onLong) { open(c.ref) }.padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ConvIcon(c.ref, title, s, 48.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    title, Modifier.weight(1f, fill = false), fontSize = 16.sp, color = Centum.Ink,
                    fontWeight = if (c.unread) FontWeight.Bold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (c.ref.kind == ChatKind.ROOM) s?.room(c.ref.id)?.members?.size?.let { Text("$it", fontSize = 13.sp, color = Centum.Muted) }
                if (c.ref.encrypted) Icon(Icons.Outlined.Lock, "암호화된 대화", Modifier.size(14.dp), tint = Centum.GoldMid)
                if (mode != ChatMode.ALL) Icon(modeIcon(mode), if (mode == ChatMode.OFF) "알림 끔" else "언급만 알림", Modifier.size(14.dp), tint = Centum.Muted)
            }
            Text(c.preview, fontSize = 14.sp, color = if (c.unread) Centum.Ink2 else Centum.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (c.unread) Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(listTime(c.lastAt), fontSize = 12.sp, color = Centum.Muted)
            Box(
                Modifier.heightIn(min = 20.dp).widthIn(min = 20.dp).background(Centum.Danger, RoundedCornerShape(10.dp)).padding(horizontal = 6.dp)
                    .semantics { contentDescription = "안 읽음" },
                contentAlignment = Alignment.Center,
            ) { Text("N", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Centum.Paper) }
        } else Text(listTime(c.lastAt), Modifier.align(Alignment.Top).offset(y = 4.dp), fontSize = 12.sp, color = Centum.Muted)
    }
}
