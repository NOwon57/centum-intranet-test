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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

    /**
     * 내가 쓴 것은 실시간 알림을 기다리지 않고 바로 화면에 반영한다.
     * 실시간 연결이 끊겨 있던 사이(앱이 뒤에 있다가 막 돌아왔을 때 등)에 보내도 내 글이 안 보이는 일이 없게.
     */
    private suspend fun echo(d: Doc?): Doc? { if (d != null) changes.emit(Change.Upsert(d)); return d }

    /** 새 문서. id를 주지 않으면 웹과 같은 20자 id를 만든다. */
    suspend fun add(parent: String, data: JsonObject, id: String = Ids.genId()): Doc =
        echo(client.from(TABLE).insert(NewDoc("$parent/$id", data)) { select(cols) }.decodeSingle<DocRow>().toDoc())!!

    /** 웹의 update와 같다: 있는 문서에 깊은 병합(없으면 오류). null을 넣으면 키를 지우지 않고 null로 둔다. */
    suspend fun merge(path: String, patch: JsonObject): Doc? =
        echo(
            client.postgrest.rpc(
                "doc_merge",
                buildJsonObject {
                    put("p_path", path)
                    put("p_patch", patch)
                },
            ).decodeList<DocRow>().firstOrNull()?.toDoc(),
        )

    /** 웹의 set과 같다: 문서를 통째로 쓴다(없으면 만든다) */
    suspend fun set(path: String, data: JsonObject): Doc =
        echo(client.from(TABLE).upsert(NewDoc(path, data)) { onConflict = "path"; select(cols) }.decodeSingle<DocRow>().toDoc())!!

    suspend fun delete(path: String) {
        client.from(TABLE).delete { filter { eq("path", path) } }
        changes.emit(Change.Removed(path))
    }

    /**
     * 웹 touch와 같다: 있으면 깊은 병합, 문서가 없을 때만 새로 만든다(whole이 있으면 그것으로).
     * 다른 오류로 통째로 덮어쓰지 않도록, 실패하면 문서가 정말 없는지 확인한 뒤에만 만든다.
     */
    suspend fun touch(path: String, patch: JsonObject, whole: JsonObject? = null) {
        val e = runCatching { merge(path, patch) }.exceptionOrNull() ?: return
        if (get(path) == null) set(path, whole ?: patch) else throw e
    }

    /** 짧은 잠금(웹 acquire, 서버 doc_acquire). 돌려준 acquired가 false면 다른 화면이 잡고 있다. */
    suspend fun acquire(path: String, holder: String, ttlMs: Int): JsonObject =
        client.postgrest.rpc(
            "doc_acquire",
            buildJsonObject {
                put("p_path", path)
                put("p_holder", holder)
                put("p_ttl_ms", ttlMs)
            },
        ).decodeAs<JsonObject>()

    // ── 실시간 ──

    sealed interface Change {
        data class Upsert(val doc: Doc) : Change
        data class Removed(val path: String) : Change
        /** 큰 문서는 실시간 알림에 내용이 빠져 오므로 다시 받아야 한다 */
        data class Stale(val path: String) : Change
    }

    private val changes = MutableSharedFlow<Change>(extraBufferCapacity = 256)
    /** 실시간 연결이 끊겼다가 다시 붙었다: 그 사이에 바뀐 것을 놓쳤을 수 있으니 지켜보는 컬렉션을 다시 받는다 */
    private val resyncs = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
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
            // 앱이 뒤로 가면 연결이 끊기고, 앞으로 오면 라이브러리가 채널에 다시 들어간다. 두 번째 들어감부터는 다시 받는다.
            launch {
                var once = false
                ch.status.collect { s -> if (s == RealtimeChannel.Status.SUBSCRIBED) { if (once) resyncs.emit(Unit) else once = true } }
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
        val lock = Mutex() // 실시간 변경·다시 받기·처음 받기가 같은 목록을 고치므로 한 번에 하나씩
        var seq = 0L
        val touched = HashMap<String, Long>() // 문서별로 마지막에 실시간·내 쓰기로 바뀐 순번
        val sub = launch {
            changes.collect { c ->
                val p = when (c) { is Change.Upsert -> c.doc.path; is Change.Removed -> c.path; is Change.Stale -> c.path }
                if (p.substringBeforeLast('/', "") != parent) return@collect
                val stale = if (c is Change.Stale) runCatching { get(p) }.getOrNull() else null
                val out = lock.withLock {
                    seq++; touched[p] = seq
                    when (c) {
                        is Change.Upsert -> { val o = map[p]; if (o == null || c.doc.rev >= o.rev) map[p] = c.doc }
                        is Change.Removed -> map.remove(p)
                        is Change.Stale -> if (stale != null) map[p] = stale else map.remove(p)
                    }
                    map.values.toList()
                }
                send(out)
            }
        }
        val re = launch {
            resyncs.collect {
                val start = lock.withLock { seq }
                val fresh = runCatching { list(parent) }.getOrNull() ?: return@collect
                val out = lock.withLock {
                    // 다시 받는 사이에 실시간·내 쓰기로 막 바뀐 문서는 그쪽이 더 새것이므로 남긴다
                    val recent = map.filterKeys { (touched[it] ?: 0) > start }
                    map.clear()
                    fresh.forEach { map[it.path] = it }
                    recent.forEach { (p, d) -> val o = map[p]; if (o == null || d.rev >= o.rev) map[p] = d }
                    map.values.toList()
                }
                send(out)
            }
        }
        val first = list(parent)
        val out = lock.withLock {
            first.forEach { d -> val o = map[d.path]; if (o == null || d.rev >= o.rev) map[d.path] = d }
            map.values.toList()
        }
        send(out)
        sub.join(); re.join()
    }

    companion object { const val TABLE = "docs" }
}
