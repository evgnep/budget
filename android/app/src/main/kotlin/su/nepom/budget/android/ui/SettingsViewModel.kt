package su.nepom.budget.android.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import su.nepom.budget.Global
import su.nepom.budget.android.uiSessionOp
import su.nepom.budget.model.Place
import java.nio.file.Path
import java.nio.file.Paths

class SettingsViewModel(application: Application) : AndroidViewModel(application) {
    val creatorName: StateFlow<String>
        field = MutableStateFlow("")

    val place: StateFlow<Place>
        field = MutableStateFlow(Place.NULL)

    val eventsFolder: StateFlow<Path>
        field = MutableStateFlow(Paths.get(""))

    init {
        viewModelScope.launch {
            uiSessionOp {
                creatorName.value = propertyDao.get("creator") ?: ""
                place.value = Place(propertyDao.get("place") ?: "")
                eventsFolder.value = Paths.get(propertyDao.get("eventStoreFolder") ?: "")
            }
            Global.setCurrentUser(creatorName.value)
            Global.setCurrentPlace(place.value)
        }
    }

    fun saveCreatorName(v: String) {
        creatorName.value = v
        Global.setCurrentUser(v)
        viewModelScope.launch {
            uiSessionOp { propertyDao.save("creator", v) }
        }
    }

    fun savePlace(v: Place) {
        place.value = v
        Global.setCurrentPlace(v)
        viewModelScope.launch {
            uiSessionOp { propertyDao.save("place", v.code) }
        }
    }

    fun saveEventsFolder(v: Path) {
        eventsFolder.value = v
        viewModelScope.launch {
            uiSessionOp { propertyDao.save("eventStoreFolder", v.toString()) }
        }
    }
}
