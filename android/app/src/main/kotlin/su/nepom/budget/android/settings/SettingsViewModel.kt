package su.nepom.budget.android.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import su.nepom.budget.android.eventstore.EventStoreInteractor

class SettingsViewModel(
  val repository: MainSettingsRepository,
  val eventStoreInteractor: EventStoreInteractor,
) : ViewModel() {
  fun save(s: MainSettingsDto) {
    viewModelScope.launch { repository.save(s) }
  }
}
