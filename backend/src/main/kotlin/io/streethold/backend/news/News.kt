package io.streethold.backend.news

import io.streethold.backend.identity.Admins
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.ResponseStatus
import io.streethold.backend.common.instant
import io.streethold.backend.common.toOffsetDateTime
import io.streethold.backend.common.userId
import io.streethold.backend.common.uuid
import io.streethold.backend.friends.Notices
import io.streethold.contracts.api.ApiPaths
import io.streethold.contracts.api.news.MessageDto
import io.streethold.contracts.api.news.NewsDto
import java.time.Clock
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant
import kotlin.time.toKotlinInstant
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.stereotype.Component
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

/** Who has the app in front of them now. In memory only: nothing keeps when someone was here. */
@Component
class Online(private val clock: Clock) {
    private val seen = ConcurrentHashMap<UUID, Instant>()

    fun here(userId: UUID) {
        seen[userId] = clock.instant().toKotlinInstant()
    }

    fun ids(): Set<UUID> {
        val since = clock.instant().toKotlinInstant() - WINDOW
        seen.values.removeIf { it < since }
        return seen.keys.toSet()
    }

    private companion object {
        /** One question of the app may get lost or be late. */
        val WINDOW = (NewsDto.EVERY_S * 5 / 2).seconds
    }
}

/** What the admins tell everyone. */
@Component
class Announcements(private val jdbc: JdbcClient, private val clock: Clock) {
    class Shown(val id: UUID, val text: String, val at: Instant, val until: Instant)

    private fun now() = clock.instant().toKotlinInstant()

    fun current(): Shown? = jdbc.sql("select id, text, at, until from announcement where until > :now order by at desc limit 1").param("now", now().toOffsetDateTime())
        .query { rs, _ -> Shown(rs.uuid("id"), rs.getString("text"), rs.instant("at"), rs.instant("until")) }.optional().orElse(null)

    fun show(text: String, days: Int) {
        end()
        jdbc.sql("insert into announcement (id, text, at, until) values (:id, :t, :now, :until)").param("id", UUID.randomUUID()).param("t", text)
            .param("now", now().toOffsetDateTime()).param("until", (now() + days.days).toOffsetDateTime()).update()
    }

    /** False when none was there. */
    fun end(): Boolean = jdbc.sql("update announcement set until = :now where until > :now").param("now", now().toOffsetDateTime()).update() > 0
}

/** What an admin tells one person. */
@Component
class AdminWords(private val jdbc: JdbcClient, private val clock: Clock) {
    private fun now() = clock.instant().toKotlinInstant()

    fun tell(userId: UUID, text: String) {
        jdbc.sql("insert into admin_word (id, user_id, text, at) values (:id, :u, :t, :now)").param("id", UUID.randomUUID()).param("u", userId).param("t", text).param("now", now().toOffsetDateTime()).update()
    }

    /** The oldest not read yet. */
    fun next(userId: UUID): MessageDto? = jdbc.sql("select id, text from admin_word where user_id = :u and read_at is null order by at limit 1").param("u", userId)
        .query { rs, _ -> MessageDto(rs.uuid("id").toString(), rs.getString("text")) }.optional().orElse(null)

    fun read(userId: UUID, id: UUID) {
        jdbc.sql("update admin_word set read_at = :now where id = :id and user_id = :u and read_at is null").param("now", now().toOffsetDateTime()).param("id", id).param("u", userId).update()
    }
}

@RestController
class NewsController(
    private val announcements: Announcements,
    private val online: Online,
    private val notices: Notices,
    private val words: AdminWords,
    private val admins: Admins,
    private val jdbc: JdbcClient,
) {
    @GetMapping(ApiPaths.NEWS)
    fun news(@AuthenticationPrincipal jwt: Jwt): NewsDto {
        online.here(jwt.userId())
        val who = jwt.userId()
        return NewsDto(
            announcements.current()?.let { MessageDto(it.id.toString(), it.text) }, notices.unread(who), words.next(who),
            reports = if (admins.has(who)) jdbc.sql("select count(*) from report where done_at is null").query(Int::class.java).single() else null,
        )
    }

    @DeleteMapping(ApiPaths.NEWS_WORD)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun read(@AuthenticationPrincipal jwt: Jwt, @PathVariable id: UUID) = words.read(jwt.userId(), id)
}
