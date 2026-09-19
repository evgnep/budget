package su.nepom.budget.android

import android.annotation.SuppressLint
import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow

class BudgetApplication : Application() {

  lateinit var container: StateFlow<AppContainer?> private set

  override fun onCreate() {
    super.onCreate()
    container = AppContainer.create(this)
  }
}

val AndroidViewModel.application: BudgetApplication get() = getApplication()

val AndroidViewModel.container: AppContainer
  get() = requireNotNull(application.container.value) {
    "AppContainer is not ready, you should check it before using container in models"
  }

val application: BudgetApplication @Composable get() =
  (LocalContext.current as MainActivity).application as BudgetApplication

val containerAsStateWithLifecycle: AppContainer?
  @Composable get() = application.container.collectAsStateWithLifecycle().value

val container: AppContainer
  @SuppressLint("StateFlowValueCalledInComposition") @Composable get() =
    requireNotNull(application.container.value) {
      "AppContainer is not ready, you should check it before using container in Composable"
    }