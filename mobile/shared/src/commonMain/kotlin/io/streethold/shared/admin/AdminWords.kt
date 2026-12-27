package io.streethold.shared.admin

import io.streethold.contracts.api.admin.PeopleShown
import io.streethold.contracts.api.admin.PeopleSort
import io.streethold.contracts.api.admin.ServerPart
import io.streethold.contracts.api.admin.Switch
import io.streethold.contracts.api.admin.Used

/** The panel's words, the same as on the server's page. Only admins read them, so they are in English alone. */
internal object AdminWords {
    fun title(s: Switch) = when (s) {
        Switch.OPEN_SIGN_UP -> "Open sign-up"
        Switch.PLUS_IPHONE -> "Plus costs money on iPhone"
        Switch.PLUS_ANDROID -> "Plus costs money on Android"
        Switch.ALL_INVITE -> "Everyone can invite"
        Switch.COMMENTS -> "Comments"
        Switch.PICTURES -> "Pictures"
        Switch.PAUSED -> "Pause the app"
    }

    fun text(s: Switch) = when (s) {
        Switch.OPEN_SIGN_UP -> "Anyone can make an account"
        Switch.PLUS_IPHONE, Switch.PLUS_ANDROID -> "Off: free for whoever uses one"
        Switch.ALL_INVITE -> "Off: only the owner's codes let someone new in"
        Switch.COMMENTS -> "Friends can write under runs"
        Switch.PICTURES -> "People can add new ones"
        Switch.PAUSED -> "On: only admins get in"
    }

    /** Why the server can't. */
    fun cant(s: Switch, on: Boolean) = when {
        s == Switch.ALL_INVITE -> "Sign-up is open, so nobody needs a code"
        on -> "The server has no list of emails, so anyone can"
        else -> "Needs a mail account on the server"
    }

    fun used(u: Used) = when (u) {
        Used.PLAN -> "Training plan"
        Used.FRIENDS -> "Friends"
        Used.CREW -> "Crew"
        Used.SHARES_RUNS -> "Show friends their runs"
        Used.TOWN -> "Town ranking"
        Used.GARMIN -> "Garmin"
        Used.INTERVALS -> "intervals.icu"
        Used.ANDROID_PUSH -> "Android with notifications"
        Used.IPHONE_PUSH -> "iPhone with notifications"
    }

    fun part(p: ServerPart) = when (p) {
        ServerPart.MAIL -> "Email"
        ServerPart.ANDROID_PUSH -> "Notifications to Android"
        ServerPart.IPHONE_PUSH -> "Notifications to iPhone"
        ServerPart.GARMIN -> "Garmin"
        ServerPart.OWN_MAP -> "Own map"
    }

    fun shown(s: PeopleShown) = when (s) {
        PeopleShown.ALL -> "Everyone"
        PeopleShown.ACTIVE -> "Here this week"
        PeopleShown.QUIET -> "Quiet for a month"
        PeopleShown.PLUS -> "Plus"
        PeopleShown.ONLINE -> "Online now"
        PeopleShown.ADMINS -> "Admins"
        PeopleShown.CLOSED -> "Banned"
    }

    fun sort(s: PeopleSort) = when (s) {
        PeopleSort.NEWEST -> "Newest"
        PeopleSort.LAST_SEEN -> "Last here"
        PeopleSort.ACTIVITIES -> "Most active"
        PeopleSort.NAME -> "Name"
    }

    fun reason(r: String) = when (r) {
        "RUDE" -> "Rude or hateful"
        "SPAM" -> "Spam"
        "FAKE" -> "Fake runs or person"
        else -> "Something else"
    }

    fun outcome(o: String?) = when (o) {
        "KEEP" -> "Nothing wrong"
        "REMOVE" -> "Removed"
        else -> "Removed and banned"
    }

    /** What was done, before whom or what it was about. */
    fun did(action: String, about: String?): String {
        val what = when (action) {
            "SHUT_OUT", "BAN_FOREVER" -> "Banned for good"
            "BAN" -> "Banned"
            "LET_IN" -> "Lifted the ban of"
            "SIGN_OUT" -> "Signed out"
            "GIVE_PLUS" -> "Gave Plus to"
            "TAKE_PLUS" -> "Took Plus from"
            "CLEAR_NAME" -> "Cleared the name of"
            "CLEAR_PICTURE" -> "Removed the picture of"
            "CLEAR_COMMENTS" -> "Removed all comments of"
            "RENAME" -> "Renamed"
            "SET_USERNAME" -> "Changed the username of"
            "TELL" -> "Wrote to"
            "MAKE_ADMIN" -> "Made admin"
            "TAKE_ADMIN" -> "No longer admin"
            "DELETE" -> "Deleted an account"
            "REPORT_KEEP" -> "Report: nothing wrong with"
            "REPORT_REMOVE" -> "Report: removed what was reported of"
            "REPORT_REMOVE_AND_SHUT_OUT", "REPORT_REMOVE_AND_BAN" -> "Report: removed it and banned"
            "TURNED_ON" -> "Turned on"
            "TURNED_OFF" -> "Turned off"
            "EXPORTED" -> "Saved the list of people as a file"
            "CREW_CLEAR_NAME" -> "Cleared the crew name"
            "CREW_CLOSE" -> "Closed the crew"
            "MESSAGE" -> "Told everyone"
            "MESSAGE_END" -> "Took the message down"
            "COMMENT_REMOVED" -> "Removed a comment of"
            else -> action
        }
        val whom = about?.let { a -> Switch.entries.firstOrNull { it.name == a }?.let(::title) ?: a }
        return listOfNotNull(what, whom).joinToString(" ")
    }

    fun some(n: Int, one: String, many: String) = "$n ${if (n == 1) one else many}"

    fun size(mb: Int) = if (mb >= 1024) "${mb * 10L / 1024 / 10}.${mb * 10L / 1024 % 10} GB" else "$mb MB"
}
