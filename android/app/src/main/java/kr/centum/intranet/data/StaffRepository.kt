package kr.centum.intranet.data

import io.github.jan.supabase.SupabaseClient
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.query.Columns
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kr.centum.intranet.core.data.DocStore
import kr.centum.intranet.core.data.str

/** 승인된 직원 한 명(staff/<uid>) */
data class Staff(val uid: String, val name: String, val title: String, val role: String) {
    /** 웹 RANK와 같은 이름 */
    val rankLabel: String
        get() = when (role) {
            "owner" -> "대표 개발자"
            "chief" -> "대표 법무사"
            "lawyer" -> "법무사"
            else -> "직원"
        }
}

/**
 * 직원 명단. 웹 nameOf와 같이 staff/<uid>.name을 먼저 보고, 비어 있으면 profiles.name을 쓴다.
 * (대표 개발자의 staff 문서는 처음 만들 때 이름이 빈 채로 생긴다.)
 */
class StaffRepository(private val client: SupabaseClient, private val docs: DocStore) {

    @Serializable private data class Profile(val id: String, val name: String? = null)

    private val profileNames = ConcurrentHashMap<String, String>()

    fun watch(): Flow<List<Staff>> = docs.watch("staff").map { list ->
        val need = list.filter { it.str("name").isNullOrBlank() && !profileNames.containsKey(it.id) }.map { it.id }
        if (need.isNotEmpty()) runCatching {
            client.from("profiles").select(Columns.list("id", "name")) { filter { isIn("id", need) } }
                .decodeList<Profile>()
                .forEach { p -> p.name?.takeIf { it.isNotBlank() }?.let { profileNames[p.id] = it } }
        }
        list.map { d ->
            Staff(
                uid = d.id,
                name = d.str("name")?.takeIf { it.isNotBlank() } ?: profileNames[d.id] ?: "직원",
                title = d.str("title").orEmpty(),
                role = d.str("role") ?: "staff",
            )
        }
    }
}
