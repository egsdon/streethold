package io.streethold.backend.plus

import io.streethold.contracts.api.admin.Switch
import io.streethold.backend.admin.Switches
import io.streethold.backend.common.ApiException
import io.streethold.backend.common.instant
import io.streethold.backend.common.toOffsetDateTime
import io.streethold.backend.common.userId
import io.streethold.backend.common.uuid
import io.streethold.backend.identity.SignUpRule
import io.streethold.contracts.api.ApiPaths
import io.streethold.contracts.api.error.ErrorCodes
import io.streethold.contracts.api.plus.AppleNoticeRequest
import io.streethold.contracts.api.plus.PlusDto
import io.streethold.contracts.api.plus.PlusGiftRequest
import io.streethold.contracts.api.plus.PlusPurchaseRequest
import io.streethold.contracts.api.plus.PlusStore
import java.time.Clock
import java.util.UUID
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlin.time.toKotlinInstant
import org.slf4j.LoggerFactory
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.oauth2.jwt.Jwt
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

/** Who has Plus: everyone while it isn't asked for, the server's owner, and whoever a store says paid. */
@Service
class PlusService(private val jdbc: JdbcClient, private val props: PlusProperties, private val signUp: SignUpRule, private val google: GooglePlay, private val switches: Switches, private val clock: Clock) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val apple = AppStore(props.app, props.appleSandbox, AppStore.appleRoot(), clock)

    private data class Paid(val store: PlusStore, val proof: String, val until: Instant, val checkedAt: Instant, val trial: Boolean)

    /** [phone]: the store of the phone that asks, which counts from now on. */
    fun of(userId: UUID, phone: PlusStore? = null): PlusDto {
        if (phone != null) {
            jdbc.sql("update user_account set phone_store = :s where id = :u and phone_store is distinct from :s").param("s", phone.name).param("u", userId).update()
        }
        val account = userId.toString()
        if (!required(userId)) {
            // A subscription goes on in its store, and has to be found to be cancelled.
            val runs = paid(userId)?.takeIf { it.until > now() }
            return PlusDto(active = true, free = true, until = runs?.until, store = runs?.store, account = account, trial = runs?.trial == true, off = true)
        }
        if (owner(userId)) return PlusDto(active = true, free = true, account = account, giveTo = giveTo(userId))
        val paid = paid(userId)?.let { again(userId, it) }
        if (paid != null && paid.until > now()) {
            return PlusDto(true, until = paid.until, store = paid.store, account = account, trial = paid.trial, giveTo = if (paid.trial) emptyList() else giveTo(userId))
        }
        val gift = jdbc.sql(
            """
            select u.plus_gift_until as until, p.display_name as giver from user_account u
            left join plus_gift g on g.user_id = u.id and g.until = u.plus_gift_until left join user_profile p on p.user_id = g.giver_id
            where u.id = :u and u.plus_gift_until > :now
            """,
        ).param("u", userId).param("now", now().toOffsetDateTime()).query { rs, _ -> rs.instant("until") to rs.getString("giver") }.optional().orElse(null)
        if (gift != null) return PlusDto(true, until = gift.first, account = account, giftFrom = gift.second)
        return PlusDto(false, until = paid?.until, store = paid?.store, account = account)
    }

    /**
     * Friends who never had Plus, for someone who pays for it and gave none in the last [PlusDto.GIFT_DAYS] days. Not from
     * a free trial, and once for each person, so that presents bring people in and don't replace paying.
     */
    private fun giveTo(userId: UUID): List<String> = jdbc.sql(
        """
        select u.id, u.email from friendship f join user_account u on u.id = f.friend_id
        where f.user_id = :u and u.status = 'ACTIVE' and u.plus_gift_until is null
          and not exists (select 1 from plus_gift g where g.user_id = u.id) and not exists (select 1 from plus s where s.user_id = u.id)
          and not exists (select 1 from plus_gift g where g.giver_id = :u and g.at > :lately)
        order by f.since
        """,
    ).param("u", userId).param("lately", (now() - PlusDto.GIFT_DAYS.days).toOffsetDateTime())
        .query { rs, _ -> rs.uuid("id").toString() to rs.getString("email") }.list().filterNot { (_, email) -> signUp.lists(email) }.map { it.first }

    @Transactional
    fun give(userId: UUID, friendId: String): PlusDto {
        // Two at once would both see that none was given yet.
        jdbc.sql("select id from user_account where id = :u for update").param("u", userId).query { _, _ -> }.list()
        if (friendId !in of(userId).giveTo) throw ApiException(HttpStatus.CONFLICT, ErrorCodes.INVALID_STATE, "You can't give them Plus now")
        val friend = UUID.fromString(friendId)
        val until = (now() + PlusDto.GIFT_DAYS.days).toOffsetDateTime()
        val given = jdbc.sql("insert into plus_gift (user_id, giver_id, at, until) values (:f, :u, :now, :until) on conflict do nothing")
            .param("f", friend).param("u", userId).param("now", now().toOffsetDateTime()).param("until", until).update()
        if (given == 0) throw ApiException(HttpStatus.CONFLICT, ErrorCodes.INVALID_STATE, "Someone was faster")
        jdbc.sql("update user_account set plus_gift_until = :until where id = :f").param("until", until).param("f", friend).update()
        return of(userId)
    }

    fun has(userId: UUID): Boolean = gift(userId) || (paid(userId)?.until ?: return false) > now()

    /** The same, after asking the store once more. */
    fun active(userId: UUID): Boolean = has(userId) || of(userId).active

    /** Those of [users] who have it, with one question to the database however many they are. */
    fun among(users: Collection<UUID>): Set<UUID> {
        if (nowhere() || users.isEmpty()) return users.toSet()
        return jdbc.sql(
            """
            select u.id, u.email, u.phone_store, coalesce(u.plus_gift_until > :now, false) or coalesce(p.until > :now, false) as has
            from user_account u left join plus p on p.user_id = u.id where u.id = any(cast(:of as uuid[]))
            """,
        ).param("now", now().toOffsetDateTime()).param("of", users.joinToString(",", "{", "}"))
            .query { rs, _ -> rs.uuid("id").takeIf { rs.getBoolean("has") || !asked(rs.getString("phone_store")) || signUp.lists(rs.getString("email")) } }.list().filterNotNull().toSet()
    }

    /** Throws for who doesn't have it. */
    fun need(userId: UUID) {
        if (!active(userId)) throw ApiException(HttpStatus.PAYMENT_REQUIRED, ErrorCodes.PLUS_NEEDED, "This is part of Streethold Plus")
    }

    fun bought(userId: UUID, store: PlusStore, proof: String): PlusDto {
        try {
            save(userId, store, ask(userId, store, proof))
        } catch (e: PurchaseRefused) {
            throw ApiException(HttpStatus.UNPROCESSABLE_CONTENT, ErrorCodes.PURCHASE_REFUSED, "This purchase doesn't count", e.message)
        } catch (e: StoreUnavailable) {
            log.warn("A purchase couldn't be checked: {}", e.message)
            throw ApiException(HttpStatus.SERVICE_UNAVAILABLE, ErrorCodes.STORE_UNAVAILABLE, "The store can't be asked right now")
        }
        return of(userId)
    }

    private fun ask(userId: UUID, store: PlusStore, proof: String): Subscription = when (store) {
        PlusStore.GOOGLE -> google.check(proof, userId)
        PlusStore.APPLE -> apple.transaction(proof).let {
            // Signed by Apple, so it says so for sure, also without its notice.
            if (it.refunded) told(AppleNotice(it))
            if (refunded(it)) throw PurchaseRefused("Apple gave the money back")
            apple.check(it, userId)
        }
    }

    private fun refunded(paid: AppleTransaction): Boolean =
        jdbc.sql("select 1 from plus_refund where transaction_id = :t").param("t", paid.id).query(Int::class.java).optional().isPresent

    /** What Apple says of a payment by itself: renewed, or given back. Only what it signed counts. */
    @Transactional
    fun told(signed: String) {
        val notice = try {
            apple.notice(signed) ?: return
        } catch (e: PurchaseRefused) {
            throw ApiException(HttpStatus.UNPROCESSABLE_CONTENT, ErrorCodes.PURCHASE_REFUSED, "This notice doesn't count", e.message)
        }
        told(notice)
    }

    @Transactional
    fun told(notice: AppleNotice) {
        val paid = notice.paid
        if (paid.refunded) {
            jdbc.sql("insert into plus_refund (transaction_id, at) values (:t, :now) on conflict do nothing").param("t", paid.id).param("now", now().toOffsetDateTime()).update()
            // A later period of the same subscription, paid since, goes on.
            jdbc.sql("update plus set until = least(until, cast(:now as timestamptz) - interval '1 second'), checked_at = :now where store = 'APPLE' and proof = :p and until <= :end")
                .param("now", now().toOffsetDateTime()).param("p", paid.original).param("end", paid.until.toOffsetDateTime()).update()
            return
        }
        if (notice.refundTakenBack) jdbc.sql("delete from plus_refund where transaction_id = :t").param("t", paid.id).update()
        // Word from before the refund, come late.
        if (refunded(paid)) return
        val account = paid.account ?: return
        if (jdbc.sql("select 1 from user_account where id = :u").param("u", account).query(Int::class.java).optional().isEmpty) return
        // Notices may come late, or about an earlier period: they never shorten what was paid.
        if ((paid(account)?.until ?: Instant.DISTANT_PAST) < paid.until) save(account, PlusStore.APPLE, apple.check(paid, account))
    }

    /**
     * Google is asked again once a day, and hourly after the end, for renewals and refunds. Apple tells of them by itself
     * ([told]), and the phone sends its newest transaction when the app opens.
     */
    private fun again(userId: UUID, paid: Paid): Paid {
        val wait = if (paid.until > now()) 1.days else 1.hours
        if (paid.store != PlusStore.GOOGLE || now() - paid.checkedAt < wait || now() - paid.until > GIVE_UP) return paid
        return try {
            save(userId, paid.store, ask(userId, paid.store, paid.proof))
            paid(userId)!!
        } catch (e: PurchaseRefused) {
            // A second ago: the end is over, also for a look in the same tick of the clock.
            jdbc.sql("update plus set until = least(until, cast(:now as timestamptz) - interval '1 second'), checked_at = :now where user_id = :u").param("now", now().toOffsetDateTime()).param("u", userId).update()
            paid(userId)!!
        } catch (e: StoreUnavailable) {
            log.warn("A subscription couldn't be checked again: {}", e.message)
            paid
        }
    }

    private fun save(userId: UUID, store: PlusStore, s: Subscription) {
        // The store said whose it is, so whoever had it here before can't be anyone else.
        jdbc.sql(
            """
            insert into plus (user_id, store, product, proof, until, checked_at, trial) values (:u, :s, :p, :proof, :until, :now, :trial)
            on conflict (user_id) do update set store = excluded.store, product = excluded.product, proof = excluded.proof, until = excluded.until, checked_at = excluded.checked_at, trial = excluded.trial
            where excluded.until >= plus.until or plus.store = excluded.store and plus.proof = excluded.proof
            """,
        ).param("u", userId).param("s", store.name).param("p", s.plan.product).param("proof", s.proof)
            .param("trial", s.trial).param("until", s.until.toOffsetDateTime()).param("now", now().toOffsetDateTime()).update()
    }

    private fun paid(userId: UUID): Paid? = jdbc.sql("select store, proof, until, checked_at, trial from plus where user_id = :u").param("u", userId)
        .query { rs, _ -> Paid(PlusStore.valueOf(rs.getString("store")), rs.getString("proof"), rs.instant("until"), rs.instant("checked_at"), rs.getBoolean("trial")) }.optional().orElse(null)

    private fun gift(userId: UUID): Boolean =
        !required(userId) || jdbc.sql("select email, plus_gift_until > :now as given from user_account where id = :u").param("now", now().toOffsetDateTime()).param("u", userId)
            .query { rs, _ -> rs.getBoolean("given") || signUp.lists(rs.getString("email")) }.optional().orElse(false)

    private fun owner(userId: UUID): Boolean = signUp.lists(jdbc.sql("select email from user_account where id = :u").param("u", userId).query(String::class.java).single())

    /** Whether Plus costs money on the phones of [store]. */
    fun costs(store: PlusStore): Boolean = switches.of(if (store == PlusStore.APPLE) Switch.PLUS_IPHONE else Switch.PLUS_ANDROID) ?: props.required

    private fun nowhere() = PlusStore.entries.none(::costs)

    /** Whether someone with this phone is asked to pay. An older app doesn't say which it is: then only when every phone is, so that nobody is asked who can't pay. */
    private fun asked(phone: String?): Boolean = PlusStore.entries.firstOrNull { it.name == phone }?.let(::costs) ?: PlusStore.entries.all(::costs)

    private fun required(userId: UUID): Boolean =
        !nowhere() && asked(jdbc.sql("select phone_store from user_account where id = :u").param("u", userId).query { rs, _ -> rs.getString(1).orEmpty() }.optional().orElse(null))

    private fun now() = clock.instant().toKotlinInstant()

    private companion object {
        /** Someone who left isn't asked about for ever. */
        val GIVE_UP = 60.days
    }
}

@RestController
class PlusController(private val plus: PlusService) {
    @GetMapping(ApiPaths.ME_PLUS)
    fun plus(@AuthenticationPrincipal jwt: Jwt, @RequestParam(required = false) phone: PlusStore?): PlusDto = plus.of(jwt.userId(), phone)

    @PostMapping(ApiPaths.ME_PLUS)
    fun bought(@AuthenticationPrincipal jwt: Jwt, @RequestBody request: PlusPurchaseRequest): PlusDto = plus.bought(jwt.userId(), request.store, request.proof)

    /** Called by the App Store, without an account: the signature is what counts. */
    @PostMapping(ApiPaths.PLUS_APPLE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun apple(@RequestBody request: AppleNoticeRequest) = plus.told(request.signedPayload)

    @PostMapping(ApiPaths.ME_PLUS_GIFTS)
    fun give(@AuthenticationPrincipal jwt: Jwt, @RequestBody request: PlusGiftRequest): PlusDto = plus.give(jwt.userId(), request.friendId)
}
