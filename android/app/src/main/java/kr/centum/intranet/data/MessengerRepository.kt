package kr.centum.intranet.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kr.centum.intranet.core.data.Doc
import kr.centum.intranet.core.data.DocStore
import kr.centum.intranet.core.data.bool
import kr.centum.intranet.core.data.long
import kr.centum.intranet.core.data.obj
import kr.centum.intranet.core.data.str

/**
 * 대화 목록. 웹 메신저의 대화 종류와 저장 위치:
 *  - 채널 '#':   channels/<id> (이름), messages/<id> {ch, text, uid, at, file, task} — 평문
 *  - 사건방 '!': caseroom/<사건 id> {last, lastAt, lastFrom, men} 요약 + caseroom/<id>/m/<id> {uid, text, at, file} — 평문
 *  - 개인 대화 '@': dmt/<uidA:uidB> {lastAt, lastFrom, read{uid: ms}} + dmt/<pair>/m/<id> 암호문(E2eCrypto)
 *  - 톡방 '~':   pub/<방장>/rooms/<id> {name, members[], kv, keys} + roomt/<방장:id> 요약 + /m 암호문
 * 요약 문서는 직원 누구나 쓸 수 있으므로(웹 주석) lastAt이 5분 넘게 미래면 믿지 않는다.
 */
data class Conversation(
    val key: String, // '#채널' '!사건' '@상대 uid' '~방'
    val title: String,
    val preview: String,
    val lastAt: Long,
    val lastFrom: String?,
    val unread: Boolean,
)

class MessengerRepository(private val docs: DocStore) {

    private val skew = 300_000L

    private fun lastOf(d: Doc): Long {
        val la = d.long("lastAt") ?: 0L
        return if (la > System.currentTimeMillis() + skew) 0L else la
    }

    private fun readOf(d: Doc, me: String) = d.obj("read")?.long(me) ?: 0L

    /** 1차 목록: 개인 대화·사건방(요약 문서 기준). 채널·톡방은 다음 단계에서 붙인다. */
    fun watch(me: String, nameOf: (String) -> String): Flow<List<Conversation>> =
        combine(docs.watch("dmt"), docs.watch("caseroom"), docs.watch("cases")) { dms, crs, cases ->
            val caseTitle = cases.associate { it.id to (it.str("title") ?: it.str("client")) }
            val dm = dms.mapNotNull { d ->
                val pair = d.id.split(':'); if (me !in pair || pair.size != 2) return@mapNotNull null
                val peer = if (pair[0] == me) pair[1] else pair[0]
                val la = lastOf(d); val from = d.str("lastFrom")
                Conversation("@$peer", nameOf(peer), "암호화된 대화", la, from, from != null && from != me && la > readOf(d, me))
            }
            val cr = crs.map { d ->
                val la = lastOf(d); val from = d.str("lastFrom")
                Conversation("!${d.id}", caseTitle[d.id]?.takeIf { it.isNotBlank() } ?: "(제목 없는 사건)", d.str("last") ?: "", la, from, false) // 사건방 읽음 위치는 웹이 기기에 저장 → 앱도 따로 관리
            }
            (dm + cr).filter { it.lastAt > 0 }.sortedByDescending { it.lastAt }
        }
}
