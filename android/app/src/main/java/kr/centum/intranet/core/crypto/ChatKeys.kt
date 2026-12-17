package kr.centum.intranet.core.crypto

import java.security.PrivateKey
import java.security.PublicKey
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.SecretKey
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kr.centum.intranet.core.data.DocStore
import kr.centum.intranet.core.data.Ids
import kr.centum.intranet.core.data.bool
import kr.centum.intranet.core.data.long
import kr.centum.intranet.core.data.obj
import kr.centum.intranet.core.data.str

/**
 * 암호화 대화에 쓰는 키(웹 ensureKeys·pubOf·aesFor·verFor·roomKey).
 *  - 내 키: data/users/<나>/dmkey. 없을 때만, doc_acquire 잠금을 잡은 화면 하나가 만든다(웹 myKeyDoc과 같음).
 *    이미 있는 키는 절대 다시 만들지 않는다: 덮어쓰면 그동안의 대화를 아무도 못 읽는다.
 *  - 내 공개 키 pub/<나>.k/.s가 키 문서와 다르면 맞춘다(같은 문서의 프로필 사진 ph 등은 그대로 둔다).
 *  - 개인 키는 메모리에만 둔다(로그아웃하면 지운다).
 */
class ChatKeys(private val docs: DocStore) {

    class NoKeys : Exception("no_keys")
    class NoPeerKey(val uid: String) : Exception("no_peer_key")
    class NoRoomKey : Exception("no_room_key")

    private data class Mine(val uid: String, val priv: PrivateKey, val sign: PrivateKey)

    private val mutex = Mutex()
    @Volatile private var mine: Mine? = null
    private val pairCache = ConcurrentHashMap<String, SecretKey>()
    private val verCache = ConcurrentHashMap<String, PublicKey>()
    private val roomCache = ConcurrentHashMap<String, SecretKey>()
    private val noPub = ConcurrentHashMap<String, Long>()
    private val holder = "app-" + Ids.genId(10)

    fun clear() { mine = null; pairCache.clear(); verCache.clear(); roomCache.clear(); noPub.clear() }

    private suspend fun ensure(me: String): Mine {
        mine?.takeIf { it.uid == me }?.let { return it }
        return mutex.withLock {
            mine?.takeIf { it.uid == me } ?: run {
                if (mine != null) clear()
                runCatching { load(me) }.getOrElse { throw NoKeys() }.also { mine = it }
            }
        }
    }

    /** 키를 준비한다. 실패하면 false(다음에 다시 시도한다) */
    suspend fun ready(me: String): Boolean = runCatching { ensure(me) }.isSuccess

    suspend fun signKey(me: String): PrivateKey = ensure(me).sign

    private fun complete(d: JsonObject?) = d != null && listOf("priv", "pub", "spriv", "spub").all { d.obj(it) != null }

    private suspend fun keyDoc(path: String): JsonObject {
        repeat(5) {
            val cur = docs.get(path)?.data
            if (complete(cur)) return cur!!
            val lease = runCatching { docs.acquire(path, holder, 8000) }.getOrNull()
            if (lease != null && lease.bool("acquired") == false) { delay(1500); return@repeat } // 다른 화면이 만드는 중
            val again = docs.get(path)?.data ?: JsonObject(emptyMap())
            if (complete(again)) return again
            val filled = E2eCrypto.fillKeyDoc(again)
            docs.set(path, filled)
            return filled
        }
        throw NoKeys()
    }

    private suspend fun load(me: String): Mine {
        val d = keyDoc("data/users/$me/dmkey")
        val pub = d.obj("pub")!!; val spub = d.obj("spub")!!
        val cur = docs.get("pub/$me")?.data ?: JsonObject(emptyMap())
        val k = cur.obj("k"); val s = cur.obj("s")
        if (k?.str("x") != pub.str("x") || k?.str("y") != pub.str("y") || s?.str("x") != spub.str("x") || s?.str("y") != spub.str("y")) {
            docs.set(
                "pub/$me",
                JsonObject(cur + mapOf("k" to E2eCrypto.pubJwk(pub), "s" to E2eCrypto.pubJwk(spub), "at" to JsonPrimitive(d.long("at") ?: System.currentTimeMillis()))),
            )
        }
        return Mine(me, E2eCrypto.privateKeyFromJwk(d.obj("priv")!!), E2eCrypto.privateKeyFromJwk(d.obj("spriv")!!))
    }

    /** 없는 사람을 되풀이해 찾지 않는다(1분) */
    private suspend fun pubOf(uid: String): JsonObject {
        noPub[uid]?.let { if (System.currentTimeMillis() - it < 60_000) throw NoPeerKey(uid) }
        return docs.get("pub/$uid")?.data ?: run { noPub[uid] = System.currentTimeMillis(); throw NoPeerKey(uid) }
    }

    /** 나와 uid의 1:1 키 */
    suspend fun pairKey(me: String, uid: String): SecretKey {
        val m = ensure(me)
        pairCache[uid]?.let { return it }
        val k = pubOf(uid).obj("k") ?: throw NoPeerKey(uid)
        return E2eCrypto.pairKey(m.priv, E2eCrypto.publicKeyFromJwk(k)).also { pairCache[uid] = it }
    }

    /** uid가 서명했는지 확인하는 키 */
    suspend fun verifier(uid: String): PublicKey {
        verCache[uid]?.let { return it }
        val s = pubOf(uid).obj("s") ?: throw NoPeerKey(uid)
        return E2eCrypto.publicKeyFromJwk(s).also { verCache[uid] = it }
    }

    /** 톡방 키: keys[kv][나]를 방장과 나의 1:1 키로 푼다. 방장이 감싼 키만 받아들인다. */
    suspend fun roomKey(me: String, roomId: String, owner: String, keys: JsonObject, kv: Long): SecretKey {
        val e = keys.obj(kv.toString())?.obj(me) ?: throw NoRoomKey()
        val iv = e.str("iv") ?: throw NoRoomKey(); if (e.str("ct") == null) throw NoRoomKey()
        val id = "$roomId:$kv:$iv"
        roomCache[id]?.let { return it }
        return runCatching { E2eCrypto.unwrapRoomKey(pairKey(me, owner), e) }.getOrElse { if (it is NoPeerKey) throw it else throw NoRoomKey() }
            .also { roomCache[id] = it }
    }
}
