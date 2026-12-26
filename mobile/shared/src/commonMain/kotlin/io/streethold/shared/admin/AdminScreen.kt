package io.streethold.shared.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.streethold.contracts.api.admin.AdminLogDto
import io.streethold.contracts.api.admin.AdminMessageRequest
import io.streethold.contracts.api.admin.AdminNameDto
import io.streethold.contracts.api.admin.AdminPersonDto
import io.streethold.contracts.api.admin.AdminPersonRequest
import io.streethold.contracts.api.admin.CrewAction
import io.streethold.contracts.api.admin.PeopleShown
import io.streethold.contracts.api.admin.PeopleSort
import io.streethold.contracts.api.admin.PersonAction
import io.streethold.contracts.api.admin.ReportAction
import io.streethold.designsystem.FitBar
import io.streethold.designsystem.FitBarChart
import io.streethold.designsystem.FitCard
import io.streethold.designsystem.FitChip
import io.streethold.designsystem.FitColors
import io.streethold.designsystem.FitIcons
import io.streethold.designsystem.FitPage
import io.streethold.designsystem.FitRow
import io.streethold.designsystem.FitSecondaryButton
import io.streethold.designsystem.FitSegments
import io.streethold.designsystem.FitSwitchRow
import io.streethold.designsystem.FitTextField
import io.streethold.designsystem.MessageBanner
import io.streethold.designsystem.RowsCard
import io.streethold.designsystem.SectionTitle
import io.streethold.designsystem.SmallNote
import io.streethold.designsystem.StatCards
import io.streethold.designsystem.StatValue
import io.streethold.designsystem.part
import io.streethold.domain.ServerClock
import io.streethold.shared.Hours
import io.streethold.shared.UiText
import io.streethold.shared.profile.rememberFileSaver
import io.streethold.shared.resolve
import io.streethold.shared.ui.BackButton
import io.streethold.shared.ui.SkyTitle
import io.streethold.shared.ui.SkyTop
import io.streethold.shared.ui.TestTags
import io.streethold.shared.ui.loadingPart
import io.streethold.shared.ui.messagePart
import kotlin.math.roundToInt
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import org.koin.compose.viewmodel.koinViewModel

enum class AdminPage(val title: String) {
    OVERVIEW("Admin"),
    NUMBERS("Numbers"),
    PEOPLE("People"),
    PERSON("Person"),
    REPORTS("Reports"),
    COMMENTS("Comments"),
    CREWS("Crews"),
    CRASHES("Crashes"),
    SERVER("Server"),
    LOG("Log"),
}

/** The admin panel, for admins only: the server refuses everyone else. [about] is whom [AdminPage.PERSON] or [AdminPage.COMMENTS] is about. */
@Composable
fun AdminScreen(page: AdminPage, about: String?, onBack: () -> Unit, onOpen: (AdminPage, String?) -> Unit) {
    val vm = koinViewModel<AdminViewModel>()
    val s by vm.state.collectAsStateWithLifecycle()
    var ask by remember { mutableStateOf<Ask?>(null) }
    LifecycleResumeEffect(page, about) {
        vm.look(page, about)
        onPauseOrDispose { }
    }
    val save = rememberFileSaver { _, error -> vm.exported(error?.let { "The file couldn't be saved." }) }
    LaunchedEffect(s.file) { s.file?.let(save) }
    val title = if (page == AdminPage.PERSON) s.person?.person?.name ?: page.title else page.title
    val open: (String) -> Unit = { onOpen(AdminPage.PERSON, it) }
    FitPage(sky = true, top = { SkyTop { SkyTitle(title, s.person?.person?.email) } }, bar = { BackButton(onBack) }, scrolledTitle = title, refreshing = false, onRefresh = { vm.look(page, about) }) {
        messagePart(s.error?.let(UiText::Plain), true, vm::dismiss)
        when (page) {
            AdminPage.OVERVIEW -> overview(s, vm, onOpen) { ask = it }
            AdminPage.NUMBERS -> numbers(s, vm)
            AdminPage.PEOPLE -> people(s, vm, open) { ask = it }
            AdminPage.PERSON -> person(s, vm, about.orEmpty(), onOpen, onBack) { ask = it }
            AdminPage.REPORTS -> reports(s, vm, open) { ask = it }
            AdminPage.COMMENTS -> comments(s, vm, about, open) { ask = it }
            AdminPage.CREWS -> crews(s, vm, open) { ask = it }
            AdminPage.CRASHES -> crashes(s)
            AdminPage.SERVER -> server(s)
            AdminPage.LOG -> log(s, vm)
        }
    }
    ask?.let { AskSheet(it) { ask = null } }
}

/** "27 Dec 14:05". */
private fun time(at: Instant): String = at.toLocalDateTime(TimeZone.currentSystemDefault()).let { "${day(it.date)} ${Hours.time(it.hour, it.minute)}" }

private fun day(at: Instant): String = day(at.toLocalDateTime(TimeZone.currentSystemDefault()).date)

private fun day(date: LocalDate): String {
    val month = date.month.name.take(3).lowercase().replaceFirstChar { it.uppercase() }
    val now = ServerClock.now().toLocalDateTime(TimeZone.currentSystemDefault()).year
    return if (date.year == now) "${date.day} $month" else "${date.day} $month ${date.year}"
}

/** Until the first answer; nothing under an error. */
private fun LazyListScope.waiting(s: AdminState) {
    if (s.error == null) loadingPart()
}

private fun LazyListScope.overview(s: AdminState, vm: AdminViewModel, onOpen: (AdminPage, String?) -> Unit, ask: (Ask) -> Unit) {
    val o = s.overview ?: return waiting(s)
    part(key = "counts") {
        StatCards(
            listOf(
                StatValue("${o.accounts}", "accounts"), StatValue("${o.newThisWeek}", "new this week"),
                StatValue("${s.online?.people?.size ?: 0}", "online now", color = if (s.online?.people.isNullOrEmpty()) FitColors.White else FitColors.Accent), StatValue("${o.outNow}", "out running now"),
                StatValue("${o.today}", "here today"), StatValue("${o.activeThisWeek}", "here this week"),
                StatValue("${o.activities}", "activities"), StatValue("${o.shutOut}", "banned"),
                StatValue("${o.plusPaid}", "bought Plus"), StatValue("${o.plusGiven}", "have Plus as a gift"),
            ),
        )
    }
    part(key = "pages", top = 28.dp) {
        fun row(page: AdminPage, value: String? = null): @Composable () -> Unit = { FitRow(page.title, Modifier.testTag(TestTags.ADMIN_PAGE + page.name), value = value, onClick = { onOpen(page, null) }) }
        RowsCard(
            listOf(
                row(AdminPage.PEOPLE), row(AdminPage.REPORTS, o.openReports.takeIf { it > 0 }?.let { "$it open" }), row(AdminPage.COMMENTS), row(AdminPage.CREWS),
                row(AdminPage.NUMBERS), row(AdminPage.CRASHES), row(AdminPage.SERVER), row(AdminPage.LOG),
            ),
        )
    }
    part(key = "message", top = 28.dp) {
        SectionTitle("Message for everyone")
        val m = o.message
        RowsCard(
            listOfNotNull<@Composable () -> Unit>(
                m?.let { { FitRow(it.text, remark = "Until ${time(it.until)}") } },
                {
                    FitRow(if (m == null) "Write one" else "Replace it", enabled = !s.busy, onClick = {
                        ask(Ask("Message for everyone", "It shows on every Home until it is closed.", "Show it", field = "Message", most = AdminMessageRequest.MOST, lengths = Ask.MESSAGE, length = 7) { text, days -> vm.tell(text, days ?: 7) })
                    })
                },
                m?.let { { FitRow("Take it down", enabled = !s.busy, onClick = vm::untell) } },
            ),
        )
    }
    part(key = "switches", top = 28.dp) {
        SectionTitle("Switches")
        RowsCard(
            o.switches.map { w ->
                {
                    val title = AdminWords.title(w.name)
                    FitSwitchRow(
                        title, w.on, { on -> ask(Ask(title, AdminWords.text(w.name), if (on) "Turn on" else "Turn off") { _, _ -> vm.turn(w.name, on) }) }, Modifier.testTag(TestTags.ADMIN_SWITCH + w.name.name),
                        remark = if (w.works) AdminWords.text(w.name) else AdminWords.cant(w.name, w.on), enabled = w.works && !s.busy,
                    )
                }
            },
        )
    }
}

private fun LazyListScope.numbers(s: AdminState, vm: AdminViewModel) {
    part(key = "days") { FitSegments(listOf(7 to "7 days", 30 to "30 days", 90 to "90 days"), s.days, vm::count, Modifier.fillMaxWidth()) }
    val n = s.numbers ?: return waiting(s)
    listOf("People who opened the app" to n.days.map { it.people }, "Activities" to n.days.map { it.activities }, "New accounts" to n.days.map { it.joined }).forEach { (title, values) ->
        part(key = title, top = 28.dp, like = "chart") {
            var at by remember(values.size) { mutableStateOf(values.lastIndex) }
            SectionTitle(title, remark = n.days.getOrNull(at)?.let { day(it.day) })
            FitCard {
                FitBarChart(
                    values.map { it.toDouble() }, at, { at = it }, barDescription = { "${day(n.days[it].day)}: ${values[it]}" }, valueLabel = { "${it.roundToInt()}" },
                    xLabels = mapOf(0 to day(n.days.first().day), values.lastIndex to "Today"),
                )
            }
        }
    }
    part(key = "used", top = 28.dp) {
        SectionTitle("What people use")
        val most = n.used.maxOfOrNull { it.people } ?: 0
        FitCard { n.used.sortedByDescending { it.people }.forEach { Share(AdminWords.used(it.what), it.people, most) } }
    }
    part(key = "sources", top = 28.dp) {
        SectionTitle("Where activities come from")
        val all = listOf("The app" to n.recorded, "Garmin" to n.fromGarmin, "Files" to n.fromFiles)
        FitCard { all.forEach { (what, count) -> Share(what, count, all.sumOf { it.second }) } }
    }
}

@Composable
private fun Share(what: String, n: Int, of: Int) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(what, style = MaterialTheme.typography.bodyLarge)
        Text("$n", style = MaterialTheme.typography.titleSmall)
    }
    FitBar(if (of == 0) 0f else n.toFloat() / of, Modifier.padding(bottom = 6.dp))
}

private fun LazyListScope.people(s: AdminState, vm: AdminViewModel, open: (String) -> Unit, ask: (Ask) -> Unit) {
    part(key = "search") {
        FitTextField(s.query, vm::search, "Name, username or email", Modifier.fillMaxWidth().testTag(TestTags.ADMIN_SEARCH))
        Row(Modifier.padding(top = 10.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PeopleShown.entries.forEach { FitChip(AdminWords.shown(it), s.shown == it, { vm.show(it) }) }
        }
        Row(Modifier.padding(top = 8.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PeopleSort.entries.forEach { FitChip(AdminWords.sort(it), s.sort == it, { vm.sort(it) }) }
        }
    }
    val all = s.people ?: return waiting(s)
    part(key = "people", top = 16.dp) {
        SectionTitle(AdminWords.some(all.total, "person", "people"))
        if (all.people.isNotEmpty()) RowsCard(all.people.map { p -> { FitRow(p.name, Modifier.testTag(TestTags.ADMIN_PERSON), remark = about(p), value = state(p), onClick = { open(p.id) }) } })
        if (all.people.size < all.total) FitSecondaryButton("Show more", vm::morePeople, Modifier.fillMaxWidth().padding(top = 12.dp), enabled = !s.busy)
    }
    part(key = "export", top = 28.dp) {
        FitSecondaryButton("Save as a file", { ask(Ask("Save as a file", "Names and emails of everyone. Keep it safe.", "Save") { _, _ -> vm.export() }) }, Modifier.fillMaxWidth(), enabled = !s.busy)
    }
}

private fun about(p: AdminPersonDto): String =
    listOfNotNull(p.username?.let { "@$it" } ?: p.email, AdminWords.some(p.activities, "activity", "activities"), p.lastSeenAt?.let { "here ${day(it)}" }).joinToString(", ")

private fun state(p: AdminPersonDto): String? = when {
    p.shutOut -> "Banned"
    p.online -> "Online"
    p.owner -> "Owner"
    p.admin -> "Admin"
    p.plusPaidUntil != null || p.plusGiftUntil != null -> "Plus"
    else -> null
}

private fun LazyListScope.person(s: AdminState, vm: AdminViewModel, id: String, onOpen: (AdminPage, String?) -> Unit, onGone: () -> Unit, ask: (Ask) -> Unit) {
    val d = s.person ?: return waiting(s)
    val p = d.person
    if (p.shutOut) part(key = "banned") {
        MessageBanner(listOfNotNull(p.bannedUntil?.let { "Banned until ${time(it)}" } ?: "Banned for good", p.banReason).joinToString(": "), Modifier.padding(bottom = 14.dp), isError = true)
    }
    part(key = "counts") {
        StatCards(listOf(StatValue("${p.activities}", "activities"), StatValue("${d.activitiesLately}", "in the last 30 days"), StatValue("${d.friends.size}", "friends"), StatValue("${d.comments}", "comments")))
    }
    if (p.owner) part(key = "owner", top = 20.dp) { SmallNote("The owner's account can't be changed here.") }
    else part(key = "actions", top = 28.dp) { RowsCard(actions(p, s.busy, ask) { action, text, days, confirm -> vm.change(id, action, text, days, confirm, onGone) }) }
    part(key = "account", top = 28.dp) {
        SectionTitle("Account")
        Facts(
            "Username" to (p.username?.let { "@$it" } ?: "None"), "Joined" to day(p.joinedAt), "Last here" to (p.lastSeenAt?.let(::time) ?: "Never"), "Signed in on" to AdminWords.some(d.signIns, "device", "devices"),
            "Agreed to the terms" to (d.agreedAt?.let(::day) ?: "Not yet"), "Bought Plus until" to p.plusPaidUntil?.let(::day), "Plus gift until" to p.plusGiftUntil?.let(::day),
            "Invited by" to d.invitedBy?.name, "Invited" to "${d.invited}", "Blocked by" to d.blockedBy.takeIf { it > 0 }?.let { AdminWords.some(it, "person", "people") },
        )
    }
    part(key = "use", top = 28.dp) {
        SectionTitle("Use")
        Facts(
            "Recorded in the app" to "${d.recorded}", "Last activity" to (d.lastActivityAt?.let(::day) ?: "None"), "Training plan" to yes(d.plan), "Garmin" to yes(d.garmin), "intervals.icu" to yes(d.intervals),
            "Notifications on" to d.phones.joinToString { if (it == "IOS") "iPhone" else "Android" }.ifEmpty { "None" }, "Crew" to (d.crew ?: "None"),
        )
    }
    part(key = "more", top = 28.dp) {
        RowsCard(
            listOfNotNull<@Composable () -> Unit>(
                { FitRow("Their comments", value = "${d.comments}", onClick = { onOpen(AdminPage.COMMENTS, id) }) },
                d.reports.size.takeIf { it > 0 }?.let { n -> { FitRow("Reports about them", value = "$n", remark = d.reports.first().let { r -> AdminWords.reason(r.reason) }, onClick = { onOpen(AdminPage.REPORTS, null) }) } },
            ),
        )
    }
    if (d.friends.isNotEmpty()) part(key = "friends", top = 28.dp) {
        SectionTitle("Friends")
        Names(d.friends) { onOpen(AdminPage.PERSON, it) }
    }
    if (d.log.isNotEmpty()) part(key = "log", top = 28.dp) {
        SectionTitle("What admins did")
        LogRows(d.log)
    }
}

private fun yes(it: Boolean) = if (it) "Yes" else "No"

private fun actions(p: AdminPersonDto, busy: Boolean, ask: (Ask) -> Unit, go: (PersonAction, text: String?, days: Int?, confirm: String?) -> Unit): List<@Composable () -> Unit> {
    fun row(title: String, danger: Boolean = false, tag: PersonAction? = null, question: () -> Ask): @Composable () -> Unit = {
        FitRow(title, if (tag == null) Modifier else Modifier.testTag(TestTags.ADMIN_ACTION + tag.name), onClick = { ask(question()) }, enabled = !busy, titleColor = if (danger) MaterialTheme.colorScheme.error else FitColors.White)
    }
    fun plain(title: String, text: String, action: PersonAction, danger: Boolean = false) = row(title, danger, action) { Ask(title, text, title) { _, _ -> go(action, null, null, null) } }
    return listOfNotNull(
        row("Write to them") { Ask("Write to ${p.name}", "It shows on their Home until they close it.", "Send", field = "Message", most = AdminPersonRequest.MOST_WORDS) { t, _ -> go(PersonAction.TELL, t, null, null) } },
        row(if (p.plusGiftUntil == null) "Give Plus" else "Change the Plus gift") { Ask("Give Plus", "It costs them nothing.", "Give Plus", lengths = Ask.PLUS, length = 365) { _, days -> go(PersonAction.GIVE_PLUS, null, days, null) } },
        if (p.plusGiftUntil == null) null else plain("Take Plus back", "Their gift ends now.", PersonAction.TAKE_PLUS),
        row("Change name") { Ask("Change name", "Everyone sees the new one.", "Change", field = "Name", typed = p.name) { t, _ -> go(PersonAction.RENAME, t, null, null) } },
        row("Change username") { Ask("Change username", "They sign in with the new one, or their email.", "Change", field = "Username", typed = p.username.orEmpty()) { t, _ -> go(PersonAction.SET_USERNAME, t, null, null) } },
        if (p.picture) plain("Remove picture", "Their profile picture goes.", PersonAction.CLEAR_PICTURE) else null,
        plain("Remove all comments", "Everything they wrote, with the answers to it.", PersonAction.CLEAR_COMMENTS),
        plain("Sign out", "On all their devices.", PersonAction.SIGN_OUT),
        if (p.admin) plain("Take admin away", "Only the owner can.", PersonAction.TAKE_ADMIN) else plain("Make admin", "They see everything here. Only the owner can.", PersonAction.MAKE_ADMIN),
        if (p.shutOut) plain("Lift the ban", "They are back at once.", PersonAction.LET_IN)
        else row("Ban", danger = true, tag = PersonAction.BAN) {
            Ask("Ban ${p.name}", "They can't use the app, and see for how long and why.", "Ban", field = "Reason, shown to them", most = AdminPersonRequest.MOST_REASON, optional = true, lengths = Ask.BAN, length = 7) { t, days ->
                go(if (days == null) PersonAction.BAN_FOREVER else PersonAction.BAN, t, days, null)
            }
        },
        row("Delete account", danger = true) { Ask("Delete account", "Everything of theirs, for good. Type their email: ${p.email}", "Delete", field = "Their email") { t, _ -> go(PersonAction.DELETE, null, null, t) } },
    )
}

/** Those without a value are left out. */
@Composable
private fun Facts(vararg facts: Pair<String, String?>) = RowsCard(facts.mapNotNull { (what, value) -> value?.let { { FitRow(what, value = it) } } })

@Composable
private fun Names(people: List<AdminNameDto>, open: (String) -> Unit) = RowsCard(people.map { p -> { FitRow(p.name, onClick = { open(p.id) }) } })

private fun LazyListScope.reports(s: AdminState, vm: AdminViewModel, open: (String) -> Unit, ask: (Ask) -> Unit) {
    part(key = "which") { FitSegments(listOf(false to "Open", true to "Settled"), s.settled, vm::reports, Modifier.fillMaxWidth()) }
    val all = s.reports ?: return waiting(s)
    if (all.isEmpty()) part(key = "none", top = 16.dp) { SmallNote(if (s.settled) "None settled yet" else "No open reports") }
    all.forEach { r ->
        part(key = r.id, top = 14.dp, like = "report") {
            RowsCard(
                listOfNotNull<@Composable () -> Unit>(
                    { FitRow(r.name, remark = listOfNotNull(AdminWords.reason(r.reason), time(r.at), r.by?.let { "from $it" }).joinToString(", "), onClick = { open(r.person) }) },
                    r.words?.let { { Text("“$it”", Modifier.padding(vertical = 12.dp), style = MaterialTheme.typography.bodyLarge) } },
                    r.doneAt?.let { { FitRow(AdminWords.outcome(r.outcome), remark = listOfNotNull(time(it), r.doneBy).joinToString(", ")) } },
                    if (r.doneAt != null) null else ({ FitRow("Nothing wrong", enabled = !s.busy, onClick = { vm.decide(r.id, ReportAction.KEEP) }) }),
                    if (r.doneAt != null) null else ({
                        val what = if (r.words != null) "Remove the comment" else "Clear the name"
                        FitRow(what, enabled = !s.busy, onClick = { ask(Ask(what, if (r.words != null) "It is gone for everyone." else "Their name becomes \"Runner\".", "Remove") { _, _ -> vm.decide(r.id, ReportAction.REMOVE) }) })
                    }),
                    if (r.doneAt != null) null else ({
                        FitRow("Remove and ban", enabled = !s.busy, titleColor = MaterialTheme.colorScheme.error, onClick = {
                            ask(Ask("Remove and ban", "${r.name} can't use the app, and sees for how long.", "Ban", lengths = Ask.BAN, length = 7) { _, days -> vm.decide(r.id, ReportAction.REMOVE_AND_BAN, days) })
                        })
                    }),
                ),
            )
        }
    }
}

private fun LazyListScope.comments(s: AdminState, vm: AdminViewModel, person: String?, open: (String) -> Unit, ask: (Ask) -> Unit) {
    val all = s.comments ?: return waiting(s)
    if (all.isEmpty()) part(key = "none") { SmallNote("No comments yet") }
    all.forEach { c ->
        part(key = c.id, top = 10.dp, like = "comment") {
            RowsCard(
                listOf(
                    { FitRow(c.text, remark = "${c.person.name}, ${time(c.at)}", onClick = { open(c.person.id) }) },
                    { FitRow("Remove", enabled = !s.busy, titleColor = MaterialTheme.colorScheme.error, onClick = { ask(Ask("Remove the comment", "With the answers to it.", "Remove") { _, _ -> vm.removeComment(c.id, person) }) }) },
                ),
            )
        }
    }
    if (s.moreComments) part(key = "more", top = 12.dp) { FitSecondaryButton("Show more", { vm.moreComments(person) }, Modifier.fillMaxWidth(), enabled = !s.busy) }
}

private fun LazyListScope.crews(s: AdminState, vm: AdminViewModel, open: (String) -> Unit, ask: (Ask) -> Unit) {
    val all = s.crews ?: return waiting(s)
    if (all.isEmpty()) part(key = "none") { SmallNote("No crews yet") }
    all.forEach { c ->
        part(key = c.id, top = 20.dp, like = "crew") {
            SectionTitle(c.name, remark = "Since ${day(c.since)}")
            RowsCard(
                c.members.map { m -> @Composable { FitRow(m.name, onClick = { open(m.id) }) } } + listOf<@Composable () -> Unit>(
                    { FitRow("Clear the name", enabled = !s.busy, onClick = { ask(Ask("Clear the name", "It becomes \"Crew\".", "Clear") { _, _ -> vm.changeCrew(c.id, CrewAction.CLEAR_NAME) }) }) },
                    { FitRow("Close the crew", enabled = !s.busy, titleColor = MaterialTheme.colorScheme.error, onClick = { ask(Ask("Close the crew", "It is gone for all its runners.", "Close it") { _, _ -> vm.changeCrew(c.id, CrewAction.CLOSE) }) }) },
                ),
            )
        }
    }
}

private fun LazyListScope.crashes(s: AdminState) {
    val all = s.crashes ?: return waiting(s)
    if (all.isEmpty()) part(key = "none") { SmallNote("No crashes in the last 90 days") }
    all.forEachIndexed { i, c ->
        part(key = i, top = 10.dp, like = "crash") {
            var whole by remember(c) { mutableStateOf(false) }
            FitCard(onClick = { whole = !whole }) {
                Text(c.error, style = MaterialTheme.typography.titleSmall)
                SmallNote("${AdminWords.some(c.times, "time", "times")}, ${AdminWords.some(c.people, "person", "people")}, last ${time(c.last)}, ${if (c.platform == "IOS") "iPhone" else "Android"} ${c.version}, ${c.device}", Modifier.padding(top = 4.dp))
                if (whole) SmallNote(c.stack, Modifier.padding(top = 10.dp))
            }
        }
    }
}

private fun LazyListScope.server(s: AdminState) {
    val d = s.server ?: return waiting(s)
    val minutes = (ServerClock.now() - d.upSince).inWholeMinutes
    part(key = "counts") {
        StatCards(
            listOf(
                StatValue(if (minutes < 60) "$minutes min" else if (minutes < 2880) "${minutes / 60} h" else "${minutes / 1440} days", "running"), StatValue("${d.averageMs.roundToInt()} ms", "for an answer"),
                StatValue("${d.requests}", "requests"), StatValue("${d.failed}", "failed", color = if (d.failed > 0) FitColors.Accent else FitColors.White),
            ),
        )
    }
    part(key = "room", top = 28.dp) {
        SectionTitle("Room")
        Facts("Memory" to "${AdminWords.size(d.memoryUsedMb)} of ${AdminWords.size(d.memoryMostMb)}", "Disk" to "${AdminWords.size(d.diskFreeMb)} free of ${AdminWords.size(d.diskMb)}", "Database" to AdminWords.size(d.databaseMb))
    }
    part(key = "parts", top = 28.dp) {
        SectionTitle("Set up")
        Facts(*d.parts.map { AdminWords.part(it.part) to if (it.on) "Yes" else "Not yet" }.toTypedArray())
    }
    part(key = "slow", top = 28.dp) {
        SectionTitle("Slowest addresses")
        RowsCard(d.slowest.map { a -> { FitRow(a.address, remark = "Asked ${a.times}×", value = "${a.averageMs.roundToInt()} ms") } })
    }
    part(key = "problems", top = 28.dp) {
        SectionTitle("Warnings since it started")
        if (d.problems.isEmpty()) SmallNote("None")
        else RowsCard(d.problems.map { p -> { FitRow(p.text, remark = "${time(p.at)}, ${p.where}", titleColor = if (p.error) MaterialTheme.colorScheme.error else FitColors.White) } })
    }
}

private fun LazyListScope.log(s: AdminState, vm: AdminViewModel) {
    val all = s.log ?: return waiting(s)
    part(key = "log") {
        if (all.isEmpty()) SmallNote("Nothing yet") else LogRows(all)
        if (s.moreLog) FitSecondaryButton("Show more", vm::moreLog, Modifier.fillMaxWidth().padding(top = 12.dp), enabled = !s.busy)
    }
}

@Composable
private fun LogRows(log: List<AdminLogDto>) = RowsCard(log.map { l -> { FitRow(AdminWords.did(l.action, l.about), remark = "${time(l.at)}, ${l.admin}") } })
