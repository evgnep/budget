package su.nepom.budget.android

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow
import su.nepom.budget.android.di.AppContainer

class BudgetApplication : Application() {

  lateinit var container: StateFlow<AppContainer?> private set

  override fun onCreate() {
    super.onCreate()
    container = AppContainer.create(this)
  }
}

private val application: BudgetApplication @Composable get() =
  (LocalContext.current as MainActivity).application as BudgetApplication

// Root of the composition reads the container here and passes it down as a parameter;
// nothing further down the tree should reach for it ambiently.
val containerAsStateWithLifecycle: AppContainer?
  @Composable get() = application.container.collectAsStateWithLifecycle().value