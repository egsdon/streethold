package io.streethold.shared

import io.streethold.contracts.api.activity.Sport
import io.streethold.contracts.api.friends.CrewDto
import io.streethold.contracts.api.friends.FriendDto
import io.streethold.contracts.api.friends.FriendRunDto
import io.streethold.contracts.api.friends.FriendsDto
import io.streethold.contracts.api.friends.GhostDto
import io.streethold.contracts.api.friends.InviteDto
import io.streethold.contracts.api.friends.PeopleDto
import io.streethold.contracts.api.friends.PersonRowDto
import io.streethold.contracts.api.friends.RunCommentDto
import io.streethold.contracts.api.streets.StreetRunDto
import io.streethold.contracts.api.streets.StreetsStatus
import io.streethold.contracts.api.streets.TerritoryDto
import io.streethold.contracts.api.streets.TerritoryNewsDto
import io.streethold.contracts.api.streets.TownStreetsDto
import io.streethold.contracts.api.streets.WonAreaDto
import io.streethold.domain.ActivitySummary
import io.streethold.domain.AppError
import io.streethold.domain.FriendsRepository
import io.streethold.domain.MorningReminder
import io.streethold.domain.Outcome
import io.streethold.domain.ReminderSettings
import io.streethold.shared.activities.Feed
import io.streethold.shared.activities.Won
import io.streethold.shared.auth.WelcomeBook
import io.streethold.shared.auth.WelcomeChoice
import io.streethold.shared.friends.CommentDoing
import io.streethold.shared.friends.FriendsViewModel
import io.streethold.shared.friends.Said
import io.streethold.shared.friends.Thread
import io.streethold.shared.friends.Unsent
import io.streethold.shared.friends.Writing
import io.streethold.shared.friends.placeOf
import io.streethold.shared.friends.typed
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone

@OptIn(ExperimentalCoroutinesApi::class)
class FriendsTest {
    @BeforeTest
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun tearDown() = Dispatchers.resetMain()

    private val you = FriendDto("1", "You", 900, 40, you = true)
    private val ana = FriendDto("2", "Ana", 500, 60)
    private val ben = FriendDto("3", "Ben", 100, 40)

    private inner class Fake : FriendsRepository {
        var added: Outcome<FriendsDto> = Outcome.Success(FriendsDto(listOf(ana, you), opensAccounts = false))
        override suspend fun get() = Outcome.Success(FriendsDto(listOf(you), opensAccounts = false))
        override suspend fun invite(): Outcome<InviteDto> = Outcome.Failure(AppError.Network)
        override suspend fun add(code: String) = added
        override suspend fun remove(id: String) = get()
        override suspend fun shareRuns(on: Boolean, racing: Boolean?) = get()
        val answered = mutableListOf<String?>()
        val liked = mutableListOf<Pair<String, Boolean>>()
        override suspend fun likers(runId: String): Outcome<PeopleDto> = Outcome.Success(PeopleDto(listOf(PersonRowDto("2", "Ana"))))
        override suspend fun commentLikers(commentId: String): Outcome<PeopleDto> = Outcome.Failure(AppError.Network)
        override suspend fun cheerComment(commentId: String, on: Boolean): Outcome<FriendsDto> {
            liked += commentId to on
            return get()
        }
        override suspend fun say(runId: String, text: String, to: String?): Outcome<FriendsDto> {
            answered += to
            return words(text)
        }
        private fun words(text: String): Outcome<FriendsDto> =
            if (text == "Nice one") Outcome.Success(FriendsDto(listOf(you), opensAccounts = false)) else Outcome.Failure(AppError.Validation(mapOf("text" to "Write a few words")))
        val changed = mutableListOf<Pair<String, String>>()
        override suspend fun resay(commentId: String, text: String): Outcome<FriendsDto> {
            changed += commentId to text
            return words(text)
        }
        override suspend fun unsay(commentId: String) = get()
        override suspend fun ghost(runId: String): Outcome<GhostDto> = Outcome.Failure(AppError.Network)
        override suspend fun cheer(runId: String, on: Boolean) = get()
        override suspend fun crew(id: String?) = get()
        override suspend fun startCrew(name: String): Outcome<FriendsDto> =
            if (name == "Night owls") Outcome.Success(FriendsDto(listOf(you), crew = CrewDto("c", name, 5_000.0, 0.0, emptyList())))
            else Outcome.Failure(AppError.Validation(mapOf("name" to "Give it a name")))
    }

    @Test
    fun theSamePointsShareAPlace() {
        val all = listOf(ana, you, ben)
        assertEquals(listOf(1, 2, 2), all.map { placeOf(it, all) })
    }

    @Test
    fun anInviteThatFailsStaysInItsSheetWithTheReason() = runTest {
        val repo = Fake()
        val vm = FriendsViewModel(repo)
        vm.refresh()
        vm.invited("ABCDEFGH")
        repo.added = Outcome.Failure(AppError.Validation(mapOf("code" to "This invite no longer works")))
        vm.add()
        assertEquals("ABCDEFGH", vm.state.value.invited)
        assertEquals("This invite no longer works", vm.state.value.invitedError)
        repo.added = Outcome.Success(FriendsDto(listOf(ana, you), opensAccounts = false))
        vm.add()
        assertNull(vm.state.value.invited)
        assertEquals(2, vm.state.value.friends?.runners?.size)
    }

    @Test
    fun lookingForNewsHoldsUpNoButton() = runTest {
        val news = CompletableDeferred<Outcome<FriendsDto>>()
        var asked = 0
        val vm = FriendsViewModel(object : FriendsRepository by Fake() {
            override suspend fun get() = if (asked++ == 0) Outcome.Success(FriendsDto(listOf(you))) else news.await()
            override suspend fun cheer(runId: String, on: Boolean) = Outcome.Success(FriendsDto(listOf(you, ana)))
        })
        vm.refresh()
        vm.refresh()
        assertFalse(vm.state.value.busy)
        vm.cheer(FriendRunDto("run", "Ana", Instant.parse("2026-12-23T07:00:00Z")))
        assertEquals(2, vm.state.value.friends?.runners?.size)
        news.complete(Outcome.Success(FriendsDto(listOf(you))))
        assertEquals(2, vm.state.value.friends?.runners?.size, "what was asked for before the cheer knows less")
    }

    @Test
    fun wordsUnderARunShowAtOnceAndComeBackWhenTheyFail() = runTest {
        val vm = FriendsViewModel(Fake())
        assertFalse(vm.say("run", "  "))
        assertTrue(vm.say("run", "?"))
        assertEquals(Unsent(Writing("run", "?"), "Write a few words") to null, vm.state.value.unsent to vm.state.value.sending)
        assertTrue(vm.say("run", " Nice one "))
        assertEquals(null to null, vm.state.value.unsent to vm.state.value.sending)
        vm.race(FriendRunDto("run", "Ana", Instant.parse("2026-12-23T07:00:00Z")))
        assertFalse(vm.state.value.raceReady, "nothing to race without a connection")
    }

    @Test
    fun aCommentIsChangedInItsPlace() = runTest {
        val repo = Fake()
        val vm = FriendsViewModel(repo)
        vm.say("run", "?", comment = "c")
        assertEquals("c", vm.state.value.unsent?.what?.comment)
        vm.say("run", " Nice one ", comment = "c")
        assertNull(vm.state.value.unsent)
        assertEquals(listOf("c" to "?", "c" to "Nice one"), repo.changed)
    }

    @Test
    fun whatCanBeDoneWithACommentDependsOnWhoWroteItAndWhoseRunItIs() {
        val mine = RunCommentDto("1", "Me", "Thanks", you = true, by = "me")
        val hers = RunCommentDto("2", "Ana", "Nice one", by = "ana")
        assertEquals(listOf(CommentDoing.EDIT, CommentDoing.DELETE), CommentDoing.of(mine, own = false))
        assertEquals(listOf(CommentDoing.REPORT), CommentDoing.of(hers, own = false))
        assertEquals(listOf(CommentDoing.DELETE, CommentDoing.REPORT), CommentDoing.of(hers, own = true))

        val said = Said(listOf(hers, mine), own = false)
        assertEquals(said.comments, said.with(null, you))
        val new = said.with(Writing("run", "And again"), you)
        assertEquals(listOf("2", "1", ""), new.map { it.id }, "what is on its way stands at the end")
        assertEquals(listOf("Nice one", "Thank you"), said.with(Writing("run", "Thank you", comment = "1"), you).map { it.text })
    }

    @Test
    fun answersStandUnderTheirComment() {
        fun c(id: String, to: String? = null) = RunCommentDto(id, "Ana", id, to = to)
        val all = listOf(c("a"), c("b"), c("a1", "a"), c("lost", "gone"), c("a2", "a"))
        assertEquals(listOf("a" to listOf("a1", "a2"), "b" to emptyList(), "lost" to emptyList()), Thread.of(all).map { t -> t.top.id to t.answers.map { it.id } })
        val sending = Said(all, own = false).with(Writing("run", "Me too", to = "a1"), you)
        assertEquals(listOf("a1", "a2", ""), Thread.of(sending).first().answers.map { it.id }, "an answer to an answer, on its way")
    }

    @Test
    fun aCommentIsAnsweredAndLiked() = runTest {
        val repo = Fake()
        val vm = FriendsViewModel(repo)
        vm.say("run", "?", to = "c")
        assertEquals("c", vm.state.value.unsent?.what?.to)
        vm.say("run", "Nice one", to = "c")
        assertEquals(listOf<String?>("c", "c"), repo.answered)
        vm.cheer(RunCommentDto("c", "Ana", "Hi"))
        vm.cheer(RunCommentDto("c", "Ana", "Hi", liked = true))
        assertEquals(listOf("c" to true, "c" to false), repo.liked)
    }

    @Test
    fun whoLikesItOpensAndCloses() = runTest {
        val vm = FriendsViewModel(Fake())
        vm.likers("run", 3)
        assertEquals(listOf("Ana"), vm.state.value.likers?.people?.map { it.name })
        assertEquals(3, vm.state.value.likers?.total)
        vm.likers("run", 1, comment = "c")
        assertNull(vm.state.value.likers?.people)
        assertTrue(vm.state.value.likers?.error != null)
        vm.likersSeen()
        assertNull(vm.state.value.likers)
    }

    @Test
    fun theReturnKeySendsAndMakesNoEmptyLines() {
        assertEquals("Nice" to false, typed("Nic", "Nice"))
        assertEquals("Nice" to true, typed("Nice", "Nice\n"))
        assertEquals("Nice" to true, typed("Nice", "Ni\nce"))
        assertEquals("" to true, typed("", "\n"))
        assertEquals("Nice one Ana" to false, typed("", "Nice one\n\n Ana\n"), "pasted")
    }

    @Test
    fun theFeedHasEveryonesRunsByWeek() {
        fun own(day: String) = ActivitySummary(
            id = day, sport = Sport.RUNNING, subSport = null, name = "Run", startAt = Instant.parse("${day}T07:00:00Z"), utcOffsetS = 0,
            elapsedS = 1800.0, movingS = 1800.0, distanceM = 5000.0, avgSpeedMps = null, avgHr = null, totalAscentM = null, trainingLoad = null, polyline = null,
        )
        fun theirs(day: String) = FriendRunDto("ana $day", "Ana", Instant.parse("${day}T18:00:00Z"), 0, 6000.0, 2000.0)
        val mine = listOf(own("2026-12-22"), own("2026-12-16"), own("2026-12-09"))
        val anas = listOf(theirs("2026-12-22"), theirs("2026-12-21"), theirs("2026-12-11"))
        val all = Feed.weeks(mine, more = false, anas, TimeZone.UTC)
        assertEquals(listOf("2026-12-21", "2026-12-14", "2026-12-07"), all.map { "${it.first}" })
        assertEquals(listOf("ana 2026-12-22", "2026-12-22", "ana 2026-12-21"), all.first().second.map { it.id })
        // The last week may lack some of yours: it waits, and hers of it too.
        assertEquals(listOf(3, 1), Feed.weeks(mine, more = true, anas, TimeZone.UTC).map { it.second.size })
        assertEquals(3, Feed.weeks(emptyList(), more = false, anas, TimeZone.UTC).sumOf { it.second.size })
        // What was taken from you comes before that day's runs; your own is on your run's card.
        fun taken(day: String, by: String?) = TerritoryNewsDto(LocalDate.parse(day), by, "2026-12-22".takeIf { by == null }, listOf(WonAreaDto("0_1", "Main Street")))
        val now = Instant.parse("2026-12-22T19:00:00Z")
        val news = Feed.weeks(mine, more = false, anas, TimeZone.UTC, listOf(taken("2026-12-22", "Ben"), taken("2026-12-21", "Ben"), taken("2026-12-22", null)), now)
        assertEquals(listOf("Ben", null, null, "Ben", null), news.first().second.map { it.taken?.by })
    }

    @Test
    fun whatARunBroughtIsItsPointsNewStreetsAndAreas() {
        val run = aRun("r", "2026-12-22T10:00:00Z")
        val area = WonAreaDto("0_1", "Main Street", "Ben")
        val town = TownStreetsDto(
            StreetsStatus.READY, runs = listOf(StreetRunDto("r", run.startAt, 700)),
            territory = TerritoryDto(news = listOf(TerritoryNewsDto(LocalDate(2026, 12, 22), runId = "r", areas = listOf(area)), TerritoryNewsDto(LocalDate(2026, 12, 21), "Ben", areas = listOf(area)))),
        )
        val won = Won.of(run, town)
        assertEquals(700 to listOf(area), won.streets?.newM to won.areas)
        assertEquals(Won(won.points), Won.of(run, null), "the points don't wait for the town")
    }

    @Test
    fun aCrewsNameIsAskedUntilItWorks() = runTest {
        val vm = FriendsViewModel(Fake())
        vm.naming(true)
        vm.startCrew("?")
        assertEquals("Give it a name", vm.state.value.nameError)
        assertTrue(vm.state.value.naming)
        vm.startCrew(" Night owls ")
        assertFalse(vm.state.value.naming)
        assertEquals("Night owls", vm.state.value.friends?.crew?.name)
    }

    @Test
    fun aNewAccountIsWelcomedOnceAndItsChoiceOpensOnce() {
        val settings = object : ReminderSettings {
            var due = false
            override fun read() = MorningReminder()
            override fun save(reminder: MorningReminder) = Unit
            override fun welcomeDue() = due
            override fun setWelcomeDue(due: Boolean) { this.due = due }
        }
        WelcomeBook(settings).expect(true)
        val book = WelcomeBook(settings)
        assertTrue(book.due.value, "still due after the app was closed")
        book.choose(WelcomeChoice.BEGIN)
        assertFalse(book.due.value || settings.due)
        assertEquals(WelcomeChoice.BEGIN, book.take())
        assertNull(book.take())
    }
}
