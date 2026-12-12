package com.aumakua.app.core

/**
 * Typed application errors. Every variant maps to a localized user-facing
 * message (see err_* strings) so the UI never shows raw exceptions.
 */
sealed class AppError(
    val messageKey: String,
    val detail: String? = null,
) : Exception(detail ?: messageKey) {
    data class InvalidLink(val raw: String) : AppError("err_invalid_link", raw)
    data object PrivateContent : AppError("err_private")
    data object Deleted : AppError("err_deleted")
    data object NotFound : AppError("err_not_found")
    data object LoginRequired : AppError("err_login_required")
    data object RateLimited : AppError("err_rate_limited")
    data object ExpiredStory : AppError("err_expired_story")
    data object Challenge : AppError("login_challenge")
    data class PublicAccessBlocked(val stage: String) : AppError("err_public_access_blocked", stage)
    data class ExternalAccessBlocked(val stage: String) : AppError("err_external_access_blocked", stage)
    data object Network : AppError("error_network")
    data class Unknown(val raw: String) : AppError("err_unknown", raw)

    companion object {
        fun fromHttp(code: Int, body: String?): AppError = when {
            code == 429 -> RateLimited
            code == 404 -> NotFound
            body != null && body.contains("login_required") -> LoginRequired
            body != null && body.contains("challenge_required") -> Challenge
            body != null && body.contains("not authorized") -> PrivateContent
            else -> Unknown("HTTP $code")
        }

        fun fromThrowable(t: Throwable): AppError = when (t) {
            is AppError -> t
            is java.io.IOException -> Network
            else -> Unknown(t::class.java.simpleName + ": " + (t.message ?: ""))
        }
    }
}
