package su.nepom.budget.android.settings

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import su.nepom.budget.Global
import su.nepom.budget.db.Session
import su.nepom.budget.model.Place
import java.nio.file.Paths

class MainSettingsRepository(
  private val session: Session,
  scope: CoroutineScope,
  context: Context
) {

  val settings: StateFlow<MainSettingsDto?> field = MutableStateFlow(null)

  init {
    scope.launch {
      settings.value = session.coroDbOp {
        MainSettingsDto(
          eventsFolder = Paths.get(propertyDao.get("eventStoreFolder") ?: ""),
          user = propertyDao.get("creator") ?: "",
          place = Place(propertyDao.get("place") ?: ""),
          context = context,
        )
      }
      settings.value?.also {
        if (it.isValid) {
          Global.setCurrentUser(it.user)
          Global.setCurrentPlace(it.place)
        }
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
    this.settings.value = settings
  }
}
