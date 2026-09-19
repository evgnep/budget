package su.nepom.budget.android.eventstore

import kotlinx.datetime.Instant
import su.nepom.budget.model.Place

data class EventStorePlaceInfo(val place: Place, val onDisk: Int, val inDb: Int)

sealed interface EventStoreNotification {
  data class SavedOk(val count: Int) : EventStoreNotification
  data class SyncOk(val time: Instant, val imported: Int) : EventStoreNotification
  data class Error(val message: String) : EventStoreNotification
}