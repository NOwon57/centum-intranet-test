package kr.centum.intranet.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kr.centum.intranet.CentumApp
import kr.centum.intranet.core.auth.AuthState
import kr.centum.intranet.data.ChatLists
import kr.centum.intranet.data.Consult
import kr.centum.intranet.data.MessengerState
import kr.centum.intranet.data.Staff
import kr.centum.intranet.data.Task

/** 로그인 상태와, 로그인한 뒤 화면들이 함께 쓰는 자료(상담·업무·대화·직원 이름) */
@OptIn(ExperimentalCoroutinesApi::class)
class OfficeViewModel(app: Application) : AndroidViewModel(app) {
    private val g = (app as CentumApp).graph

    val auth: StateFlow<AuthState> = g.auth.state.stateIn(viewModelScope, SharingStarted.Eagerly, AuthState.Loading)

    private val signedIn = auth.map { it is AuthState.SignedIn }

    private fun <T> whenSignedIn(empty: T, f: () -> kotlinx.coroutines.flow.Flow<T>): StateFlow<T> =
        signedIn.flatMapLatest { if (it) f() else flowOf(empty) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), empty)

    /**
     * 직원 명단(staff/<uid>). 로그인해 있는 동안 늘 받아 둔다: 상담 담당·업무·메신저가 모두 이름을 찾아 쓴다.
     * null = 아직 불러오는 중. 웹은 명단에 없는 계정의 이름은 보여 주지 않는다.
     */
    val staff: StateFlow<List<Staff>?> = auth.flatMapLatest { st ->
        if (st is AuthState.SignedIn) g.staff.watch() else flowOf(null)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Compose가 읽으면 이름이 바뀔 때 화면이 다시 그려지도록 상태로 둔다(nameOf가 읽음) */
    private var names by mutableStateOf<Map<String, String>>(emptyMap())

    val consults: StateFlow<List<Consult>> = whenSignedIn(emptyList()) { g.consults.watch() }
    val tasks: StateFlow<List<Task>> = whenSignedIn(emptyList()) { g.tasks.watch() }

    /** 메신저 자료(채널·업무방·톡방·개인 대화 요약). 로그인해 있는 동안 늘 받아 둔다. null = 아직 불러오는 중 */
    val messenger: StateFlow<MessengerState?> = auth.flatMapLatest { st ->
        if (st is AuthState.SignedIn) g.messenger.watchState(st.me.uid, staff.filterNotNull()) else flowOf(null)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** 대화 목록. 이 기기의 읽음 위치나 알림 끈 채널이 바뀌어도 다시 계산한다. null = 아직 불러오는 중 */
    val chats: StateFlow<ChatLists?> = combine(messenger, g.chatPrefs.read, g.chatPrefs.muted) { s, r, m -> s?.let { g.messenger.lists(it, r, m) } }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch { staff.collect { l -> names = l.orEmpty().associate { it.uid to it.name } } }
        viewModelScope.launch {
            auth.collect { st ->
                if (st is AuthState.SignedIn) {
                    g.docs.startLive(g.scope)
                    g.chatPrefs.useHidden(st.me.uid)
                    g.pushTokens.register()
                    launch { g.keys.ready(st.me.uid) } // 암호화 대화 키를 미리 준비한다(없으면 웹과 같은 방식으로 만든다)
                } else if (st is AuthState.SignedOut) {
                    g.docs.stopLive()
                    g.keys.clear()
                }
            }
        }
    }

    fun nameOf(uid: String?) = uid?.let { names[it] } ?: "미지정"

    fun signOut() = viewModelScope.launch {
        g.pushTokens.unregister()
        g.auth.signOut()
    }
}
