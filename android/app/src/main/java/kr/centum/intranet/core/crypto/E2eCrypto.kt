package kr.centum.intranet.core.crypto

import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPrivateKeySpec
import java.security.spec.ECPublicKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kr.centum.intranet.core.data.long
import kr.centum.intranet.core.data.obj
import kr.centum.intranet.core.data.str

/**
 * 개인 대화·톡방 암호화. 웹 인트라넷(index.html의 sealMsg/openRaw/aadOf/sigOf/roomKey)과 한 글자도 다르면 안 된다.
 *
 *  - 키: 각자 ECDH P-256(대화용)과 ECDSA P-256(서명용) 키 쌍. 개인 키는 data/users/<id>/dmkey {priv, pub, spriv, spub}(JWK),
 *        공개 키는 pub/<id> {k, s}(JWK). 키 문서가 이미 있으면 절대 새로 만들지 않는다(웹 대화를 못 읽게 됨).
 *  - 1:1 키: ECDH(내 개인 키, 상대 공개 키)의 공유값 32바이트를 그대로 AES-256-GCM 키로 쓴다(WebCrypto deriveKey와 같음).
 *  - 메시지 문서: {from, at, kv?, iv, ct, sg}. iv 12바이트, base64(표준).
 *      AAD   = "v3|<kind>|<cid>|<from>|<at>|<kv 또는 0>"
 *      서명 = ECDSA-SHA256( "v3|<kind>|<cid>|<from>|<at>|<kv 또는 0>|<iv>|<ct>" ), 형식은 r||s 64바이트(P1363). JCA는 DER이라 바꿔야 한다.
 *      kind: "dm"(cid = 정렬한 두 uid를 ':'로 이은 값, kv 없음) / "room"(cid = <방장 uid>:<방 id>, kv 필수)
 *  - 풀린 내용(JSON): {t: 글, f: {name, asset, size, type} | null, k: 업무 과제 id, r: 답장 정보}
 *  - 톡방 키: pub/<방장>/rooms/<id>.keys[kv][<내 uid>] = {iv, ct}. 방장과 나의 1:1 키로 AES-GCM(AAD 없음) 복호화하면 32바이트 방 키.
 */
object E2eCrypto {

    private val rnd = SecureRandom()
    private val b64 = Base64.getEncoder()
    private val ub64 = Base64.getDecoder()
    private val b64url = Base64.getUrlDecoder()

    private val p256: ECParameterSpec by lazy {
        AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp256r1")) }
            .getParameterSpec(ECParameterSpec::class.java)
    }

    // ── JWK 가져오기 ──

    private fun bn(s: String) = BigInteger(1, b64url.decode(s))

    fun publicKeyFromJwk(jwk: JsonObject): PublicKey {
        val x = jwk.str("x") ?: error("jwk.x"); val y = jwk.str("y") ?: error("jwk.y")
        return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(ECPoint(bn(x), bn(y)), p256))
    }

    fun privateKeyFromJwk(jwk: JsonObject): PrivateKey {
        val d = jwk.str("d") ?: error("jwk.d")
        return KeyFactory.getInstance("EC").generatePrivate(ECPrivateKeySpec(bn(d), p256))
    }

    // ── 키 ──

    /** 1:1 대화 키(웹 aesFor) */
    fun pairKey(myPriv: PrivateKey, peerPub: PublicKey): SecretKey {
        val ka = KeyAgreement.getInstance("ECDH").apply { init(myPriv); doPhase(peerPub, true) }
        return SecretKeySpec(ka.generateSecret(), "AES") // P-256 공유값 x좌표 32바이트
    }

    /** 톡방 키 풀기(웹 roomKey). ownerPairKey = 나와 방장의 1:1 키 */
    fun unwrapRoomKey(ownerPairKey: SecretKey, wrapped: JsonObject): SecretKey {
        val raw = gcm(Cipher.DECRYPT_MODE, ownerPairKey, ub64.decode(wrapped.str("iv")), null, ub64.decode(wrapped.str("ct")))
        return SecretKeySpec(raw, "AES")
    }

    // ── 메시지 ──

    data class Plain(val text: String, val file: JsonObject?, val task: String, val reply: JsonObject?)

    class BadMessage(code: String) : Exception(code)

    private fun kvOf(m: JsonObject) = m.long("kv") ?: 0L
    private fun aad(kind: String, cid: String, from: String, at: Long, kv: Long) =
        listOf("v3", kind, cid, from, at, kv).joinToString("|").toByteArray(Charsets.UTF_8)
    private fun sigInput(kind: String, cid: String, from: String, at: Long, kv: Long, iv: String, ct: String) =
        listOf("v3", kind, cid, from, at, kv, iv, ct).joinToString("|").toByteArray(Charsets.UTF_8)

    /** 웹 okMsg와 같은 모양 검사 */
    fun looksValid(m: JsonObject, kind: String): Boolean {
        val from = m.str("from") ?: return false
        if (!Regex("^[A-Za-z0-9_-]{1,64}$").matches(from)) return false
        if (m.long("at") == null || m.str("iv") == null || m.str("ct") == null || m.str("sg") == null) return false
        val kv = m["kv"]
        return if (kind == "room") (m.long("kv") ?: 0) >= 1 else kv == null
    }

    /** 서명을 확인하고 푼다(웹 openRaw + plain). 보낸 사람의 서명용 공개 키(pub/<from>.s)가 필요하다. */
    fun open(key: SecretKey, senderSignPub: PublicKey, kind: String, cid: String, m: JsonObject): Plain {
        if (!looksValid(m, kind)) throw BadMessage("bad_shape")
        val from = m.str("from")!!; val at = m.long("at")!!; val kv = kvOf(m); val iv = m.str("iv")!!; val ct = m.str("ct")!!
        val ok = Signature.getInstance("SHA256withECDSA").run {
            initVerify(senderSignPub); update(sigInput(kind, cid, from, at, kv, iv, ct))
            runCatching { verify(p1363ToDer(ub64.decode(m.str("sg")))) }.getOrDefault(false)
        }
        if (!ok) throw BadMessage("bad_sig")
        val body = gcm(Cipher.DECRYPT_MODE, key, ub64.decode(iv), aad(kind, cid, from, at, kv), ub64.decode(ct))
        val o = Json.parseToJsonElement(body.toString(Charsets.UTF_8)) as? JsonObject ?: throw BadMessage("bad_body")
        val f = o.obj("f")?.takeIf { it.str("asset") != null }
        return Plain(o.str("t") ?: "", f, o.str("k")?.takeIf { Regex("^[A-Za-z0-9_-]{1,40}$").matches(it) } ?: "", o.obj("r"))
    }

    /** 보내기(웹 sealMsg). 돌려준 JSON을 dmt/<cid>/m 또는 roomt/<cid>/m 에 새 문서로 넣는다. */
    fun seal(key: SecretKey, mySignPriv: PrivateKey, me: String, kind: String, cid: String, body: JsonObject, at: Long = System.currentTimeMillis(), kv: Long? = null): JsonObject {
        val iv = ByteArray(12).also(rnd::nextBytes)
        val ct = gcm(Cipher.ENCRYPT_MODE, key, iv, aad(kind, cid, me, at, kv ?: 0), Json.encodeToString(JsonObject.serializer(), body).toByteArray(Charsets.UTF_8))
        val ivS = b64.encodeToString(iv); val ctS = b64.encodeToString(ct)
        val der = Signature.getInstance("SHA256withECDSA").run {
            initSign(mySignPriv); update(sigInput(kind, cid, me, at, kv ?: 0, ivS, ctS)); sign()
        }
        return buildJsonObject {
            put("from", me); put("at", at); if (kv != null) put("kv", kv)
            put("iv", ivS); put("ct", ctS); put("sg", b64.encodeToString(derToP1363(der)))
        }
    }

    private fun gcm(mode: Int, key: SecretKey, iv: ByteArray, aad: ByteArray?, data: ByteArray): ByteArray =
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(mode, key, GCMParameterSpec(128, iv)); if (aad != null) updateAAD(aad); doFinal(data)
        }

    // ── 서명 형식 변환: WebCrypto는 r||s(각 32바이트), JCA는 DER ──

    fun p1363ToDer(sig: ByteArray): ByteArray {
        require(sig.size == 64) { "sig size" }
        fun int(b: ByteArray): ByteArray {
            var i = 0; while (i < b.size - 1 && b[i] == 0.toByte()) i++
            val v = b.copyOfRange(i, b.size)
            return if (v[0] < 0) byteArrayOf(0) + v else v
        }
        val r = int(sig.copyOfRange(0, 32)); val s = int(sig.copyOfRange(32, 64))
        val body = byteArrayOf(0x02, r.size.toByte()) + r + byteArrayOf(0x02, s.size.toByte()) + s
        return byteArrayOf(0x30, body.size.toByte()) + body
    }

    fun derToP1363(der: ByteArray): ByteArray {
        var i = 2
        if (der[1].toInt() and 0x80 != 0) i += der[1].toInt() and 0x7f // 긴 길이(실제로는 P-256에서 안 나옴)
        fun read(): ByteArray {
            check(der[i] == 0x02.toByte()); val len = der[i + 1].toInt(); val v = der.copyOfRange(i + 2, i + 2 + len); i += 2 + len
            val t = if (v.size > 32) v.copyOfRange(v.size - 32, v.size) else v
            return ByteArray(32 - t.size) + t
        }
        return read() + read()
    }
}
