package kr.centum.intranet.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kr.centum.intranet.core.data.Doc
import kr.centum.intranet.core.data.DocStore
import kr.centum.intranet.core.data.bool
import kr.centum.intranet.core.data.long
import kr.centum.intranet.core.data.obj
import kr.centum.intranet.core.data.str

/** 업무 과제(tasks/<id>). status: new 받은 업무 · doing 진행 중 · review 확인 요청 · done 완료 */
data class Task(
    val id: String,
    val title: String,
    val status: String,
    val pri: String,
    val due: String,
    val by: String?,
    val cur: String?,
    val approver: String?,
    val kind: String,
    val members: Set<String>,
    val archived: Boolean,
    val updatedAt: Long,
    /** 완료 확인을 요청한 사람·때(웹 wsUp status:'review') */
    val reqBy: String? = null,
    val reqAt: Long = 0L,
) {
    /** 웹 wsMine: 함께 하는 업무면 구성원인지, 아니면 지금 맡은 사람인지 */
    fun isMine(uid: String) = if (kind == "group") uid in members else cur == uid

    /** 내 차례(웹 L6702) */
    fun myTurn(uid: String) = !archived && isMine(uid) && (status == "new" || status == "doing")

    /** 내가 승인할 업무 */
    fun toApprove(uid: String) = !archived && status == "review" && approver == uid

    val priLabel get() = when (pri) { "high" -> "긴급"; "low" -> "낮음"; else -> "보통" }
    val statusLabel get() = when (status) { "new" -> "받은 업무"; "doing" -> "진행 중"; "review" -> "확인 요청"; "done" -> "완료"; else -> status }
}

class TaskRepository(private val docs: DocStore) {
    fun watch(): Flow<List<Task>> = docs.watch("tasks").map { l -> l.map { it.toTask() }.filter { !it.archived && it.status != "done" } }

    private fun Doc.toTask(): Task {
        val mem = obj("mem")?.entries?.filter { (_, v) -> (v as? kotlinx.serialization.json.JsonObject)?.get("del") == null }?.map { it.key }?.toSet() ?: emptySet()
        return Task(
            id = id,
            title = str("title") ?: "(제목 없음)",
            status = str("status") ?: "new",
            pri = str("pri") ?: "mid",
            due = str("due") ?: "",
            by = str("by"),
            cur = str("cur"),
            approver = str("approver"),
            kind = str("kind") ?: "step",
            members = mem,
            archived = bool("archived") == true,
            updatedAt = long("updatedAt") ?: 0L,
            reqBy = str("reqBy"),
            reqAt = long("reqAt") ?: 0L,
        )
    }
}
