package atrium.core.realtime

import atrium.core.server.ChannelMessage
import atrium.core.server.ChatSummary
import atrium.core.server.ChatUsageSummary
import atrium.core.server.Notification
import atrium.core.server.RunEvent
import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject

/**
 * A realtime event name with the type of its `data` (spec/realtime.md §6). Subscribe with
 * `Realtime.on(RealtimeEvents.ChatUpdated) { data, frame -> ... }`.
 *
 * Payload classes are lenient (every field has a default): events are hints to refetch, so a missing field must not
 * drop the event. Full resources (`chat.created`, `notification.created`, channel messages) use the API models.
 */
class EventType<T>(
    val name: String,
    val serializer: KSerializer<T>,
) {
    override fun toString(): String = name
}

/** The event catalogue of spec/realtime.md §6 (and the feature files' "Events" sections, which win). */
object RealtimeEvents {
    // user:<id>
    val ChatCreated = EventType("chat.created", ChatCreatedData.serializer())
    val ChatUpdated = EventType("chat.updated", ChatUpdatedData.serializer())
    val ChatDeleted = EventType("chat.deleted", ChatDeletedData.serializer())
    val ChatsBulkChanged = EventType("chats.bulk_changed", ChatsBulkChangedData.serializer())
    val ProjectChanged = EventType("project.changed", ProjectChangedData.serializer())
    val RunStarted = EventType("run.started", RunStartedData.serializer())
    val RunFinished = EventType("run.finished", RunFinishedData.serializer())
    val RatingChanged = EventType("rating.changed", RatingChangedData.serializer())
    val FileChanged = EventType("file.changed", FileChangedData.serializer())
    val FileDeleted = EventType("file.deleted", FileDeletedData.serializer())
    val JobChanged = EventType("job.changed", JobChangedData.serializer())
    val ImageJobChanged = EventType("image_job.changed", ImageJobChangedData.serializer())
    val ToolServerChanged = EventType("tool_server.changed", ToolServerChangedData.serializer())
    val ToolServerOauthChanged = EventType("tool_server.oauth_changed", ToolServerOauthChangedData.serializer())
    val NotificationCreated = EventType("notification.created", Notification.serializer())
    val NotificationChanged = EventType("notification.changed", NotificationChangedData.serializer())
    val NotificationDeleted = EventType("notification.deleted", NotificationDeletedData.serializer())
    val NotificationsReadAll = EventType("notifications.read_all", NotificationsReadAllData.serializer())
    val NotificationsCleared = EventType("notifications.cleared", NotificationsClearedData.serializer())
    val ChannelUnreadChanged = EventType("channel.unread_changed", ChannelUnreadChangedData.serializer())
    val AutomationChanged = EventType("automation.changed", AutomationChangedData.serializer())
    val AutomationRunChanged = EventType("automation.run_changed", AutomationRunChangedData.serializer())
    val MemoryChanged = EventType("memory.changed", MemoryChangedData.serializer())
    val MemoriesCleared = EventType("memories.cleared", MemoriesClearedData.serializer())
    val UserChanged = EventType("user.changed", UserChangedData.serializer())
    val UserSettingsChanged = EventType("user.settings_changed", UserSettingsChangedData.serializer())
    val SessionRevoked = EventType("session.revoked", SessionRevokedData.serializer())
    val ModelsChanged = EventType("models.changed", ModelsChangedData.serializer())

    // chat:<id> (run events are decoded as RunEvent: see Realtime.runEvents)
    val ChatMessagesChanged = EventType("chat.messages_changed", ChatMessagesChangedData.serializer())
    val ChatUsageUpdated = EventType("chat.usage.updated", ChatUsageUpdatedData.serializer())

    // note:<id>
    val YjsSync = EventType("yjs.sync", YjsSyncData.serializer())
    val YjsAwareness = EventType("yjs.awareness", YjsAwarenessData.serializer())
    val YjsSaved = EventType("yjs.saved", YjsSavedData.serializer())
    val YjsError = EventType("yjs.error", YjsErrorData.serializer())
    val NoteChanged = EventType("note.changed", NoteChangedData.serializer())
    val NoteDeleted = EventType("note.deleted", NoteDeletedData.serializer())
    val NoteAccessRevoked = EventType("note.access_revoked", NoteAccessRevokedData.serializer())

    // note:, channel:
    val PresenceChanged = EventType("presence.changed", PresenceChangedData.serializer())

    // channel:<id>
    val ChannelMessageCreated = EventType("channel.message_created", ChannelMessageData.serializer())
    val ChannelMessageUpdated = EventType("channel.message_updated", ChannelMessageData.serializer())
    val ChannelMessageDeleted = EventType("channel.message_deleted", ChannelMessageDeletedData.serializer())
    val ChannelMessageDelta = EventType("channel.message_delta", ChannelMessageDeltaData.serializer())
    val ChannelReactionChanged = EventType("channel.reaction_changed", ChannelReactionChangedData.serializer())
    val ChannelTyping = EventType("channel.typing", ChannelTypingData.serializer())
    val ChannelChanged = EventType("channel.changed", ChannelChangedData.serializer())
    val ChannelDeleted = EventType("channel.deleted", ChannelDeletedData.serializer())

    // knowledge:<id> (and user: for the uploader)
    val KnowledgeFileChanged = EventType("knowledge.file_changed", KnowledgeFileChangedData.serializer())
    val KnowledgeChanged = EventType("knowledge.changed", KnowledgeChangedData.serializer())
    val KnowledgeDeleted = EventType("knowledge.deleted", KnowledgeDeletedData.serializer())

    // calendar:<id>
    val CalendarEventChanged = EventType("calendar.event_changed", CalendarEventChangedData.serializer())
    val CalendarChanged = EventType("calendar.changed", CalendarChangedData.serializer())

    // instance
    val InstanceChanged = EventType("instance.changed", InstanceChangedData.serializer())
    val BannersChanged = EventType("banners.changed", BannersChangedData.serializer())

    // admin
    val UserCreated = EventType("user.created", UserCreatedData.serializer())
    val UserDeleted = EventType("user.deleted", UserDeletedData.serializer())
    val GroupChanged = EventType("group.changed", GroupChangedData.serializer())
    val GroupDeleted = EventType("group.deleted", GroupDeletedData.serializer())
    val SettingsChanged = EventType("settings.changed", SettingsChangedData.serializer())
    val WebhookChanged = EventType("webhook.changed", WebhookChangedData.serializer())

    /** Every typed event above, by name (two topics may share a name with one shape). */
    val all: List<EventType<*>> =
        listOf(
            ChatCreated,
            ChatUpdated,
            ChatDeleted,
            ChatsBulkChanged,
            ProjectChanged,
            RunStarted,
            RunFinished,
            RatingChanged,
            FileChanged,
            FileDeleted,
            JobChanged,
            ImageJobChanged,
            ToolServerChanged,
            ToolServerOauthChanged,
            NotificationCreated,
            NotificationChanged,
            NotificationDeleted,
            NotificationsReadAll,
            NotificationsCleared,
            ChannelUnreadChanged,
            AutomationChanged,
            AutomationRunChanged,
            MemoryChanged,
            MemoriesCleared,
            UserChanged,
            UserSettingsChanged,
            SessionRevoked,
            ModelsChanged,
            ChatMessagesChanged,
            ChatUsageUpdated,
            YjsSync,
            YjsAwareness,
            YjsSaved,
            YjsError,
            NoteChanged,
            NoteDeleted,
            NoteAccessRevoked,
            PresenceChanged,
            ChannelMessageCreated,
            ChannelMessageUpdated,
            ChannelMessageDeleted,
            ChannelMessageDelta,
            ChannelReactionChanged,
            ChannelTyping,
            ChannelChanged,
            ChannelDeleted,
            KnowledgeFileChanged,
            KnowledgeChanged,
            KnowledgeDeleted,
            CalendarEventChanged,
            CalendarChanged,
            InstanceChanged,
            BannersChanged,
            UserCreated,
            UserDeleted,
            GroupChanged,
            GroupDeleted,
            SettingsChanged,
            WebhookChanged,
        )

    /** Run events relayed on `chat:<id>` (streaming.md §3.2): decode them with `RunEvent.serializer()`. */
    val runEventSerializer: KSerializer<RunEvent> = RunEvent.serializer()
}

@Serializable data class ChatCreatedData(
    val chat: ChatSummary,
)

/** `changes` holds the changed fields with their new values (`systemPrompt` / `params` as `true`: refetch). */
@Serializable data class ChatUpdatedData(
    val chatId: String = "",
    val changes: JsonObject = JsonObject(emptyMap()),
    val updatedAt: String? = null,
)

@Serializable data class ChatDeletedData(
    val chatId: String = "",
)

/** `reason`: `archive_all`, `unarchive_all`, `delete_all`, `import`, `tags_changed`, `project_deleted`. */
@Serializable data class ChatsBulkChangedData(
    val reason: String = "",
    val count: Int = 0,
)

@Serializable data class ProjectChangedData(
    val projectId: String = "",
    val change: String = "",
    val fields: List<String> = emptyList(),
    val deletedProjectIds: List<String> = emptyList(),
)

@Serializable data class RunStartedData(
    val runId: String = "",
    val chatId: String? = null,
    val kind: String? = null,
    val messageIds: List<String> = emptyList(),
)

@Serializable data class RunFinishedData(
    val runId: String = "",
    val chatId: String? = null,
    val kind: String? = null,
    val status: String = "",
)

@Serializable data class RatingChangedData(
    val ratingId: String = "",
    val chatId: String = "",
    val messageId: String = "",
    val value: Int? = null,
)

@Serializable data class FileChangedData(
    val fileId: String = "",
    val status: String? = null,
    val error: JsonElement? = null,
    val textLength: Int? = null,
    val name: String? = null,
)

@Serializable data class FileDeletedData(
    val fileId: String = "",
)

@Serializable data class JobProgress(
    val done: Int = 0,
    val total: Int? = null,
)

@Serializable data class JobChangedData(
    val jobId: String = "",
    val kind: String = "",
    val status: String = "",
    val progress: JobProgress? = null,
)

@Serializable data class ImageJobChangedData(
    val imageJobId: String = "",
    val status: String = "",
    val imageIds: List<String> = emptyList(),
    val errorCode: String? = null,
    val chatId: String? = null,
)

@Serializable data class ToolServerChangedData(
    val toolServerId: String = "",
    val change: String = "",
    val status: String? = null,
)

@Serializable data class ToolServerOauthChangedData(
    val toolServerId: String = "",
    val connected: Boolean = false,
)

@Serializable data class NotificationChangedData(
    val notificationId: String = "",
    val readAt: String? = null,
)

@Serializable data class NotificationDeletedData(
    val notificationId: String = "",
)

@Serializable data class NotificationsReadAllData(
    val userId: String = "",
    val readAt: String? = null,
    val before: String? = null,
)

@Serializable data class NotificationsClearedData(
    val userId: String = "",
    val scope: String = "",
)

@Serializable data class ChannelUnreadChangedData(
    val channelId: String = "",
    val unreadCount: Int = 0,
    val mentionCount: Int = 0,
    val lastReadMessageId: String? = null,
)

@Serializable data class AutomationChangedData(
    val automationId: String = "",
    val action: String = "",
    val enabled: Boolean? = null,
    val nextRunAt: String? = null,
    val lastRunStatus: String? = null,
)

@Serializable data class AutomationRunChangedData(
    val automationId: String = "",
    val automationRunId: String = "",
    val status: String = "",
    val chatId: String? = null,
    val chatRunId: String? = null,
)

@Serializable data class MemoryChangedData(
    val memoryId: String = "",
    val action: String = "",
    val source: String? = null,
    val chatId: String? = null,
)

@Serializable data class MemoriesClearedData(
    val userId: String = "",
    val deletedCount: Int = 0,
)

/** `fields`: what changed (`role`, `name`, `active`, `avatar`, `groups`, ...). */
@Serializable data class UserChangedData(
    val userId: String = "",
    val fields: List<String> = emptyList(),
)

@Serializable data class UserSettingsChangedData(
    val userId: String = "",
    val version: Int = 0,
    val fields: List<String> = emptyList(),
)

/** `reason`: `sign_out`, `revoked`, `password_changed`, `deactivated`, `deleted`, `provider_logout`. */
@Serializable data class SessionRevokedData(
    val userId: String = "",
    val sessionIds: List<String> = emptyList(),
    val reason: String = "",
)

@Serializable data class ModelsChangedData(
    val reason: String = "",
    val modelIds: List<String> = emptyList(),
    val connectionId: String? = null,
)

@Serializable data class ChatMessagesChangedData(
    val chatId: String = "",
    val messageIds: List<String> = emptyList(),
    val deletedIds: List<String> = emptyList(),
    val activeLeafId: String? = null,
)

/** The chat's new running totals (features/context-usage.md rule 10; costs as its owner may see them). */
@Serializable data class ChatUsageUpdatedData(
    val chatId: String = "",
    val usageSummary: ChatUsageSummary? = null,
)

/** `kind`: `step1`, `step2`, `update`; `payload` is base64 (features/notes.md, realtime protocol). */
@Serializable data class YjsSyncData(
    val noteId: String = "",
    val kind: String = "",
    val payload: String = "",
    val ref: String? = null,
)

@Serializable data class YjsAwarenessData(
    val noteId: String = "",
    val payload: String = "",
)

@Serializable data class YjsSavedData(
    val noteId: String = "",
    val ref: String? = null,
    val seq: Int? = null,
)

@Serializable data class YjsErrorData(
    val noteId: String = "",
    val code: String = "",
    val message: String = "",
    val ref: String? = null,
)

@Serializable data class EventUser(
    val id: String = "",
    val name: String = "",
    val avatarUrl: String? = null,
)

@Serializable data class NoteChangedData(
    val noteId: String = "",
    val title: String? = null,
    val version: Int? = null,
    val updatedAt: String? = null,
    val lastEditedBy: EventUser? = null,
    val lastEditedAt: String? = null,
    val changes: List<String> = emptyList(),
)

@Serializable data class NoteDeletedData(
    val noteId: String = "",
)

@Serializable data class NoteAccessRevokedData(
    val noteId: String = "",
    val reason: String = "",
)

@Serializable data class PresenceMember(
    val userId: String = "",
    val name: String = "",
    val connections: Int = 1,
)

@Serializable data class PresenceChangedData(
    val topic: String = "",
    val members: List<PresenceMember> = emptyList(),
)

@Serializable data class ChannelMessageData(
    val channelId: String = "",
    val message: ChannelMessage,
)

@Serializable data class ChannelMessageDeletedData(
    val channelId: String = "",
    val messageId: String = "",
    val parentId: String? = null,
)

@Serializable data class ChannelMessageDeltaData(
    val channelId: String = "",
    val messageId: String = "",
    val parentId: String? = null,
    val delta: String = "",
)

@Serializable data class ChannelReaction(
    val emoji: String = "",
    val count: Int = 0,
    val userIds: List<String> = emptyList(),
)

@Serializable data class ChannelReactionChangedData(
    val channelId: String = "",
    val messageId: String = "",
    val userId: String = "",
    val emoji: String = "",
    val added: Boolean = false,
    val reactions: List<ChannelReaction> = emptyList(),
)

@Serializable data class ChannelTypingData(
    val channelId: String = "",
    val parentId: String? = null,
    val user: EventUser = EventUser(),
)

@Serializable data class ChannelChangedData(
    val channelId: String = "",
    val name: String? = null,
    val description: String? = null,
    val archived: Boolean? = null,
    val version: Int? = null,
)

@Serializable data class ChannelDeletedData(
    val channelId: String = "",
)

@Serializable data class KnowledgeFileChangedData(
    val knowledgeBaseId: String = "",
    val fileId: String = "",
    val folderId: String? = null,
    val status: String? = null,
    val error: JsonElement? = null,
    val removed: Boolean = false,
)

/** `change`: `details`, `access`, `folders`, `files`, `reindex`. */
@Serializable data class KnowledgeChangedData(
    val knowledgeBaseId: String = "",
    val version: Int? = null,
    val fileCount: Int? = null,
    val change: String = "",
)

@Serializable data class KnowledgeDeletedData(
    val knowledgeBaseId: String = "",
)

@Serializable data class CalendarEventChangedData(
    val calendarId: String = "",
    val eventId: String = "",
    val change: String = "",
    val scope: String? = null,
    val occurrenceStart: String? = null,
)

@Serializable data class CalendarChangedData(
    val calendarId: String = "",
    val change: String = "",
    val version: Int? = null,
)

/** Refetch `GET /instance`. `fields`: the public field paths that changed (`features.notes`). */
@Serializable data class InstanceChangedData(
    val section: String? = null,
    val version: Int? = null,
    val fields: List<String> = emptyList(),
)

/** Refetch `GET /banners`. `action`: `created`, `updated`, `deleted`, `reordered`, `scheduled`. */
@Serializable data class BannersChangedData(
    val action: String = "",
    val bannerIds: List<String> = emptyList(),
)

@Serializable data class UserCreatedData(
    val userId: String = "",
    val name: String = "",
    val role: String = "",
    val source: String = "",
)

@Serializable data class UserDeletedData(
    val userId: String = "",
)

@Serializable data class GroupChangedData(
    val groupId: String = "",
    val name: String = "",
    val memberCount: Int = 0,
)

@Serializable data class GroupDeletedData(
    val groupId: String = "",
)

@Serializable data class SettingsChangedData(
    val section: String = "",
    val version: Int = 0,
    val actor: EventUser? = null,
)

@Serializable data class WebhookChangedData(
    val webhookId: String = "",
    val action: String = "",
    val enabled: Boolean? = null,
    val disabledReason: String? = null,
)
