package kr.centum.intranet.settings

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.put

private val Context.notifyStore by preferencesDataStore(name = "notify_prefs")

/**
 * 알림 설정 저장. 직원마다 따로 둔다(한 기기를 다른 직원이 이어 쓸 수 있으므로).
 * 바꿀 때마다 서버 notify_prefs에도 올린다. 그 표가 아직 없으면(push_draft.sql 적용 전) 조용히 넘어간다.
 */
class PrefsStore(private val ctx: Context, private val client: SupabaseClient) {

    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun key(uid: String) = stringPreferencesKey("prefs.$uid")

    private fun decode(s: String?): NotifyPrefs =
        s?.let { runCatching { json.decodeFromString(NotifyPrefs.serializer(), it) }.getOrNull() } ?: NotifyPrefs()

    fun watch(uid: String): Flow<NotifyPrefs> =
        ctx.notifyStore.data.map { decode(it[key(uid)]) }.distinctUntilChanged()

    suspend fun current(uid: String): NotifyPrefs = watch(uid).first()

    suspend fun update(uid: String, f: (NotifyPrefs) -> NotifyPrefs): NotifyPrefs {
        var out = NotifyPrefs()
        ctx.notifyStore.edit { p ->
            out = f(decode(p[key(uid)]))
            p[key(uid)] = json.encodeToString(NotifyPrefs.serializer(), out)
        }
        syncToServer(uid, out)
        return out
    }

    suspend fun syncToServer(uid: String, prefs: NotifyPrefs) {
        runCatching {
            client.from("notify_prefs").upsert(buildJsonObject {
                put("user_id", uid)
                put("prefs", json.encodeToJsonElement(NotifyPrefs.serializer(), prefs))
            })
        }
    }
}
