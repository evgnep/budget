package su.nepom.budget.desktop.ui.event

import javafx.scene.control.Label
import su.nepom.budget.event.ActualEvent

// text of the "Агент" column
fun ActualEvent.agentName(): String = ai?.let { it.client.ifEmpty { "AI" } }.orEmpty()

// shows the comment of the agent above the details of an event, hides the label if there is no comment
fun Label.showAgentComment(event: ActualEvent?) {
    val comment = event?.ai?.comment.orEmpty()
    text = if (comment.isEmpty()) "" else "Комментарий агента: $comment"
    isVisible = comment.isNotEmpty()
    isManaged = comment.isNotEmpty()
}
