package kr.centum.intranet.settings

import kotlinx.serialization.json.Json
import kr.centum.intranet.data.Consult
import kr.centum.intranet.data.ConsultGroup
import kr.centum.intranet.push.AlertKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotifyPrefsTest {

    @Test fun chatModes_defaultsAndOverrides() {
        val p = NotifyPrefs(chatOverride = mapOf("!case1" to ChatMode.ALL, "@bob" to ChatMode.OFF))
        // 사건방 기본값은 언급만
        assertFalse(p.allows(AlertKind.MESSAGE, "!case2", mentioned = false))
        assertTrue(p.allows(AlertKind.MESSAGE, "!case2", mentioned = true))
        // 대화별로 모든 메시지
        assertTrue(p.allows(AlertKind.MESSAGE, "!case1", mentioned = false))
        // 개인 대화 기본은 모두, 따로 끈 사람은 끔
        assertTrue(p.allows(AlertKind.MESSAGE, "@amy"))
        assertFalse(p.allows(AlertKind.MESSAGE, "@bob"))
    }

    @Test fun mentionOnly_fallsBackToAll_whereMentionsAreUnknown() {
        // 톡방·개인 대화에 "언급만"이 저장돼 있어도 알림을 조용히 잃지 않는다
        val p = NotifyPrefs(chatDefault = NotifyPrefs.DEFAULT_CHAT + (ConvType.ROOM to ChatMode.MENTION), chatOverride = mapOf("@amy" to ChatMode.MENTION))
        assertEquals(ChatMode.ALL, p.modeFor("~owner:r1"))
        assertEquals(ChatMode.ALL, p.modeFor("@amy"))
    }

    @Test fun masterSwitchAndKinds() {
        assertFalse(NotifyPrefs(enabled = false).allows(AlertKind.CONSULT))
        assertFalse(NotifyPrefs(enabled = false).allows(AlertKind.MESSAGE, "@amy"))
        assertFalse(NotifyPrefs(newConsult = false).allows(AlertKind.CONSULT))
        assertTrue(NotifyPrefs(newConsult = false).allows(AlertKind.TASK))
        assertFalse(NotifyPrefs(remindMinutes = emptyList()).allows(AlertKind.REMIND))
    }

    @Test fun jsonRoundTrip_andOldJsonStillReads() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val p = NotifyPrefs(remindMinutes = listOf(60, 10), chatOverride = mapOf("#notice" to ChatMode.OFF))
        val s = json.encodeToString(NotifyPrefs.serializer(), p)
        assertEquals(p, json.decodeFromString(NotifyPrefs.serializer(), s))
        // 칸이 빠진 예전 저장값·모르는 칸이 있어도 읽힌다
        assertEquals(NotifyPrefs(enabled = false), json.decodeFromString(NotifyPrefs.serializer(), """{"enabled":false,"later":1}"""))
    }

    private fun consult(id: String, owner: String?, date: String?, time: String?, group: ConsultGroup = ConsultGroup.SCHED) =
        Consult(id, "의뢰인$id", "", "", 0L, owner, date, time, "visit", "", group, false, null)

    @Test fun apptMillis_usesOfficeTime() {
        // 2026-12-18 14:00 KST = 05:00 UTC
        assertEquals(1797570000000L, apptMillis("2026-12-18", "14:00"))
        assertNull(apptMillis("2026-12-18", "2pm"))
        assertNull(apptMillis(null, "14:00"))
    }

    @Test fun planReminders_picksMineFutureAndOffsets() {
        val at = apptMillis("2026-12-18", "14:00")!!
        val now = at - 20 * 60_000L // 예약 20분 전
        val list = listOf(
            consult("a", "me", "2026-12-18", "14:00"),
            consult("b", "other", "2026-12-18", "14:00"),
            consult("c", "me", "2026-12-18", "14:00", ConsultGroup.DONE),
            consult("d", "me", "2026-12-30", "14:00"), // 8일 넘게 뒤
        )
        val p = NotifyPrefs(remindMinutes = listOf(30, 10))
        val r = planReminders(list, p, "me", now)
        // 30분 전은 이미 지났고 10분 전만 남는다
        assertEquals(listOf("a" to 10), r.map { it.consultId to it.minutesBefore })
        assertEquals(at - 10 * 60_000L, r.single().at)

        val all = planReminders(list, p.copy(remindScope = RemindScope.ALL), "me", now - 3600_000L)
        assertEquals(setOf("a" to 30, "a" to 10, "b" to 30, "b" to 10), all.map { it.consultId to it.minutesBefore }.toSet())

        assertTrue(planReminders(list, p.copy(enabled = false), "me", now).isEmpty())
    }
}
