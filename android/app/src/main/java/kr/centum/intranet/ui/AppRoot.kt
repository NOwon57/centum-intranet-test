package kr.centum.intranet.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SupportAgent
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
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
import kr.centum.intranet.ui.theme.Centum

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val TABS = listOf(
    Tab("home", "홈", Icons.Outlined.Home),
    Tab("consult", "상담", Icons.Outlined.SupportAgent),
    Tab("chat", "메신저", Icons.Outlined.Forum),
    Tab("tasks", "업무", Icons.Outlined.TaskAlt),
    Tab("settings", "설정", Icons.Outlined.Settings),
)

/** 탭이 아닌 화면의 제목 */
private val TITLES = mapOf("consult/{id}" to "상담", "settings/chats" to "대화별 알림")

/** 로그인 상태에 따라 화면을 고른다. pendingRoute: 알림을 눌러 들어왔을 때 열 화면 */
@Composable
fun AppRoot(pendingRoute: String?, onRouteHandled: () -> Unit) {
    val vm: OfficeViewModel = viewModel()
    val st by vm.auth.collectAsStateWithLifecycle()
    when (val s = st) {
        AuthState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        AuthState.SignedOut -> LoginScreen()
        is AuthState.Pending -> Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)) {
            Text("대표 승인을 기다리는 중입니다", style = MaterialTheme.typography.titleLarge)
            Text("인트라넷(웹)에서 가입 신청이 승인되면 바로 쓸 수 있습니다.", color = Centum.Muted)
            Button(onClick = { vm.signOut() }) { Text("로그아웃") }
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(TITLES[route] ?: TABS.firstOrNull { it.route == route }?.label ?: "센텀 업무") },
                navigationIcon = {
                    if (route != null && TABS.none { it.route == route }) {
                        IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "뒤로") }
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar(containerColor = Centum.Paper) {
                TABS.forEach { t ->
                    NavigationBarItem(selected = route == t.route, onClick = { goTab(t.route) },
                        icon = { Icon(t.icon, null) }, label = { Text(t.label) })
                }
            }
        },
    ) { pad ->
        NavHost(nav, startDestination = "home", modifier = Modifier.padding(pad)) {
            composable("home") { HomeScreen(vm, me) { goTab(it) } }
            composable("consult") { ConsultListScreen(vm) { id -> nav.navigate("consult/$id") } }
            composable("consult/{id}") { e -> ConsultDetailScreen(vm, e.arguments?.getString("id").orEmpty()) }
            composable("chat") { ChatListScreen(vm) }
            composable("tasks") { TaskListScreen(vm, me) }
            composable("settings") { SettingsScreen(vm) { nav.navigate("settings/chats") } }
            composable("settings/chats") { ChatAlertsScreen(vm) }
        }
    }
}
