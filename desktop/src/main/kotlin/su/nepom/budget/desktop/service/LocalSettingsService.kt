package su.nepom.budget.desktop.service

import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javafx.animation.PauseTransition
import javafx.application.Platform
import javafx.collections.ListChangeListener
import javafx.collections.ObservableList
import javafx.event.EventTarget
import javafx.scene.Node
import javafx.scene.control.Control
import javafx.scene.control.SplitPane
import javafx.scene.control.TableColumnBase
import javafx.scene.control.TableView
import javafx.scene.control.TreeTableView
import javafx.scene.control.skin.TableHeaderRow
import javafx.scene.input.MouseEvent
import javafx.stage.Screen
import javafx.stage.Stage
import javafx.stage.WindowEvent
import javafx.util.Duration
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.nio.file.Path
import kotlin.io.path.notExists
import kotlin.io.path.readText
import kotlin.io.path.writeText

private val logger = KotlinLogging.logger {}

val GLOBAL_SETTINGS = "global"

@Serializable
sealed interface Setting

@Serializable
private data class WindowBounds(
    val x: Double? = null,
    val y: Double? = null,
    val width: Double? = null,
    val height: Double? = null,
    val maximized: Boolean = false,
): Setting

@Serializable
private data class SplitPaneSettings(
    val dividerPositions: MutableList<Double> = mutableListOf(),
): Setting

@Serializable
private data class StringSetting(val value: String): Setting

@Serializable
private data class TableColumnsSettings(
    val columnOrder: MutableList<String> = mutableListOf(),
    val columnWidths: MutableMap<String, Double> = mutableMapOf(),
    // only columns changed by the user, other columns keep the visibility from fxml
    val columnVisibility: MutableMap<String, Boolean> = mutableMapOf(),
): Setting

@Serializable
private data class WindowSettings(
    val settings: MutableMap<String, Setting> = mutableMapOf(),
    val bounds: WindowBounds = WindowBounds(),
)

@Serializable
data class McpSettings(
    val enabled: Boolean = false,
    // 0 - the port is not chosen yet
    val port: Int = 0,
    val token: String = "",
)

@Serializable
private data class Settings(
    val windows: MutableMap<String, WindowSettings> = mutableMapOf(),
    var mcp: McpSettings = McpSettings(),
)

/**
 * Keeps settings of this computer (size and position of windows, MCP server and so on) in
 * `settings.json` next to the app.
 * When a window has no saved state, its current (default) bounds are left untouched.
 */
@Singleton
class LocalSettingsService @Inject constructor() {
    private val path = Path.of("./settings.json").toAbsolutePath().normalize()
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    private val settings = load()

    private val saveDebounce = PauseTransition(Duration.millis(400.0)).apply {
        setOnFinished { save() }
    }

    private fun load(): Settings {
        if (path.notExists()) return Settings()
        return try {
            json.decodeFromString<Settings>(path.readText())
        } catch (e: Exception) {
            logger.warn(e) { "Can't read $path, using defaults" }
            Settings()
        }
    }

    private fun save() {
        try {
            path.writeText(json.encodeToString(settings))
        } catch (e: Exception) {
            logger.error(e) { "Can't write $path" }
        }
    }

    // saved at once, without debounce: MCP clients depend on these values
    var mcp: McpSettings
        get() = settings.mcp
        set(value) {
            settings.mcp = value
            save()
        }

    /**
     * Apply the saved bounds for [window] to [stage] and start tracking its changes.
     * Call before `stage.show()`.
     */
    fun bindWindowBounds(stage: Stage, window: String) {
        settings.windows[window]?.bounds?.let { b ->
            if (b.width != null && b.width > 0 && b.height != null && b.height > 0) {
                stage.width = b.width
                stage.height = b.height
            }
            if (b.x != null && b.y != null && isOnScreen(b.x, b.y, b.width ?: 1.0, b.height ?: 1.0)) {
                stage.x = b.x
                stage.y = b.y
            }
            stage.isMaximized = b.maximized
        }

        val listener = javafx.beans.value.ChangeListener<Any> { _, _, _ -> store(stage, window) }
        stage.widthProperty().addListener(listener)
        stage.heightProperty().addListener(listener)
        stage.xProperty().addListener(listener)
        stage.yProperty().addListener(listener)
        stage.maximizedProperty().addListener(listener)
    }

    private fun store(stage: Stage, key: String) {
        val bounds = if (stage.isMaximized) {
            (settings.windows[key]?.bounds ?: WindowBounds()).copy(maximized = true)
        } else {
            if (stage.width <= 0 || stage.height <= 0 || stage.width.isNaN() || stage.height.isNaN()) return
            WindowBounds(stage.x, stage.y, stage.width, stage.height, false)
        }
        settings.windows[key] = (settings.windows[key] ?: WindowSettings()).copy(bounds = bounds)
        saveDebounce.playFromStart()
    }

    private fun isOnScreen(x: Double, y: Double, width: Double, height: Double): Boolean =
        Screen.getScreensForRectangle(x, y, width, height).isNotEmpty()

    fun getString(window: String, setting: String): String? =
        (settings.windows[window]?.settings?.get(setting) as? StringSetting)?.value

    fun setString(window: String, setting: String, value: String?) {
        val windowSettings = settings.windows.getOrPut(window) { WindowSettings() }
        if (value == null) {
            windowSettings.settings.remove(setting)
        } else {
            windowSettings.settings[setting] = StringSetting(value)
        }
        saveDebounce.playFromStart()
    }

    fun bindSplitPane(stage: Stage, window: String, splitPane: SplitPane) {
        val splitPaneSettings = settings.windows.getOrPut(window, { WindowSettings() }).settings.let {
            val s = it[splitPane.id] as? SplitPaneSettings
            if (s == null) it[splitPane.id] = SplitPaneSettings()
            it[splitPane.id] as SplitPaneSettings
        }
        // saved on every move: windows get no WINDOW_HIDDEN when the app exits
        fun store() {
            splitPaneSettings.dividerPositions.clear()
            splitPaneSettings.dividerPositions.addAll(splitPane.dividerPositions.toList())
            saveDebounce.playFromStart()
        }
        // JavaFX resets divider positions on the first layout pass after the window becomes
        // visible, so we have to apply them after WINDOW_SHOWN, deferred by one more pulse.
        val positions = splitPaneSettings.dividerPositions.toDoubleArray()
        val apply = {
            if (positions.isNotEmpty()) splitPane.setDividerPositions(*positions)
            splitPane.dividers.forEach { divider -> divider.positionProperty().addListener { _, _, _ -> store() } }
        }
        if (stage.isShowing) {
            Platform.runLater(apply)
        } else {
            stage.addEventHandler(WindowEvent.WINDOW_SHOWN) { Platform.runLater(apply) }
        }
    }

    // no Stage needed - columns are saved after each change made by the user, so this works both for
    // windows and for forms embedded (fx:include) into another screen with no window of their own
    fun <T> bindTableColumns(window: String, table: TableView<T>) {
        val columnsSettings = tableColumnsSettings(window, table) ?: return
        table.columns.setAll(ordered(table.columns, columnsSettings))
        bindColumns(table, table.columns, columnsSettings)
    }

    // no Stage needed - see bindTableColumns
    fun <T> bindTreeTableColumns(window: String, table: TreeTableView<T>) {
        val columnsSettings = tableColumnsSettings(window, table) ?: return
        table.columns.setAll(ordered(table.columns, columnsSettings))
        bindColumns(table, table.columns, columnsSettings)
    }

    private fun tableColumnsSettings(window: String, table: Control): TableColumnsSettings? {
        val key = table.id ?: return null
        val windowSettings = settings.windows.getOrPut(window) { WindowSettings() }.settings
        return windowSettings[key] as? TableColumnsSettings
            ?: TableColumnsSettings().also { windowSettings[key] = it }
    }

    private fun <C : TableColumnBase<*, *>> ordered(columns: List<C>, columnsSettings: TableColumnsSettings): List<C> {
        // a copy: setAll() with the same list clears it first and the table loses all columns
        if (columnsSettings.columnOrder.isEmpty()) return columns.toList()
        val byId = columns.associateBy { it.id }
        val ordered = columnsSettings.columnOrder.mapNotNull { byId[it] }
        val rest = columns.filterNot { it.id in columnsSettings.columnOrder }
        return ordered + rest
    }

    private fun bindColumns(
        table: Control,
        columns: ObservableList<out TableColumnBase<*, *>>,
        columnsSettings: TableColumnsSettings,
    ) {
        fun store() {
            val ids = columns.mapNotNull { it.id }
            // columns made in code may be absent for some time (no tag groups loaded yet), keep their place
            val absent = columnsSettings.columnOrder.filterNot { it in ids }
            columnsSettings.columnOrder.clear()
            columnsSettings.columnOrder.addAll(ids + absent)
            // a hidden column keeps its last width
            columns.filter { it.isVisible }.forEach { col ->
                col.id?.let { id -> columnsSettings.columnWidths[id] = col.width }
            }
            saveDebounce.playFromStart()
        }

        fun apply(col: TableColumnBase<*, *>) {
            val id = col.id ?: return
            val width = columnsSettings.columnWidths[id]
            if (col.isResizable && width != null && width > 0) col.prefWidth = width
            columnsSettings.columnVisibility[id]?.let { col.isVisible = it }
            col.visibleProperty().addListener { _, _, visible ->
                columnsSettings.columnVisibility[id] = visible
                saveDebounce.playFromStart()
            }
        }

        columns.forEach { apply(it) }
        // Widths are not saved on every change: layout passes (first show of the window, resize of the
        // window, a scroll bar that appears) change them too, and with CONSTRAINED_RESIZE_POLICY the
        // saved widths then get smaller after each opening of the window. So we save only when the
        // user releases the mouse on the header (resize, reorder or auto size of a column).
        table.addEventFilter(MouseEvent.MOUSE_RELEASED) { e ->
            if (isInHeader(e.target)) Platform.runLater { store() }
        }
        columns.addListener(ListChangeListener<TableColumnBase<*, *>> { change ->
            // columns made in code after binding (e.g. one per tag group) get their settings too
            while (change.next()) {
                if (change.wasAdded() && !change.wasPermutated()) {
                    change.addedSubList.filterNot { it in change.removed }.forEach { apply(it) }
                }
            }
            store()
        })
    }

    private fun isInHeader(target: EventTarget?): Boolean {
        var node = target as? Node
        while (node != null) {
            if (node is TableHeaderRow) return true
            node = node.parent
        }
        return false
    }
}
