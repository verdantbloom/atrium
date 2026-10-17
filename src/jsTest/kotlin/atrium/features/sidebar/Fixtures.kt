package atrium.features.sidebar

import atrium.core.server.ChatSummary
import atrium.core.server.ChatUsageSummary
import atrium.core.server.Project
import atrium.core.server.UserRef
import kotlin.js.Date

/** ISO time [s] epoch seconds. */
internal fun iso(s: Long): String = Date(s * 1000.0).toISOString()

internal fun summary(
    id: String,
    updated: Long = 1_800_000_000L,
    created: Long = updated,
    title: String? = id,
    pinned: Boolean = false,
    archived: Boolean = false,
    projectId: String? = null,
    tags: List<String> = emptyList(),
    lastRead: Long? = updated,
    usage: ChatUsageSummary = ChatUsageSummary(0, 0, 0, 0, 0, 0, null, false, null),
) = ChatSummary(
    id = id,
    title = title,
    pinned = pinned,
    archived = archived,
    archivedAt = null,
    projectId = projectId,
    tags = tags,
    messageCount = 2,
    lastMessageAt = iso(updated),
    lastReadAt = lastRead?.let { iso(it) },
    unread = lastRead == null || lastRead < updated,
    active = false,
    createdAt = iso(created),
    updatedAt = iso(updated),
    snippet = null,
    usageSummary = usage,
)

internal fun project(
    id: String,
    name: String = id,
    parent: String? = null,
    depth: Int = 1,
) = Project(
    id = id,
    owner = UserRef(id = "u1", name = "Ann", avatarUrl = null),
    parentId = parent,
    name = name,
    depth = depth,
    instructions = null,
    knowledge = emptyList(),
    expanded = false,
    chatCount = 0,
    createdAt = iso(1_800_000_000L),
    updatedAt = iso(1_800_000_000L),
)
