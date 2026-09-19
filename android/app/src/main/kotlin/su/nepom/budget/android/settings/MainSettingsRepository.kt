package su.nepom.budget.android.settings

import su.nepom.budget.Global
import su.nepom.budget.db.Session
import su.nepom.budget.model.Place
import java.nio.file.Paths

class MainSettingsRepository private constructor(
  private val session: Session,
  settings: MainSettingsDto,
) {
  var settings = settings
    private set

  suspend fun save(settings: MainSettingsDto) {
    require(settings.isValid) { "Settings is invalid" }
    session.coroDbOp {
      propertyDao.save("creator", settings.user)
      propertyDao.save("place", settings.place.code)
      propertyDao.save("eventStoreFolder", settings.eventsFolder.toString())
    }
    Global.setCurrentUser(settings.user)
    Global.setCurrentPlace(settings.place)
    this@MainSettingsRepository.settings = settings
  }

  companion object {
    suspend operator fun invoke(session: Session): MainSettingsRepository {
      val settings = session.coroDbOp {
        MainSettingsDto(
          eventsFolder = Paths.get(propertyDao.get("eventStoreFolder") ?: ""),
          user = propertyDao.get("creator") ?: "",
          place = Place(propertyDao.get("place") ?: "")
        )
      }
      return MainSettingsRepository(session, settings)
    }
  }
}