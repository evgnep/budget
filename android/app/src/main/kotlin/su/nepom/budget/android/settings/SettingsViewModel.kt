package su.nepom.budget.android.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(private val repository: MainSettingsRepository) : ViewModel() {
  val mainSettings: StateFlow<MainSettingsDto> = repository.settings
    .filterNotNull()
    .stateIn(viewModelScope, SharingStarted.Eagerly, requireNotNull(repository.settings.value))

  fun save(s: MainSettingsDto) {
    viewModelScope.launch { repository.save(s) }
  }
}
