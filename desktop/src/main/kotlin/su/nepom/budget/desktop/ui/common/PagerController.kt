package su.nepom.budget.desktop.ui.common

import jakarta.inject.Inject
import javafx.animation.PauseTransition
import javafx.application.Platform
import javafx.fxml.FXML
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.control.TextField
import javafx.util.Duration
import su.nepom.budget.desktop.util.fx.Controller
import kotlin.math.ceil

/**
 * Reusable "from-to of total" range label + first/prev/next/last page buttons + jump-to-page field,
 * embed with fx:include (see pager.fxml). The host calls [totalCount], [pageItemCount], [reset] and [setCount].
 */
class PagerController @Inject constructor() : Controller {
    @FXML private lateinit var rangeLabel: Label
    @FXML private lateinit var firstPageButton: Button
    @FXML private lateinit var prevPageButton: Button
    @FXML private lateinit var nextPageButton: Button
    @FXML private lateinit var lastPageButton: Button
    @FXML private lateinit var pageField: TextField
    @FXML private lateinit var pageCountLabel: Label

    var pageIndex = 0
        private set

    private var pageCount = 1

    var totalCount = 0
        private set

    var pageItemCount = 0
        set(value) {
            field = value
            updateLater()
        }

    var onGoToPage: (() -> Boolean)? = null

    var pageSize = 100

    val offset: Int get() = pageIndex * pageSize

    private var updateWasPlanned = false

    // typing in pageField applies after a short pause instead of on every keystroke; Enter or
    // losing focus applies immediately (flushing any pending pause)
    private val jumpPause = PauseTransition(Duration.millis(600.0)).apply {
        setOnFinished { jumpToTypedPage() }
    }

    @FXML
    private fun initialize() {
        firstPageButton.setOnAction { requestPage(0) }
        prevPageButton.setOnAction { requestPage(pageIndex - 1) }
        nextPageButton.setOnAction { requestPage(pageIndex + 1) }
        lastPageButton.setOnAction { requestPage(pageCount - 1) }
        pageField.setOnAction { jumpPause.stop(); jumpToTypedPage() }
        pageField.focusedProperty().addListener { _, _, focused -> if (!focused) { jumpPause.stop(); jumpToTypedPage() } }
        // isFocused guard keeps update()'s own text-setting from restarting the pause
        pageField.textProperty().addListener { _, _, _ -> if (pageField.isFocused) jumpPause.playFromStart() }
    }

    private fun jumpToTypedPage() {
        val typed = pageField.text.trim().toIntOrNull()
        if (typed != null) requestPage(typed.coerceIn(1, pageCount) - 1)
        pageField.text = (pageIndex + 1).toString()
    }

    private fun requestPage(index: Int) {
        if (index < 0 || index >= pageCount || index == pageIndex) return
        val prevIndex = pageIndex
        pageIndex = index
        val ok = requireNotNull(onGoToPage) { "onGoToPage must be set before calling requestPage" }()
        if (!ok) {
            pageIndex = prevIndex
        }
    }

    fun reset() {
        pageIndex = 0
        pageCount = 1
        totalCount = 0
        pageItemCount = 0
        updateLater()
    }

    fun setCount(totalCount: Int, resetPage: Boolean) {
        this.totalCount = totalCount
        pageCount = maxOf(1, ceil(totalCount / pageSize.toDouble()).toInt())
        if (resetPage) pageIndex = 0
        else if (pageIndex >= pageCount) pageIndex = pageCount - 1
        updateLater()
    }

    private fun updateLater() {
        if (updateWasPlanned) return
        updateWasPlanned = true
        Platform.runLater {
            updateWasPlanned = false
            update()
        }
    }

    private fun update() {
        pageField.text = (pageIndex + 1).toString()
        pageCountLabel.text = "/ $pageCount"
        val from = if (totalCount == 0) 0 else pageIndex * pageSize + 1
        val to = minOf(totalCount, pageIndex * pageSize + pageItemCount)
        rangeLabel.text = "$from–$to из $totalCount"
        firstPageButton.isDisable = pageIndex <= 0
        prevPageButton.isDisable = pageIndex <= 0
        nextPageButton.isDisable = pageIndex >= pageCount - 1
        lastPageButton.isDisable = pageIndex >= pageCount - 1
    }
}
