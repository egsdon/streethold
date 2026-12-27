package io.streethold.backend.admin

import io.streethold.contracts.api.error.ErrorCodes
import io.streethold.contracts.api.admin.AdminCommentDto
import io.streethold.contracts.api.admin.AdminPaths
import io.streethold.contracts.api.admin.AdminOverviewDto
import io.streethold.contracts.api.admin.AdminMessageRequest
import io.streethold.contracts.api.admin.Switch
import io.streethold.contracts.api.admin.AdminOnlineDto
import io.streethold.contracts.api.admin.AdminSwitchRequest
import io.streethold.contracts.api.admin.AdminLogDto
import io.streethold.contracts.api.admin.AdminPersonDto
import io.streethold.contracts.api.admin.PersonAction
import io.streethold.contracts.api.admin.AdminPersonRequest
import io.streethold.contracts.api.admin.AdminReportDto
import io.streethold.contracts.api.admin.ReportAction
import io.streethold.contracts.api.admin.AdminReportRequest
import io.streethold.contracts.api.admin.PeopleShown
import io.streethold.contracts.api.admin.PeopleSort
import io.streethold.contracts.api.admin.AdminPeopleDto
import io.streethold.contracts.api.admin.AdminPersonPageDto
import io.streethold.contracts.api.admin.AdminNameDto
import io.streethold.contracts.api.admin.Used
import io.streethold.contracts.api.admin.AdminNumbersDto
import io.streethold.contracts.api.admin.AdminServerDto
import io.streethold.contracts.api.admin.ServerPart
import io.streethold.contracts.api.admin.AdminCrewDto
import io.streethold.contracts.api.admin.CrewAction
import io.streethold.contracts.api.admin.AdminCrewRequest
import io.streethold.backend.IntegrationTest
import io.streethold.backend.decode
import io.streethold.backend.delete
import io.streethold.backend.get
import io.streethold.backend.post
import io.streethold.backend.postAction
import io.streethold.backend.put
import io.streethold.contracts.api.ApiPaths
import io.streethold.contracts.api.auth.LoginRequest
import io.streethold.contracts.api.auth.RefreshRequest
import io.streethold.contracts.api.auth.TokenResponse
import io.streethold.contracts.api.friends.CommentRequest
import io.streethold.contracts.api.news.NewsDto
import io.streethold.contracts.api.plus.PlusDto
import io.streethold.contracts.api.plus.PlusStore
import io.streethold.contracts.api.profile.ProfileDto
import io.streethold.contracts.api.safety.ReportReason
import io.streethold.contracts.api.safety.ReportRequest
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource

class AdminTest : IntegrationTest() {
    @Autowired private lateinit var jdbc: JdbcClient

    @Autowired private lateinit var bans: io.streethold.backend.identity.Bans

    private val password = "correct horse battery"

    private fun owner(): TokenResponse {
        val res = perform(post(ApiPaths.AUTH_LOGIN, LoginRequest(OWNER, password)))
        return if (res.response.status == 200) res.decode() else register(OWNER)
    }

    private fun act(admin: TokenResponse, on: TokenResponse, action: PersonAction, confirm: String? = null, text: String? = null, days: Int = 365) =
        perform(post("${AdminPaths.PEOPLE}/${on.userId}", AdminPersonRequest(action, confirm, days, text), admin.accessToken))

    private fun find(admin: TokenResponse, email: String) = perform(get(AdminPaths.PEOPLE, admin.accessToken).param("q", email)).decode<AdminPeopleDto>().people.singleOrNull()

    @Test
    fun `nobody else gets in, on any address of it`() {
        val someone = register()
        for (path in listOf(AdminPaths.OVERVIEW, AdminPaths.PEOPLE, "${AdminPaths.PEOPLE}/${someone.userId}", AdminPaths.NUMBERS, AdminPaths.SERVER, AdminPaths.LOG, AdminPaths.CREWS, AdminPaths.REPORTS, AdminPaths.COMMENTS, AdminPaths.ONLINE, "${AdminPaths.BASE}/anything")) {
            perform(get(path)).problem(401)
            perform(get(path, someone.accessToken)).problem(403)
        }
        act(someone, someone, PersonAction.MAKE_ADMIN).problem(403)
        assertEquals(200, perform(get(AdminPaths.PAGE)).response.status, "the page itself says nothing")
    }

    @Test
    fun `a banned person reads why and for how long, and is back when it ends`() {
        val owner = owner()
        val email = uniqueEmail()
        val who = register(email)
        act(owner, who, PersonAction.BAN, days = 0).problem(400)
        act(owner, who, PersonAction.BAN, days = 5, text = "x".repeat(201)).problem(400)
        assertEquals(200, act(owner, who, PersonAction.BAN, days = 5, text = " Rude\ncomments ").response.status)
        fun told(token: String = who.accessToken) = perform(get(ApiPaths.ME_PROFILE, token)).problem(403).also { assertEquals(ErrorCodes.ACCOUNT_BANNED, it.code) }
        assertEquals("Rude comments", told().detail)
        assertEquals(5.0, (told().until!! - kotlin.time.Clock.System.now()).inWholeMinutes / 1440.0, 0.01)
        // Signing in and staying so works, or nobody could tell them.
        told(perform(post(ApiPaths.AUTH_REFRESH, RefreshRequest(who.refreshToken))).decode<TokenResponse>().accessToken)
        told(perform(post(ApiPaths.AUTH_LOGIN, LoginRequest(email, password))).decode<TokenResponse>().accessToken)
        perform(put(ApiPaths.ME_PROFILE, "x", who.accessToken)).problem(403)
        assertEquals(200, perform(get(ApiPaths.ME_EXPORT, who.accessToken)).response.status, "their data is theirs")
        find(owner, email)!!.let { assertTrue(it.shutOut && it.bannedUntil != null && it.banReason == "Rude comments") }
        // Over by itself.
        jdbc.sql("update user_account set banned_until = now() - interval '1 second' where id = :u").param("u", UUID.fromString(who.userId)).update()
        bans.load()
        assertEquals(200, perform(get(ApiPaths.ME_PROFILE, who.accessToken)).response.status)
        bans.liftDue()
        assertFalse(find(owner, email)!!.shutOut)

        act(owner, who, PersonAction.BAN_FOREVER)
        assertEquals(null to null, told().let { it.until to it.detail })
        act(owner, who, PersonAction.LET_IN)
        assertEquals(200, perform(get(ApiPaths.ME_PROFILE, who.accessToken)).response.status)
    }

    @Test
    fun `a banned person can still delete their account`() {
        val who = register()
        act(owner(), who, PersonAction.BAN_FOREVER)
        assertEquals(204, perform(post(ApiPaths.ME_DELETE, io.streethold.contracts.api.account.DeleteAccountRequest(password), who.accessToken)).response.status)
    }

    @Test
    fun `an admin changes a name, a username, a picture and comments, and tells someone something`() {
        val owner = owner()
        val email = uniqueEmail()
        val who = register(email, displayName = "Ana")
        fun mine() = find(owner, email)!!
        act(owner, who, PersonAction.RENAME, text = " ").problem(400)
        act(owner, who, PersonAction.RENAME, text = "Ana B")
        val username = "ana_" + UUID.randomUUID().toString().take(8)
        act(owner, who, PersonAction.SET_USERNAME, text = "a b").problem(400)
        act(owner, who, PersonAction.SET_USERNAME, text = username.uppercase())
        assertEquals("Ana B" to username, mine().let { it.name to it.username })
        act(owner, register(), PersonAction.SET_USERNAME, text = username).problem(409)
        assertEquals(mine().id, find(owner, username)!!.id)

        fun picture() = perform(
            org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart(ApiPaths.ME_PHOTO)
                .file(org.springframework.mock.web.MockMultipartFile(ApiPaths.IMPORT_FILE_PART, "p.jpg", "image/jpeg", io.streethold.backend.testJpeg())).header("Authorization", "Bearer ${who.accessToken}"),
        )
        assertEquals(204, picture().response.status)
        assertTrue(mine().picture)
        act(owner, who, PersonAction.CLEAR_PICTURE)
        assertFalse(mine().picture)
        try {
            perform(put(AdminPaths.SWITCHES, AdminSwitchRequest(Switch.PICTURES, false), owner.accessToken))
            picture().problem(409)
        } finally {
            perform(put(AdminPaths.SWITCHES, AdminSwitchRequest(Switch.PICTURES, true), owner.accessToken))
        }

        val run = importFit(who.accessToken, io.streethold.backend.activity.FitFixtures.activity())
        repeat(3) { perform(post(ApiPaths.FRIENDS_RUN_COMMENTS.replace("{id}", run), CommentRequest("Word $it"), who.accessToken)) }
        fun said() = perform(get(AdminPaths.COMMENTS, owner.accessToken).param("person", who.userId)).decode<List<AdminCommentDto>>()
        assertEquals(listOf("Word 2", "Word 1", "Word 0"), said().map { it.text })
        assertEquals(listOf("Word 0"), perform(get(AdminPaths.COMMENTS, owner.accessToken).param("person", who.userId).param("before", "${said()[1].at}")).decode<List<AdminCommentDto>>().map { it.text })
        assertEquals(204, perform(delete(AdminPaths.comment(said().first().id), owner.accessToken)).response.status)
        perform(delete(AdminPaths.comment("${UUID.randomUUID()}"), owner.accessToken)).problem(404)
        assertEquals(2, said().size)
        act(owner, who, PersonAction.CLEAR_COMMENTS)
        assertTrue(said().isEmpty())

        fun news(token: String = who.accessToken) = perform(get(ApiPaths.NEWS, token)).decode<NewsDto>()
        assertNull(news().word)
        act(owner, who, PersonAction.TELL, text = "").problem(400)
        act(owner, who, PersonAction.TELL, text = "Please keep it friendly")
        val word = news().word!!
        assertEquals("Please keep it friendly", word.text)
        assertNull(news(owner.accessToken).word)
        perform(delete(ApiPaths.NEWS_WORD.replace("{id}", word.id), owner.accessToken))
        assertEquals(word, news().word, "only they can close it")
        perform(delete(ApiPaths.NEWS_WORD.replace("{id}", word.id), who.accessToken))
        assertNull(news().word)
        assertNull(news().reports)
        assertNotNull(news(owner.accessToken).reports)
    }

    @Test
    fun `a paused app is for admins only`() {
        val owner = owner()
        val who = register()
        try {
            perform(put(AdminPaths.SWITCHES, AdminSwitchRequest(Switch.PAUSED, true), owner.accessToken))
            assertEquals(ErrorCodes.APP_PAUSED, perform(get(ApiPaths.ME_PROFILE, who.accessToken)).problem(503).code)
            assertEquals(200, perform(get(ApiPaths.ME_PROFILE, owner.accessToken)).response.status)
        } finally {
            perform(put(AdminPaths.SWITCHES, AdminSwitchRequest(Switch.PAUSED, false), owner.accessToken))
        }
        assertEquals(200, perform(get(ApiPaths.ME_PROFILE, who.accessToken)).response.status)
    }

    @Test
    fun `the owner makes admins, who can't touch each other or the owner`() {
        val owner = owner()
        val a = register()
        val b = register()
        act(owner, a, PersonAction.MAKE_ADMIN)
        act(owner, b, PersonAction.MAKE_ADMIN)
        assertEquals(200, perform(get(AdminPaths.OVERVIEW, a.accessToken)).response.status)
        act(a, b, PersonAction.BAN).problem(409)
        act(a, b, PersonAction.TAKE_ADMIN).problem(409)
        act(a, owner, PersonAction.DELETE, OWNER).problem(409)
        act(a, a, PersonAction.SIGN_OUT).problem(409)
        act(owner, a, PersonAction.TAKE_ADMIN)
        perform(get(AdminPaths.OVERVIEW, a.accessToken)).problem(403)
    }

    @Test
    fun `whoever has the app open is online, and hears what an admin says`() {
        val owner = owner()
        val who = register()
        fun online() = perform(get(AdminPaths.ONLINE, owner.accessToken)).decode<AdminOnlineDto>().people.map { it.id }
        fun news() = perform(get(ApiPaths.NEWS, who.accessToken)).decode<NewsDto>().message
        assertFalse(who.userId in online())
        assertNull(news())
        assertTrue(who.userId in online())
        val shown = perform(get(AdminPaths.PEOPLE, owner.accessToken).param("show", "ONLINE")).decode<AdminPeopleDto>().people
        assertTrue(shown.single { it.id == who.userId }.online)

        fun tell(text: String, days: Int = 7) = perform(put(AdminPaths.MESSAGE, AdminMessageRequest(text, days), owner.accessToken))
        tell(" ").problem(400)
        tell("x".repeat(161)).problem(400)
        tell("Hello", 31).problem(400)
        perform(put(AdminPaths.MESSAGE, AdminMessageRequest("Hello"), who.accessToken)).problem(403)
        tell("Hello")
        val first = news()!!
        assertEquals(" New runs! ".trim(), tell(" New runs! ").decode<AdminOverviewDto>().message!!.text)
        assertEquals("New runs!", news()!!.text)
        assertTrue(first.id != news()!!.id)
        assertNull(perform(delete(AdminPaths.MESSAGE, owner.accessToken)).decode<AdminOverviewDto>().message)
        assertNull(news())
    }

    @Test
    fun `deleting needs their email, and leaves none in the log`() {
        val owner = owner()
        val email = uniqueEmail()
        val who = register(email)
        act(owner, who, PersonAction.DELETE, "wrong").problem(400)
        assertNotNull(find(owner, email))
        val overview = act(owner, who, PersonAction.DELETE, email).decode<AdminOverviewDto>()
        assertNull(find(owner, email))
        assertEquals("DELETE" to null, overview.log.first().let { it.action to it.about })
        perform(get(ApiPaths.ME_PROFILE, who.accessToken)).problem(401)
    }

    @Test
    fun `a report leads to the comment going, once for all who reported it`() {
        val owner = owner()
        val writer = register(displayName = "Loud")
        val run = importFit(writer.accessToken, io.streethold.backend.activity.FitFixtures.activity())
        val comment = UUID.randomUUID()
        jdbc.sql("insert into run_comment (id, activity_id, user_id, text, at) values (:c, :a, :u, 'not nice', now())")
            .param("c", comment).param("a", UUID.fromString(run)).param("u", UUID.fromString(writer.userId)).update()
        repeat(2) {
            val report = ReportRequest(writer.userId, comment.toString(), ReportReason.RUDE)
            assertEquals(204, perform(post(ApiPaths.SAFETY_REPORTS, report, register().accessToken)).response.status)
        }
        fun open() = perform(get(AdminPaths.REPORTS, owner.accessToken)).decode<List<AdminReportDto>>().filter { it.person == writer.userId }
        assertEquals(listOf("not nice", "not nice"), open().map { it.words })
        val id = open().first().id
        perform(post("${AdminPaths.REPORTS}/$id", AdminReportRequest(ReportAction.REMOVE), owner.accessToken))
        assertTrue(open().isEmpty())
        assertEquals(0, jdbc.sql("select count(*) from run_comment where id = :c").param("c", comment).query(Int::class.java).single())
        perform(post("${AdminPaths.REPORTS}/$id", AdminReportRequest(ReportAction.REMOVE), owner.accessToken)).problem(404)

        perform(post(ApiPaths.SAFETY_REPORTS, ReportRequest(writer.userId, reason = ReportReason.FAKE), register().accessToken))
        perform(post("${AdminPaths.REPORTS}/${open().single().id}", AdminReportRequest(ReportAction.REMOVE), owner.accessToken))
        assertEquals("Runner", perform(get(ApiPaths.ME_PROFILE, writer.accessToken)).decode<ProfileDto>().displayName)
        perform(post(ApiPaths.SAFETY_REPORTS, ReportRequest(writer.userId, reason = ReportReason.FAKE), register().accessToken))
        perform(post(AdminPaths.report(open().single().id), AdminReportRequest(ReportAction.REMOVE_AND_BAN, days = 7), owner.accessToken))
        assertNotNull(perform(get(ApiPaths.ME_PROFILE, writer.accessToken)).problem(403).until)
    }

    @Test
    fun `Plus is asked for with a switch, and given as a present`() {
        val owner = owner()
        val who = register()
        fun now() = perform(get(ApiPaths.ME_PLUS, who.accessToken)).decode<PlusDto>()
        fun plus() = now().active
        fun turn(switch: Switch, on: Boolean) = perform(put(AdminPaths.SWITCHES, AdminSwitchRequest(switch, on), owner.accessToken)).decode<AdminOverviewDto>()
        fun turn(on: Boolean) = listOf(Switch.PLUS_IPHONE, Switch.PLUS_ANDROID).map { turn(it, on) }.last()
        fun with(phone: PlusStore) = perform(get(ApiPaths.ME_PLUS, who.accessToken).param("phone", phone.name)).decode<PlusDto>()
        try {
            // On iPhone alone: whoever has an Android phone can't pay there, and has it all.
            assertTrue(turn(Switch.PLUS_IPHONE, true).switches.let { all -> all.single { it.name == Switch.PLUS_IPHONE }.on && !all.single { it.name == Switch.PLUS_ANDROID }.on })
            assertTrue(plus(), "an app that doesn't say which phone it is on")
            assertFalse(with(PlusStore.APPLE).active)
            assertFalse(plus(), "it is remembered, for what the app doesn't say it with")
            perform(get(ApiPaths.RANK_TOWN, who.accessToken)).problem(402)
            assertTrue(with(PlusStore.GOOGLE).let { it.active && it.off })
            assertEquals(200, perform(get(ApiPaths.RANK_TOWN, who.accessToken)).response.status)
            jdbc.sql("update user_account set phone_store = null where id = cast(:u as uuid)").param("u", who.userId).update()
            assertTrue(turn(true).switches.filter { it.name == Switch.PLUS_IPHONE || it.name == Switch.PLUS_ANDROID }.all { it.on })
            assertFalse(plus())
            assertTrue(now().shows)
            act(owner, who, PersonAction.GIVE_PLUS)
            assertTrue(plus())
            act(owner, who, PersonAction.TAKE_PLUS)
            assertFalse(plus())
            // Off: everyone has everything, and nothing shows of it.
            turn(false)
            assertTrue(plus())
            assertFalse(now().shows || now().gold)
            // But whoever still pays a store finds the way to cancel.
            jdbc.sql("insert into plus (user_id, store, product, proof, until, checked_at) values (cast(:u as uuid), 'GOOGLE', 'plus_monthly', :u, now() + interval '9 days', now())").param("u", who.userId).update()
            assertTrue(now().shows && !now().gold && now().store == PlusStore.GOOGLE)
            jdbc.sql("delete from plus where user_id = cast(:u as uuid)").param("u", who.userId).update()
        } finally {
            turn(false)
            jdbc.sql("delete from server_switch").update()
        }
        assertTrue(plus())
        // No mail account here, so emails couldn't be confirmed.
        perform(put(AdminPaths.SWITCHES, AdminSwitchRequest(Switch.OPEN_SIGN_UP, true), owner.accessToken)).problem(409)
    }

    @Test
    fun `people can be narrowed down and sorted`() {
        val owner = owner()
        val mark = "z" + UUID.randomUUID().toString().take(8)
        val quiet = register(displayName = "$mark B")
        val runner = register(displayName = "$mark A")
        importFit(runner.accessToken, io.streethold.backend.activity.FitFixtures.activity())
        jdbc.sql("update refresh_token set created_at = now() - interval '40 days' where user_id = :u").param("u", UUID.fromString(quiet.userId)).update()
        fun ask(show: PeopleShown, sort: PeopleSort = PeopleSort.NEWEST, from: Int = 0) = perform(
            get(AdminPaths.PEOPLE, owner.accessToken).param("q", mark).param("show", show.name).param("sort", sort.name).param("from", "$from"),
        ).decode<AdminPeopleDto>()
        fun ids(show: PeopleShown, sort: PeopleSort = PeopleSort.NEWEST) = ask(show, sort).people.map { it.id }
        for (sort in PeopleSort.entries) assertEquals(listOf(runner.userId, quiet.userId), ids(PeopleShown.ALL, sort), "$sort")
        assertEquals(listOf(runner.userId), ids(PeopleShown.ACTIVE))
        assertEquals(listOf(quiet.userId), ids(PeopleShown.QUIET))
        assertEquals(emptyList(), ids(PeopleShown.CLOSED))
        act(owner, quiet, PersonAction.BAN_FOREVER)
        assertEquals(listOf(quiet.userId), ids(PeopleShown.CLOSED))
        act(owner, runner, PersonAction.GIVE_PLUS)
        assertEquals(listOf(runner.userId), ids(PeopleShown.PLUS))
        assertEquals(emptyList(), ids(PeopleShown.ADMINS))
        act(owner, runner, PersonAction.MAKE_ADMIN)
        assertEquals(listOf(runner.userId), ids(PeopleShown.ADMINS))
        assertEquals(2 to 1, ask(PeopleShown.ALL, from = 1).let { it.total to it.people.size })
        assertTrue(perform(get(AdminPaths.PEOPLE, owner.accessToken).param("show", "ADMINS").param("q", OWNER)).decode<AdminPeopleDto>().people.single().owner)
    }

    @Test
    fun `a person's page has counts, never routes or health`() {
        val owner = owner()
        val a = register(displayName = "Ana")
        val b = register(displayName = "Ben")
        importFit(a.accessToken, io.streethold.backend.activity.FitFixtures.activity())
        jdbc.sql("insert into friendship (user_id, friend_id, since) values (:a, :b, now()), (:b, :a, now())").param("a", UUID.fromString(a.userId)).param("b", UUID.fromString(b.userId)).update()
        act(owner, a, PersonAction.SIGN_OUT)
        val res = perform(get("${AdminPaths.PEOPLE}/${a.userId}", owner.accessToken))
        val page = res.decode<AdminPersonPageDto>()
        assertEquals(1, page.person.activities)
        assertEquals(listOf(AdminNameDto(b.userId, "Ben")), page.friends)
        assertEquals(0, page.signIns)
        assertEquals("SIGN_OUT", page.log.single().action)
        assertFalse(page.garmin || page.intervals || page.plan)
        for (word in listOf("polyline", "Hr", "weight", "startLat", "sleep")) assertFalse(word in res.response.contentAsString, word)
        perform(get("${AdminPaths.PEOPLE}/${UUID.randomUUID()}", owner.accessToken)).problem(404)
        act(owner, a, PersonAction.GIVE_PLUS)
        perform(post("${AdminPaths.PEOPLE}/${a.userId}", AdminPersonRequest(PersonAction.GIVE_PLUS, days = 0), owner.accessToken)).problem(400)
    }

    @Test
    fun `numbers go by day, and the server says how it is`() {
        val owner = owner()
        register()
        val numbers = perform(get(AdminPaths.NUMBERS, owner.accessToken).param("days", "7")).decode<AdminNumbersDto>()
        assertEquals(7, numbers.days.size)
        assertTrue(numbers.days.last().joined > 0 && numbers.days.last().people > 0)
        assertEquals(Used.entries, numbers.used.map { it.what })
        org.slf4j.LoggerFactory.getLogger("a.b.Thing").warn("It rains")
        val server = perform(get(AdminPaths.SERVER, owner.accessToken)).decode<AdminServerDto>()
        assertTrue(server.databaseMb > 0 && server.diskMb > 0, "$server")
        assertEquals(ServerPart.entries, server.parts.map { it.part })
        assertEquals("Thing" to "It rains", server.problems.first().let { it.where to it.text })
        val everyone = perform(postAction(AdminPaths.EXPORT, owner.accessToken)).decode<List<AdminPersonDto>>()
        assertEquals(perform(get(AdminPaths.OVERVIEW, owner.accessToken)).decode<AdminOverviewDto>().accounts, everyone.size)
        val log = perform(get(AdminPaths.LOG, owner.accessToken)).decode<List<AdminLogDto>>()
        assertEquals("EXPORTED", log.first().action)
        assertTrue(perform(get(AdminPaths.LOG, owner.accessToken).param("before", "${log.first().n}")).decode<List<AdminLogDto>>().none { it.n >= log.first().n })
    }

    @Test
    fun `runs from before the new name still count as recorded with the app`() {
        val devices = "(values ('FitPlatform', 'DEVELOPMENT'), ('Streethold', 'development'), ('FR965', 'GARMIN')) d (device_product, device_manufacturer)"
        assertEquals(2, jdbc.sql("select count(*) from $devices where ${AdminNumbers.RECORDED}").query(Int::class.java).single())
    }

    @Test
    fun `a crew's name goes, and so can the crew`() {
        val owner = owner()
        val who = register(displayName = "Ana")
        val crew = UUID.randomUUID()
        jdbc.sql("insert into crew (id, name, created_at) values (:c, 'Bad words', now())").param("c", crew).update()
        jdbc.sql("insert into crew_member (user_id, crew_id, joined_at) values (:u, :c, now())").param("u", UUID.fromString(who.userId)).param("c", crew).update()
        fun change(action: CrewAction) = perform(post("${AdminPaths.CREWS}/$crew", AdminCrewRequest(action), owner.accessToken)).decode<List<AdminCrewDto>>().firstOrNull { it.id == "$crew" }
        assertEquals("Crew" to listOf("Ana"), change(CrewAction.CLEAR_NAME)!!.let { c -> c.name to c.members.map { it.name } })
        assertNull(change(CrewAction.CLOSE))
    }

    @Test
    fun `comments can be turned off for everyone`() {
        val owner = owner()
        val who = register()
        val run = importFit(who.accessToken, io.streethold.backend.activity.FitFixtures.activity())
        fun say() = perform(post(ApiPaths.FRIENDS_RUN_COMMENTS.replace("{id}", run), CommentRequest("Hello"), who.accessToken))
        fun turn(on: Boolean) = perform(put(AdminPaths.SWITCHES, AdminSwitchRequest(Switch.COMMENTS, on), owner.accessToken))
        try {
            turn(false)
            say().problem(400)
            turn(true)
            assertEquals(200, say().response.status)
        } finally {
            turn(true)
            jdbc.sql("delete from server_switch").update()
        }
    }

    companion object {
        private const val OWNER = "the-owner@example.com"

        @JvmStatic
        @DynamicPropertySource
        fun admins(registry: DynamicPropertyRegistry) {
            registry.add("streethold.security.admin-emails") { OWNER }
        }
    }
}
