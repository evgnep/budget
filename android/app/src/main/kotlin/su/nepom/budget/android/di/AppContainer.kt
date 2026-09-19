package su.nepom.budget.android.di

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import su.nepom.budget.android.settings.MainSettingsRepository
import su.nepom.budget.db.Db
import su.nepom.budget.db.Session
import su.nepom.budget.db.android.createAndroidDatabase

class AppContainer(
  private val context: Context,
  val scope: CoroutineScope,
  val db: Db,
  val uiSession: Session,
  val mainSettingsRepository: MainSettingsRepository,
) {
  companion object {
    fun create(context: Context): StateFlow<AppContainer?> {
      val stateFlow = MutableStateFlow<AppContainer?>(null)
      val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
      scope.launch {
        val db = withContext(Dispatchers.IO) { createAndroidDatabase(context) }
        val session = db.createSession(
          "ui",
          blockingMode = false,
          createEvents = true,
          autoCommit = true
        )
        val mainSettingsRepository = async { MainSettingsRepository(session) }
        stateFlow.value = AppContainer(
          context,
          scope,
          db,
          session,
          mainSettingsRepository.await()
        )
      }
      return stateFlow.asStateFlow()
    }
  }
}


