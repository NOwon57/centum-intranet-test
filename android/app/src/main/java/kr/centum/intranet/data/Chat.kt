package kr.centum.intranet.data

import android.net.Uri
import androidx.core.text.HtmlCompat
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kr.centum.intranet.core.data.Doc
import kr.centum.intranet.core.data.bool
import kr.centum.intranet.core.data.long
import kr.centum.intranet.core.data.obj
import kr.centum.intranet.core.data.str

/**
 * 메신저 공통(웹 index.html 메신저와 같은 규칙).
 *  채널 '#':  channels/<id> 설정, messages/<id> {ch, text, uid, at, file, task, re, rx{uid:이모지}, ed, gone, sch, sys}, 읽음 chanread/<id>.read
 *  업무방 '!': caseroom/<업무 id> 요약 {lastAt,lastFrom,last,read,post,join,men,pin} + caseroom/<id>/m/<id> (채널 글과 같은 모양, ch 대신 위치로 구분)
 *  개인 대화 '@': dmt/<정렬한 uid:uid> {a,b,lastAt,lastFrom,read} + /m 암호문 + /rx 암호화한 공감
 *  톡방 '~':  pub/<방장>/rooms/<id> 방 문서 + roomt/<방장:id> 요약 + /m 암호문 + /rx
 */
enum class ChatKind(val prefix: Char) { CHANNEL('#'), CASE('!'), DM('@'), ROOM('~') }

data class ChatRef(val kind: ChatKind, val id: String) {
    val key: String get() = kind.prefix + id
    val encrypted: Boolean get() = kind == ChatKind.DM || kind == ChatKind.ROOM

    /** 입력 중 표시 문서 이름(웹 typKey) */
    fun typingKey(me: String): String = when (kind) {
        ChatKind.DM -> "dm:" + pairId(me, id)
        ChatKind.ROOM -> "rm:$id"
        ChatKind.CASE -> "cr:$id"
        ChatKind.CHANNEL -> "ch:$id"
    }

    /** 이 기기에 적어 두는 읽음 위치의 이름(웹 openReadId) */
    fun readKey(me: String): String = when (kind) {
        ChatKind.DM -> pairId(me, id)
        ChatKind.ROOM -> "room:$id"
        ChatKind.CASE -> "cr:$id"
        ChatKind.CHANNEL -> "ch:$id"
    }

    /** 화면 경로에 넣을 값 */
    val route: String get() = "chat/" + Uri.encode(key)

    companion object {
        fun parse(key: String): ChatRef? {
            if (key.length < 2) return null
            val kind = ChatKind.entries.firstOrNull { it.prefix == key[0] } ?: return null
            return ChatRef(kind, key.substring(1))
        }
    }
}

fun pairId(a: String, b: String): String = listOf(a, b).sorted().joinToString(":")

const val SKEW = 300_000L
const val MSG_UNDO_MS = 10 * 60_000L

/** 웹 RX(공감 6가지)와 이름 */
val RX = listOf("❤️", "👍", "✅", "😂", "😮", "😢")
val RX_N = mapOf("❤️" to "하트", "👍" to "좋아요", "✅" to "확인", "😂" to "웃음", "😮" to "놀람", "😢" to "슬픔")

/** 보낼 수 있는 파일(웹 TYPES) */
val FILE_TYPES = mapOf(
    "pdf" to "application/pdf", "png" to "image/png", "jpg" to "image/jpeg", "jpeg" to "image/jpeg", "gif" to "image/gif",
    "webp" to "image/webp", "txt" to "text/plain", "csv" to "text/csv", "md" to "text/markdown", "json" to "application/json",
    "mp4" to "video/mp4", "webm" to "video/webm",
)
const val FILE_MAX = 20L * 1048576

private val ASSET = Regex("^[0-9a-f]{32}$")
private val UID = Regex("^[A-Za-z0-9_-]{1,64}$")

/** 메시지에 붙은 파일. 메시지에 적힌 값은 믿지 않는다: asset 모양이 맞을 때만 쓴다(웹 fileChip). */
data class FileRef(val name: String, val asset: String, val size: Long, val type: String) {
    val ok: Boolean get() = ASSET.matches(asset)

    fun toJson(): JsonObject = buildJsonObject { put("name", name); put("asset", asset); put("size", size); put("type", type) }

    companion object {
        fun of(o: JsonObject?): FileRef? {
            o ?: return null
            val asset = o.str("asset") ?: return null
            return FileRef(o.str("name") ?: "", asset, o.long("size") ?: 0, o.str("type") ?: "")
        }
    }
}

/** 답장 {i: 메시지 id, u: 보낸 사람, t: 미리보기}(웹 reOf) */
data class Reply(val i: String, val u: String, val t: String) {
    fun toJson(): JsonObject = buildJsonObject { put("i", i); put("u", u); put("t", t) }

    companion object {
        private val ID = Regex("^[A-Za-z0-9_-]{1,80}$")
        private val U = Regex("^[A-Za-z0-9_-]{0,64}$")
        fun of(o: JsonObject?): Reply? {
            o ?: return null
            val i = o.str("i") ?: return null; val u = o.str("u") ?: return null
            if (!ID.matches(i) || !U.matches(u)) return null
            return Reply(i, u, (o.str("t") ?: "").take(120))
        }
    }
}

data class ChatMsg(
    val id: String,
    val uid: String, // ''이면 안내(시스템) 글 또는 확인되지 않은 글
    val at: Long,
    val text: String,
    val file: FileRef? = null,
    val task: String = "",
    val re: Reply? = null,
    val rx: Map<String, String> = emptyMap(), // 직원 id → 이모지
    val ed: Long = 0,
    val gone: Boolean = false,
    val sch: Boolean = false,
    val sys: Boolean = false,
    val bad: Boolean = false,
    val kv: Long? = null,
) {
    /** 아직 때가 안 된 예약 메시지(웹 msgSched) */
    fun scheduled(now: Long = System.currentTimeMillis()) = sch && at > now

    /** 보낸 지 10분 안의 내 글(웹 msgOwnWin) */
    fun ownWindow(me: String, now: Long = System.currentTimeMillis()) = uid == me && !bad && !gone && now - at < MSG_UNDO_MS

    /** 미리보기 글(웹 snipOf) */
    fun snip(): String {
        var t = text.replace(Regex("\\s+"), " ").trim()
        if (t.isEmpty() && file != null && file.name.isNotEmpty()) t = "파일: " + file.name
        if (t.isEmpty() && task.isNotEmpty()) t = "업무 과제"
        return t.take(80)
    }
}

/** 웹 rtText: 글에 HTML이 섞여 있으면 글자만 남긴다 */
fun plainText(v: String?): String {
    if (v.isNullOrEmpty()) return ""
    if (!Regex("<[a-z][\\s\\S]*>", RegexOption.IGNORE_CASE).containsMatchIn(v)) return v
    return HtmlCompat.fromHtml(v, HtmlCompat.FROM_HTML_MODE_COMPACT).toString().replace(Regex("\n{2,}"), "\n").trim()
}

private val TASK = Regex("^[A-Za-z0-9_-]{1,40}$")
fun taskRef(v: String?) = v?.takeIf { TASK.matches(it) } ?: ""

/** 채널·업무방 글(평문) 한 건 */
fun plainMsg(d: Doc): ChatMsg? {
    val at = d.long("at") ?: return null
    val rx = d.obj("rx")?.entries?.mapNotNull { (u, v) ->
        val e = (v as? JsonPrimitive)?.contentOrNull
        if (UID.matches(u) && e != null && e in RX) u to e else null
    }?.toMap().orEmpty()
    return ChatMsg(
        id = d.id, uid = d.str("uid") ?: "", at = at, text = plainText(d.str("text")),
        file = FileRef.of(d.obj("file")), task = taskRef(d.str("task")), re = Reply.of(d.obj("re")), rx = rx,
        ed = d.long("ed") ?: 0, gone = d.bool("gone") == true, sch = d.bool("sch") == true, sys = d.bool("sys") == true,
    )
}

fun JsonObject.strList(key: String): List<String>? = (this[key] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }

/** 채널(웹 chanList). members가 null이면 직원 모두가 본다. */
data class ChannelInfo(
    val id: String,
    val name: String,
    val desc: String = "",
    val icon: String = "",
    val order: Int = 50,
    val members: List<String>? = null,
    val write: String = "all",
    val archived: Boolean = false,
    val pinMid: String? = null,
    val pinText: String = "",
    val builtin: Boolean = false,
) {
    fun visibleTo(me: String, owner: Boolean) = owner || members == null || me in members
    fun canWrite(owner: Boolean) = !archived && (write != "owner" || owner)

    companion object {
        /** 기본 채널은 문서가 없어도 보인다 */
        private val DEF = listOf(ChannelInfo("all", "전체", order = 0, builtin = true), ChannelInfo("notice", "공지", order = 1, write = "owner", builtin = true))
        private val GONE = setOf("reg", "lit")

        fun list(docs: List<Doc>, staff: Set<String>): List<ChannelInfo> {
            val map = LinkedHashMap<String, ChannelInfo>(); DEF.forEach { map[it.id] = it }
            val deleted = HashSet<String>()
            docs.forEach { d ->
                if (d.id in GONE) return@forEach
                val base = map[d.id] ?: ChannelInfo(d.id, "채널")
                if (d.bool("deleted") == true) { deleted += d.id; return@forEach }
                val pin = d.obj("pin")?.takeIf { it.str("mid") != null }
                map[d.id] = base.copy(
                    name = d.str("name")?.takeIf { it.isNotEmpty() }?.take(30) ?: base.name,
                    desc = d.str("desc")?.take(100) ?: "",
                    icon = d.str("icon")?.take(2) ?: "",
                    order = d.long("order")?.toInt() ?: base.order,
                    members = d.data.strList("members")?.filter { it in staff },
                    write = if (d.str("write") == "owner") "owner" else "all",
                    archived = d.bool("archived") == true,
                    pinMid = pin?.str("mid"), pinText = pin?.str("text") ?: "",
                )
            }
            return map.values.filter { it.id !in deleted }.sortedWith(compareBy<ChannelInfo> { it.order }.thenBy { it.name })
        }
    }
}

/** 톡방(웹 roomOf). id = <방장 uid>:<방 id> */
data class RoomInfo(
    val id: String,
    val key: String,
    val owner: String,
    val name: String,
    val members: List<String>,
    val kv: Long,
    val keys: JsonObject,
    val since: JsonObject,
    val gone: JsonObject,
    val createdAt: Long,
) {
    /** 그 사람이 (다시) 들어온 때의 키 버전(웹 joinedAt) */
    fun joinedAt(uid: String): Long = since.long(uid)?.takeIf { it >= 1 } ?: 1

    /** 지금 구성원이 보낸 것, 또는 빠진 사람이 빠지기 전에 보낸 것만 받아들인다 */
    fun allows(from: String, at: Long): Boolean {
        if (from in members) return true
        val g = gone.long(from) ?: return false
        return at < g
    }

    companion object {
        fun of(owner: String, d: Doc): RoomInfo {
            val m = d.data.strList("members").orEmpty().distinct()
            return RoomInfo(
                id = owner + ":" + d.id, key = d.id, owner = owner, name = (d.str("name") ?: "").take(60), members = m,
                kv = d.long("kv")?.takeIf { it >= 1 } ?: 1,
                keys = d.obj("keys") ?: JsonObject(emptyMap()), since = d.obj("since") ?: JsonObject(emptyMap()),
                gone = d.obj("gone") ?: JsonObject(emptyMap()), createdAt = d.long("createdAt") ?: 0,
            )
        }
    }
}

/** 업무방에 쓰는 의뢰인 업무 정보(웹 caseRelated·crPart의 재료) */
data class CaseInfo(val id: String, val title: String, val owners: List<String>, val stepOwners: Set<String>, val rel: Set<String>) {
    fun related(uid: String) = uid in owners || uid in stepOwners || uid in rel

    companion object {
        /** nameToUid: 예전에 담당자를 이름으로만 적은 업무(owner 글자)를 직원 id로 바꾸는 데 쓴다(웹 caseOwners) */
        fun of(d: Doc, staff: Set<String>, nameToUid: Map<String, String>): CaseInfo {
            val owners = d.data.strList("owners")?.filter { it in staff }
                ?: (d.str("owner") ?: "").split(Regex("[,·/\\s]+")).mapNotNull { nameToUid[it.trim()] }
            val steps = HashSet<String>()
            val s = d.data["steps16"]
            for (n in 1..16) {
                val o = when (s) { is JsonObject -> s[n.toString()]; is JsonArray -> s.getOrNull(n); else -> null } as? JsonObject
                o?.str("owner")?.takeIf { it in staff }?.let(steps::add)
            }
            val rel = d.obj("rel")?.entries?.filter { (_, v) -> v is JsonObject && v.bool("del") != true }?.map { it.key }?.toSet().orEmpty()
            return CaseInfo(d.id, d.str("title") ?: "", owners.distinct(), steps, rel)
        }
    }
}

/** 업무방 참여자인가(웹 crPart): 「참여 그만하기」를 눌렀으면 아니고, 관련된 사람·참여를 누른 사람·글을 쓴 사람이면 참여자 */
fun casePart(c: CaseInfo?, sum: Doc?, uid: String): Boolean {
    val j = sum?.obj("join")?.obj(uid)
    if (j?.bool("on") == false) return false
    return (c?.related(uid) == true) || j?.bool("on") == true || sum?.obj("post")?.long(uid) != null
}

/** 요약 문서의 lastAt. 5분 넘게 미래면 믿지 않는다(웹 lastOf) */
fun lastOf(d: Doc?): Long {
    val la = d?.long("lastAt") ?: 0L
    return if (la > System.currentTimeMillis() + SKEW) 0L else la
}
