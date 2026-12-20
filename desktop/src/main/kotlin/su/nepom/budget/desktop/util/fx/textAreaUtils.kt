package su.nepom.budget.desktop.util.fx

import javafx.application.Platform
import javafx.scene.control.TextArea
import javafx.scene.layout.Region
import javafx.scene.text.Text
import kotlin.math.ceil

/**
 * The text area is as high as its text, from 1 to [maxRows] rows; a longer text gets a scroll bar.
 * Long lines are wrapped.
 */
fun TextArea.growWithText(maxRows: Int) {
    isWrapText = true
    prefRowCount = 1
    val measure = Text()
    fun update() {
        val content = lookup(".content") as? Region ?: return
        val wrappingWidth = content.width - content.snappedLeftInset() - content.snappedRightInset()
        if (wrappingWidth <= 0) return
        measure.font = font
        measure.wrappingWidth = 0.0
        measure.text = "X"
        val lineHeight = measure.layoutBounds.height
        measure.wrappingWidth = wrappingWidth
        // a zero width space keeps the empty last line after a final line break
        measure.text = text.orEmpty() + "\u200B"
        val rows = ceil(measure.layoutBounds.height / lineHeight - 0.01).toInt().coerceIn(1, maxRows)
        if (prefRowCount != rows) prefRowCount = rows
    }
    textProperty().addListener { _, _, _ -> update() }
    fontProperty().addListener { _, _, _ -> update() }
    // the content node exists only after the skin is made; its width is known only after layout
    skinProperty().addListener { _, _, _ ->
        Platform.runLater {
            (lookup(".content") as? Region)?.widthProperty()?.addListener { _, _, _ -> update() }
            update()
        }
    }
}
