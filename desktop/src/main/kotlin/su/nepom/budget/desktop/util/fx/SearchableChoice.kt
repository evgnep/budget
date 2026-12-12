package su.nepom.budget.desktop.util.fx

import javafx.application.Platform
import javafx.beans.property.SimpleObjectProperty
import org.controlsfx.control.SearchableComboBox

/**
 * The choice of a [SearchableComboBox] which does not get lost. After a choice the ControlsFX skin
 * can reset the value of the combo box to null, so read and write the choice through [value].
 */
class SearchableChoice<T : Any>(private val combo: SearchableComboBox<T>) {
    val value = SimpleObjectProperty<T?>(combo.value)

    // guards against the listener of the combo box feeding back into the value
    private var applying = false

    // the skin clears its search field, resets its selection and sets the value to null. Restoring
    // it at once starts the same again (an endless loop), so look at it later, only once
    private var settlePending = false

    init {
        combo.valueProperty().addListener { _, _, new ->
            if (applying) return@addListener
            if (new != null) {
                value.set(new)
                return@addListener
            }
            if (value.get() == null || settlePending) return@addListener
            settlePending = true
            Platform.runLater {
                settlePending = false
                val settled = combo.value
                if (settled != null) value.set(settled) else apply(value.get())
            }
        }
        value.addListener { _, _, new -> apply(new) }
    }

    private fun apply(new: T?) {
        applying = true
        combo.value = new
        applying = false
    }

    /**
     * Runs [action] when the list is closed with another value. Use it if the action is heavy or
     * rebuilds the form: the arrow keys change the value on every step, while the list is open.
     */
    fun onClosedWithNewValue(action: (T) -> Unit) {
        var previous = value.get()
        combo.showingProperty().addListener { _, _, showing ->
            if (showing) {
                previous = value.get()
            } else {
                Platform.runLater {
                    val now = value.get()
                    if (now != null && now != previous) {
                        previous = now
                        action(now)
                    }
                }
            }
        }
    }
}
