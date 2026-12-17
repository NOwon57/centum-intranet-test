package kr.centum.intranet

import android.content.Context
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.functions.Functions
import io.github.jan.supabase.postgrest.Postgrest
import io.github.jan.supabase.realtime.Realtime
import io.github.jan.supabase.storage.Storage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kr.centum.intranet.core.ChatPrefs
import kr.centum.intranet.core.Server
import kr.centum.intranet.core.auth.AuthRepository
import kr.centum.intranet.core.crypto.ChatKeys
import kr.centum.intranet.core.data.DocStore
import kr.centum.intranet.data.BlobRepository
import kr.centum.intranet.data.ChatRepository
import kr.centum.intranet.data.ConsultRepository
import kr.centum.intranet.data.MessengerRepository
import kr.centum.intranet.data.StaffRepository
import kr.centum.intranet.data.TaskRepository
import kr.centum.intranet.push.PushTokens
import kr.centum.intranet.settings.PrefsStore

/** 앱 전체에서 하나만 쓰는 부품들(수동 의존성 주입). 규모가 커지면 Hilt로 옮긴다. */
class AppGraph(ctx: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val supabase: SupabaseClient = createSupabaseClient(Server.url, Server.anonKey) {
        install(Auth) // TODO(보안 단계): 세션을 Android Keystore로 암호화해 저장하는 SessionManager로 바꾼다
        install(Postgrest)
        install(Realtime)
        install(Storage)
        install(Functions)
    }

    val docs = DocStore(supabase)
    val auth = AuthRepository(supabase, docs)
    val pushTokens = PushTokens(ctx, supabase)
    val consults = ConsultRepository(docs)
    val tasks = TaskRepository(docs)
    val staff = StaffRepository(supabase, docs)
    val chatPrefs = ChatPrefs(ctx)
    val keys = ChatKeys(docs)
    val messenger = MessengerRepository(docs, chatPrefs)
    val chat = ChatRepository(docs, keys, chatPrefs)
    val blobs = BlobRepository(ctx, supabase)
    val prefs = PrefsStore(ctx, supabase)
}
