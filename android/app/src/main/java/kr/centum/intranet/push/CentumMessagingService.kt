package kr.centum.intranet.push

import android.net.Uri
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kr.centum.intranet.CentumApp

/**
 * FCM 수신. 서버는 "data" 메시지만 보낸다: {kind, title, body, route, tag}.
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
        val route = d["route"].orEmpty()
        if (route.startsWith("chat/")) {
            val key = Uri.decode(route.removePrefix("chat/"))
            val prefs = (application as CentumApp).graph.chatPrefs
            if (key == prefs.openChat) return
            if (key.startsWith("#") && key.substring(1) in prefs.muted.value) return
        }
        Notifications.show(
            this,
            kind,
            title = d["title"] ?: kind.title,
            body = d["body"].orEmpty().ifBlank { "새 ${kind.title} 알림" },
            route = d["route"],
            tag = d["tag"],
        )
    }
}
