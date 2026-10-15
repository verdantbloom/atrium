package atrium.features.share

import atrium.core.server.ApiProblem
import atrium.core.server.Attachment
import atrium.core.server.DirectoryEntry
import atrium.core.server.FileAttachment
import atrium.core.server.KnowledgeAttachment
import atrium.core.server.NoteAttachment
import atrium.core.server.ShareLink
import atrium.core.server.ShareLinkAudience
import atrium.core.server.ShareLinkGrant
import atrium.core.server.ShareLinkGrantInput
import atrium.core.server.SharedChatFile
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlin.js.Date

/** Who can open a share link (features/sharing.md Rule 5) and the permission each needs (Rule 6). */
enum class Audience(
    val value: ShareLinkAudience,
    val label: String,
    val hint: String,
    val permission: String?,
) {
    People(ShareLinkAudience.People, "Only people you add", "You, the people and groups below, and administrators.", null),
    SignedIn(ShareLinkAudience.SignedIn, "Everyone signed in", "Anyone with an account on this server.", "sharing.chats_signed_in"),
    Public(
        ShareLinkAudience.Public,
        "Anyone with the link",
        "No account needed. Anyone who has the link can read it.",
        "sharing.chats_public",
    ),
    ;

    companion object {
        fun of(value: ShareLinkAudience): Audience = entries.firstOrNull { it.value == value } ?: People
    }
}

/** A user or group with access to a `people` link. */
data class Principal(
    /** `user` or `group`. */
    val type: String,
    val id: String,
    val name: String,
    /** E-mail of a user, member count of a group (for telling people apart). */
    val sub: String? = null,
) {
    val isGroup: Boolean get() = type == ShareLogic.GROUP
    val input: ShareLinkGrantInput get() = ShareLinkGrantInput(principalType = type, principalId = id)
}

/** How long a link stays open. */
enum class Expiry(
    val label: String,
    val days: Int?,
) {
    Never("Never expires", null),
    Day("Expires in 1 day", 1),
    Week("Expires in 7 days", 7),
    Month("Expires in 30 days", 30),
}

/** Pure rules of the share dialog and the shared page (unit-tested). */
object ShareLogic {
    const val USER = "user"
    const val GROUP = "group"

    /** At most this many grants per link (Rule 6). */
    const val MAX_GRANTS = 200

    /** Whether the signed-in user may pick [audience] ([can] checks a permission key). */
    fun allowed(
        audience: Audience,
        can: (String) -> Boolean,
    ): Boolean = audience.permission?.let(can) ?: true

    /** A stored grant, for display (`principal` is the user's `UserRef` or the group's `GroupRef`). */
    fun principalOf(g: ShareLinkGrant): Principal {
        val p = g.principal
        val name = (p["name"] as? JsonPrimitive)?.contentOrNull
        val members = (p["memberCount"] as? JsonPrimitive)?.intOrNull
        return Principal(
            type = g.principalType,
            id = g.principalId,
            name = name?.ifBlank { null } ?: if (g.principalType == GROUP) "Group" else "Unknown person",
            sub = members?.let { if (it == 1) "1 member" else "$it members" },
        )
    }

    /** A directory entry (`GET /directory`) as a principal. */
    fun principalOf(e: DirectoryEntry): Principal =
        Principal(
            type = if (e.kind == GROUP) GROUP else USER,
            id = e.id,
            name = e.name,
            sub = e.email ?: e.memberCount?.let { if (it == 1) "1 member" else "$it members" },
        )

    /** [list] plus [p] (once). */
    fun withGrant(
        list: List<Principal>,
        p: Principal,
    ): List<Principal> = if (list.any { it.type == p.type && it.id == p.id }) list else list + p

    /** [list] without [p]. */
    fun withoutGrant(
        list: List<Principal>,
        p: Principal,
    ): List<Principal> = list.filterNot { it.type == p.type && it.id == p.id }

    /** Why the shared page can't show a chat. */
    enum class Problem { NotFound, Expired, SignInNeeded, NoAccess, Pending, Offline, Failed }

    /** Rule 7: 404 unknown, 410 expired, 401 sign in, 403 not admitted (or a pending account). */
    fun problemOf(e: ApiProblem): Problem =
        when {
            e.isNetwork -> Problem.Offline
            e.status == 404 -> Problem.NotFound
            e.status == 410 || e.code == "sharing.link_expired" -> Problem.Expired
            e.status == 401 -> Problem.SignInNeeded
            e.code == "account_pending" -> Problem.Pending
            e.status == 403 -> Problem.NoAccess
            else -> Problem.Failed
        }

    /**
     * Our words for a refused change of a link: `not_allowed` on `audience` or `grants[i]` (Rule 6), `not_found` for
     * a deactivated user or a deleted group, and the link's own problem codes.
     */
    fun changeProblem(
        e: ApiProblem,
        grants: List<Principal>,
    ): String {
        val f = e.errors.firstOrNull()
        val who =
            f
                ?.field
                ?.takeIf { it.startsWith("grants[") }
                ?.substringAfter('[')
                ?.substringBefore(']')
                ?.toIntOrNull()
                ?.let { grants.getOrNull(it) }
        return when {
            e.code == "sharing.chat_empty" -> {
                "This chat has no messages to share yet."
            }

            e.code == "sharing.snapshot_too_large" -> {
                "This chat is too long to share as one link."
            }

            e.code == "permission_denied" -> {
                "Sharing is turned off for your account."
            }

            f != null && f.field == "audience" && f.code == "not_allowed" -> {
                "Your account may not share this widely."
            }

            f != null && who != null && f.code == "not_allowed" -> {
                if (who.isGroup) "You can only share with groups you belong to (${who.name})." else "You may not share with ${who.name}."
            }

            f != null && who != null && f.code == "not_found" -> {
                "${who.name} is no longer available."
            }

            f != null && f.field == "expiresAt" -> {
                "Pick an expiry in the future."
            }

            e.isNetwork -> {
                e.text
            }

            e.status == 404 -> {
                "This link no longer exists."
            }

            else -> {
                f?.message ?: e.text
            }
        }
    }

    /** `expiresAt` for [expiry] counted from [nowMs] (null: never). */
    fun expiresAt(
        expiry: Expiry,
        nowMs: Double = Date.now(),
    ): String? = expiry.days?.let { Date(nowMs + it * 86_400_000.0).toISOString() }

    /**
     * The address to show after the dialog's link became [next]. The server sends the address only in the answers that
     * make one (create, new address; sharing.md Rule 2), so an answer without it keeps the address already known for
     * the same link ([knownLinkId], [knownUrl]); another link or none has no known address.
     */
    fun urlAfter(
        next: ShareLink?,
        knownLinkId: String?,
        knownUrl: String?,
    ): String? = next?.url ?: knownUrl?.takeIf { next != null && next.id == knownLinkId }

    /** The title to show for a chat or link. */
    fun titleOf(title: String?): String = title?.trim()?.ifEmpty { null } ?: "Untitled chat"

    /** The file behind an attachment when the link lets readers download it (Rule 4: images). */
    fun readableFile(
        a: Attachment,
        files: List<SharedChatFile>,
    ): SharedChatFile? = (a as? FileAttachment)?.let { f -> files.firstOrNull { it.fileId == f.fileId } }

    /** The name to show for an attachment shown by name only. */
    fun attachmentName(a: Attachment): String =
        when (a) {
            is FileAttachment -> a.name ?: "File"
            is KnowledgeAttachment -> a.name ?: "Knowledge base"
            is NoteAttachment -> a.title ?: "Note"
            else -> a.type
        }
}
