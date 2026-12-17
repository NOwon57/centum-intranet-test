package kr.centum.intranet.data

import java.util.concurrent.ConcurrentHashMap
import javax.crypto.SecretKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kr.centum.intranet.core.ChatPrefs
import kr.centum.intranet.core.crypto.ChatKeys
import kr.centum.intranet.core.crypto.E2eCrypto
import kr.centum.intranet.core.data.Doc
import kr.centum.intranet.core.data.DocStore
import kr.centum.intranet.core.data.Ids
import kr.centum.intranet.core.data.bool
import kr.centum.intranet.core.data.long
import kr.centum.intranet.core.data.obj
import kr.centum.intranet.core.data.str

/** 암호화 대화를 연 결과. error가 있으면 이 기기에서 열 수 없다. dup: 같은 메시지를 복사해 올린 문서 수 */
data class SecureMsgs(val msgs: List<ChatMsg>, val dup: Int = 0, val error: String? = null)

/**
 * 대화 한 곳을 읽고 쓰는 곳. 웹 index.html의 openSecure·sendDm·sendRoom·crSend·sendMsg·msgEditSave·msgUnsend·rxSet·pubRead·typPing과 같은 규칙이다.
 * 요약 문서(dmt·roomt·caseroom)와 대화 문서는 직원 누구나 쓸 수 있으므로, 암호화 대화는 서명과 키가 맞는 것만 보여 준다.
 */
class ChatRepository(private val docs: DocStore, private val keys: ChatKeys, private val prefs: ChatPrefs) {

    class NoRoom : Exception("no_room")
    class NoWrite : Exception("no_write")

    private fun base(me: String, ref: ChatRef) = when (ref.kind) {
        ChatKind.DM -> "dmt/" + pairId(me, ref.id)
        ChatKind.ROOM -> "roomt/" + ref.id
        ChatKind.CASE -> "caseroom/" + ref.id
        ChatKind.CHANNEL -> "messages"
    }

    private fun msgPath(me: String, ref: ChatRef, id: String) =
        if (ref.kind == ChatKind.CHANNEL) "messages/$id" else base(me, ref) + "/m/" + id

    private fun cid(me: String, ref: ChatRef) = if (ref.kind == ChatKind.DM) pairId(me, ref.id) else ref.id
    private fun kindOf(ref: ChatRef) = if (ref.kind == ChatKind.DM) "dm" else "room"

    // ── 읽기 ──

    /** 업무방 글(평문). 웹은 최근 300건만 받는다. */
    fun watchCase(cid: String): Flow<List<ChatMsg>> =
        docs.watch("caseroom/$cid/m").map { l -> l.mapNotNull(::plainMsg).sortedBy { it.at }.takeLast(300) }

    // 풀어 둔 메시지(같은 암호문은 다시 풀지 않는다). null = 서명·암호문이 틀려 다시 해 볼 필요가 없음
    private val plainCache = ConcurrentHashMap<String, ChatMsg>()
    private val badCache = ConcurrentHashMap.newKeySet<String>()
    private val rxCache = ConcurrentHashMap<String, Pair<String, String>>()

    private fun msgKey(kind: String, cid: String, m: JsonObject) =
        listOf(kind, cid, m.str("from"), m.long("at"), m.long("kv") ?: 0, m.str("iv"), m.str("ct"), m.str("sg")).joinToString("|")

    /**
     * 개인 대화·톡방 열기. room: 톡방이면 지금 방 문서(구성원·키가 바뀌면 다시 풀어 본다), 개인 대화면 null.
     * 받아들이는 글: 개인 대화는 두 사람이 보낸 것, 톡방은 지금 구성원이 보낸 것 또는 빠진 사람이 빠지기 전에 보낸 것.
     */
    fun watchSecure(me: String, ref: ChatRef, room: Flow<RoomInfo?>): Flow<SecureMsgs> {
        val b = base(me, ref); val cid = cid(me, ref); val kind = kindOf(ref)
        return combine(docs.watch("$b/m"), docs.watch("$b/rx"), room) { ms, rxs, rm ->
            if (!keys.ready(me)) return@combine SecureMsgs(emptyList(), error = "이 기기에서는 암호화된 대화를 쓸 수 없습니다. 인터넷 연결을 확인해 주세요.")
            if (ref.kind == ChatKind.ROOM && rm == null) return@combine SecureMsgs(emptyList(), error = "이 톡방의 구성원이 아니거나 톡방이 삭제되었습니다.")
            fun allow(from: String, at: Long) = if (ref.kind == ChatKind.DM) from == me || from == ref.id else rm!!.allows(from, at)
            suspend fun keyOf(m: JsonObject): SecretKey =
                if (ref.kind == ChatKind.DM) keys.pairKey(me, ref.id) else keys.roomKey(me, rm!!.id, rm.owner, rm.keys, m.long("kv") ?: 0)

            val out = ArrayList<ChatMsg>(); val seen = HashSet<String>(); var dup = 0
            for (d in ms.sortedByDescending { it.long("at") ?: 0 }.take(200).reversed()) {
                val m = d.data; val from = m.str("from"); val at = m.long("at")
                if (m.bool("gone") == true && from != null && at != null && allow(from, at)) { // 보내기 취소한 자리
                    out += ChatMsg(d.id, from, at, "", gone = true); continue
                }
                var msg: ChatMsg? = null; var ck = ""
                if (E2eCrypto.looksValid(m, kind) && allow(from!!, at!!)) {
                    ck = msgKey(kind, cid, m)
                    msg = plainCache[ck]
                    if (msg == null && ck !in badCache) {
                        try {
                            val p = E2eCrypto.open(keyOf(m), keys.verifier(from), kind, cid, m)
                            msg = ChatMsg(
                                id = "", uid = from, at = at, text = p.text, file = FileRef.of(p.file), task = taskRef(p.task), re = Reply.of(p.reply), kv = m.long("kv"),
                            ).also { plainCache[ck] = it }
                        } catch (e: E2eCrypto.BadMessage) { badCache += ck } // 서명이나 암호문이 틀린 것은 다시 해 볼 필요가 없다
                        catch (_: Exception) {} // 키를 아직 못 구했다: 다음에 다시 해 본다
                    }
                }
                if (msg != null) {
                    if (!seen.add(ck)) { dup++; continue } // 똑같은 메시지를 복사해 다시 올린 것은 한 번만
                    out += msg.copy(id = d.id, ed = m.long("ed") ?: 0, sch = m.bool("sch") == true)
                } else {
                    out += ChatMsg(d.id, "", at ?: 0, "", bad = true) // 확인되지 않은 메시지: 적힌 보낸 사람 이름을 보여 주지 않는다
                }
            }
            // 공감: <대화>/rx 문서(보낸 사람이 암호화·서명). {메시지 id: {직원 id: (이모지, 시각)}}
            val rxMap = HashMap<String, HashMap<String, Pair<String, Long>>>()
            for (d in rxs) {
                val r = d.data; val from = r.str("from") ?: continue; val at = r.long("at") ?: continue
                if (!E2eCrypto.looksValid(r, kind) || !allow(from, at)) continue
                val ck = "rx|" + msgKey(kind, cid, r)
                val p = rxCache[ck] ?: if (ck in badCache) null else try {
                    val o = E2eCrypto.openRx(keyOf(r), keys.verifier(from), kind, cid, r)
                    val x = o.str("x"); val mid = o.str("m")
                    if (x != null && x in RX && mid != null) (x to mid).also { rxCache[ck] = it } else { badCache += ck; null }
                } catch (e: E2eCrypto.BadMessage) { badCache += ck; null } catch (_: Exception) { null }
                if (p == null) continue
                val mm = rxMap.getOrPut(p.second) { HashMap() }
                val old = mm[from]; if (old == null || old.second < at) mm[from] = p.first to at
            }
            SecureMsgs(out.map { m -> rxMap[m.id]?.let { mm -> m.copy(rx = mm.mapValues { it.value.first }) } ?: m }, dup)
        }.flowOn(Dispatchers.Default)
    }

    // ── 보내기 ──

    /** 웹 bodyOf */
    private fun bodyOf(text: String, file: FileRef?, task: String, re: Reply?) = buildJsonObject {
        put("t", text)
        if (file != null) put("f", file.toJson()) else put("f", JsonNull)
        if (task.isNotEmpty()) put("k", task)
        if (re != null) put("r", re.toJson())
    }

    private suspend fun seal(me: String, ref: ChatRef, room: RoomInfo?, body: JsonObject, at: Long, kv: Long?, rx: Boolean = false): JsonObject {
        val sign = keys.signKey(me)
        return if (ref.kind == ChatKind.DM) {
            E2eCrypto.seal(keys.pairKey(me, ref.id), sign, me, if (rx) "dmrx" else "dm", pairId(me, ref.id), body, at)
        } else {
            val r = room ?: throw NoRoom(); val v = kv ?: r.kv
            E2eCrypto.seal(keys.roomKey(me, r.id, r.owner, r.keys, v), sign, me, if (rx) "roomrx" else "room", r.id, body, at, v)
        }
    }

    /** 보내기 직전에 방 문서를 다시 읽는다: 방금 누가 빠졌다면 새 키로 보내야 하고, 내가 빠졌다면 보내지 않아야 한다 */
    private suspend fun freshRoom(me: String, rid: String): RoomInfo {
        val owner = rid.substringBefore(':'); val key = rid.substringAfter(':')
        val d = docs.get("pub/$owner/rooms/$key") ?: throw NoRoom()
        return RoomInfo.of(owner, d).takeIf { me in it.members } ?: throw NoRoom()
    }

    /** 오래된 대화 정리(웹과 같은 수): 가장 오래된 글 하나를 지운다. 파일은 지우지 않는다. */
    private suspend fun trim(parent: String, max: Int) {
        runCatching {
            val l = docs.list(parent); if (l.size < max) return
            l.minByOrNull { it.long("at") ?: 0 }?.let { docs.delete(it.path) }
        }
    }

    /** 예약 메시지 표시를 붙인다(웹 m.sch=true) */
    private fun JsonObject.scheduled(sch: Boolean) = if (sch) JsonObject(this + ("sch" to JsonPrimitive(true))) else this

    /**
     * 글 보내기. text·file 중 하나는 있어야 한다. mentions: 업무방에서 @로 부른 직원(웹 crMentions)과 그 사람이 이미 참여자인지.
     * id: 새 메시지 문서 id. 화면이 「보내는 중」으로 먼저 보여 준 글과 같은 id로 저장해, 도착하면 그 자리를 이어받는다.
     * schedAt: 예약 보내기(웹 schedSend). 그 시각이 되면 받는 사람에게 보인다. 개인 대화·톡방은 그때 보낸 쪽이 요약 시각을 올린다(due).
     */
    suspend fun send(
        me: String, ref: ChatRef, text: String, file: FileRef?, re: Reply?, mentions: Map<String, Boolean> = emptyMap(),
        id: String = Ids.genId(), schedAt: Long? = null,
    ) {
        val now = System.currentTimeMillis()
        val sch = schedAt != null && schedAt > now
        val at = if (sch) schedAt!! else now
        when (ref.kind) {
            ChatKind.DM -> {
                if (!keys.ready(me)) throw ChatKeys.NoKeys()
                val pid = pairId(me, ref.id); val m = seal(me, ref, null, bodyOf(text, file, "", re), at, null).scheduled(sch)
                docs.add("dmt/$pid/m", m, id)
                if (sch) return
                val ab = listOf(me, ref.id).sorted()
                runCatching { docs.touch("dmt/$pid", buildJsonObject { put("a", ab[0]); put("b", ab[1]); put("lastAt", now); put("lastFrom", me) }) }
                prefs.markRead(pid, now)
                trim("dmt/$pid/m", 200)
            }
            ChatKind.ROOM -> {
                if (!keys.ready(me)) throw ChatKeys.NoKeys()
                val r = freshRoom(me, ref.id); val m = seal(me, ref, r, bodyOf(text, file, "", re), at, r.kv).scheduled(sch)
                docs.add("roomt/${r.id}/m", m, id)
                if (sch) return
                runCatching { docs.touch("roomt/${r.id}", buildJsonObject { put("lastAt", now); put("lastFrom", me) }) }
                prefs.markRead("room:" + r.id, now)
                trim("roomt/${r.id}/m", 200)
            }
            ChatKind.CASE -> {
                val cid = ref.id
                val m = buildJsonObject {
                    put("uid", me); put("text", text); put("at", at)
                    if (file != null) put("file", file.toJson()) else put("file", JsonNull)
                    if (re != null) put("re", re.toJson())
                    if (sch) put("sch", true)
                }
                docs.add("caseroom/$cid/m", m, id)
                val last = (text.ifEmpty { file?.name ?: "" }).replace(Regex("\\s+"), " ").take(60)
                val sum = buildJsonObject {
                    put("lastAt", at); put("lastFrom", me); put("last", last)
                    putJsonObject("post") { put(me, now) }
                    if (mentions.isNotEmpty()) {
                        putJsonObject("men") { mentions.keys.forEach { put(it, now) } }
                        val join = mentions.filterValues { part -> !part }.keys
                        if (join.isNotEmpty()) putJsonObject("join") {
                            join.forEach { u -> putJsonObject(u) { put("on", true); put("at", now); put("by", me); put("why", "mention") } }
                        }
                    }
                }
                runCatching { docs.touch("caseroom/$cid", sum) }
                trim("caseroom/$cid/m", 300)
            }
            ChatKind.CHANNEL -> {
                val m = buildJsonObject {
                    put("ch", ref.id); put("text", text); put("uid", me); put("at", at)
                    if (file != null) put("file", file.toJson()) else put("file", JsonNull)
                    if (re != null) put("re", re.toJson())
                    if (sch) put("sch", true)
                }
                docs.add("messages", m, id)
                if (!sch) trim("messages", 300)
            }
        }
    }

    /** 예약 메시지 고치기·지금 보내기(웹 schedUpdate). at이 지금 이전이면 바로 보인다. */
    suspend fun schedUpdate(me: String, ref: ChatRef, room: RoomInfo?, m: ChatMsg, text: String, at: Long) {
        val path = msgPath(me, ref, m.id); val now = System.currentTimeMillis()
        if (ref.encrypted) {
            docs.set(path, seal(me, ref, room, bodyOf(text, m.file, m.task, m.re), at, m.kv).scheduled(at > now))
        } else {
            docs.merge(path, buildJsonObject { put("text", text); put("at", at); put("sch", at > now) })
        }
        if (at <= now) due(me, ref, at)
    }

    /** 예약 취소: 아직 받는 사람에게 보이지 않은 메시지라 문서를 지운다(웹과 같음) */
    suspend fun cancelScheduled(me: String, ref: ChatRef, m: ChatMsg) {
        if (m.uid != me || !m.scheduled()) throw NoWrite()
        docs.delete(msgPath(me, ref, m.id))
    }

    /**
     * 예약 시각이 지난 내 글: 개인 대화·톡방은 대화 요약의 시각을 올려 상대 목록에 새 글로 보이게 한다(웹 15초 점검).
     * 채널·업무방은 글 자체로 목록이 바뀌므로 할 일이 없다.
     */
    suspend fun due(me: String, ref: ChatRef, at: Long) {
        runCatching {
            when (ref.kind) {
                ChatKind.DM -> {
                    val pid = pairId(me, ref.id); val ab = listOf(me, ref.id).sorted()
                    docs.touch("dmt/$pid", buildJsonObject { put("a", ab[0]); put("b", ab[1]); put("lastAt", at); put("lastFrom", me) })
                }
                ChatKind.ROOM -> docs.touch("roomt/${ref.id}", buildJsonObject { put("lastAt", at); put("lastFrom", me) })
                else -> {}
            }
        }
    }

    /**
     * 메시지를 위에 고정하기(m = null이면 풀기). 업무방은 그 업무를 고칠 수 있는 사람(웹 crPin), 채널은 대표(웹 chanPin).
     * 채널 문서가 아직 없으면(기본 채널) 이름과 함께 만든다.
     */
    suspend fun pin(me: String, ref: ChatRef, m: ChatMsg?, channelName: String = "") {
        val pin = if (m == null) JsonNull else buildJsonObject { put("mid", m.id); put("text", m.snip().take(120)); put("by", me); put("at", System.currentTimeMillis()) }
        val patch = buildJsonObject { put("pin", pin) }
        when (ref.kind) {
            ChatKind.CASE -> docs.touch("caseroom/${ref.id}", patch)
            ChatKind.CHANNEL -> docs.touch("channels/${ref.id}", patch, buildJsonObject { put("name", channelName); put("pin", pin) })
            else -> throw NoWrite()
        }
    }

    /** 고치기(보낸 지 10분 안의 내 글). 암호화 대화는 같은 시각·키 버전으로 다시 봉하고 ed를 붙인다. */
    suspend fun edit(me: String, ref: ChatRef, room: RoomInfo?, m: ChatMsg, text: String) {
        if (!m.ownWindow(me)) throw NoWrite()
        val path = msgPath(me, ref, m.id)
        if (ref.encrypted) {
            val sealed = seal(me, ref, room, bodyOf(text, m.file, m.task, m.re), m.at, m.kv).toMutableMap()
            sealed["ed"] = JsonPrimitive(System.currentTimeMillis()); if (m.sch) sealed["sch"] = JsonPrimitive(true)
            docs.merge(path, JsonObject(sealed))
        } else {
            docs.merge(path, buildJsonObject { put("text", text); put("ed", System.currentTimeMillis()) })
        }
    }

    /** 보내기 취소(보낸 지 10분 안). 암호화 대화는 암호문·서명을 지우고 표식만 남긴다. */
    suspend fun unsend(me: String, ref: ChatRef, m: ChatMsg) {
        if (!m.ownWindow(me)) throw NoWrite()
        val path = msgPath(me, ref, m.id); val now = System.currentTimeMillis()
        if (ref.encrypted) docs.set(path, buildJsonObject { put("from", me); put("at", m.at); put("gone", true); put("goneAt", now) })
        else docs.merge(path, buildJsonObject {
            put("text", ""); put("file", JsonNull); put("task", JsonNull); put("re", JsonNull); put("rx", JsonNull); put("gone", true); put("goneAt", now)
        })
    }

    /** 공감: 같은 것을 다시 고르면 취소 */
    suspend fun react(me: String, ref: ChatRef, room: RoomInfo?, m: ChatMsg, emoji: String) {
        val next = if (m.rx[me] == emoji) "" else emoji
        if (!ref.encrypted) {
            docs.merge(msgPath(me, ref, m.id), buildJsonObject { putJsonObject("rx") { if (next.isEmpty()) put(me, JsonNull) else put(me, next) } })
            return
        }
        if (!keys.ready(me)) throw ChatKeys.NoKeys()
        val path = base(me, ref) + "/rx/" + m.id + "-" + me
        if (next.isEmpty()) docs.delete(path)
        else docs.set(path, seal(me, ref, room, buildJsonObject { put("x", next); put("m", m.id) }, System.currentTimeMillis(), room?.kv, rx = true))
    }

    // ── 읽음 표시 ──

    private val readSent = ConcurrentHashMap<String, Long>()

    /**
     * 내가 어디까지 봤는지 적는다(웹 seenUpTo·seenChan·crSeen·pubRead). 값이 늘어날 때만 쓴다.
     * 개인 대화·톡방은 요약 문서가 없으면 새로 만들지 않는다(대화가 만들 때 생긴다). 채널·업무방은 없으면 만든다.
     */
    suspend fun markSeen(me: String, ref: ChatRef, msgs: List<ChatMsg>, sum: Doc?, chanRead: JsonObject?) {
        val lim = System.currentTimeMillis() + SKEW
        val key = ref.readKey(me)
        when (ref.kind) {
            ChatKind.DM, ChatKind.ROOM -> {
                val good = msgs.lastOrNull { !it.bad && !it.gone }?.at ?: msgs.lastOrNull { !it.bad }?.at ?: 0L
                val at = minOf(maxOf(lastOf(sum), good), lim); if (at > 0) prefs.markRead(key, at)
                if (good <= 0 || sum == null) return
                val v = minOf(good, lim); val cur = sum.obj("read")?.long(me)
                if (cur != null && cur >= v && cur <= lim) return
                if ((readSent[key] ?: 0) >= v) return
                readSent[key] = v
                runCatching { docs.merge(sum.path, buildJsonObject { putJsonObject("read") { put(me, v) } }) }.onFailure { readSent.remove(key) }
            }
            ChatKind.CHANNEL, ChatKind.CASE -> {
                val at = msgs.filter { !it.sch || it.at <= System.currentTimeMillis() }.filter { it.at <= lim }.maxOfOrNull { it.at } ?: return
                prefs.markRead(key, at)
                val cur = if (ref.kind == ChatKind.CHANNEL) chanRead?.long(me) else sum?.obj("read")?.long(me)
                if (cur != null && cur >= at && cur <= lim) return
                if ((readSent[key] ?: 0) >= at) return
                readSent[key] = at
                val path = if (ref.kind == ChatKind.CHANNEL) "chanread/" + ref.id else "caseroom/" + ref.id
                runCatching { docs.touch(path, buildJsonObject { putJsonObject("read") { put(me, at) } }) }.onFailure { readSent.remove(key) }
            }
        }
    }

    // ── 입력 중 표시: typing/<대화> {직원 id: 마지막으로 친 시각}(2.5초에 한 번, 보내거나 지우면 0) ──

    fun watchTyping(me: String, ref: ChatRef): Flow<Map<String, Long>> {
        val k = ref.typingKey(me)
        return docs.watch("typing").map { l ->
            l.firstOrNull { it.id == k }?.data?.entries?.mapNotNull { (u, v) -> (v as? JsonPrimitive)?.content?.toLongOrNull()?.let { u to it } }?.toMap().orEmpty()
        }
    }

    suspend fun typing(me: String, ref: ChatRef, on: Boolean) {
        val path = "typing/" + ref.typingKey(me)
        runCatching {
            if (on) docs.touch(path, buildJsonObject { put(me, System.currentTimeMillis()) })
            else docs.merge(path, buildJsonObject { put(me, 0) })
        }
    }
}
