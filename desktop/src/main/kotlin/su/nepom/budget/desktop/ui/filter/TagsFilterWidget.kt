package su.nepom.budget.desktop.ui.filter

import javafx.collections.ListChangeListener
import javafx.collections.ObservableList
import javafx.geometry.Pos
import javafx.scene.Node
import javafx.scene.control.Label
import javafx.scene.layout.HBox
import org.controlsfx.control.CheckComboBox

// multi-select tag picker (ControlsFX CheckComboBox). Whether the host treats the checked tags as an
// include or an exclude filter is up to the host, not this widget.
class TagsFilterWidget(
    id: String,
    label: String,
    items: ObservableList<String>,
) : AbstractFilterWidget<TagsCondition>(id, TagsCondition(emptySet())) {

    private val checkComboBox = CheckComboBox(items).apply { prefWidth = 160.0 }

    override val node: Node = HBox(5.0, Label(label), checkComboBox).apply { alignment = Pos.CENTER_LEFT }

    init {
        checkComboBox.checkModel.checkedItems.addListener(
            ListChangeListener<String> { updateCondition(TagsCondition(checkComboBox.checkModel.checkedItems.toSet())) }
        )
    }

    override fun reset() {
        checkComboBox.checkModel.clearChecks()
        flush()
    }
}
