package kr.centum.intranet.ui.messenger

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId

// ── 찾기(웹 fNorm·fFind): 띄어쓰기는 무시하고, 초성(ㅎㄱㄷ)으로도 찾는다 ──

private const val CHO = "ㄱㄲㄴㄷㄸㄹㅁㅂㅃㅅㅆㅇㅈㅉㅊㅋㅌㅍㅎ"
private val choOnly = Regex("^[ㄱ-ㅎ]+$")
private val spaces = Regex("\\s+")

private fun choOf(c: Char): Char { val v = c.code - 0xAC00; return if (v in 0 until 11172) CHO[v / 588] else c }

fun fNorm(q: String) = q.replace(spaces, "").lowercase()

/** 글에서 찾은 자리들(끝은 포함하지 않음). 없으면 빈 목록 */
fun fFind(text: String?, q0: String): List<IntRange> {
    val q = fNorm(q0); if (q.isEmpty() || text.isNullOrEmpty()) return emptyList()
    val cho = choOnly.matches(q)
    val map = ArrayList<Int>(text.length); val sb = StringBuilder(text.length)
    text.forEachIndexed { i, ch -> if (!ch.isWhitespace()) { map += i; sb.append(if (cho) choOf(ch) else ch.lowercaseChar()) } }
    val s = sb.toString(); val out = ArrayList<IntRange>(); var from = 0
    while (true) {
        val k = s.indexOf(q, from); if (k < 0) break
        out += map[k] until map[k + q.length - 1] + 1
        from = k + q.length
    }
    return out
}

// ── 메시지 글: 누를 수 있는 주소·전화번호, 업무방의 @이름, 찾은 글자 칠하기 ──

private val URL = Regex("""(?i)\b(https?://[^\s<>"']+|www\.[^\s<>"']+)""")
private val TEL = Regex("""(?<![\d-])(0\d{1,2}-\d{3,4}-\d{4}|01\d{8,9})(?![\d-])""")
private val MENTION = Regex("@([^\\s@]{1,20})")

fun richText(t: String, link: Color, mentionNames: List<String>, query: String, hit: Color): AnnotatedString = buildAnnotatedString {
    append(t)
    val style = TextLinkStyles(SpanStyle(color = link, textDecoration = TextDecoration.Underline))
    val taken = ArrayList<IntRange>()
    URL.findAll(t).forEach { m ->
        val u = m.value.trimEnd('.', ',', ')', ']', '!', '?', '。', '」', '』')
        if (u.length < 5) return@forEach
        val r = m.range.first until m.range.first + u.length
        addLink(LinkAnnotation.Url(if (u.startsWith("www.", true)) "https://$u" else u, style), r.first, r.last + 1)
        taken += r
    }
    TEL.findAll(t).forEach { m ->
        if (taken.any { it.first <= m.range.last && m.range.first <= it.last }) return@forEach
        addLink(LinkAnnotation.Url("tel:" + m.value.replace("-", ""), style), m.range.first, m.range.last + 1)
    }
    if (mentionNames.isNotEmpty()) MENTION.findAll(t).forEach { m ->
        val nm = mentionNames.firstOrNull { m.groupValues[1].startsWith(it) } ?: return@forEach
        addStyle(SpanStyle(color = link, fontWeight = FontWeight.Bold), m.range.first, m.range.first + 1 + nm.length)
    }
    if (query.isNotBlank()) fFind(t, query).forEach { r -> addStyle(SpanStyle(background = hit), r.first, r.last + 1) }
}

/** 업무방 입력창에서 커서 앞의 「@이름」 조각(웹 menCheck). 없으면 null */
fun mentionAt(text: String, cursor: Int): Pair<Int, String>? {
    val head = text.substring(0, cursor.coerceIn(0, text.length))
    val m = Regex("(^|\\s)@([^\\s@]{0,10})$").find(head) ?: return null
    val tok = m.groupValues[2]
    return (cursor - tok.length - 1) to tok
}

// ── 예약 시각(웹 schedPicks·offHours·nextWorkday9) ──

private val zone = ZoneId.systemDefault()
private fun ms(t: LocalDateTime) = t.atZone(zone).toInstant().toEpochMilli()
private fun weekend(t: LocalDateTime) = t.dayOfWeek == DayOfWeek.SATURDAY || t.dayOfWeek == DayOfWeek.SUNDAY

fun nextWorkday9(from: Long = System.currentTimeMillis()): Long {
    var d = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(from), zone).withHour(9).withMinute(0).withSecond(0).withNano(0)
    do { d = d.plusDays(1) } while (weekend(d))
    return ms(d)
}

fun offHours(now: Long = System.currentTimeMillis()): Boolean {
    val d = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(now), zone)
    return weekend(d) || d.hour < 9 || d.hour >= 18
}

fun schedPicks(now: Long = System.currentTimeMillis()): List<Pair<String, Long>> {
    val d = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(now), zone)
    val out = ArrayList<Pair<String, Long>>()
    val six = d.withHour(18).withMinute(0).withSecond(0).withNano(0)
    if (six.isAfter(d) && !weekend(d)) out += "오늘 오후 6시" to ms(six)
    val tm = d.plusDays(1).withHour(9).withMinute(0).withSecond(0).withNano(0)
    out += "내일 오전 9시" to ms(tm)
    val nw = nextWorkday9(now); if (nw != ms(tm)) out += "다음 근무일 오전 9시" to nw
    return out
}
