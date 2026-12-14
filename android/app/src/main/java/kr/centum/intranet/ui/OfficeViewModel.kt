package kr.centum.intranet.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kr.centum.intranet.CentumApp
import kr.centum.intranet.core.auth.AuthState
import kr.centum.intranet.data.ChatLists
import kr.centum.intranet.data.Consult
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

    /** null = 아직 불러오는 중 */
    val chats: StateFlow<ChatLists?> = auth.flatMapLatest { st ->
        if (st is AuthState.SignedIn) g.messenger.watch(st.me.uid, staff.filterNotNull()) else flowOf(null)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch { staff.collect { l -> names = l.orEmpty().associate { it.uid to it.name } } }
        viewModelScope.launch {
            auth.collect { st ->
                if (st is AuthState.SignedIn) {
                    g.docs.startLive(g.scope)
                    g.pushTokens.register()
                } else if (st is AuthState.SignedOut) {
                    g.docs.stopLive()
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
