package io.streethold.backend.activity

import java.util.UUID

/** Published once an imported activity is stored, so other parts can react (matching it to a planned workout). */
data class ActivityImported(val userId: UUID, val activityId: UUID)

/** Published when a better recording of the same outing has come, before the old one is deleted. */
data class ActivityReplaced(val userId: UUID, val oldId: UUID, val newId: UUID)

/** Published once an activity is deleted. */
data class ActivityDeleted(val userId: UUID, val activityId: UUID)
