package kr.centum.intranet.data

import android.content.Context
import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.storage.storage
import io.ktor.http.ContentType
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kr.centum.intranet.core.data.Ids

/**
 * 파일 보관함(웹 assets). Supabase Storage의 비공개 통 blobs에 16진수 32자 id로 둔다.
 * 웹 화면의 /_blob/<id> 주소는 sw.js가 로그인 정보를 붙여 받아 오는 것과 같고, 앱은 로그인한 상태로 직접 받는다.
 */
class BlobRepository(private val ctx: Context, private val client: SupabaseClient) {

    private val bucket get() = client.storage.from("blobs")

    class BadType(val name: String) : Exception("bad_type")
    class TooBig(val name: String) : Exception("too_big")

    /** 보낼 수 있는 파일인지(웹 sendChatFile): 확장자로 형식을 정하고 20MB까지 */
    fun typeOf(name: String): String? = FILE_TYPES[name.substringAfterLast('.', "").lowercase()]

    suspend fun upload(name: String, bytes: ByteArray): FileRef {
        val type = typeOf(name) ?: throw BadType(name)
        if (bytes.size > FILE_MAX) throw TooBig(name)
        val id = Ids.hex32()
        bucket.upload(id, bytes) { upsert = false; contentType = ContentType.parse(type) }
        return FileRef(name, id, bytes.size.toLong(), type)
    }

    /** 대화에서 빠진 파일 지우기(보내기에 실패했을 때만 쓴다) */
    suspend fun delete(asset: String) { runCatching { bucket.delete(asset) } }

    private val photoId = Regex("^[A-Za-z0-9_-]{6,80}$")

    /** 직원 얼굴 사진(웹 pub/<uid>.ph.a, 같은 보관함). 한 번 받은 것은 다시 받지 않는다(사진을 바꾸면 id가 바뀐다). */
    suspend fun photo(asset: String): File = withContext(Dispatchers.IO) {
        require(photoId.matches(asset)) { "bad_asset" }
        val out = File(ctx.cacheDir, "photos/$asset").apply { parentFile?.mkdirs() }
        if (!out.exists() || out.length() == 0L) out.writeBytes(bucket.downloadAuthenticated(asset))
        out
    }

    /** 받아서 이 앱의 임시 폴더에 둔다. 다른 앱으로 열 때 FileProvider로 건넨다. */
    suspend fun download(f: FileRef): File = withContext(Dispatchers.IO) {
        require(f.ok) { "bad_asset" }
        val dir = File(ctx.cacheDir, "chatfiles/" + f.asset).apply { mkdirs() }
        val safe = f.name.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "file" }.take(80)
        val out = File(dir, safe)
        if (!out.exists() || out.length() == 0L) out.writeBytes(bucket.downloadAuthenticated(f.asset))
        out
    }
}
