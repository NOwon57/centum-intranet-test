package kr.centum.intranet.core

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull

/**
 * 이 기기에만 두는 메신저 값(웹은 브라우저 저장소에 둔다).
 *  - 읽음 위치(웹 centum.dmread): 대화마다 마지막으로 본 메시지 시각. 값이 늘어날 때만 적는다.
 *  - 나에게서만 숨긴 메시지(웹 centum.chathide.<나>): 최근 500건까지만 둔다.
 *  - 알림 끈 채널(웹 centum.chmute.<나>).
 * 클라우드 백업에서는 빠진다(data_extraction_rules).
 */
class ChatPrefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("chat", Context.MODE_PRIVATE)

    private val _read = MutableStateFlow(load("read").mapValues { (_, v) -> (v as? JsonPrimitive)?.longOrNull ?: 0L })
    val read: StateFlow<Map<String, Long>> = _read

    private var hiddenFor = ""
    private val _hidden = MutableStateFlow<Set<String>>(emptySet())
    val hidden: StateFlow<Set<String>> = _hidden

    /** 알림을 끈 채널 id(웹 centum.chmute.<나>). 목록에 새 글 표시를 하지 않고, 휴대폰 알림도 띄우지 않는다. */
    private val _muted = MutableStateFlow<Set<String>>(emptySet())
    val muted: StateFlow<Set<String>> = _muted

    /** 지금 화면 앞에 열어 둔 대화(ChatRef.key). 보고 있는 대화의 알림은 띄우지 않는다(카카오톡처럼). */
    @Volatile var openChat: String? = null

    private fun load(name: String): JsonObject =
        runCatching { Json.parseToJsonElement(sp.getString(name, "{}") ?: "{}") as JsonObject }.getOrDefault(JsonObject(emptyMap()))

    fun readAt(key: String): Long? = _read.value[key]

    @Synchronized
    fun markRead(key: String, at: Long) {
        if ((_read.value[key] ?: 0) >= at) return
        val m = _read.value + (key to at)
        _read.value = m
        sp.edit().putString("read", JsonObject(m.mapValues { JsonPrimitive(it.value) }).toString()).apply()
    }

    /** 이 사람의 값(나에게서만 숨긴 메시지·알림 끈 채널)을 불러온다 */
    @Synchronized
    fun useHidden(me: String) {
        if (hiddenFor == me) return
        hiddenFor = me
        _hidden.value = load("hide.$me").keys
        _muted.value = load("mute.$me").keys
        sp.edit().putString("user", me).apply()
    }

    // 알림이 앱을 깨웠을 때(로그인 확인 전)도 알림 끈 채널을 알 수 있게, 마지막으로 쓴 사람의 값을 먼저 불러 둔다
    init { sp.getString("user", null)?.let(::useHidden) }

    @Synchronized
    fun toggleMute(me: String, chanId: String) {
        useHidden(me)
        val next = if (chanId in _muted.value) _muted.value - chanId else _muted.value + chanId
        _muted.value = next
        sp.edit().putString("mute.$me", JsonObject(next.associateWith { JsonPrimitive(1) }).toString()).apply()
    }

    @Synchronized
    fun hide(me: String, id: String) {
        useHidden(me)
        val keys = (_hidden.value + id).toList().takeLast(500)
        _hidden.value = keys.toSet()
        sp.edit().putString("hide.$me", JsonObject(keys.associateWith { JsonPrimitive(1) }).toString()).apply()
    }
}
