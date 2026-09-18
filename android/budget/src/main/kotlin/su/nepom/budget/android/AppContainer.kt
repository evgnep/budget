package su.nepom.budget.android

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import su.nepom.budget.Global
import su.nepom.budget.android.data.BudgetRepository
import su.nepom.budget.android.data.Settings
import su.nepom.budget.android.events.EventsService
import su.nepom.budget.db.Db
import su.nepom.budget.db.android.createAndroidDatabase
import su.nepom.budget.model.Place

/** Manual DI container, one per process. */
class AppContainer(private val context: Context) {
    val settings = Settings(context)
    val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val readyState = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = readyState

    private val needsPlaceState = MutableStateFlow(false)
    val needsPlace: StateFlow<Boolean> = needsPlaceState

    private lateinit var db: Db

    lateinit var repository: BudgetRepository
        private set
    lateinit var events: EventsService
        private set

    /** Opens the DB off the main thread, then either asks for a place or finishes startup. */
    fun boot() {
        scope.launch {
            db = withContext(Dispatchers.IO) { createAndroidDatabase(context) }
            val place = settings.place
            if (place == null) needsPlaceState.value = true else finishStart(place)
        }
    }

    fun setPlace(place: String) {
        settings.place = place
        needsPlaceState.value = false
        scope.launch { finishStart(place) }
    }

    private suspend fun finishStart(place: String) {
        Global.setCurrentUser("")
        Global.setCurrentPlace(Place(place))
        val repo = withContext(Dispatchers.IO) { BudgetRepository(db, scope) }
        repository = repo
        events = EventsService(db, { settings.eventsFolder }, repo::localEventsFrom)
        readyState.value = true
    }
}
