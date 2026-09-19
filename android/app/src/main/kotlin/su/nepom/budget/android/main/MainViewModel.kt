package su.nepom.budget.android.main

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import su.nepom.budget.android.di.AppReadiness

sealed interface Screen {
  data object Dashboards : Screen
  data object Settings : Screen
}


class MainViewModel(val readiness: AppReadiness): ViewModel() {
  val screen = MutableStateFlow<Screen>(Screen.Dashboards)
}