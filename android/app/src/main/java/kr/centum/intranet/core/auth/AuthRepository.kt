package kr.centum.intranet.core.auth

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.status.SessionStatus
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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

    /** 세션 상태가 바뀔 때마다 직원 승인 여부까지 확인해서 알려 준다 */
    val state: Flow<AuthState> = client.auth.sessionStatus
        .map { st ->
            when (st) {
                is SessionStatus.Initializing -> AuthState.Loading
                is SessionStatus.NotAuthenticated, is SessionStatus.RefreshFailure -> AuthState.SignedOut
                is SessionStatus.Authenticated -> resolve(st.session.user?.id)
            }
        }
        .distinctUntilChanged()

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
