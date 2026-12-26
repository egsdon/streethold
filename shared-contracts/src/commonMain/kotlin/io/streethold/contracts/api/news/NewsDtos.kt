package io.streethold.contracts.api.news

import kotlinx.serialization.Serializable

/** `GET /news`: asked every [EVERY_S] seconds while the app is in front, which is also how the server knows who is online. */
@Serializable
data class NewsDto(
    val message: MessageDto? = null,
    /** Of `GET /notices`, those not seen yet. */
    val unread: Int = 0,
    /** From an admin to you alone, until `DELETE /news/{id}`. */
    val word: MessageDto? = null,
    /** Open reports, for admins; null for everyone else. */
    val reports: Int? = null,
) {
    companion object {
        const val EVERY_S = 60
    }
}

/** What the people behind the app tell everyone. A new one has a new [id]. */
@Serializable
data class MessageDto(val id: String, val text: String)
