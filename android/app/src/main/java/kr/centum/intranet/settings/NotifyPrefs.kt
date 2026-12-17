package kr.centum.intranet.settings

import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.serialization.Serializable
import kr.centum.intranet.data.Consult
import kr.centum.intranet.data.ConsultGroup
import kr.centum.intranet.push.AlertKind

/** 대화 종류. key의 첫 글자가 웹 메신저와 같다('@' 개인 대화, '!' 사건방, '#' 채널, '~' 톡방). */
@Serializable
enum class ConvType(val prefix: Char, val label: String, val mentionNote: String?) {
    DM('@', "개인 대화", null), // 1:1이라 모든 메시지가 나에게 온 것
    CASE('!', "사건방", "웹에서 @이름으로 부른 글"),
    CHANNEL('#', "채널", "글에 @내 이름이 들어간 경우"),
    ROOM('~', "톡방", null); // 암호화라 서버가 언급을 알 수 없고, 웹도 톡방 언급 표시가 없다

    /** "언급만" 설정을 고를 수 있는지 */
    val supportsMention get() = mentionNote != null

    companion object {
        fun of(key: String?): ConvType? = key?.firstOrNull()?.let { c -> entries.firstOrNull { it.prefix == c } }
    }
}

@Serializable
enum class ChatMode(val label: String) { ALL("모든 메시지"), MENTION("언급만"), OFF("끄기") }

@Serializable
enum class RemindScope(val label: String) { MINE("내가 담당한 상담"), ALL("모든 예약 상담") }

/** 상담 예약 알림을 몇 분 전에 줄지 고를 수 있는 값 */
val REMIND_CHOICES = listOf(10 to "10분 전", 30 to "30분 전", 60 to "1시간 전", 120 to "2시간 전", 1440 to "하루 전")

fun remindLabel(min: Int) = REMIND_CHOICES.firstOrNull { it.first == min }?.second ?: "${min}분 전"

/**
 * 직원 한 명의 알림 설정. 기기(DataStore)에 저장하고, 서버 notify_prefs.prefs에도 같은 JSON을 올려
 * 서버가 보내기 전에 거를 수 있게 한다. 서버가 못 거른 것도 앱이 받을 때 allows()로 한 번 더 거른다.
 */
@Serializable
data class NotifyPrefs(
    val enabled: Boolean = true,
    val newConsult: Boolean = true,
    val tasks: Boolean = true,
    val docket: Boolean = true,
    val client: Boolean = true,
    val remindMinutes: List<Int> = listOf(30, 10),
    val remindScope: RemindScope = RemindScope.MINE,
    val chatDefault: Map<ConvType, ChatMode> = DEFAULT_CHAT,
    /** 대화별 설정. key는 Conversation.key('@uid', '!사건 id' …). 없으면 종류별 기본값을 따른다. */
    val chatOverride: Map<String, ChatMode> = emptyMap(),
) {
    fun defaultFor(t: ConvType): ChatMode = fix(t, chatDefault[t] ?: DEFAULT_CHAT.getValue(t))

    fun modeFor(conv: String): ChatMode {
        val t = ConvType.of(conv) ?: return ChatMode.ALL
        return fix(t, chatOverride[conv] ?: defaultFor(t))
    }

    /** 알림 하나를 보여 줄지. mentioned: 서버가 이 글에서 나를 불렀다고 표시했는지 */
    fun allows(kind: AlertKind, conv: String? = null, mentioned: Boolean = false): Boolean {
        if (!enabled) return false
        return when (kind) {
            AlertKind.MESSAGE -> when (conv?.let(::modeFor) ?: ChatMode.ALL) {
                ChatMode.ALL -> true
                ChatMode.MENTION -> mentioned
                ChatMode.OFF -> false
            }
            AlertKind.CONSULT -> newConsult
            AlertKind.REMIND -> remindMinutes.isNotEmpty()
            AlertKind.TASK -> tasks
            AlertKind.DOCKET -> docket
            AlertKind.CLIENT -> client
        }
    }

    companion object {
        val DEFAULT_CHAT = mapOf(
            ConvType.DM to ChatMode.ALL,
            ConvType.CASE to ChatMode.MENTION,
            ConvType.CHANNEL to ChatMode.MENTION,
            ConvType.ROOM to ChatMode.ALL,
        )

        /** 언급을 알 수 없는 대화에 "언급만"이 저장돼 있으면 모든 메시지로 본다(알림을 조용히 잃지 않게) */
        private fun fix(t: ConvType, m: ChatMode) = if (m == ChatMode.MENTION && !t.supportsMention) ChatMode.ALL else m
    }
}

/** 상담 예약 알림 한 건 */
data class Reminder(
    val consultId: String,
    val minutesBefore: Int,
    val at: Long,
    val apptAt: Long,
    val name: String,
    val mode: String?,
) {
    val requestCode: Int get() = "$consultId:$minutesBefore".hashCode()
}

val OFFICE_ZONE: ZoneId = ZoneId.of("Asia/Seoul") // 웹은 사무소(한국) 시각으로 예약을 적는다

/** appt.date "YYYY-MM-DD" + appt.time "HH:mm"(웹 apptOf와 같은 형식) → 시각(ms). 형식이 다르면 null */
fun apptMillis(date: String?, time: String?): Long? {
    if (date == null || time == null) return null
    if (!Regex("""\d{4}-\d{2}-\d{2}""").matches(date) || !Regex("""\d{2}:\d{2}""").matches(time)) return null
    return runCatching { LocalDate.parse(date).atTime(LocalTime.parse(time)).atZone(OFFICE_ZONE).toInstant().toEpochMilli() }.getOrNull()
}

/**
 * 앞으로 울릴 상담 예약 알림을 정한다. 이미 지난 시각, 완료·보관된 상담, (내 담당만일 때) 남의 상담은 뺀다.
 * horizon: 이만큼 앞의 예약까지만 잡는다(예약이 바뀌면 다시 계산하므로 멀리 잡을 필요가 없다).
 */
fun planReminders(
    consults: List<Consult>,
    prefs: NotifyPrefs,
    me: String,
    now: Long,
    horizon: Long = 8 * 24 * 3600_000L,
): List<Reminder> {
    if (!prefs.enabled || prefs.remindMinutes.isEmpty()) return emptyList()
    return consults.asSequence()
        .filter { it.group == ConsultGroup.SCHED }
        .filter { prefs.remindScope == RemindScope.ALL || it.owner == me }
        .mapNotNull { c -> apptMillis(c.apptDate, c.apptTime)?.let { c to it } }
        .filter { (_, at) -> at > now && at - now <= horizon }
        .flatMap { (c, at) ->
            prefs.remindMinutes.distinct().map { m -> Reminder(c.id, m, at - m * 60_000L, at, c.name, c.apptMode) }
        }
        .filter { it.at > now }
        .sortedBy { it.at }
        .toList()
}
