package kr.centum.intranet.data

import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.JsonObject
import kr.centum.intranet.core.data.Doc
import kr.centum.intranet.core.data.DocStore
import kr.centum.intranet.core.data.long
import kr.centum.intranet.core.data.obj
import kr.centum.intranet.core.data.str

/** 상담 접수함에서의 묶음. 웹 csGroup과 같은 순서로 판단한다. */
enum class ConsultGroup(val label: String) { NEW("새 상담"), SCHED("예약"), DONE("완료"), ARCH("보관") }

data class Consult(
    val id: String,
    val name: String,
    val phone: String,
    val message: String,
    val receivedAt: Long,
    val owner: String?,
    val apptDate: String?,
    val apptTime: String?,
    val apptMode: String?,
    val memo: String,
    val group: ConsultGroup,
    val late: Boolean,
    val sheet: JsonObject?,
)

/** 상담 기록지(sheet)의 채무·재산·소득 요약. 금액은 원 단위 정수. */
data class SheetSummary(val debt: Long, val assets: Long, val monthlyIncome: Long, val available: Long, val months: Long?) {
    companion object {
        private val DEBT = listOf("unsecured", "secured", "priorityDebt")
        private val ASSET = listOf("realestate", "deposit", "cash", "insurance", "car", "retirement", "otherAsset")

        fun of(s: JsonObject?): SheetSummary? {
            if (s == null) return null
            fun n(k: String) = s.long(k) ?: 0L
            val income = n("monthlyIncome")
            // 웹 shCalc: 가용소득 = 월소득 − 생계비 − 추가생계비 − 기타 공제
            return SheetSummary(DEBT.sumOf(::n), ASSET.sumOf(::n), income, income - n("living") - n("extraLiving") - n("otherDeduct"), s.long("months"))
        }
    }
}

/** consultations/<id> 읽기(웹 상담 접수함). 쓰기(담당 지정·완료 처리)는 웹과 같은 규칙인지 확인한 뒤 붙인다. */
class ConsultRepository(private val docs: DocStore) {

    fun watch(): Flow<List<Consult>> = docs.watch("consultations").map(::toConsults)

    /** 한 번 읽기(화면 없이 예약 알림을 다시 잡을 때) */
    suspend fun load(): List<Consult> = toConsults(docs.list("consultations"))

    private fun toConsults(list: List<Doc>): List<Consult> {
        val now = System.currentTimeMillis()
        val todayStart = LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        return list.map { it.toConsult(now, todayStart) }.sortedByDescending { it.receivedAt }
    }

    private fun Doc.toConsult(now: Long, todayStart: Long): Consult {
        val appt = obj("appt")
        val done = str("caseId") != null || str("status") == "done"
        val doneAt = long("doneAt") ?: 0L
        val group = when {
            long("delAt") != null -> ConsultGroup.ARCH
            done && doneAt in 1 until todayStart -> ConsultGroup.ARCH // 완료한 다음 날 0시가 지나면 보관
            done -> ConsultGroup.DONE
            str("owner") != null && appt?.str("date") != null -> ConsultGroup.SCHED // 웹은 담당이 직원 명단에 있는지도 본다
            else -> ConsultGroup.NEW
        }
        val at = long("at") ?: 0L
        return Consult(
            id = id,
            name = str("name") ?: "(이름 없음)",
            phone = str("phone") ?: "",
            message = str("message") ?: "",
            receivedAt = at,
            owner = str("owner"),
            apptDate = appt?.str("date"),
            apptTime = appt?.str("time"),
            apptMode = appt?.str("mode"),
            memo = str("memo") ?: "",
            group = group,
            late = group == ConsultGroup.NEW && at > 0 && now - at > 24 * 3600_000L, // 웹 csLateNew
            sheet = obj("sheet"),
        )
    }
}
