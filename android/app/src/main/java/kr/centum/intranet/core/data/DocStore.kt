package kr.centum.intranet.core.data

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.query.Columns
import io.github.jan.supabase.postgrest.rpc
import io.github.jan.supabase.realtime.PostgresAction
import io.github.jan.supabase.realtime.RealtimeChannel
import io.github.jan.supabase.realtime.channel
import io.github.jan.supabase.realtime.postgresChangeFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 웹 인트라넷의 `docs` 표를 읽고 쓰는 곳. 웹(index.html의 docRef/colRef)과 같은 규칙을 따른다.
 *  - 읽기: parent(경로에서 마지막 id를 뺀 값)로 한 컬렉션을 한 번에 받는다.
 *  - 고치기: doc_merge(서버 함수)로 깊은 병합. 웹과 같은 방식이어야 서로 덮어쓰지 않는다.
 *  - 실시간: docs 표 전체의 변경을 한 채널로 받아, 필요한 컬렉션만 골라 반영한다(웹 startLive와 같음).
 * 접근 규칙(RLS)은 서버에 있다: 승인된 직원은 대부분을 읽고, data/users/<본인>과 staffreq/<본인>만 따로 막혀 있다.
 */
class DocStore(private val client: SupabaseClient) {

    @Serializable
    private data class NewDoc(val path: String, val data: JsonObject)

    private val cols = Columns.list("path", "data", "rev")

    suspend fun get(path: String): Doc? =
        client.from(TABLE).select(cols) { filter { eq("path", path) } }
            .decodeSingleOrNull<DocRow>()?.toDoc()

    suspend fun list(parent: String): List<Doc> =
        client.from(TABLE).select(cols) { filter { eq("parent", parent) } }
            .decodeList<DocRow>().map { it.toDoc() }

    /** 새 문서. id를 주지 않으면 웹과 같은 20자 id를 만든다. */
    suspend fun add(parent: String, data: JsonObject, id: String = Ids.genId()): Doc =
        client.from(TABLE).insert(NewDoc("$parent/$id", data)) { select(cols) }
            .decodeSingle<DocRow>().toDoc()

    /** 웹의 update와 같다: 있는 문서에 깊은 병합(없으면 오류) */
    suspend fun merge(path: String, patch: JsonObject): Doc? =
        client.postgrest.rpc(
            "doc_merge",
            buildJsonObject {
                put("p_path", path)
                put("p_patch", patch)
            },
        ).decodeList<DocRow>().firstOrNull()?.toDoc()

    // ── 실시간 ──

    sealed interface Change {
        data class Upsert(val doc: Doc) : Change
        data class Removed(val path: String) : Change
        /** 큰 문서는 실시간 알림에 내용이 빠져 오므로 다시 받아야 한다 */
        data class Stale(val path: String) : Change
    }

    private val changes = MutableSharedFlow<Change>(extraBufferCapacity = 256)
    private var live: RealtimeChannel? = null
    private var liveJob: Job? = null

    val allChanges: SharedFlow<Change> get() = changes

    fun startLive(scope: CoroutineScope) {
        if (live != null) return
        val ch = client.channel("docs-" + Ids.genId(8))
        val flow = ch.postgresChangeFlow<PostgresAction>(schema = "public") { table = TABLE }
        liveJob = scope.launch {
            launch {
                flow.collect { a ->
                    val c = when (a) {
                        is PostgresAction.Delete -> a.oldRecord.str("path")?.let { Change.Removed(it) }
                        is PostgresAction.Insert -> toChange(a.record)
                        is PostgresAction.Update -> toChange(a.record)
                        else -> null
                    }
                    if (c != null) changes.emit(c)
                }
            }
            ch.subscribe()
        }
        live = ch
    }

    suspend fun stopLive() {
        liveJob?.cancel(); liveJob = null
        live?.unsubscribe(); live = null
    }

    private fun toChange(r: JsonObject): Change? {
        val path = r.str("path") ?: return null
        val data = r.obj("data") ?: return Change.Stale(path)
        return Change.Upsert(Doc(path, data, r.long("rev") ?: 0))
    }

    /** 한 컬렉션을 처음에 받아 오고, 그 뒤 바뀐 것만 반영한 목록을 계속 내보낸다. startLive가 먼저 불려 있어야 실시간으로 바뀐다. */
    fun watch(parent: String): Flow<List<Doc>> = channelFlow {
        val map = LinkedHashMap<String, Doc>()
        val sub = launch {
            changes.collect { c ->
                val p = when (c) { is Change.Upsert -> c.doc.path; is Change.Removed -> c.path; is Change.Stale -> c.path }
                if (p.substringBeforeLast('/', "") != parent) return@collect
                when (c) {
                    is Change.Upsert -> { val o = map[p]; if (o == null || c.doc.rev >= o.rev) map[p] = c.doc }
                    is Change.Removed -> map.remove(p)
                    is Change.Stale -> get(p)?.let { map[p] = it } ?: map.remove(p)
                }
                send(map.values.toList())
            }
        }
        list(parent).forEach { d -> val o = map[d.path]; if (o == null || d.rev >= o.rev) map[d.path] = d }
        send(map.values.toList())
        sub.join()
    }

    companion object { const val TABLE = "docs" }
}
