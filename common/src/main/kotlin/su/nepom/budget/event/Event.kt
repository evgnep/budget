package su.nepom.budget.event

import kotlinx.datetime.Instant
import kotlinx.serialization.Serializable
import su.nepom.budget.model.EventCoords
import su.nepom.budget.model.ObjectWithId
import su.nepom.budget.model.Uuid

@Serializable
data class Event<out T: ObjectWithId>(
    val coords: EventCoords,
    val created: Instant,
    val creator: String,
    val type: EventType,
    val basedOn: List<EventCoords>, // without this.coords.source events
    val content: T,
    val conflictResolve: List<EventCoords>? = null,
    val importedId: String? = null,
    // null for changes of the user
    val ai: AiOrigin? = null,
) {
    val uuid: Uuid get() = content.id.uuid
}

/**
 * The change was proposed by an AI agent and accepted by the user.
 */
@Serializable
data class AiOrigin(
    val comment: String = "",
    // name and version of the MCP client
    val client: String = "",
)

enum class EventType {
    NEW,
    UPDATE,
}

typealias StorableEvent = Event<StorableContent>

typealias ActualEvent = Event<ActualVersionContent>