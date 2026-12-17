package kr.centum.intranet.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kr.centum.intranet.CentumApp
import kr.centum.intranet.core.auth.AuthState
import kr.centum.intranet.core.data.Doc
import kr.centum.intranet.core.data.long
import kr.centum.intranet.core.data.str
import kr.centum.intranet.push.ConsultReminders
import kr.centum.intranet.settings.ChatMode
import kr.centum.intranet.settings.NotifyPrefs
import kr.centum.intranet.settings.planReminders
import kr.centum.intranet.data.Consult
import kr.centum.intranet.data.Conversation
import kr.centum.intranet.data.Task

/** 설정 탭의 내 정보. rank: owner|chief|lawyer|staff (웹 RANK) */
data class StaffInfo(val name: String, val login: String, val dept: String?, val title: String?, val rank: String, val approvedAt: Long?) {
    val rankLabel get() = mapOf("owner" to "대표 개발자", "chief" to "대표 법무사", "lawyer" to "법무사", "staff" to "직원")[rank] ?: rank
}

/** 로그인 상태와, 로그인한 뒤 화면들이 함께 쓰는 자료(상담·업무·대화·직원 이름) */
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class OfficeViewModel(app: Application) : AndroidViewModel(app) {
    private val g = (app as CentumApp).graph

    val auth: StateFlow<AuthState> = g.auth.state.stateIn(viewModelScope, SharingStarted.Eagerly, AuthState.Loading)

    private val signedIn = auth.map { it is AuthState.SignedIn }

    private fun <T> whenSignedIn(empty: T, f: () -> kotlinx.coroutines.flow.Flow<T>): StateFlow<T> =
        signedIn.flatMapLatest { if (it) f() else flowOf(empty) }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), empty)

    private val staffDocs: StateFlow<List<Doc>> = whenSignedIn(emptyList()) { g.docs.watch("staff") }

    /** staff/<uid>.name — 웹은 명단에 없는 계정의 이름은 보여 주지 않는다 */
    val staffNames: StateFlow<Map<String, String>> = staffDocs.map { l -> l.associate { it.id to (it.str("name") ?: "직원") } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** 내 직원 정보 staff/<uid> {name, dept, title, role}. 고치는 것은 대표만(서버 규칙) → 앱은 보기만 */
    val myStaff: StateFlow<StaffInfo?> = combine(auth, staffDocs) { st, l ->
        val me = (st as? AuthState.SignedIn)?.me ?: return@combine null
        val d = l.firstOrNull { it.id == me.uid }
        StaffInfo(
            name = d?.str("name") ?: me.name,
            login = me.login,
            dept = d?.str("dept"),
            title = d?.str("title"),
            rank = if (me.isOwner) "owner" else d?.str("role") ?: "staff",
            approvedAt = d?.long("approvedAt"),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 내 알림 설정(이 기기) */
    val prefs: StateFlow<NotifyPrefs> = auth.flatMapLatest { st ->
        if (st is AuthState.SignedIn) g.prefs.watch(st.me.uid) else flowOf(NotifyPrefs())
    }.stateIn(viewModelScope, SharingStarted.Eagerly, NotifyPrefs())

    fun updatePrefs(f: (NotifyPrefs) -> NotifyPrefs) {
        val uid = (auth.value as? AuthState.SignedIn)?.me?.uid ?: return
        viewModelScope.launch { g.prefs.update(uid, f) }
    }

    val consults: StateFlow<List<Consult>> = whenSignedIn(emptyList()) { g.consults.watch() }
    val tasks: StateFlow<List<Task>> = whenSignedIn(emptyList()) { g.tasks.watch() }
    val conversations: StateFlow<List<Conversation>> = auth.flatMapLatest { st ->
        if (st is AuthState.SignedIn) g.messenger.watch(st.me.uid) { uid -> staffNames.value[uid] ?: "등록 해제된 직원" } else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        // 상담 예약·설정이 바뀌면 예약 알림을 다시 잡는다(앱이 켜져 있는 동안)
        viewModelScope.launch {
            combine(auth, consults, prefs) { st, list, p -> Triple(st, list, p) }
                .debounce(1_000)
                .collect { (st, list, p) ->
                    val app = getApplication<CentumApp>()
                    if (st is AuthState.SignedIn) {
                        if (list.isNotEmpty()) ConsultReminders.apply(app, planReminders(list, p, st.me.uid, System.currentTimeMillis()))
                    } else if (st is AuthState.SignedOut) ConsultReminders.clear(app)
                }
        }
        viewModelScope.launch {
            auth.collect { st ->
                if (st is AuthState.SignedIn) {
                    g.docs.startLive(g.scope)
                    g.pushTokens.register()
                    g.prefs.syncToServer(st.me.uid, g.prefs.current(st.me.uid))
                } else if (st is AuthState.SignedOut) {
                    g.docs.stopLive()
                }
            }
        }
    }

    /** 대화 하나의 알림을 따로 정한다. null이면 따로 정한 것을 지운다(종류별 기본값을 따름) */
    fun setChatMode(conv: String, mode: ChatMode?) = updatePrefs { p ->
        p.copy(chatOverride = if (mode == null) p.chatOverride - conv else p.chatOverride + (conv to mode))
    }

    fun myUid(): String? = (auth.value as? AuthState.SignedIn)?.me?.uid

    fun nameOf(uid: String?) = uid?.let { staffNames.value[it] } ?: "미지정"

    fun signOut() = viewModelScope.launch {
        ConsultReminders.clear(getApplication())
        g.pushTokens.unregister()
        g.auth.signOut()
    }
}
