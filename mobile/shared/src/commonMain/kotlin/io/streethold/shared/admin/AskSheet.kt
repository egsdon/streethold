package io.streethold.shared.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.streethold.designsystem.FitChip
import io.streethold.designsystem.FitColors
import io.streethold.designsystem.FitPrimaryButton
import io.streethold.designsystem.FitSheet
import io.streethold.designsystem.FitTextField
import io.streethold.shared.ui.TestTags

/** What an admin is asked before something happens. [onYes] gets what was typed and the days chosen; no days is for good. */
internal class Ask(
    val title: String,
    val text: String,
    val yes: String,
    /** Names the field to type in; null for none. */
    val field: String? = null,
    val typed: String = "",
    val most: Int = 0,
    /** Whether it may stay empty. */
    val optional: Boolean = false,
    val lengths: List<Pair<Int?, String>> = emptyList(),
    val length: Int? = lengths.firstOrNull()?.first,
    val onYes: (text: String, days: Int?) -> Unit,
) {
    companion object {
        val BAN = listOf(1 to "1 day", 3 to "3 days", 5 to "5 days", 7 to "1 week", 30 to "1 month", 365 to "1 year", null to "For good")
        val PLUS = listOf(30 to "1 month", 90 to "3 months", 365 to "1 year", 3650 to "10 years")
        val MESSAGE = listOf(1 to "1 day", 3 to "3 days", 7 to "1 week", 30 to "1 month")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AskSheet(ask: Ask, onDismiss: () -> Unit) {
    var typed by remember(ask) { mutableStateOf(ask.typed) }
    var days by remember(ask) { mutableStateOf(ask.length) }
    FitSheet(
        ask.title, onDismiss, subtitle = ask.text,
        buttons = { sheet ->
            FitPrimaryButton(
                ask.yes, { sheet.close { ask.onYes(typed.trim(), days) } }, Modifier.weight(1f).testTag(TestTags.PICK_USE),
                enabled = ask.field == null || ask.optional || typed.isNotBlank(),
            )
        },
    ) {
        if (ask.lengths.isNotEmpty()) FlowRow(Modifier.padding(bottom = 14.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ask.lengths.forEach { (n, words) -> FitChip(words, days == n, { days = n }) }
        }
        if (ask.field != null) FitTextField(
            typed, { typed = if (ask.most > 0) it.take(ask.most) else it }, ask.field, Modifier.fillMaxWidth().testTag(TestTags.ADMIN_FIELD), container = FitColors.Field, maxLines = if (ask.most > 60) 4 else 1,
        )
    }
}
