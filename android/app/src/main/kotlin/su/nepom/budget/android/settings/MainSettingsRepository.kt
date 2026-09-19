package su.nepom.budget.android.settings

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import su.nepom.budget.Global
import su.nepom.budget.db.Session
import su.nepom.budget.model.Place
import java.nio.file.Paths

class MainSettingsRepository(private val session: Session, scope: CoroutineScope) {
  private val settingsState = MutableStateFlow<MainSettingsDto?>(null)
  val settings: StateFlow<MainSettingsDto?> = settingsState.asStateFlow()

  init {
    scope.launch {
      settingsState.value = session.coroDbOp {
        MainSettingsDto(
          eventsFolder = Paths.get(propertyDao.get("eventStoreFolder") ?: ""),
          user = propertyDao.get("creator") ?: "",
          place = Place(propertyDao.get("place") ?: "")
        )
      }
    }
  }

  suspend fun save(settings: MainSettingsDto) {
    require(settings.isValid) { "Settings is invalid" }
    session.coroDbOp {
      propertyDao.save("creator", settings.user)
      propertyDao.save("place", settings.place.code)
      propertyDao.save("eventStoreFolder", settings.eventsFolder.toString())
    }

    Global.setCurrentUser(settings.user)
    Global.setCurrentPlace(settings.place)
    settingsState.value = settings
  }
}
