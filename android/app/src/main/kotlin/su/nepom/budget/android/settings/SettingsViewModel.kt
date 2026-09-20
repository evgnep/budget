package su.nepom.budget.android.settings

import androidx.lifecycle.ViewModel
import su.nepom.budget.android.eventstore.EventStoreInteractor

class SettingsViewModel(
  val repository: MainSettingsRepository,
  val eventStoreInteractor: EventStoreInteractor,
) : ViewModel() {
  // Suspend, not fire-and-forget: the caller must await completion before navigating away, so
  // that repository.settings already reflects the new (valid) values by the time MainScreen's
  // "invalid settings -> show Settings screen" check runs again.
  suspend fun save(s: MainSettingsDto) = repository.save(s)
}
