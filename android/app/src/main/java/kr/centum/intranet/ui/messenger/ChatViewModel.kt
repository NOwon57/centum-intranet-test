package kr.centum.intranet.ui.messenger

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kr.centum.intranet.CentumApp
import kr.centum.intranet.core.crypto.ChatKeys
import kr.centum.intranet.core.data.Ids
import kr.centum.intranet.data.BlobRepository
import kr.centum.intranet.data.ChatKind
import kr.centum.intranet.data.ChatMsg
import kr.centum.intranet.data.ChatRef
import kr.centum.intranet.data.ChatRepository
import kr.centum.intranet.data.FILE_MAX
import kr.centum.intranet.data.FILE_TYPES
import kr.centum.intranet.data.FileRef
import kr.centum.intranet.data.MessengerState
import kr.centum.intranet.data.Reply
import kr.centum.intranet.data.SecureMsgs
import kr.centum.intranet.data.casePart
import kr.centum.intranet.data.pairId

/** 보내는 중이거나 보내지 못한 내 글. 카카오톡처럼 누르자마자 대화에 보이고, 도착하면 같은 id의 진짜 글이 그 자리를 이어받는다. */
data class Pending(val id: String, val text: String, val re: Reply?, val at: Long, val mentions: Map<String, Boolean>, val failed: Boolean = false)

private val whenFmt = DateTimeFormatter.ofPattern("M월 d일 a h:mm", Locale.KOREAN)
fun whenText(ms: Long): String = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(whenFmt)

/** 대화 한 곳의 화면 상태와 동작. 규칙은 ChatRepository(웹 index.html과 같음)에 있다. */
class ChatViewModel(app: Application, val ref: ChatRef, val me: String, val state: StateFlow<MessengerState?>) : AndroidViewModel(app) {
    private val g = (app as CentumApp).graph

    /** 대화 글(오래된 것부터). null = 불러오는 중 */
    val msgs: StateFlow<SecureMsgs?> = when (ref.kind) {
        ChatKind.CHANNEL -> state.filterNotNull().map { SecureMsgs(it.chanMsgs[ref.id].orEmpty()) }.distinctUntilChanged()
        ChatKind.CASE -> g.chat.watchCase(ref.id).map { SecureMsgs(it) }
        ChatKind.DM -> g.chat.watchSecure(me, ref, flowOf(null))
        ChatKind.ROOM -> g.chat.watchSecure(me, ref, state.filterNotNull().map { it.room(ref.id) }.distinctUntilChanged())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val hidden: StateFlow<Set<String>> = g.chatPrefs.hidden
    val muted: StateFlow<Set<String>> = g.chatPrefs.muted

    /** 대화를 연 때 읽은 곳(「여기까지 읽었습니다」 줄). 대화를 보는 동안에는 바꾸지 않는다. */
    val readLineAt: Long = g.chatPrefs.readAt(ref.readKey(me)) ?: 0L

    /** 15초마다 가는 시계: 예약 메시지가 때가 되면 화면에 보이게 하고, 보낸 쪽은 대화 요약 시각을 올린다(웹과 같은 간격) */
    private val _clock = MutableStateFlow(System.currentTimeMillis())
    val clock: StateFlow<Long> = _clock
    private val dueDone = HashSet<String>()

    // ── 입력창 ──
    var field by mutableStateOf(TextFieldValue(""))
        private set
    val text: String get() = this.field.text
    var reply by mutableStateOf<Reply?>(null)
    var editing by mutableStateOf<ChatMsg?>(null)
        private set
    /** 파일을 올리거나 글을 고치는 중 */
    var busy by mutableStateOf(false)
        private set
    val pending = mutableStateListOf<Pending>()

    private val _notice = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val notice: SharedFlow<String> = _notice
    private fun say(s: String) { _notice.tryEmit(s) }

    /** 입력창에 커서를 두라는 신호(답장·고치기를 시작할 때) */
    private val _focus = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val focus: SharedFlow<Unit> = _focus

    /** 내가 막 보냈다: 화면을 맨 아래로 */
    private val _sent = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val sent: SharedFlow<Unit> = _sent

    fun onField(v: TextFieldValue) {
        val changed = v.text != this.field.text // 커서만 옮긴 것은 「입력 중」이 아니다
        field = if (v.text.length > 2000) v.copy(text = v.text.take(2000), selection = TextRange(minOf(v.selection.end, 2000))) else v
        if (changed && editing == null) typingPing()
    }

    /** 커서 자리에 글을 넣는다(이모지·@이름) */
    fun insert(s: String, replaceFrom: Int? = null) {
        val t = field.text; val a = replaceFrom ?: field.selection.min; val b = field.selection.max
        val nt = (t.substring(0, a.coerceIn(0, t.length)) + s + t.substring(b.coerceIn(0, t.length))).take(2000)
        field = TextFieldValue(nt, TextRange(minOf(a + s.length, nt.length)))
        if (editing == null) typingPing()
    }

    fun startReply(m: ChatMsg) {
        if (editing != null) cancelEdit()
        reply = Reply(m.id, m.uid, m.snip().take(120))
        _focus.tryEmit(Unit)
    }

    fun startEdit(m: ChatMsg) {
        if (!m.ownWindow(me)) { say("보낸 지 10분이 지나 고칠 수 없습니다."); return }
        reply = null; editing = m; field = TextFieldValue(m.text, TextRange(m.text.length))
        _focus.tryEmit(Unit)
    }

    fun cancelEdit() { editing = null; field = TextFieldValue("") }

    /** 글을 쓸 수 있는가. 쓸 수 없으면 그 까닭(입력창에 보여 준다) */
    fun readOnlyReason(s: MessengerState?): String? {
        s ?: return "불러오는 중…"
        return when (ref.kind) {
            ChatKind.CHANNEL -> {
                val c = s.channel(ref.id) ?: return "이 채널을 볼 수 없습니다."
                if (c.archived) "보관된 채널입니다(읽기 전용)." else if (!c.canWrite(s.owner)) "이 채널은 대표만 글을 쓸 수 있습니다." else null
            }
            ChatKind.CASE -> if (s.canEditCase(ref.id)) null else "이 업무방에 글을 쓸 권한이 없습니다."
            ChatKind.DM -> if (s.staffOf(ref.id) == null) "등록 해제된 직원에게는 보낼 수 없습니다." else null
            ChatKind.ROOM -> if (s.room(ref.id) == null) "이 톡방의 구성원이 아닙니다." else null
        }
    }

    /** 업무방에서 @이름으로 부른 직원(웹 crMentions). 값 = 이미 참여자인가 */
    private fun mentions(s: MessengerState, t: String): Map<String, Boolean> {
        if (ref.kind != ChatKind.CASE) return emptyMap()
        val names = s.staff.filter { it.name.isNotEmpty() }.sortedByDescending { it.name.length }
        val out = LinkedHashMap<String, Boolean>()
        Regex("@([^\\s@]{1,20})").findAll(t).forEach { m ->
            val w = m.groupValues[1]
            val hit = names.firstOrNull { w.startsWith(it.name) } ?: return@forEach
            if (hit.uid != me && s.canMention(ref.id, hit.uid)) out[hit.uid] = casePart(s.cases[ref.id], s.caseSums[ref.id], hit.uid)
        }
        return out
    }

    // 보내기는 한 번에 하나씩, 누른 순서대로
    private val sendLock = Mutex()

    fun send() {
        val t = text.trim()
        if (t.isEmpty()) return
        val s = state.value
        readOnlyReason(s)?.let { say(it); return }
        val ed = editing
        if (ed != null) {
            if (busy) return
            busy = true
            viewModelScope.launch {
                try {
                    g.chat.edit(me, ref, s?.room(ref.id), ed, t)
                    editing = null; field = TextFieldValue("")
                } catch (e: Exception) {
                    say(errText(e, "고치지 못했습니다."))
                } finally { busy = false }
            }
            return
        }
        // 입력창은 바로 비우고, 글은 「보내는 중」으로 먼저 보여 준다
        val p = Pending(Ids.genId(), t, reply, System.currentTimeMillis(), mentions(s!!, t))
        pending += p
        field = TextFieldValue(""); reply = null
        typingStop()
        _sent.tryEmit(Unit)
        deliver(p)
    }

    private fun deliver(p: Pending) = viewModelScope.launch {
        sendLock.withLock {
            try {
                g.chat.send(me, ref, p.text, null, p.re, p.mentions, id = p.id)
                // 성공한 글은 같은 id의 진짜 글이 도착하면 화면에서 빠진다(prune)
            } catch (e: Exception) {
                val i = pending.indexOfFirst { it.id == p.id }
                if (i >= 0) pending[i] = pending[i].copy(failed = true)
                say(errText(e, "보내지 못했습니다."))
            }
        }
    }

    fun retry(p: Pending) {
        val i = pending.indexOfFirst { it.id == p.id }; if (i < 0) return
        val q = p.copy(failed = false, at = System.currentTimeMillis())
        pending.removeAt(i); pending += q
        _sent.tryEmit(Unit)
        deliver(q)
    }

    fun discard(p: Pending) { pending.removeAll { it.id == p.id } }

    /** 도착한 진짜 글과 같은 id의 「보내는 중」 글을 치운다 */
    fun prune(ids: Set<String>) {
        if (pending.any { !it.failed && it.id in ids }) pending.removeAll { !it.failed && it.id in ids }
    }

    // ── 예약 보내기(웹 schedSend·schedUpdate) ──

    fun schedule(at: Long) {
        val t = text.trim()
        if (editing != null) { say("고치는 중에는 예약할 수 없습니다."); return }
        if (t.isEmpty()) { say("예약할 메시지를 먼저 적어 주세요."); return }
        if (at <= System.currentTimeMillis()) { say("지난 시각입니다."); return }
        val s = state.value
        readOnlyReason(s)?.let { say(it); return }
        val re = reply; val men = mentions(s!!, t)
        field = TextFieldValue(""); reply = null
        typingStop()
        viewModelScope.launch {
            sendLock.withLock {
                try {
                    g.chat.send(me, ref, t, null, re, men, schedAt = at)
                    say(whenText(at) + "에 보내도록 예약했습니다.")
                } catch (e: Exception) {
                    if (text.isEmpty()) { field = TextFieldValue(t, TextRange(t.length)); reply = re }
                    say(errText(e, "예약하지 못했습니다."))
                }
            }
        }
    }

    fun schedEdit(m: ChatMsg, t: String, at: Long) = viewModelScope.launch {
        if (at <= System.currentTimeMillis()) { say("지난 시각입니다. 「지금 보내기」를 써 주세요."); return@launch }
        runCatching { g.chat.schedUpdate(me, ref, state.value?.room(ref.id), m, t.trim(), at) }
            .onSuccess { say("예약 메시지를 고쳤습니다.") }.onFailure { say(errText(it, "고치지 못했습니다.")) }
    }

    fun schedNow(m: ChatMsg) = viewModelScope.launch {
        runCatching { g.chat.schedUpdate(me, ref, state.value?.room(ref.id), m, m.text, System.currentTimeMillis()) }
            .onSuccess { _clock.value = System.currentTimeMillis(); say("지금 보냈습니다."); _sent.tryEmit(Unit) }
            .onFailure { say(errText(it, "보내지 못했습니다.")) }
    }

    fun schedCancel(m: ChatMsg) = viewModelScope.launch {
        runCatching { g.chat.cancelScheduled(me, ref, m) }.onSuccess { say("예약을 취소했습니다.") }.onFailure { say(errText(it, "취소하지 못했습니다.")) }
    }

    // ── 메시지 메뉴 ──

    fun unsend(m: ChatMsg) = viewModelScope.launch {
        runCatching { g.chat.unsend(me, ref, m) }.onFailure { say(errText(it, "보내기를 취소하지 못했습니다.")) }
    }

    fun react(m: ChatMsg, emoji: String) = viewModelScope.launch {
        runCatching { g.chat.react(me, ref, state.value?.room(ref.id), m, emoji) }.onFailure { say(errText(it, "공감을 남기지 못했습니다.")) }
    }

    fun hide(m: ChatMsg) { g.chatPrefs.hide(me, m.id); say("이 기기에서만 숨겼습니다.") }

    fun pin(m: ChatMsg?) = viewModelScope.launch {
        val name = state.value?.channel(ref.id)?.name.orEmpty()
        runCatching { g.chat.pin(me, ref, m, name) }
            .onSuccess { say(if (m == null) "고정을 풀었습니다." else if (ref.kind == ChatKind.CASE) "메시지를 업무방 위에 고정했습니다." else "메시지를 채널 위에 고정했습니다.") }
            .onFailure { say(errText(it, "고정하지 못했습니다.")) }
    }

    fun copied() = say("복사했습니다.")

    /** 채널 알림 끄기·켜기(이 기기에서만, 웹과 같음) */
    fun toggleMute() {
        if (ref.kind != ChatKind.CHANNEL) return
        val was = ref.id in g.chatPrefs.muted.value
        g.chatPrefs.toggleMute(me, ref.id)
        say(if (was) "이 채널 알림을 다시 켰습니다." else "이 채널 알림을 껐습니다. 새 글 표시도 하지 않습니다.")
    }

    /** 이 대화를 화면 앞에 보고 있는가(그동안 이 대화 알림을 띄우지 않는다) */
    fun setOpen(on: Boolean) {
        val p = g.chatPrefs
        if (on) p.openChat = ref.key else if (p.openChat == ref.key) p.openChat = null
    }

    // ── 파일 ──

    /** 고른 파일을 올리고 보낸다(웹 sendChatFile: 형식은 확장자로, 20MB까지) */
    fun attach(uri: Uri) {
        if (busy) return
        readOnlyReason(state.value)?.let { say(it); return }
        busy = true
        viewModelScope.launch {
            try {
                val cr = getApplication<Application>().contentResolver
                var name = "file"; var size = -1L
                cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        c.getString(0)?.let { name = it }
                        if (!c.isNull(1)) size = c.getLong(1)
                    }
                }
                if (g.blobs.typeOf(name) == null) { // 확장자가 없으면 파일 형식으로 붙인다
                    val mime = cr.getType(uri)
                    FILE_TYPES.entries.firstOrNull { it.value == mime }?.let { name = name.substringBeforeLast('.') + "." + it.key }
                }
                if (g.blobs.typeOf(name) == null) throw BlobRepository.BadType(name)
                if (size > FILE_MAX) throw BlobRepository.TooBig(name)
                val bytes = withContext(Dispatchers.IO) {
                    cr.openInputStream(uri)?.use { input ->
                        val buf = java.io.ByteArrayOutputStream(); val chunk = ByteArray(64 * 1024); var total = 0L
                        while (true) {
                            val n = input.read(chunk); if (n < 0) break
                            total += n; if (total > FILE_MAX) throw BlobRepository.TooBig(name)
                            buf.write(chunk, 0, n)
                        }
                        buf.toByteArray()
                    } ?: error("no_stream")
                }
                val f = g.blobs.upload(name, bytes)
                val re = reply
                try {
                    sendLock.withLock { g.chat.send(me, ref, "", f, re) }
                } catch (e: Exception) { g.blobs.delete(f.asset); throw e }
                reply = null
                _sent.tryEmit(Unit)
            } catch (e: Exception) {
                say(errText(e, "파일을 보내지 못했습니다."))
            } finally { busy = false }
        }
    }

    /** 파일 받기(이 앱 임시 폴더). 실패하면 null. quiet: 그림 미리보기처럼 실패를 알리지 않을 때 */
    suspend fun fetch(f: FileRef, quiet: Boolean = false): File? =
        runCatching { g.blobs.download(f) }.onFailure { if (!quiet) say("파일을 받지 못했습니다. 인터넷 연결을 확인해 주세요.") }.getOrNull()

    // ── 읽음 표시 ──

    fun markSeen() {
        val s = state.value ?: return
        val list = msgs.value?.msgs ?: return
        val visible = list.filter { !it.scheduled() || it.uid == me }
        val sum = when (ref.kind) {
            ChatKind.DM -> s.dmt[pairId(me, ref.id)]
            ChatKind.ROOM -> s.roomt[ref.id]
            ChatKind.CASE -> s.caseSums[ref.id]
            ChatKind.CHANNEL -> null
        }
        viewModelScope.launch { g.chat.markSeen(me, ref, visible, sum, s.chanRead[ref.id]) }
    }

    // ── 입력 중 표시(웹 typWatch·typPing): 2.5초에 한 번 알리고, 받은 쪽은 6초 동안 보여 준다 ──

    private val typVals = HashMap<String, Long>()
    private val typSeen = HashMap<String, Long>()
    private var typFirst = true
    private val _typing = MutableStateFlow<List<String>>(emptyList())
    val typing: StateFlow<List<String>> = _typing
    private var typSent = 0L
    private var typOn = false

    init {
        viewModelScope.launch {
            g.chat.watchTyping(me, ref).collect { d ->
                val now = System.currentTimeMillis()
                d.forEach { (u, v) ->
                    if (u == me) return@forEach
                    if (v != typVals[u]) typSeen[u] = if (v > 0 && (!typFirst || abs(now - v) < 6000)) now else 0
                    typVals[u] = v
                }
                typFirst = false
                drawTyping()
            }
        }
        viewModelScope.launch { while (true) { delay(1000); if (typSeen.isNotEmpty()) drawTyping() } }
        viewModelScope.launch {
            while (true) {
                delay(15_000)
                val now = System.currentTimeMillis()
                _clock.value = now
                if (ref.encrypted) msgs.value?.msgs?.filter { it.uid == me && it.sch && it.at <= now && it.at > now - 120_000 && it.id !in dueDone }?.forEach { m ->
                    dueDone += m.id
                    g.chat.due(me, ref, m.at)
                }
            }
        }
    }

    private fun drawTyping() {
        val now = System.currentTimeMillis(); val s = state.value
        _typing.value = typSeen.filter { (u, t) ->
            t > 0 && now - t < 6000 && (typVals[u] ?: 0) > 0 && s?.staffOf(u) != null && when (ref.kind) {
                ChatKind.DM -> u == ref.id
                ChatKind.ROOM -> s.room(ref.id)?.members?.contains(u) == true
                else -> true
            }
        }.keys.sorted()
    }

    private fun typingPing() {
        if (text.isBlank()) { typingStop(); return }
        if (readOnlyReason(state.value) != null) return
        val now = System.currentTimeMillis(); if (now - typSent < 2500) return
        typSent = now; typOn = true
        g.scope.launch { g.chat.typing(me, ref, true) }
    }

    private fun typingStop() {
        if (!typOn) return
        typOn = false; typSent = 0
        g.scope.launch { g.chat.typing(me, ref, false) }
    }

    override fun onCleared() { typingStop(); setOpen(false) }

    private fun errText(e: Throwable, base: String): String = when (e) {
        is ChatKeys.NoKeys -> "이 기기에서 암호화 키를 준비하지 못했습니다. 인터넷 연결을 확인해 주세요."
        is ChatKeys.NoPeerKey -> "상대가 아직 인트라넷에 들어온 적이 없어 암호화 키가 없습니다. 상대가 한 번 로그인한 뒤 보낼 수 있습니다."
        is ChatKeys.NoRoomKey -> "이 톡방의 암호화 키를 받지 못했습니다. 방장에게 다시 초대해 달라고 해 주세요."
        is ChatRepository.NoRoom -> "이 톡방의 구성원이 아니거나 톡방이 삭제되었습니다."
        is ChatRepository.NoWrite -> "보낸 지 10분이 지나 고치거나 취소할 수 없습니다."
        is BlobRepository.BadType -> "보낼 수 없는 파일 형식입니다. PDF·그림(PNG·JPG·GIF·WEBP)·글(TXT·CSV·MD·JSON)·영상(MP4·WEBM)만 보낼 수 있습니다."
        is BlobRepository.TooBig -> "20MB보다 큰 파일은 보낼 수 없습니다."
        else -> "$base 인터넷 연결을 확인해 주세요."
    }
}
