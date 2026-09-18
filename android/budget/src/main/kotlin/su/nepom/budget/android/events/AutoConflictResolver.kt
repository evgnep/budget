package su.nepom.budget.android.events

import su.nepom.budget.event.ActualEvent
import su.nepom.budget.events.synchronizer.ConflictResolver
import su.nepom.budget.model.ObjectKind

/**
 * Non-interactive resolver: keeps the version from the event that was created last (by timestamp,
 * then by coords). Good enough for a single-user multi-device setup; a manual resolution UI can
 * replace it later.
 */
class AutoConflictResolver : ConflictResolver {
    override suspend fun resolve(kind: ObjectKind, events: List<ActualEvent>): ConflictResolver.Result {
        val winner = events.maxWith(
            compareBy({ it.created }, { it.coords.source.code }, { it.coords.no })
        )
        return ConflictResolver.Result(ConflictResolver.Action.RESOLVE, winner.content)
    }
}
