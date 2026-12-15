package su.nepom.budget.desktop.ui.coverage

import javafx.geometry.Insets
import javafx.scene.control.Alert
import javafx.scene.control.Button
import javafx.scene.control.ButtonType
import javafx.scene.control.CheckBox
import javafx.scene.control.Dialog
import javafx.scene.control.Label
import javafx.scene.control.TextField
import javafx.scene.layout.GridPane
import javafx.stage.Window
import su.nepom.budget.event.AccountContent
import su.nepom.budget.model.AccountKind

/**
 * A small form with the coverage settings of one account: priority (budget accounts only) and
 * "Не участвует в обеспеченности". Returns the changed content or null if nothing was changed.
 */
internal fun editCoverageSettings(owner: Window?, account: AccountContent): AccountContent? {
    val budget = account.kind == AccountKind.BUDGET
    val priorityField = TextField(account.coveragePriority.toString()).apply { prefColumnCount = 5 }
    val excludeCheckbox = CheckBox("Не участвует в обеспеченности").apply { isSelected = account.excludeFromCoverage }
    val grid = GridPane().apply {
        hgap = 8.0
        vgap = 8.0
        padding = Insets(10.0)
        add(Label("Счёт"), 0, 0)
        add(Label(account.name), 1, 0)
        if (budget) {
            add(Label("Приоритет обеспечения"), 0, 1)
            add(priorityField, 1, 1)
        }
        add(excludeCheckbox, 0, 2, 2, 1)
    }

    val dialog = Dialog<ButtonType>()
    dialog.initOwner(owner)
    dialog.title = "Обеспечение"
    dialog.dialogPane.content = grid
    dialog.dialogPane.buttonTypes.addAll(ButtonType.OK, ButtonType.CANCEL)
    var result: AccountContent? = null
    val okButton = dialog.dialogPane.lookupButton(ButtonType.OK) as Button
    okButton.addEventFilter(javafx.event.ActionEvent.ACTION) { event ->
        val priority = if (budget) priorityField.text.trim().toIntOrNull() else 0
        if (priority == null || priority < 0) {
            Alert(Alert.AlertType.ERROR, "Приоритет обеспечения должен быть целым числом от 0", ButtonType.OK)
                .apply { initOwner(dialog.dialogPane.scene.window) }
                .showAndWait()
            event.consume()
            return@addEventFilter
        }
        result = account.copy(coveragePriority = priority, excludeFromCoverage = excludeCheckbox.isSelected)
    }
    if (budget) dialog.setOnShown { priorityField.requestFocus() }
    val answer = dialog.showAndWait()
    return result?.takeIf { answer.orElse(null) == ButtonType.OK && it != account }
}
