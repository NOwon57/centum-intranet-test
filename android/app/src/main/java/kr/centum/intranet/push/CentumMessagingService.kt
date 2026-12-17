package kr.centum.intranet.push

import android.net.Uri
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import io.github.jan.supabase.auth.auth
import kr.centum.intranet.CentumApp

/**
 * FCM 수신. 서버는 "data" 메시지만 보낸다: {kind, title, body, route, tag, conv?, men?, resync?}.
 *  - conv: 메시지가 온 대화('@uid' '!사건' '#채널' '~방'), men: "1"이면 이 글이 나를 불렀음(서버가 판단)
 *  - 서버도 notify_prefs로 거르지만, 앱이 받을 때 기기 설정(NotifyPrefs.allows)으로 한 번 더 거른다.
 * 개인 대화·톡방은 서버가 내용을 모르므로 body가 비어 온다 → (다음 단계) 앱이 기기에서 풀어 미리보기를 채운다.
 */
class CentumMessagingService : FirebaseMessagingService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        val graph = (application as CentumApp).graph
        scope.launch { graph.pushTokens.register(token) }
    }

    override fun onMessageReceived(msg: RemoteMessage) {
        val d = msg.data
        val kind = AlertKind.of(d["kind"])
        // 대화 알림: 지금 보고 있는 대화이거나 알림을 끈 채널이면 띄우지 않는다
        val graph = (application as CentumApp).graph
        val route = d["route"].orEmpty()
        val conv = d["conv"] ?: if (route.startsWith("chat/")) Uri.decode(route.removePrefix("chat/")) else null
        if (conv != null) {
            val prefs = graph.chatPrefs
            if (conv == prefs.openChat) return
            if (conv.startsWith("#") && conv.substring(1) in prefs.muted.value) return
        }
        // FCM이 이 함수를 오래 기다려 주지 않으므로 설정 읽기는 짧게 끝낸다(기기에 저장된 값)
        val allowed = runBlocking {
            withTimeoutOrNull(3_000) { graph.supabase.auth.awaitInitialization() } // 앱이 꺼져 있다 켜진 경우 저장된 로그인부터 불러온다
            val uid = graph.supabase.auth.currentUserOrNull()?.id ?: return@runBlocking false // 로그아웃한 기기
            graph.prefs.current(uid).allows(kind, conv = conv, mentioned = d["men"] == "1")
        }
        if (!allowed) return
        Notifications.show(
            this,
            kind,
            title = d["title"] ?: kind.title,
            body = d["body"].orEmpty().ifBlank { "새 ${kind.title} 알림" },
            route = d["route"],
            tag = d["tag"],
        )
        // 상담 예약이 바뀌었다는 신호면 예약 알림을 다시 잡는다
        if (kind == AlertKind.CONSULT || d["resync"] == "1") ConsultReminders.syncNow(this)
    }
}
