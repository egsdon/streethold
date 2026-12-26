package io.streethold.backend.identity

import io.streethold.backend.admin.Switches
import io.streethold.backend.common.currentUserIdOrNull
import io.streethold.backend.common.instantOrNull
import io.streethold.backend.common.toOffsetDateTime
import io.streethold.backend.common.uuid
import io.streethold.backend.common.writeProblem
import io.streethold.contracts.api.ApiPaths
import io.streethold.contracts.api.admin.AdminPaths
import io.streethold.contracts.api.admin.Switch
import io.streethold.contracts.api.error.ApiProblem
import io.streethold.contracts.api.error.ErrorCodes
import jakarta.annotation.PostConstruct
import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import java.time.Clock
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.time.Instant
import kotlin.time.toKotlinInstant
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

/** [until] is null for good. */
class Ban(val until: Instant?, val reason: String?)

/**
 * Who is banned. In memory, so each request can ask without the database: one server. They stay signed in, so that the app
 * can tell them for how long and why.
 */
@Component
class Bans(private val jdbc: JdbcClient, private val clock: Clock) {
    private val banned = ConcurrentHashMap<UUID, Ban>()

    private fun now() = clock.instant().toKotlinInstant()

    @PostConstruct
    fun load() {
        jdbc.sql("select id, banned_until, ban_reason from user_account where status = 'DISABLED'")
            .query { rs, _ -> rs.uuid("id") to Ban(rs.instantOrNull("banned_until"), rs.getString("ban_reason")) }.list().forEach { (id, ban) -> banned[id] = ban }
    }

    /** Null once it is over, also when nobody lifted it yet. */
    fun of(userId: UUID): Ban? = banned[userId]?.takeIf { it.until == null || it.until > now() }

    fun set(userId: UUID, until: Instant?, reason: String?) {
        jdbc.sql("update user_account set status = 'DISABLED', banned_until = :t, ban_reason = :r where id = :u")
            .param("t", until?.toOffsetDateTime(), java.sql.Types.TIMESTAMP_WITH_TIMEZONE).param("r", reason, java.sql.Types.VARCHAR).param("u", userId).update()
        banned[userId] = Ban(until, reason)
    }

    fun lift(userId: UUID) {
        jdbc.sql("update user_account set status = 'ACTIVE', banned_until = null, ban_reason = null where id = :u").param("u", userId).update()
        banned -= userId
    }

    /** The account is gone. */
    fun forget(userId: UUID) {
        banned -= userId
    }

    /** A ban with an end is over by itself. */
    @Scheduled(fixedDelay = 60, timeUnit = TimeUnit.SECONDS)
    fun liftDue() = banned.filterValues { it.until != null && it.until <= now() }.keys.forEach(::lift)
}

/** Lets the banned do nothing but take their data and go, and everyone but admins nothing while the app is paused. */
class GateFilter(private val bans: Bans, private val switches: Switches, private val admins: Admins) : OncePerRequestFilter() {
    override fun doFilterInternal(request: HttpServletRequest, response: HttpServletResponse, chain: FilterChain) {
        val who = currentUserIdOrNull()
        if (who == null || request.requestURI in OPEN) return chain.doFilter(request, response)
        val ban = bans.of(who)
        if (ban != null) {
            return response.writeProblem(
                ApiProblem(title = "This account is banned", status = 403, code = ErrorCodes.ACCOUNT_BANNED, detail = ban.reason, until = ban.until),
            )
        }
        if (switches.of(Switch.PAUSED) == true && !request.requestURI.startsWith(AdminPaths.BASE) && !admins.has(who)) {
            return response.writeProblem(ApiProblem(title = "The app is paused", status = 503, code = ErrorCodes.APP_PAUSED, detail = "We're working on it. Try again later."))
        }
        chain.doFilter(request, response)
    }

    private companion object {
        val OPEN = setOf(ApiPaths.ME_EXPORT, ApiPaths.ME_DELETE)
    }
}
