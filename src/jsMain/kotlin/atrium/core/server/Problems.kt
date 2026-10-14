package atrium.core.server

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Every failed request: an RFC 9457 problem from the server (README §10), or a client-side failure.
 *
 * Branch on [code] (stable), never on [title] or [detail]. Client-side codes: `network_error` ([status] 0: the server
 * could not be reached), `client.unexpected_response` (a body this client could not read; logged with the path).
 * Problem extensions are read from [raw]: [permission], [feature], [limitBytes], [upstream], [current].
 */
class ApiProblem(
    val status: Int,
    val code: String,
    val title: String,
    val detail: String? = null,
    val requestId: String? = null,
    val errors: List<FieldError> = emptyList(),
    /** The whole problem body (extensions included); empty for client-side problems. */
    val raw: JsonObject = JsonObject(emptyMap()),
    /** `Retry-After` in seconds (429, 503), when the server sent it. */
    val retryAfterSeconds: Int? = null,
) : Exception("$status $code: ${detail ?: title}") {
    /** Display text: the server's [detail] (it names the field or reason), else its [title]. */
    val text: String get() = detail?.takeIf { it.isNotBlank() } ?: title

    /** `permission_denied`: the missing permission key. */
    val permission: String? get() = raw.string("permission")

    /** `feature_disabled`: the feature that is off. */
    val feature: String? get() = raw.string("feature")

    /** `payload_too_large`: the limit in bytes. */
    val limitBytes: Long? get() = (raw["limitBytes"] as? JsonPrimitive)?.contentOrNull?.toLongOrNull()

    /** `upstream_error` / `upstream_timeout`: which upstream (`connection:<id>`, `web_search`, ...). */
    val upstream: String? get() = raw.string("upstream")

    /** `version_mismatch` (412): the stored resource, to merge or show. */
    val current: JsonObject? get() = raw["current"] as? JsonObject

    val isNetwork: Boolean get() = status == 0
    val isNotFound: Boolean get() = status == 404

    /** The session ended or there was none (401). */
    val isUnauthenticated: Boolean get() = status == 401

    /** The first field problem for [field] (`title`, `params.temperature`). */
    fun fieldError(field: String): FieldError? = errors.firstOrNull { it.field == field }

    companion object {
        const val NETWORK_ERROR = "network_error"
        const val UNEXPECTED_RESPONSE = "client.unexpected_response"

        // Shared codes (README §10); areas add their own (`chats.run_in_progress`).
        const val BAD_REQUEST = "bad_request"
        const val INVALID_CURSOR = "invalid_cursor"
        const val UNAUTHENTICATED = "unauthenticated"
        const val SESSION_EXPIRED = "session_expired"
        const val FORBIDDEN = "forbidden"
        const val PERMISSION_DENIED = "permission_denied"
        const val FEATURE_DISABLED = "feature_disabled"
        const val ACCOUNT_PENDING = "account_pending"
        const val ACCOUNT_DEACTIVATED = "account_deactivated"
        const val CSRF_REJECTED = "csrf_rejected"
        const val NOT_FOUND = "not_found"
        const val CONFLICT = "conflict"
        const val IDEMPOTENCY_IN_PROGRESS = "idempotency_in_progress"
        const val VERSION_MISMATCH = "version_mismatch"
        const val PAYLOAD_TOO_LARGE = "payload_too_large"
        const val VALIDATION_FAILED = "validation_failed"
        const val IDEMPOTENCY_KEY_REUSED = "idempotency_key_reused"
        const val RATE_LIMITED = "rate_limited"
        const val INTERNAL_ERROR = "internal_error"
        const val UPSTREAM_ERROR = "upstream_error"
        const val UNAVAILABLE = "unavailable"
        const val UPSTREAM_TIMEOUT = "upstream_timeout"

        fun network(): ApiProblem = ApiProblem(0, NETWORK_ERROR, "Can't reach the server. Check your connection and try again.")

        /**
         * The problem for a non-2xx response: the problem body when it is one, else a generic problem with the code
         * `http_<status>` (e.g. a proxy's HTML error page).
         */
        fun fromResponse(
            status: Int,
            statusText: String,
            body: String,
            retryAfter: String?,
        ): ApiProblem {
            val retry = retryAfter?.trim()?.toIntOrNull()
            val obj = runCatching { ServerJson.parseToJsonElement(body) as? JsonObject }.getOrNull()
            val code = obj?.string("code")
            if (obj == null || code == null) {
                return ApiProblem(status, "http_$status", statusText.ifBlank { "Request failed ($status)" }, retryAfterSeconds = retry)
            }
            val errors =
                runCatching {
                    obj["errors"]?.let {
                        ServerJson.decodeFromJsonElement(
                            kotlinx.serialization.builtins.ListSerializer(FieldError.serializer()),
                            it,
                        )
                    }
                }.getOrNull() ?: emptyList()
            return ApiProblem(
                status = (obj["status"] as? JsonPrimitive)?.intOrNull ?: status,
                code = code,
                title = obj.string("title") ?: statusText,
                detail = obj.string("detail"),
                requestId = obj.string("requestId"),
                errors = errors,
                raw = obj,
                retryAfterSeconds = retry,
            )
        }

        /** A stored problem (a reply's or run's `error`) as an [ApiProblem], for display and branching. */
        fun of(problem: Problem): ApiProblem =
            ApiProblem(problem.status, problem.code, problem.title, problem.detail, problem.requestId, problem.errors)
    }
}

private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
