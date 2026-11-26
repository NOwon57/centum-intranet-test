package kr.centum.intranet.core.data

import java.security.SecureRandom
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

/** `docs` 표의 한 줄. 웹 인트라넷은 모든 자료를 Firestore처럼 경로(path)로 저장한다. 예) consultations/<id>, dmt/<a:b>/m/<id> */
@Serializable
data class DocRow(
    val path: String,
    val data: JsonObject = JsonObject(emptyMap()),
    val rev: Long = 0,
)

data class Doc(val path: String, val data: JsonObject, val rev: Long) {
    val id: String get() = path.substringAfterLast('/')
    val parent: String get() = path.substringBeforeLast('/', "")

    fun str(key: String): String? = data.str(key)
    fun long(key: String): Long? = data.long(key)
    fun bool(key: String): Boolean? = data.bool(key)
    fun obj(key: String): JsonObject? = data.obj(key)
}

fun DocRow.toDoc() = Doc(path, data, rev)

fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull
fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.let { it.longOrNull ?: it.doubleOrNull?.toLong() }
fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray
fun JsonElement?.isNullish(): Boolean = this == null || this is JsonNull

/** 웹과 같은 id 규칙. genId: 영문 소문자+숫자 20자(문서 id), hex32: 16진수 32자(파일 id) */
object Ids {
    private val rnd = SecureRandom()
    private const val ALPHA = "abcdefghijklmnopqrstuvwxyz0123456789"

    fun genId(n: Int = 20): String {
        val a = ByteArray(n).also(rnd::nextBytes)
        return buildString { a.forEach { append(ALPHA[(it.toInt() and 0xff) % 36]) } }
    }

    fun hex32(): String {
        val a = ByteArray(16).also(rnd::nextBytes)
        return a.joinToString("") { "%02x".format(it) }
    }
}
