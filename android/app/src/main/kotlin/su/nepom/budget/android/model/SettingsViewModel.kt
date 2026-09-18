package su.nepom.budget.android.model

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import su.nepom.budget.Global
import su.nepom.budget.android.util.collectAsMutableStateWithLifecycle
import su.nepom.budget.android.uiSessionOp
import su.nepom.budget.model.Place
import su.nepom.budget.model.userValidationError
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    val creatorName: StateFlow<String>
        field = MutableStateFlow("")

    val place: StateFlow<Place>
        field = MutableStateFlow(Place.NULL)

    val eventsFolder: StateFlow<Path>
        field = MutableStateFlow(Paths.get(""))

    val ready: StateFlow<Boolean>
        field = MutableStateFlow(false)

    init {
        viewModelScope.launch {
            uiSessionOp {
                creatorName.value = propertyDao.get("creator") ?: ""
                place.value = Place(propertyDao.get("place") ?: "")
                eventsFolder.value = Paths.get(propertyDao.get("eventStoreFolder") ?: "")
            }
            Global.setCurrentUser(creatorName.value)
            Global.setCurrentPlace(place.value)
            ready.value = true
        }
    }

    fun save(s: SettingsState) {
        if (!s.isValid()) return
        creatorName.value = s.name.value
        Global.setCurrentUser(creatorName.value)
        place.value = s.place.value
        Global.setCurrentPlace(place.value)
        eventsFolder.value = s.eventsFolder.value
        viewModelScope.launch {
            uiSessionOp {
                propertyDao.save("creator", creatorName.value)
                propertyDao.save("place", place.value.code)
                propertyDao.save("eventStoreFolder", eventsFolder.value.toString())
            }
        }
    }
}

class SettingsState(
    val name: MutableState<String>,
    val place: MutableState<Place>,
    val eventsFolder: MutableState<Path>,
) {
    val nameError get() = userValidationError(name.value)

    val placeError get() = place.value.validationError

    val eventsFolderError
        get() =
            if (isFolderAccessible(eventsFolder.value)) null
            else "Папка несуществует или недоступна на чтение или запись"

    fun isValid(): Boolean =
        listOfNotNull(nameError, placeError, eventsFolderError).isEmpty()
}

@Composable
fun rememberSettingsState(viewModel: SettingsViewModel = viewModel()) = SettingsState(
    name = viewModel.creatorName.collectAsMutableStateWithLifecycle(),
    place = viewModel.place.collectAsMutableStateWithLifecycle(),
    eventsFolder = viewModel.eventsFolder.collectAsMutableStateWithLifecycle(),
)

private fun isFolderAccessible(path: Path): Boolean =
    path.toString().isNotBlank() && Files.isDirectory(path) &&
            Files.isReadable(path) && Files.isWritable(path)
