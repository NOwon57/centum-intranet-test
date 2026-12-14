package kr.centum.intranet.core.crypto

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kr.centum.intranet.core.data.obj
import kr.centum.intranet.core.data.str
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/** tools/e2e-vector.mjs가 웹(WebCrypto)과 같은 방식으로 만든 메시지를 앱 코드로 풀 수 있는지 확인한다. */
class E2eCryptoTest {

    private val v: JsonObject = Json.parseToJsonElement(
        javaClass.classLoader!!.getResource("e2e-vector.json")!!.readText(),
    ).jsonObject

    private fun user(n: String) = v.obj(n)!!
    private val a = user("A")
    private val b = user("B")

    @Test fun `B opens a DM that A sealed in the browser`() {
        val k = E2eCrypto.pairKey(E2eCrypto.privateKeyFromJwk(b.obj("priv")!!), E2eCrypto.publicKeyFromJwk(a.obj("pub")!!))
        val dm = v.obj("dm")!!
        val p = E2eCrypto.open(k, E2eCrypto.publicKeyFromJwk(a.obj("spub")!!), "dm", dm.str("cid")!!, dm.obj("m")!!)
        assertEquals("안녕하세요, 내일 10시 법원 기일입니다.", p.text)
        assertEquals("task_01", p.task)
    }

    @Test fun `B unwraps the room key from the owner and opens a room message`() {
        val k = E2eCrypto.pairKey(E2eCrypto.privateKeyFromJwk(b.obj("priv")!!), E2eCrypto.publicKeyFromJwk(a.obj("pub")!!))
        val room = v.obj("room")!!
        val rk = E2eCrypto.unwrapRoomKey(k, room.obj("wrapped")!!)
        val p = E2eCrypto.open(rk, E2eCrypto.publicKeyFromJwk(a.obj("spub")!!), "room", room.str("cid")!!, room.obj("m")!!)
        assertEquals("톡방 메시지", p.text)
        assertEquals("a.pdf", p.file?.str("name"))
    }

    @Test fun `moving a message to another conversation fails`() {
        val k = E2eCrypto.pairKey(E2eCrypto.privateKeyFromJwk(b.obj("priv")!!), E2eCrypto.publicKeyFromJwk(a.obj("pub")!!))
        val dm = v.obj("dm")!!
        assertThrows(E2eCrypto.BadMessage::class.java) {
            E2eCrypto.open(k, E2eCrypto.publicKeyFromJwk(a.obj("spub")!!), "dm", "other:pair", dm.obj("m")!!)
        }
    }

    @Test fun `message sealed by the app opens with the peer key`() {
        val kb = E2eCrypto.pairKey(E2eCrypto.privateKeyFromJwk(b.obj("priv")!!), E2eCrypto.publicKeyFromJwk(a.obj("pub")!!))
        val ka = E2eCrypto.pairKey(E2eCrypto.privateKeyFromJwk(a.obj("priv")!!), E2eCrypto.publicKeyFromJwk(b.obj("pub")!!))
        val cid = v.obj("dm")!!.str("cid")!!
        val m = E2eCrypto.seal(kb, E2eCrypto.privateKeyFromJwk(b.obj("spriv")!!), b.str("uid")!!, "dm", cid,
            buildJsonObject { put("t", "앱에서 보냄") })
        val p = E2eCrypto.open(ka, E2eCrypto.publicKeyFromJwk(b.obj("spub")!!), "dm", cid, m)
        assertEquals("앱에서 보냄", p.text)
        // 웹 쪽 확인용(tools/e2e-verify.mjs): app/build/e2e-app-message.json
        java.io.File("build").mkdirs()
        java.io.File("build/e2e-app-message.json").writeText(m.toString())
    }

    @Test fun `keys made by the app work with keys made in the browser`() {
        val doc = E2eCrypto.fillKeyDoc(JsonObject(emptyMap()), now = 1L)
        // WebCrypto exportKey('jwk') 모양: 개인 키에 d, 32바이트 좌표(base64url 43자)
        assertEquals(43, doc.obj("priv")!!.str("d")!!.length)
        assertEquals(43, doc.obj("pub")!!.str("x")!!.length)
        assertEquals(null, doc.obj("pub")!!.str("d"))
        val mine = E2eCrypto.pairKey(E2eCrypto.privateKeyFromJwk(doc.obj("priv")!!), E2eCrypto.publicKeyFromJwk(a.obj("pub")!!))
        val theirs = E2eCrypto.pairKey(E2eCrypto.privateKeyFromJwk(a.obj("priv")!!), E2eCrypto.publicKeyFromJwk(E2eCrypto.pubJwk(doc.obj("pub")!!)))
        val m = E2eCrypto.seal(mine, E2eCrypto.privateKeyFromJwk(doc.obj("spriv")!!), "newuser", "dm", "a:newuser", buildJsonObject { put("t", "새 키") })
        assertEquals("새 키", E2eCrypto.open(theirs, E2eCrypto.publicKeyFromJwk(doc.obj("spub")!!), "dm", "a:newuser", m).text)
    }

    @Test fun `a key document that already has keys is never changed`() {
        val keep = E2eCrypto.fillKeyDoc(JsonObject(emptyMap()), now = 1L)
        assertEquals(keep, E2eCrypto.fillKeyDoc(keep, now = 2L))
    }

    @Test fun `reactions are signed as dmrx and cannot pass as messages`() {
        val kb = E2eCrypto.pairKey(E2eCrypto.privateKeyFromJwk(b.obj("priv")!!), E2eCrypto.publicKeyFromJwk(a.obj("pub")!!))
        val ka = E2eCrypto.pairKey(E2eCrypto.privateKeyFromJwk(a.obj("priv")!!), E2eCrypto.publicKeyFromJwk(b.obj("pub")!!))
        val cid = v.obj("dm")!!.str("cid")!!
        val rx = E2eCrypto.seal(kb, E2eCrypto.privateKeyFromJwk(b.obj("spriv")!!), b.str("uid")!!, "dmrx", cid,
            buildJsonObject { put("x", "👍"); put("m", "msg1") })
        val o = E2eCrypto.openRx(ka, E2eCrypto.publicKeyFromJwk(b.obj("spub")!!), "dm", cid, rx)
        assertEquals("👍", o.str("x")); assertEquals("msg1", o.str("m"))
        assertThrows(E2eCrypto.BadMessage::class.java) {
            E2eCrypto.open(ka, E2eCrypto.publicKeyFromJwk(b.obj("spub")!!), "dm", cid, rx)
        }
    }
}
