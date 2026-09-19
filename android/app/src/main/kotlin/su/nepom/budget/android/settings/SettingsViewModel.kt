package su.nepom.budget.android.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import su.nepom.budget.android.di.AppContainer
import su.nepom.budget.android.di.viewModelFactory

class SettingsViewModel(private val repository: MainSettingsRepository) : ViewModel() {
  val mainSettings: StateFlow<MainSettingsDto>
    field = MutableStateFlow(repository.settings)

  fun save(s: MainSettingsDto) {
    viewModelScope.launch {
      repository.save(s)
      mainSettings.value = s
    }
  }

  companion object {
    fun factory(container: AppContainer) = viewModelFactory {
      SettingsViewModel(container.mainSettingsRepository)
    }
  }
}
