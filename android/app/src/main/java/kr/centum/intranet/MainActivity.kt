package kr.centum.intranet

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateOf
import androidx.fragment.app.FragmentActivity
import kr.centum.intranet.push.Notifications
import kr.centum.intranet.ui.AppRoot
import kr.centum.intranet.ui.theme.CentumTheme

/** FragmentActivity: 다음 단계의 지문·얼굴 잠금(BiometricPrompt)에 필요 */
class MainActivity : FragmentActivity() {

    private val route = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 의뢰인 자료가 화면에 나오므로 캡처·녹화·최근 앱 미리보기를 막는다
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        enableEdgeToEdge()
        route.value = intent?.getStringExtra(Notifications.EXTRA_ROUTE)
        setContent {
            CentumTheme { AppRoot(route.value) { route.value = null } }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(Notifications.EXTRA_ROUTE)?.let { route.value = it }
    }
}
