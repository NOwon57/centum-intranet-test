package kr.centum.intranet.ui.messenger

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kr.centum.intranet.core.auth.Me
import kr.centum.intranet.core.data.long
import kr.centum.intranet.core.data.obj
import kr.centum.intranet.core.data.str
import kr.centum.intranet.data.ChatKind
import kr.centum.intranet.data.ChatMsg
import kr.centum.intranet.data.ChatRef
import kr.centum.intranet.data.FILE_TYPES
import kr.centum.intranet.data.FileRef
import kr.centum.intranet.data.MessengerState
import kr.centum.intranet.data.SKEW
import kr.centum.intranet.data.casePart
import kr.centum.intranet.data.pairId
import kr.centum.intranet.ui.EmptyNote
import kr.centum.intranet.ui.OfficeViewModel
import kr.centum.intranet.ui.theme.Centum

/** 읽은 사람 표시(웹 rdCtx·rdEl): 한 사람이면 읽음/안 읽음, 여럿이면 모두 읽음/N명 안 읽음 */
private fun rdOf(s: MessengerState, ref: ChatRef, me: String, m: ChatMsg): String? {
    val (uids, marks) = when (ref.kind) {
        ChatKind.DM -> listOf(ref.id) to s.dmt[pairId(me, ref.id)]?.obj("read")
        ChatKind.ROOM -> s.room(ref.id)?.members.orEmpty().filter { it != me } to s.roomt[ref.id]?.obj("read")
        ChatKind.CASE -> {
            val c = s.cases[ref.id]; val sum = s.caseSums[ref.id]
            (if (c == null) emptyList() else s.staff.map { it.uid }.filter { it != me && casePart(c, sum, it) }) to sum?.obj("read")
        }
        ChatKind.CHANNEL -> s.staff.map { it.uid }.filter { it != me } to s.chanRead[ref.id]
    }
    if (uids.isEmpty()) return null
    val lim = System.currentTimeMillis() + SKEW
    val no = uids.count { u -> val v = marks?.long(u); v == null || v < m.at || v > lim }
    return if (uids.size == 1) (if (no == 0) "읽음" else "안 읽음") else if (no == 0) "모두 읽음" else "${no}명 안 읽음"
}

private fun buildLines(
    list: List<ChatMsg>, pend: List<Pending>, s: MessengerState?, ref: ChatRef, me: String, hidden: Set<String>, readAt: Long, now: Long,
): List<Line> {
    val out = ArrayList<Line>(); var lastDay = ""; var prev: MsgLine? = null; var readDone = false
    for (m in list) {
        if (m.id in hidden) continue
        if (m.scheduled(now) && m.uid != me) continue // 아직 때가 안 된 남의 예약 메시지
        val mine = !m.bad && m.uid.isNotEmpty() && m.uid == me
        var brk = false
        if (!readDone && readAt > 0 && !mine && m.at > readAt && out.isNotEmpty()) { out += ReadLine; readDone = true; brk = true }
        val day = if (m.at > 0) dayLabel(m.at) else lastDay
        if (day != lastDay) { out += DayLine(day); lastDay = day; brk = true }
        val who = when {
            m.bad -> "확인되지 않음"
            mine -> "나"
            m.uid.isEmpty() -> "안내"
            ref.encrypted -> s?.chatName(m.uid) ?: "직원"
            else -> s?.staffOf(m.uid)?.name ?: "직원"
        }
        val rd = if (mine && !m.scheduled(now) && s != null) rdOf(s, ref, me, m) else null
        val p = prev?.m
        val cont = !brk && p != null && !m.bad && !p.bad && m.uid.isNotEmpty() && p.uid == m.uid && m.at >= p.at && m.at - p.at < 120_000
        val line = MsgLine(m, mine, cont, who, rd)
        out += line; prev = line
    }
    // 보내는 중·보내지 못한 내 글은 맨 아래에(같은 id의 진짜 글이 도착하면 빠진다)
    val ids = list.mapTo(HashSet()) { it.id }
    for (p in pend) {
        if (p.id in ids) continue
        val day = dayLabel(p.at); if (day != lastDay) { out += DayLine(day); lastDay = day }
        val pm = prev?.m
        val cont = pm != null && prev?.mine == true && p.at - pm.at < 120_000
        val line = MsgLine(ChatMsg(p.id, me, p.at, p.text, re = p.re), true, cont, "나", null, if (p.failed) Send.FAILED else Send.SENDING)
        out += line; prev = line
    }
    // 같은 사람이 같은 분에 이어 쓴 글은 마지막 글 옆에만 시각을 쓴다(읽음 표시가 다르면 따로)
    for (i in 0 until out.size - 1) {
        val a = out[i] as? MsgLine ?: continue
        val b = out[i + 1] as? MsgLine ?: continue
        if (b.cont && a.send == Send.DONE && b.send == Send.DONE && a.rd == b.rd && !a.m.sch && !b.m.sch &&
            fmt(timeFmt, a.m.at) == fmt(timeFmt, b.m.at)
        ) out[i] = a.copy(showTime = false)
    }
    return out
}

private data class Act(val m: ChatMsg, val mine: Boolean, val bounds: Rect)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(office: OfficeViewModel, me: Me, key: String, back: () -> Unit) {
    val ref = remember(key) { ChatRef.parse(key) } ?: run { EmptyNote("대화를 찾을 수 없습니다."); return }
    val ctx = LocalContext.current
    val app = ctx.applicationContext as Application
    val vm: ChatViewModel = viewModel(key = "chat:" + ref.key) { ChatViewModel(app, ref, me.uid, office.messenger) }
    val s by office.messenger.collectAsStateWithLifecycle()
    val data by vm.msgs.collectAsStateWithLifecycle()
    val hidden by vm.hidden.collectAsStateWithLifecycle()
    val typing by vm.typing.collectAsStateWithLifecycle()
    val now by vm.clock.collectAsStateWithLifecycle()
    val muted by vm.muted.collectAsStateWithLifecycle()
    val snack = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val group = ref.kind != ChatKind.DM
    LaunchedEffect(vm) { vm.notice.collect { snack.currentSnackbarData?.dismiss(); snack.showSnackbar(it) } }

    // 화면이 앞에 있을 때만 읽음으로 적고, 그동안은 이 대화 알림을 띄우지 않는다
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val life by lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val front = life.isAtLeast(Lifecycle.State.RESUMED)
    LaunchedEffect(data, s, front) { if (front) vm.markSeen() }
    LaunchedEffect(front) { vm.setOpen(front) }
    DisposableEffect(vm) { onDispose { vm.setOpen(false) } }

    val pend = vm.pending.toList()
    val lines = remember(data, s, hidden, pend, now) { buildLines(data?.msgs.orEmpty(), pend, s, ref, me.uid, hidden, vm.readLineAt, now) }
    LaunchedEffect(data) { data?.msgs?.let { l -> vm.prune(l.mapTo(HashSet()) { it.id }) } }
    val showTyping = typing.isNotEmpty()
    val shown = remember(lines, showTyping) { (if (showTyping) listOf<Line>(TypingLine) else emptyList()) + lines.asReversed() } // 아래에서부터 쌓는다
    val list = rememberLazyListState()
    var act by remember { mutableStateOf<Act?>(null) }
    var askUnsend by remember { mutableStateOf<ChatMsg?>(null) }
    var failedP by remember { mutableStateOf<Pending?>(null) }
    var flashId by remember { mutableStateOf<String?>(null) }
    var schedOpen by remember { mutableStateOf(false) }
    var schedEditFor by remember { mutableStateOf<ChatMsg?>(null) }
    val mentionNames = remember(s) { if (ref.kind == ChatKind.CASE) s?.staff?.map { it.name }?.filter { it.isNotEmpty() }?.sortedByDescending { it.length }.orEmpty() else emptyList() }

    // 새로 온 글에만 움직임을 준다: 대화를 열 때 이미 있던 글은 그대로 보여 준다(웹 animSeen)
    val animSeen = remember(ref) { HashSet<String>() }
    val primed = remember(ref) { booleanArrayOf(false) }
    if (!primed[0] && data != null) { data!!.msgs.forEach { animSeen += it.id }; primed[0] = true }
    fun playFor(l: MsgLine): Boolean = primed[0] && animSeen.add(l.m.id) && (l.send != Send.DONE || l.m.at > System.currentTimeMillis() - 15_000)

    fun goTo(mid: String) {
        val i = shown.indexOfFirst { it.key == "m:$mid" }
        if (i < 0) { scope.launch { snack.showSnackbar("그 메시지가 지금 보이는 범위에 없습니다(지워졌거나 오래된 메시지).") }; return }
        scope.launch {
            list.animateScrollToItem(i, -(list.layoutInfo.viewportSize.height / 3))
            flashId = mid; delay(1400); if (flashId == mid) flashId = null
        }
    }

    fun openFile(f: FileRef) = scope.launch {
        val file = vm.fetch(f) ?: return@launch
        val type = FILE_TYPES[f.name.substringAfterLast('.', "").lowercase()] ?: "application/octet-stream"
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
        val i = Intent(Intent.ACTION_VIEW).setDataAndType(uri, type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { ctx.startActivity(Intent.createChooser(i, f.name)) } catch (_: ActivityNotFoundException) { snack.showSnackbar("이 파일을 열 수 있는 앱이 없습니다.") }
    }

    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::attach) }

    // 대화를 처음 열 때: 읽던 곳(「여기까지 읽었습니다」)이 있으면 그 줄이 위쪽에 오게
    val jumped = remember(ref) { booleanArrayOf(false) }
    LaunchedEffect(data != null) {
        if (data == null || jumped[0]) return@LaunchedEffect
        jumped[0] = true
        val i = shown.indexOf(ReadLine)
        if (i > 0) {
            snapshotFlow { list.layoutInfo.viewportSize.height }.first { it > 0 }
            list.scrollToItem(i, -(list.layoutInfo.viewportSize.height * 2 / 3))
        }
    }
    // 새 글: 맨 아래를 보고 있었거나 내가 보낸 글이면 따라 내려가고, 위를 보고 있었으면 「새 메시지」 띠를 띄운다
    val newest = lines.lastOrNull { it is MsgLine } as MsgLine?
    val lastNewest = remember(ref) { arrayOf<String?>(null) }
    var banner by remember { mutableStateOf<MsgLine?>(null) }
    LaunchedEffect(newest?.m?.id) {
        val n = newest ?: return@LaunchedEffect
        val prev = lastNewest[0]; lastNewest[0] = n.m.id
        if (prev == null || prev == n.m.id) return@LaunchedEffect
        if (n.mine || list.firstVisibleItemIndex <= 2) list.animateScrollToItem(0) else banner = n
    }
    LaunchedEffect(vm) { vm.sent.collect { delay(50); list.animateScrollToItem(0) } }
    LaunchedEffect(showTyping) { if (showTyping && list.firstVisibleItemIndex <= 2) list.animateScrollToItem(0) }
    val nearBottom by remember { derivedStateOf { list.firstVisibleItemIndex <= 1 } }
    LaunchedEffect(nearBottom) { if (nearBottom) banner = null }

    // 이 대화에서 찾기(웹 crFind): 띄어쓰기 무시, 초성으로도
    var finding by remember { mutableStateOf(false) }
    var q by remember { mutableStateOf("") }
    val hits = remember(lines, q) {
        if (q.isBlank()) emptyList()
        else lines.filterIsInstance<MsgLine>().filter { l -> !l.m.gone && !l.m.bad && (fFind(l.m.text, q).isNotEmpty() || fFind(l.m.file?.name, q).isNotEmpty()) }.map { it.m.id }
    }
    var hitAt by remember { mutableIntStateOf(-1) }
    LaunchedEffect(q) {
        delay(200)
        hitAt = hits.lastIndex // 가장 최근 것부터
        hits.lastOrNull()?.let(::goTo)
    }
    fun step(d: Int) { if (hits.isEmpty()) return; hitAt = (hitAt + d + hits.size) % hits.size; goTo(hits[hitAt]) }
    fun closeFind() { finding = false; q = ""; hitAt = -1 }
    BackHandler(finding && act == null) { closeFind() }

    // 위에 고정한 메시지(채널: 대표가, 업무방: 그 업무를 고칠 수 있는 사람이)
    val pin: Pair<String, String>? = when (ref.kind) {
        ChatKind.CHANNEL -> s?.channel(ref.id)?.let { c -> c.pinMid?.let { it to c.pinText } }
        ChatKind.CASE -> s?.caseSums?.get(ref.id)?.obj("pin")?.let { p -> p.str("mid")?.let { it to (p.str("text") ?: "") } }
        else -> null
    }
    val canPin = when (ref.kind) { ChatKind.CASE -> s?.canEditCase(ref.id) == true; ChatKind.CHANNEL -> s?.owner == true; else -> false }
    val mySched = data?.msgs.orEmpty().filter { it.uid == me.uid && it.scheduled(now) && it.id !in hidden }

    fun actionsFor(m: ChatMsg, mine: Boolean): List<ActItem> = buildList {
        add(ActItem("답장", Icons.AutoMirrored.Outlined.Reply) { act = null; vm.startReply(m) })
        if (m.text.isNotEmpty()) add(ActItem("복사", Icons.Outlined.ContentCopy) {
            act = null
            ctx.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("메시지", m.text)); vm.copied()
        })
        if (canPin) {
            val pd = pin?.first == m.id
            add(ActItem(if (pd) "고정 풀기" else if (ref.kind == ChatKind.CASE) "업무방 위에 고정" else "채널 위에 고정(공지)", Icons.Outlined.PushPin) { act = null; vm.pin(if (pd) null else m) })
        }
        val own = m.ownWindow(me.uid)
        if (mine && own && m.text.isNotEmpty()) add(ActItem("고치기 (보낸 지 10분 안)", Icons.Outlined.Edit) { act = null; vm.startEdit(m) })
        if (!mine || !own) add(ActItem("나에게서만 숨기기", Icons.Outlined.VisibilityOff) { act = null; vm.hide(m) })
        if (mine && own) add(ActItem("보내기 취소 (보낸 지 10분 안)", Icons.AutoMirrored.Outlined.Undo, danger = true) { act = null; askUnsend = m })
    }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Centum.Sand,
            topBar = {
                Column(Modifier.background(Centum.Paper)) {
                    if (finding) FindBar(q, { q = it.take(40) }, hits.size, hitAt, ::step, ::closeFind)
                    else ChatHeader(s, ref, me.uid, ref.id in muted, back, onFind = { finding = true }, onMute = vm::toggleMute)
                    HorizontalDivider(color = Centum.Line)
                    if (pin != null && !finding) {
                        Row(
                            Modifier.fillMaxWidth().clickable(onClickLabel = "고정 메시지로 가기") { goTo(pin.first) }.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.PushPin, null, Modifier.size(16.dp), tint = Centum.GoldMid)
                            Text(" 고정  ", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Centum.Navy)
                            Text(pin.second, fontSize = 13.sp, color = Centum.Ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        HorizontalDivider(color = Centum.Line)
                    }
                    if (mySched.isNotEmpty() && !finding) {
                        Row(
                            Modifier.fillMaxWidth().background(Centum.Cream).clickable(onClickLabel = "예약 메시지 보기") { schedOpen = true }.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Outlined.Schedule, null, Modifier.size(16.dp), tint = Centum.GoldMid)
                            Text(" 예약 메시지 ${mySched.size}건  ", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Centum.GoldDeep)
                            Text(mySched.joinToString(" · ") { whenText(it.at) } + " · 눌러서 고치기·취소", fontSize = 13.sp, color = Centum.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        HorizontalDivider(color = Centum.Line)
                    }
                }
            },
            snackbarHost = { SnackbarHost(snack) },
        ) { pad ->
            Column(Modifier.padding(pad).fillMaxSize().imePadding()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    val d = data
                    when {
                        d == null -> EmptyNote("불러오는 중…")
                        d.error != null -> EmptyNote(d.error)
                        lines.isEmpty() && !showTyping -> EmptyNote(if (ref.kind == ChatKind.CASE) "아직 대화가 없습니다. 이 업무에 대해 첫 메시지를 남겨 보세요." else "아직 대화가 없습니다. 첫 메시지를 보내 보세요.")
                        else -> LazyColumn(Modifier.fillMaxSize(), state = list, reverseLayout = true, contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 12.dp, top = 4.dp)) {
                            if (d.dup > 0) item(key = "dup") { Note("같은 메시지를 복사해 올린 문서 ${d.dup}건은 한 번만 표시했습니다.") }
                            items(shown, key = { it.key }, contentType = { it::class }) { l ->
                                when (l) {
                                    TypingLine -> Box(Modifier.animateItem(fadeInSpec = null)) {
                                        val first = typing.firstOrNull() ?: return@Box
                                        val names = typing.take(2).joinToString(", ") { s?.chatName(it) ?: "직원" } + if (typing.size > 2) " 외 ${typing.size - 2}명" else ""
                                        TypingBubble(names, s?.chatName(first) ?: "직원", s?.photos?.get(first), group)
                                    }
                                    is DayLine -> Box(Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)) { DayChip(l.label) }
                                    ReadLine -> Box(Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)) { ReadMark() }
                                    is MsgLine -> Box(Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null)) {
                                        val play = remember(l.m.id) { playFor(l) }
                                        MsgItem(
                                            l, me.uid, group, s?.photos?.get(l.m.uid), play, flashId == l.m.id, if (finding) q else "", mentionNames,
                                            onMenu = { b -> act = Act(l.m, l.mine, b) },
                                            onReact = { vm.react(l.m, it) },
                                            onReply = { vm.startReply(l.m) },
                                            onFile = { openFile(it) },
                                            onQuote = { goTo(it) },
                                            onFailed = { failedP = vm.pending.firstOrNull { it.id == l.m.id } },
                                            nameOf = { u -> if (u == me.uid) "나" else s?.chatName(u) ?: "직원" },
                                            thumb = { f -> vm.fetch(f, quiet = true) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                    // 위를 보는 동안 온 새 글
                    Pop(
                        banner != null, Modifier.align(Alignment.BottomCenter).padding(10.dp),
                        enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut(),
                    ) {
                        val b = banner
                        Surface(
                            shape = RoundedCornerShape(22.dp), color = Centum.Navy, shadowElevation = 6.dp,
                            modifier = Modifier.widthIn(max = 340.dp).clickable(onClickLabel = "새 메시지로 가기") { banner = null; scope.launch { list.animateScrollToItem(0) } },
                        ) {
                            Row(Modifier.padding(start = 6.dp, end = 12.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (b != null) Avatar(b.who, s?.photos?.get(b.m.uid), size = 28.dp)
                                Text(
                                    if (b == null) "" else "  ${b.who}: ${b.m.snip()}", Modifier.weight(1f, fill = false),
                                    color = Centum.Paper, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp,
                                )
                                Icon(Icons.Outlined.KeyboardArrowDown, null, tint = Centum.Gold)
                            }
                        }
                    }
                    val away by remember { derivedStateOf { list.firstVisibleItemIndex > 3 } }
                    Pop(away && banner == null, Modifier.align(Alignment.BottomEnd).padding(12.dp), enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
                        Box(
                            Modifier.size(40.dp).clip(CircleShape).background(Centum.Paper).border(1.dp, Centum.Border, CircleShape)
                                .clickable(onClickLabel = "맨 아래로") { scope.launch { list.animateScrollToItem(0) } },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Outlined.KeyboardArrowDown, "맨 아래로", tint = Centum.Navy) }
                    }
                }
                Composer(
                    vm, s, now,
                    onAttach = { pick.launch(FILE_TYPES.values.distinct().toTypedArray()) },
                    onPickTime = { pickDateTime(ctx, System.currentTimeMillis() + 3_600_000) { at -> vm.schedule(at) } },
                )
            }
        }
        act?.let { a ->
            MsgActions(
                a.bounds, a.mine, a.m.rx[me.uid], actionsFor(a.m, a.mine),
                onReact = { e -> act = null; vm.react(a.m, e) },
                onDismiss = { act = null },
            )
        }
    }

    askUnsend?.let { m ->
        AlertDialog(
            onDismissRequest = { askUnsend = null },
            title = { Text("보내기를 취소할까요?") },
            text = { Text("상대가 이미 읽었어도 취소되고, 그 자리에 「메시지를 보내기 취소했습니다」만 남습니다. 되돌릴 수 없습니다.") },
            confirmButton = { TextButton(onClick = { askUnsend = null; vm.unsend(m) }) { Text("보내기 취소", color = Centum.Danger) } },
            dismissButton = { TextButton(onClick = { askUnsend = null }) { Text("그대로 두기") } },
        )
    }
    failedP?.let { p ->
        AlertDialog(
            onDismissRequest = { failedP = null },
            title = { Text("보내지 못한 메시지") },
            text = { Text(p.text, maxLines = 6, overflow = TextOverflow.Ellipsis) },
            confirmButton = { TextButton(onClick = { failedP = null; vm.retry(p) }) { Text("다시 보내기") } },
            dismissButton = { TextButton(onClick = { failedP = null; vm.discard(p) }) { Text("지우기", color = Centum.Danger) } },
        )
    }
    if (schedOpen) ModalBottomSheet(onDismissRequest = { schedOpen = false }, containerColor = Centum.Paper) {
        Text("예약 메시지 ${mySched.size}건", Modifier.padding(horizontal = 20.dp, vertical = 8.dp), fontSize = 17.sp, fontWeight = FontWeight.Bold)
        Text("그 시각이 되면 받는 사람에게 보입니다.", Modifier.padding(horizontal = 20.dp), fontSize = 13.sp, color = Centum.Muted)
        if (mySched.isEmpty()) Text("예약한 메시지가 없습니다.", Modifier.padding(20.dp), color = Centum.Muted)
        mySched.forEach { m ->
            HorizontalDivider(Modifier.padding(top = 10.dp), color = Centum.Line)
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text(whenText(m.at), fontWeight = FontWeight.Bold, color = Centum.Navy)
                Text(m.snip(), maxLines = 2, overflow = TextOverflow.Ellipsis, color = Centum.Ink2)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { schedOpen = false; schedEditFor = m }) { Text("내용·시간 고치기") }
                    TextButton(onClick = { schedOpen = false; vm.schedNow(m) }) { Text("지금 보내기") }
                    TextButton(onClick = { schedOpen = false; vm.schedCancel(m) }) { Text("예약 취소", color = Centum.Danger) }
                }
            }
        }
        Box(Modifier.size(24.dp))
    }
    schedEditFor?.let { m ->
        var t by remember(m.id) { mutableStateOf(m.text) }
        var at by remember(m.id) { mutableLongStateOf(m.at) }
        AlertDialog(
            onDismissRequest = { schedEditFor = null },
            title = { Text("예약 메시지 고치기") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(t, { t = it.take(2000) }, label = { Text("내용") }, maxLines = 6)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("보낼 시각  " + whenText(at), Modifier.weight(1f))
                        TextButton(onClick = { pickDateTime(ctx, at) { at = it } }) { Text("바꾸기") }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (t.isBlank()) return@TextButton
                    schedEditFor = null; vm.schedEdit(m, t, at)
                }) { Text("저장") }
            },
            dismissButton = { TextButton(onClick = { schedEditFor = null }) { Text("그대로 두기") } },
        )
    }
}

/** 대화방 맨 위(시안): 뒤로 · 얼굴 · 이름과 한 줄 설명 · 찾기(채널은 알림 끄기도) */
@Composable
private fun ChatHeader(s: MessengerState?, ref: ChatRef, me: String, muted: Boolean, back: () -> Unit, onFind: () -> Unit, onMute: () -> Unit) {
    val (t, sub) = heading(s, ref, me)
    Row(
        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = back) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "대화 목록으로", Modifier.size(30.dp), tint = Centum.Ink) }
        ConvIcon(ref, t, s, 40.dp)
        Column(Modifier.weight(1f).padding(start = 10.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(t, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Centum.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (ref.encrypted) Icon(Icons.Outlined.Lock, null, Modifier.size(12.dp), tint = Centum.GoldDeep)
                Text(
                    (if (ref.encrypted) " " else "") + sub, fontSize = 12.sp, color = if (ref.encrypted) Centum.GoldDeep else Centum.Muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(onClick = onFind) { Icon(Icons.Outlined.Search, "이 대화에서 찾기", tint = Centum.Ink) }
        if (ref.kind == ChatKind.CHANNEL) IconButton(onClick = onMute) {
            Icon(if (muted) Icons.Outlined.NotificationsOff else Icons.Outlined.Notifications, if (muted) "이 채널 알림 켜기" else "이 채널 알림 끄기", tint = if (muted) Centum.GoldMid else Centum.Ink)
        }
    }
}

/** 이 대화에서 찾기 줄: 찾을 말 · 몇 번째 · 위아래 */
@Composable
private fun FindBar(q: String, onQ: (String) -> Unit, n: Int, at: Int, step: (Int) -> Unit, close: () -> Unit) {
    val fr = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
    Row(
        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.statusBars).padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = close) { Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, "찾기 닫기", Modifier.size(30.dp), tint = Centum.Ink) }
        TextField(
            value = q, onValueChange = onQ, singleLine = true,
            placeholder = { Text("이 대화에서 찾기 (초성도 됩니다)", color = Centum.Faint) },
            modifier = Modifier.weight(1f).focusRequester(fr),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Centum.Navy, unfocusedIndicatorColor = Centum.Border,
            ),
        )
        Text(if (q.isBlank()) "" else if (n == 0) "없음" else "${at + 1} / $n", Modifier.padding(horizontal = 4.dp), fontSize = 13.sp, color = Centum.Muted)
        IconButton(onClick = { step(-1) }, enabled = n > 0) { Icon(Icons.Outlined.KeyboardArrowUp, "이전 결과(더 오래된 것)") }
        IconButton(onClick = { step(1) }, enabled = n > 0) { Icon(Icons.Outlined.KeyboardArrowDown, "다음 결과(더 최근 것)") }
    }
}

/** 위쪽 제목과 한 줄 설명 */
private fun heading(s: MessengerState?, ref: ChatRef, me: String): Pair<String, String> {
    s ?: return "대화" to ""
    return when (ref.kind) {
        ChatKind.DM -> s.chatName(ref.id) to "종단간 암호화 대화"
        ChatKind.ROOM -> {
            val r = s.room(ref.id)
            (r?.name?.ifBlank { null } ?: "톡방") to "구성원 ${r?.members?.size ?: 0}명 · 종단간 암호화 대화"
        }
        ChatKind.CASE -> (s.cases[ref.id]?.title?.ifBlank { null } ?: "(제목 없음)") to "업무방 · 이 업무를 맡은 직원들의 대화"
        ChatKind.CHANNEL -> {
            val c = s.channel(ref.id)
            val sub = listOfNotNull(
                c?.desc?.ifBlank { null } ?: if (c?.members == null) "직원 모두가 보는 채널" else "구성원 ${c.members.size}명",
                if (c?.write == "owner") "대표만 글을 씁니다" else null,
                if (c?.archived == true) "보관된 채널 · 읽기 전용" else null,
            ).joinToString(" · ")
            (c?.name ?: "채널") to sub
        }
    }
}

/** Column 안의 Box에서도 쓸 수 있는 나타나기·사라지기(ColumnScope 판이 잡히지 않게) */
@Composable
private fun Pop(
    visible: Boolean, modifier: Modifier, enter: EnterTransition, exit: ExitTransition,
    content: @Composable AnimatedVisibilityScope.() -> Unit,
) = AnimatedVisibility(visible, modifier, enter, exit, content = content)

@Composable
private fun Note(text: String) = Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
    Text(text, fontSize = 12.sp, color = Centum.Muted)
}
