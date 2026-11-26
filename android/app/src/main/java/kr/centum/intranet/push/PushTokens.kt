package kr.centum.intranet.push

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.rpc
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlin.coroutines.resume

/**
 * 이 기기의 FCM 토큰을 서버 push_tokens 표에 적는다(supabase/push_draft.sql의 push_register / push_unregister).
 * 서버에 그 함수가 아직 없으면 조용히 실패한다.
 * google-services.json이 없어 Firebase가 꺼져 있으면 아무것도 하지 않는다.
 */
class PushTokens(private val ctx: Context, private val client: SupabaseClient) {

    fun firebaseReady(): Boolean = FirebaseApp.getApps(ctx).isNotEmpty()

    suspend fun currentToken(): String? {
        if (!firebaseReady()) return null
        return suspendCancellableCoroutine { c ->
            FirebaseMessaging.getInstance().token
                .addOnSuccessListener { c.resume(it) }
                .addOnFailureListener { c.resume(null) }
        }
    }

    suspend fun register(token: String? = null) {
        if (client.auth.currentUserOrNull() == null) return
        val t = token ?: currentToken() ?: return
        runCatching { client.postgrest.rpc("push_register", buildJsonObject { put("p_token", t) }) }
    }

    /** 로그아웃 전에 부른다: 이 기기로 더는 알림이 오지 않게 */
    suspend fun unregister() {
        val t = currentToken() ?: return
        runCatching { client.postgrest.rpc("push_unregister", buildJsonObject { put("p_token", t) }) }
    }
}
