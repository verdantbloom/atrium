package atrium.core.api

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A person as `GET /api/v1/users/search` rows, `/api/v1/users/{id}/info` and list rows' `user` show them. */
@Serializable
data class Person(
    val id: String = "",
    val name: String = "",
    val email: String = "",
    val role: String = "",
)

/** `GET /api/v1/users/search` → `{users, total}`. */
@Serializable
data class PeoplePage(
    val users: List<Person> = emptyList(),
    val total: Int = 0,
)

/** A group as `GET /api/v1/groups/` and `/api/v1/groups/id/{id}/info` list it. */
@Serializable
data class GroupSummary(
    val id: String = "",
    val name: String = "",
    val description: String = "",
    @SerialName("member_count") val memberCount: Int = 0,
)

/** The people and groups that access editors offer (who can use or edit a model, a note, a knowledge base...). */
object PeopleApi {
    /** People matching [query] by name or email, by name (a blank query lists everyone the server allows). */
    suspend fun search(query: String): PeoplePage =
        Api.get("/api/v1/users/search", mapOf("query" to query.trim().ifEmpty { null }, "order_by" to "name", "direction" to "asc"))

    suspend fun info(id: String): Person = Api.get("/api/v1/users/$id/info")

    /** The groups the signed-in user may share with (`share=true`; admins get every group). */
    suspend fun shareableGroups(): List<GroupSummary> = Api.get("/api/v1/groups/", mapOf("share" to true))

    suspend fun groupInfo(id: String): GroupSummary = Api.get("/api/v1/groups/id/$id/info")
}
