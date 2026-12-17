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
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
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
import kr.centum.intranet.data.ChatLists
import kr.centum.intranet.data.Consult
import kr.centum.intranet.data.MessengerState
import kr.centum.intranet.data.Staff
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

    /**
     * 직원 명단(staff/<uid>). 로그인해 있는 동안 늘 받아 둔다: 상담 담당·업무·메신저가 모두 이름을 찾아 쓴다.
     * null = 아직 불러오는 중. 웹은 명단에 없는 계정의 이름은 보여 주지 않는다.
     */
    val staff: StateFlow<List<Staff>?> = auth.flatMapLatest { st ->
        if (st is AuthState.SignedIn) g.staff.watch() else flowOf(null)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Compose가 읽으면 이름이 바뀔 때 화면이 다시 그려지도록 상태로 둔다(nameOf가 읽음) */
    private var names by mutableStateOf<Map<String, String>>(emptyMap())

    /** 내 직원 정보 staff/<uid> {name, dept, title, role, approvedAt}. 고치는 것은 대표만(서버 규칙) → 앱은 보기만 */
    val myStaff: StateFlow<StaffInfo?> = auth.flatMapLatest { st ->
        val me = (st as? AuthState.SignedIn)?.me ?: return@flatMapLatest flowOf(null)
        combine(g.docs.watch("staff"), staff) { docs, roster ->
            val d: Doc? = docs.firstOrNull { it.id == me.uid }
            StaffInfo(
                name = roster?.firstOrNull { it.uid == me.uid }?.name ?: d?.str("name") ?: me.name,
                login = me.login,
                dept = d?.str("dept"),
                title = d?.str("title"),
                rank = if (me.isOwner) "owner" else d?.str("role") ?: "staff",
                approvedAt = d?.long("approvedAt"),
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** 내 알림 설정(이 기기). 웹과 같이 쓰는 「알림 끈 채널」(chatPrefs.muted)은 채널 「끄기」로 보인다. */
    val prefs: StateFlow<NotifyPrefs> = auth.flatMapLatest { st ->
        if (st is AuthState.SignedIn) combine(g.prefs.watch(st.me.uid), g.chatPrefs.muted) { p, muted ->
            p.copy(chatOverride = muted.associate { "#$it" to ChatMode.OFF } + p.chatOverride.filterKeys { !it.startsWith("#") || it.substring(1) !in muted })
        } else flowOf(NotifyPrefs())
    }.stateIn(viewModelScope, SharingStarted.Eagerly, NotifyPrefs())

    fun updatePrefs(f: (NotifyPrefs) -> NotifyPrefs) {
        val uid = myUid() ?: return
        viewModelScope.launch { g.prefs.update(uid, f) }
    }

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
        viewModelScope.launch { staff.collect { l -> names = l.orEmpty().associate { it.uid to it.name } } }
        viewModelScope.launch {
            auth.collect { st ->
                if (st is AuthState.SignedIn) {
                    g.docs.startLive(g.scope)
                    g.chatPrefs.useHidden(st.me.uid)
                    g.pushTokens.register()
                    g.prefs.syncToServer(st.me.uid, g.prefs.current(st.me.uid))
                    launch { g.keys.ready(st.me.uid) } // 암호화 대화 키를 미리 준비한다(없으면 웹과 같은 방식으로 만든다)
                } else if (st is AuthState.SignedOut) {
                    g.docs.stopLive()
                    g.keys.clear()
                }
            }
        }
    }

    /**
     * 대화 하나의 알림을 따로 정한다. null이면 따로 정한 것을 지운다(종류별 기본값을 따름).
     * 채널의 「끄기」는 웹과 같은 「알림 끈 채널」(목록의 새 글 표시도 꺼짐)로도 적는다.
     */
    fun setChatMode(conv: String, mode: ChatMode?) {
        val uid = myUid() ?: return
        if (conv.startsWith("#")) {
            val id = conv.substring(1)
            if ((mode == ChatMode.OFF) != (id in g.chatPrefs.muted.value)) g.chatPrefs.toggleMute(uid, id)
        }
        updatePrefs { p -> p.copy(chatOverride = if (mode == null) p.chatOverride - conv else p.chatOverride + (conv to mode)) }
    }

    fun myUid(): String? = (auth.value as? AuthState.SignedIn)?.me?.uid

    fun nameOf(uid: String?) = uid?.let { names[it] } ?: "미지정"

    fun signOut() = viewModelScope.launch {
        ConsultReminders.clear(getApplication())
        g.pushTokens.unregister()
        g.auth.signOut()
    }
}
