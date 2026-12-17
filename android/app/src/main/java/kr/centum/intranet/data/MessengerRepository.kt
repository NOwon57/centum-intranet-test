package kr.centum.intranet.data

import java.text.Collator
import java.util.Locale
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonObject
import kr.centum.intranet.core.ChatPrefs
import kr.centum.intranet.core.data.Doc
import kr.centum.intranet.core.data.DocStore
import kr.centum.intranet.core.data.bool
import kr.centum.intranet.core.data.long
import kr.centum.intranet.core.data.obj
import kr.centum.intranet.core.data.str

/** 목록 한 줄 */
data class Conversation(
    val ref: ChatRef,
    val title: String,
    val preview: String,
    val lastAt: Long, // 0 = 아직 대화 없음
    val unread: Boolean,
    val peer: String? = null, // 개인 대화 상대(얼굴 사진)
    val muted: Boolean = false, // 알림 끈 채널
) {
    val key: String get() = ref.key
}

/** 메신저 목록(웹 renderChans의 칸 순서): 채널, 업무방, 톡방, 개인 대화 */
data class ChatLists(
    val channels: List<Conversation>,
    val cases: List<Conversation>,
    val rooms: List<Conversation>,
    val people: List<Conversation>,
) {
    val unreadCount: Int get() = (channels + cases + rooms + people).count { it.unread }
}

/** 메신저 화면들이 함께 쓰는 자료. 로그인해 있는 동안 실시간으로 바뀐다. */
data class MessengerState(
    val me: String,
    val owner: Boolean, // 대표 권한(대표 개발자·대표 법무사): 채널 관리, '대표만' 채널에 글쓰기
    val staff: List<Staff>,
    val channels: List<ChannelInfo>, // 내가 볼 수 있는 채널
    val chanMsgs: Map<String, List<ChatMsg>>, // 채널 id → 글(오래된 것부터)
    val chanRead: Map<String, JsonObject>, // chanread/<채널>.read
    val caseSums: Map<String, Doc>, // caseroom/<업무 id> 요약
    val cases: Map<String, CaseInfo>,
    val rooms: List<RoomInfo>, // 내가 구성원인 톡방(나간 방 빼고)
    val roomt: Map<String, Doc>,
    val dmt: Map<String, Doc>,
    val perm: JsonObject?, // orgcfg/perm: 직급별 권한(대표가 바꾼 값). 없으면 기본값
    val photos: Map<String, String> = emptyMap(), // 직원 id → 얼굴 사진 파일 id(웹 pub/<uid>.ph.a)
) {
    val staffIds: Set<String> get() = staff.map { it.uid }.toSet()
    fun staffOf(uid: String) = staff.firstOrNull { it.uid == uid }
    fun room(id: String) = rooms.firstOrNull { it.id == id }
    fun channel(id: String) = channels.firstOrNull { it.id == id }

    /** 메신저의 이름: 명단에 없는 계정이 스스로 정한 이름은 보여 주지 않는다(웹 chatName) */
    fun chatName(uid: String) = staffOf(uid)?.name ?: "등록 해제된 직원"

    /** 웹 permOk('caseEdit'|'caseView', uid): 대표는 늘, 법무사·직원은 대표가 정한 값(기본 허용) */
    fun permOk(k: String, uid: String): Boolean {
        val r = staffOf(uid)?.role?.takeIf { it in setOf("owner", "chief", "lawyer", "staff") } ?: "staff"
        if (r == "owner" || r == "chief") return true
        return perm?.obj("r")?.obj(r)?.bool(k) ?: true // caseView·caseEdit의 기본값은 법무사·직원 모두 허용
    }

    /** 이 업무방에 글을 쓸 수 있는가(웹 canEditCase) */
    fun canEditCase(cid: String): Boolean {
        val c = cases[cid] ?: return false
        return owner || permOk("caseEdit", me) || c.related(me)
    }

    /** @로 부를 수 있는 직원인가(웹 crCanUid) */
    fun canMention(cid: String, uid: String): Boolean {
        val c = cases[cid] ?: return false
        return staffOf(uid) != null && (permOk("caseEdit", uid) || c.related(uid))
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class MessengerRepository(private val docs: DocStore, private val prefs: ChatPrefs) {

    private val ko = Collator.getInstance(Locale.KOREAN)

    private data class ChanPart(val channels: List<Doc>, val msgs: List<Doc>, val read: List<Doc>)
    private data class CasePart(val sums: List<Doc>, val cases: List<Doc>, val cfg: List<Doc>)
    private data class RoomPart(val byOwner: Map<String, List<Doc>>, val roomt: List<Doc>, val left: List<Doc>)

    fun watchState(me: String, staff: Flow<List<Staff>>): Flow<MessengerState> {
        val chan = combine(docs.watch("channels"), docs.watch("messages"), docs.watch("chanread"), ::ChanPart)
        val case = combine(docs.watch("caseroom"), docs.watch("cases"), docs.watch("orgcfg"), ::CasePart)
        // 톡방: 방장마다 「내가 구성원인 방」. 방장은 문서가 놓인 경로(pub/<방장>/rooms)로 정해지므로 문서 안의 값으로 속일 수 없다.
        val owners = staff.map { l -> (l.map { it.uid } + me).distinct().sorted() }.distinctUntilChanged()
        val byOwner: Flow<Map<String, List<Doc>>> = owners.flatMapLatest { ids ->
            if (ids.isEmpty()) flowOf(emptyMap())
            else combine(ids.map { uid -> docs.watch("pub/$uid/rooms").map { uid to it } }) { it.toMap() }
        }
        val room = combine(byOwner, docs.watch("roomt"), docs.watch("pub/$me/left"), ::RoomPart)
        // pub/<uid>: 공개키와 얼굴 사진(ph). 사진만 쓴다.
        val dm = combine(docs.watch("dmt"), docs.watch("pub")) { d, p -> d to p }
        return combine(staff, chan, case, room, dm) { roster, c, k, r, (dmt, pub) -> build(me, roster, c, k, r, dmt, pub) }
    }

    private val photoId = Regex("^[A-Za-z0-9_-]{6,80}$")

    private fun build(me: String, roster: List<Staff>, c: ChanPart, k: CasePart, r: RoomPart, dmt: List<Doc>, pub: List<Doc>): MessengerState {
        val ids = roster.map { it.uid }.toSet()
        val myRole = roster.firstOrNull { it.uid == me }?.role
        val owner = myRole == "owner" || myRole == "chief"
        val channels = ChannelInfo.list(c.channels, ids).filter { it.visibleTo(me, owner) }
        // 웹은 최근 300건만 받는다(그보다 오래된 것은 보낼 때 정리된다)
        val msgs = c.msgs.mapNotNull { d -> plainMsg(d)?.let { (d.str("ch") ?: "all") to it } }
            .sortedBy { it.second.at }.takeLast(300)
        val left = r.left.associateBy { it.id }
        val rooms = r.byOwner.flatMap { (uid, list) ->
            if (uid !in ids) emptyList() else list.map { RoomInfo.of(uid, it) }.filter { me in it.members && uid in it.members }
        }.filter { rm -> val l = left[rm.id]; l == null || (l.long("kv") ?: 0) < rm.joinedAt(me) } // 내가 나간 방은 방장이 뺄 때까지 숨긴다
        val nameToUid = roster.associate { it.name to it.uid }
        val st = MessengerState(
            me = me, owner = owner, staff = roster, channels = channels,
            chanMsgs = msgs.groupBy({ it.first }, { it.second }),
            chanRead = c.read.associate { it.id to (it.obj("read") ?: JsonObject(emptyMap())) },
            caseSums = k.sums.associateBy { it.id }, cases = k.cases.associate { it.id to CaseInfo.of(it, ids, nameToUid) },
            rooms = rooms, roomt = r.roomt.associateBy { it.id }, dmt = dmt.associateBy { it.id },
            perm = k.cfg.firstOrNull { it.id == "perm" }?.data,
            photos = pub.mapNotNull { d -> d.obj("ph")?.str("a")?.takeIf { d.id in ids && photoId.matches(it) }?.let { d.id to it } }.toMap(),
        )
        // 볼 수 있는 업무만 남긴다(웹 canViewCase)
        return st.copy(cases = st.cases.filterValues { c -> owner || st.permOk("caseView", me) || c.related(me) })
    }

    // ── 목록 ──

    private fun remoteRead(read: JsonObject?, me: String): Long =
        (read?.long(me) ?: 0L).coerceAtMost(System.currentTimeMillis() + SKEW)

    /** 이 기기의 읽음 위치와 서버에 적힌 내 읽음 위치 중 늦은 쪽 */
    private fun readAt(key: String, read: JsonObject?, me: String): Long =
        maxOf((prefs.readAt(key) ?: 0L).coerceAtMost(System.currentTimeMillis() + SKEW), remoteRead(read, me))

    /** 받은 글 중 마지막 시각(웹 lastAt(list, others)) */
    private fun lastAt(list: List<ChatMsg>, me: String?, others: Boolean): Long {
        val lim = System.currentTimeMillis() + SKEW
        return list.filter { (!others || it.uid != me) && it.at <= lim }.maxOfOrNull { it.at } ?: 0L
    }

    /**
     * read: 이 기기의 읽음 위치. 값은 prefs에서 직접 읽고, 인자는 그것이 바뀔 때 다시 계산하게 하려고 받는다.
     * muted: 알림 끈 채널(웹 chMute): 새 글 표시를 하지 않는다.
     */
    @Suppress("UNUSED_PARAMETER")
    fun lists(s: MessengerState, read: Map<String, Long>, muted: Set<String> = emptySet()): ChatLists {
        val me = s.me

        val channels = s.channels.map { ch ->
            val list = s.chanMsgs[ch.id].orEmpty().filter { !it.scheduled() }
            val key = "ch:" + ch.id
            // 이 기기에서 처음이면 지금까지의 글은 읽은 것으로 친다(웹 onChanMsgs)
            if (prefs.readAt(key) == null) prefs.markRead(key, maxOf(lastAt(list, me, false), 1L))
            val last = list.lastOrNull()
            val mute = ch.id in muted
            Conversation(
                ChatRef(ChatKind.CHANNEL, ch.id), (if (ch.icon.isNotEmpty()) ch.icon + " " else "# ") + ch.name,
                last?.let { m -> (if (m.uid.isNotEmpty() && !m.sys) s.chatName(m.uid) + ": " else "") + if (m.gone) "보내기 취소한 메시지" else m.snip() }
                    ?: ch.desc.ifEmpty { if (ch.members == null) "직원 모두가 보는 채널" else "구성원 ${ch.members.size}명" },
                last?.at ?: 0L,
                !mute && lastAt(list, me, true) > readAt(key, s.chanRead[ch.id], me),
                muted = mute,
            )
        }

        // 웹 업무방 목록의 기본(「참여」): 대화가 있고, 내가 글을 쓸 수 있고, 참여 중인 업무방
        val cases = s.caseSums.values.filter { lastOf(it) > 0 && s.cases.containsKey(it.id) && s.canEditCase(it.id) && casePart(s.cases[it.id], it, me) }.map { sum ->
            val c = s.cases[sum.id]!!
            val la = lastOf(sum); val from = sum.str("lastFrom")
            Conversation(
                ChatRef(ChatKind.CASE, sum.id), c.title.ifBlank { "(제목 없음)" },
                (if (from != null && from != me) s.chatName(from) + ": " else "") + (sum.str("last") ?: ""),
                la, from != null && from != me && la > readAt("cr:" + sum.id, sum.obj("read"), me),
            )
        }.sortedWith(compareByDescending<Conversation> { it.unread }.thenByDescending { it.lastAt })

        val rooms = s.rooms.map { rm ->
            val t = s.roomt[rm.id]; val la = lastOf(t); val from = t?.str("lastFrom")
            Conversation(
                ChatRef(ChatKind.ROOM, rm.id), rm.name.ifBlank { "(이름 없음)" },
                "${rm.members.size}명 · " + rm.members.filter { it != me }.joinToString(", ") { s.chatName(it) },
                if (la > 0) la else rm.createdAt,
                from != null && from.isNotEmpty() && from != me && la > readAt("room:" + rm.id, t?.obj("read"), me),
            )
        }.sortedByDescending { it.lastAt }

        val people = s.staff.filter { it.uid != me }.map { st ->
            val pid = pairId(me, st.uid); val d = s.dmt[pid]
            val la = lastOf(d); val from = d?.str("lastFrom")
            val unread = d != null && from != null && from != me && la > readAt(pid, d.obj("read"), me)
            Conversation(ChatRef(ChatKind.DM, st.uid), st.name, st.title.ifBlank { st.rankLabel }, la, unread, peer = st.uid)
        }.sortedWith(
            compareByDescending<Conversation> { it.unread }
                .thenByDescending { it.lastAt }
                .thenComparator { a, b -> ko.compare(a.title, b.title) },
        )
        return ChatLists(channels, cases, rooms, people)
    }
}
