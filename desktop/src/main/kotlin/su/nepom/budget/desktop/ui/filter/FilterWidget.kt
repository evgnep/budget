package su.nepom.budget.desktop.ui.filter

import javafx.animation.PauseTransition
import javafx.beans.property.ReadOnlyBooleanProperty
import javafx.beans.property.ReadOnlyObjectProperty
import javafx.beans.property.SimpleBooleanProperty
import javafx.beans.property.SimpleObjectProperty
import javafx.scene.Node
import javafx.util.Duration

// one filter in a FiltersPaneController. Builds its own UI (node) programmatically instead of via
// FXML - the pane assembles an arbitrary, per-screen list of these, with per-screen parameters
// (label, item source, defaults), which FXML can't express.
interface FilterWidget<T : FilterCondition> {
    val id: String
    val node: Node
    val enabledProperty: ReadOnlyBooleanProperty
    val conditionProperty: ReadOnlyObjectProperty<T>
    val isDefaultProperty: ReadOnlyBooleanProperty
    fun reset()

    // publishes the pending condition immediately, bypassing any debounce - used by
    // FiltersPaneController.reset() so a reset is never delayed
    fun flush() {}
    fun dispose() {}
}

// keeps the enabled/condition/isDefault properties and, if debounceMs > 0, coalesces rapid
// updateCondition() calls (e.g. every keystroke) via a PauseTransition before publishing to
// conditionProperty. Debounce is a property of the widget, not of the pane: text/amount fields need
// it, combo boxes and toggles don't.
abstract class AbstractFilterWidget<T : FilterCondition>(
    override val id: String,
    private val defaultCondition: T,
    debounceMs: Long = 0,
) : FilterWidget<T> {

    private val internalCondition = SimpleObjectProperty(defaultCondition)
    private val publishedCondition = SimpleObjectProperty(defaultCondition)
    private val enabled = SimpleBooleanProperty(true)
    private val isDefault = SimpleBooleanProperty(true)

    private val pause = if (debounceMs > 0)
        PauseTransition(Duration.millis(debounceMs.toDouble())).apply {
            setOnFinished { publishedCondition.value = internalCondition.value }
        }
    else null

    override val conditionProperty: ReadOnlyObjectProperty<T> get() = publishedCondition
    override val enabledProperty: ReadOnlyBooleanProperty get() = enabled
    override val isDefaultProperty: ReadOnlyBooleanProperty get() = isDefault

    protected fun updateCondition(value: T) {
        internalCondition.value = value
        isDefault.value = value == defaultCondition
        if (pause != null) pause.playFromStart() else publishedCondition.value = value
    }

    // a disabled widget is hidden by FiltersPaneController
    fun setEnabled(value: Boolean) {
        enabled.value = value
    }

    override fun flush() {
        pause?.stop()
        publishedCondition.value = internalCondition.value
    }

    override fun dispose() {
        pause?.stop()
    }
}
