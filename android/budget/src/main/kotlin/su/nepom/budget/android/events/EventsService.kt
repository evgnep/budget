package su.nepom.budget.android.events

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import su.nepom.budget.Global
import su.nepom.budget.db.Db
import su.nepom.budget.event.ActualEvent
import su.nepom.budget.events.EventStoreReader
import su.nepom.budget.events.EventStoreWriter
import su.nepom.budget.events.synchronizer.EventSynchronizer
import su.nepom.budget.model.Place
import java.io.File
import java.nio.file.Path
import kotlin.io.path.exists
import kotlin.io.path.isDirectory

data class SyncResult(val imported: Int, val exported: Int, val error: String?)

/**
 * Reads events from / writes events to a plain filesystem folder (e.g. a Syncthing-managed dir).
 * Needs MANAGE_EXTERNAL_STORAGE for paths outside the app sandbox.
 */
class EventsService(
    private val db: Db,
    private val folderProvider: () -> String?,
    private val localEventsProvider: suspend (Place, Int) -> List<ActualEvent>,
) {
    suspend fun sync(): SyncResult = withContext(Dispatchers.IO) {
        val folder = folderProvider()
            ?: return@withContext SyncResult(0, 0, "Папка событий не выбрана")
        val root: Path = File(folder).toPath()
        if (!root.exists() || !root.isDirectory()) {
            return@withContext SyncResult(0, 0, "Папка не найдена: $folder")
        }
        val place = Global.currentPlace
        if (place == Place.NULL) return@withContext SyncResult(0, 0, "Не задан place")

        try {
            val exported = exportLocal(root, place)
            val importRes = EventSynchronizer(EventStoreReader(root, place), db, AutoConflictResolver())
                .synchronize()
            SyncResult(importRes.imported, exported, importRes.error)
        } catch (e: Exception) {
            SyncResult(0, 0, e.message ?: e.toString())
        }
    }

    private suspend fun exportLocal(root: Path, place: Place): Int {
        val lastOnDisk = EventStoreReader(root, Place.NULL).getMaxEventNoForSource(place) ?: 0
        val newEvents = localEventsProvider(place, lastOnDisk + 1)
        if (newEvents.isEmpty()) return 0
        EventStoreWriter(root, place).writeEvents(newEvents)
        return newEvents.size
    }
}
