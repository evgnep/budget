package su.nepom.budget.android.settings

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import su.nepom.budget.android.container

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
  val mainSettings: StateFlow<MainSettingsDto>
    field = MutableStateFlow(container.mainSettingsRepository.settings)

  fun save(s: MainSettingsDto) {
    viewModelScope.launch {
      container.mainSettingsRepository.save(s)
      mainSettings.value = s
    }
  }
}
