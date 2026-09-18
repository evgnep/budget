package su.nepom.budget.desktop.service

import jakarta.inject.Inject
import jakarta.inject.Singleton
import su.nepom.budget.Global
import su.nepom.budget.desktop.util.CheckError
import su.nepom.budget.desktop.util.CheckOk
import su.nepom.budget.desktop.util.db.CheckableDatabaseStringProperty
import su.nepom.budget.model.Place
import su.nepom.budget.model.userValidationError

@Singleton
class SettingsService @Inject constructor(
    dbService: DbService,
) {
    val creator =
        CheckableDatabaseStringProperty("creator", dbService.sessionProperty, "Имя пользователя не задано") {
            userValidationError(it)?.let { e -> CheckError(e) } ?: CheckOk
        }

    val place = CheckableDatabaseStringProperty("place", dbService.sessionProperty, "Название места не задано") {
        Place(it).validationError?.let { e -> CheckError(e) } ?: CheckOk
    }

    init {
        creator.addListenerAndCallItNow { _, _, newValue -> Global.setCurrentUser(newValue) }
        place.addListenerAndCallItNow { _, _, newValue -> Global.setCurrentPlace(Place(newValue)) }
    }
}