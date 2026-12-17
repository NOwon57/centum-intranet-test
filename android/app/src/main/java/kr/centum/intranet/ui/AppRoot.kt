package kr.centum.intranet.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.HeadsetMic
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.ui.unit.sp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kr.centum.intranet.data.ConsultGroup
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kr.centum.intranet.core.auth.AuthState
import kr.centum.intranet.core.auth.Me
import kr.centum.intranet.ui.consult.ConsultDetailScreen
import kr.centum.intranet.ui.consult.ConsultListScreen
import kr.centum.intranet.ui.home.HomeScreen
import kr.centum.intranet.ui.home.TaskListScreen
import kr.centum.intranet.ui.login.LoginScreen
import kr.centum.intranet.ui.messenger.ChatListScreen
import kr.centum.intranet.ui.settings.ChatAlertsScreen
import kr.centum.intranet.ui.settings.SettingsScreen
import kr.centum.intranet.ui.messenger.ChatScreen
import kr.centum.intranet.ui.theme.Centum

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val TABS = listOf(
    Tab("home", "홈", Icons.Outlined.Home),
    Tab("consult", "상담", Icons.Outlined.HeadsetMic),
    Tab("chat", "메신저", Icons.Outlined.Forum),
    Tab("tasks", "업무", Icons.Outlined.Checklist),
    Tab("settings", "설정", Icons.Outlined.Settings),
)

/** 로그인 상태에 따라 화면을 고른다. pendingRoute: 알림을 눌러 들어왔을 때 열 화면 */
@Composable
fun AppRoot(pendingRoute: String?, onRouteHandled: () -> Unit) {
    val vm: OfficeViewModel = viewModel()
    val st by vm.auth.collectAsStateWithLifecycle()
    when (val s = st) {
        AuthState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        AuthState.SignedOut -> LoginScreen()
        is AuthState.Pending -> Column(Modifier.fillMaxSize().padding(28.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
            Text("대표 승인을 기다리는 중입니다", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Centum.Ink)
            Text("인트라넷(웹)에서 가입 신청이 승인되면 바로 쓸 수 있습니다.", fontSize = 15.sp, color = Centum.Muted)
            Button(
                onClick = { vm.signOut() }, shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Centum.Navy, contentColor = Centum.Paper),
            ) { Text("로그아웃") }
        }
        is AuthState.SignedIn -> Main(vm, s.me, pendingRoute, onRouteHandled)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Main(vm: OfficeViewModel, me: Me, pendingRoute: String?, onRouteHandled: () -> Unit) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route

    // Android 13부터는 알림 권한을 따로 받아야 한다
    val askNotify = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) { if (Build.VERSION.SDK_INT >= 33) askNotify.launch(Manifest.permission.POST_NOTIFICATIONS) }

    LaunchedEffect(pendingRoute) {
        if (pendingRoute != null) { runCatching { nav.navigate(pendingRoute) }; onRouteHandled() }
    }

    fun goTab(r: String) = nav.navigate(r) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true; restoreState = true
    }

    // 화면마다 맨 위 줄을 스스로 그린다(시안: 홈은 사무소 표시, 탭은 큰 제목, 하위 화면은 뒤로 단추).
    // 대화 화면과 상담 상세는 아래 탭 없이 화면 전체를 쓴다.
    val noTabs = route == "chat/{key}" || route == "consult/{id}"

    // 아래 탭의 빨간 숫자(시안): 새 상담, 안 읽은 대화
    val consults by vm.consults.collectAsStateWithLifecycle()
    val chats by vm.chats.collectAsStateWithLifecycle()
    val badges = mapOf(
        "consult" to consults.count { it.group == ConsultGroup.NEW },
        "chat" to (chats?.unreadCount ?: 0),
    )

    Scaffold(
        containerColor = Centum.Paper,
        bottomBar = {
            if (!noTabs) Column {
                HorizontalDivider(color = Centum.Line)
                NavigationBar(containerColor = Centum.Paper, tonalElevation = 0.dp) {
                    TABS.forEach { t ->
                        val on = route == t.route || route?.startsWith(t.route + "/") == true
                        val n = badges[t.route] ?: 0
                        NavigationBarItem(
                            selected = on, onClick = { goTab(t.route) },
                            icon = {
                                BadgedBox(badge = { if (n > 0) Badge(containerColor = Centum.Danger, contentColor = Centum.Paper) { Text(if (n > 99) "99+" else "$n") } }) {
                                    Icon(t.icon, null)
                                }
                            },
                            label = { Text(t.label, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Centum.Navy, selectedTextColor = Centum.Navy, indicatorColor = Centum.NavySoft,
                                unselectedIconColor = Centum.Muted, unselectedTextColor = Centum.Muted,
                            ),
                            modifier = Modifier.semantics { if (n > 0) contentDescription = "${t.label}, ${n}건" },
                        )
                    }
                }
            }
        },
    ) { pad ->
        NavHost(nav, startDestination = "home", modifier = Modifier.padding(pad).consumeWindowInsets(pad)) {
            val signOut = { vm.signOut(); Unit }
            composable("home") { HomeScreen(vm, me, signOut, go = { goTab(it) }, open = { nav.navigate(it) }) }
            composable("consult") { ConsultListScreen(vm, me, signOut) { id -> nav.navigate("consult/$id") } }
            composable("consult/{id}") { e -> ConsultDetailScreen(vm, me, e.arguments?.getString("id").orEmpty()) { nav.popBackStack() } }
            composable("chat") { ChatListScreen(vm, onSignOut = signOut) { ref -> nav.navigate(ref.route) } }
            composable("chat/{key}") { e -> ChatScreen(vm, me, e.arguments?.getString("key").orEmpty()) { nav.popBackStack() } }
            composable("tasks") { TaskListScreen(vm, me, signOut) }
            composable("settings") { SettingsScreen(vm, signOut) { nav.navigate("settings/chats") } }
            composable("settings/chats") { ChatAlertsScreen(vm) { nav.popBackStack() } }
        }
    }
}
