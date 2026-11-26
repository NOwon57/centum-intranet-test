package kr.centum.intranet.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kr.centum.intranet.CentumApp
import kr.centum.intranet.core.auth.AuthState
import kr.centum.intranet.core.data.str
import kr.centum.intranet.data.Consult
import kr.centum.intranet.data.Conversation
import kr.centum.intranet.data.Task

/** 로그인 상태와, 로그인한 뒤 화면들이 함께 쓰는 자료(상담·업무·대화·직원 이름) */
@OptIn(ExperimentalCoroutinesApi::class)
class OfficeViewModel(app: Application) : AndroidViewModel(app) {
    private val g = (app as CentumApp).graph

    val auth: StateFlow<AuthState> = g.auth.state.stateIn(viewModelScope, SharingStarted.Eagerly, AuthState.Loading)

    private val signedIn = auth.map { it is AuthState.SignedIn }

    private fun <T> whenSignedIn(empty: T, f: () -> kotlinx.coroutines.flow.Flow<T>): StateFlow<T> =
        signedIn.flatMapLatest { if (it) f() else flowOf(empty) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), empty)

    /** staff/<uid>.name — 웹은 명단에 없는 계정의 이름은 보여 주지 않는다 */
    val staffNames: StateFlow<Map<String, String>> = whenSignedIn(emptyMap()) {
        g.docs.watch("staff").map { l -> l.associate { it.id to (it.str("name") ?: "직원") } }
    }

    val consults: StateFlow<List<Consult>> = whenSignedIn(emptyList()) { g.consults.watch() }
    val tasks: StateFlow<List<Task>> = whenSignedIn(emptyList()) { g.tasks.watch() }
    val conversations: StateFlow<List<Conversation>> = auth.flatMapLatest { st ->
        if (st is AuthState.SignedIn) g.messenger.watch(st.me.uid) { uid -> staffNames.value[uid] ?: "등록 해제된 직원" } else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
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

    fun nameOf(uid: String?) = uid?.let { staffNames.value[it] } ?: "미지정"

    fun signOut() = viewModelScope.launch {
        g.pushTokens.unregister()
        g.auth.signOut()
    }
}
