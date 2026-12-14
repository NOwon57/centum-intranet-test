package kr.centum.intranet.core.auth

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.serialization.Serializable
import kr.centum.intranet.core.Server
import kr.centum.intranet.core.data.DocStore

/** 지금 로그인한 직원 */
data class Me(val uid: String, val name: String, val login: String, val isOwner: Boolean)

sealed interface AuthState {
    data object Loading : AuthState
    data object SignedOut : AuthState
    /** 가입은 했지만 대표 승인 전(staff/<uid> 문서가 없음) */
    data class Pending(val uid: String) : AuthState
    data class SignedIn(val me: Me) : AuthState
}

class AuthRepository(private val client: SupabaseClient, private val docs: DocStore) {

    @Serializable private data class Profile(val id: String, val name: String? = null, val login: String? = null)
    @Serializable private data class Owner(val user_id: String)

    /**
     * 세션 상태가 바뀔 때마다 직원 승인 여부까지 확인해서 알려 준다.
     * 앱이 뒤로 갔다가 다시 앞으로 오면(파일 고르기·PDF 보기에서 돌아올 때 등) 라이브러리가 세션을 다시 읽으며
     * 「확인 중」을 거쳐 같은 로그인을 다시 알린다. 그때마다 Loading으로 바꾸면 화면 전체가 새로 그려져
     * 보던 대화가 닫히고 고른 파일이 사라진다. 그래서 이미 로그인한 같은 사람이면 화면 상태를 그대로 둔다.
     */
    val state: Flow<AuthState> = flow {
        var last: AuthState = AuthState.Loading
        client.auth.sessionStatus.collect { st ->
            val l = last
            val next = when (st) {
                is SessionStatus.Initializing -> l // 다시 읽는 중: 지금 화면 유지(처음이면 Loading 그대로)
                is SessionStatus.NotAuthenticated -> AuthState.SignedOut
                // 세션 갱신이 네트워크 문제로 실패: 세션은 남아 있고 라이브러리가 다시 시도한다. 처음 켤 때만 로그인 화면으로.
                is SessionStatus.RefreshFailure -> if (l is AuthState.Loading) AuthState.SignedOut else l
                is SessionStatus.Authenticated -> {
                    val uid = st.session.user?.id
                    if (l is AuthState.SignedIn && l.me.uid == uid) l else resolve(uid) // 승인 대기 중이면 다시 확인한다
                }
            }
            if (next != l) { last = next; emit(next) }
        }
    }

    private suspend fun resolve(uid: String?): AuthState {
        if (uid == null) return AuthState.SignedOut
        return runCatching {
            val prof = client.from("profiles").select(Columns.list("id", "name", "login")) { filter { eq("id", uid) } }
                .decodeSingleOrNull<Profile>()
            val owner = client.from("app_owner").select(Columns.list("user_id")) { filter { eq("user_id", uid) } }
                .decodeSingleOrNull<Owner>() != null
            val member = owner || docs.get("staff/$uid") != null // 웹 is_member()와 같은 판단
            if (!member) AuthState.Pending(uid)
            else AuthState.SignedIn(Me(uid, prof?.name ?: "직원", prof?.login ?: "", owner))
        }.getOrElse { AuthState.SignedOut }
    }

    sealed interface LoginResult {
        data object Ok : LoginResult
        data class Error(val message: String) : LoginResult
    }

    /** 가입은 웹에서만 한다(대표 승인이 필요하므로). 앱은 로그인만. */
    suspend fun signIn(login: String, password: String): LoginResult {
        val id = login.trim().lowercase()
        if (!Server.isValidLogin(id)) return LoginResult.Error("아이디는 영문 소문자·숫자(., _, - 가능)로 3~30자입니다.")
        if (password.length < 8) return LoginResult.Error("비밀번호는 8자 이상입니다.")
        return runCatching {
            client.auth.signInWith(Email) {
                email = Server.loginEmail(id)
                this.password = password
            }
            LoginResult.Ok
        }.getOrElse { e ->
            val m = e.message.orEmpty()
            LoginResult.Error(
                if (m.contains("invalid", ignoreCase = true)) "아이디 또는 비밀번호가 맞지 않습니다."
                else "로그인하지 못했습니다. 인터넷 연결을 확인해 주세요.",
            )
        }
    }

    suspend fun signOut() = runCatching { client.auth.signOut() }
}
