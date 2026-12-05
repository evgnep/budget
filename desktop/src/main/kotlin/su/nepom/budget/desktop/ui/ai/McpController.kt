package su.nepom.budget.desktop.ui.ai

import jakarta.inject.Inject
import javafx.fxml.FXML
import javafx.fxml.Initializable
import javafx.scene.control.Alert
import javafx.scene.control.Button
import javafx.scene.control.ButtonType
import javafx.scene.control.CheckBox
import javafx.scene.control.Label
import javafx.scene.control.TextArea
import javafx.scene.control.TextField
import javafx.scene.input.Clipboard
import javafx.scene.input.ClipboardContent
import javafx.stage.Stage
import su.nepom.budget.desktop.service.McpService
import su.nepom.budget.desktop.service.McpStatus
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.StageAwareController
import su.nepom.budget.desktop.util.fx.runAndShowError
import java.net.URL
import java.util.*
import kotlin.jvm.optionals.getOrNull

@Suppress("unused")
class McpController @Inject constructor(
    private val mcpService: McpService,
) : Controller, Initializable, StageAwareController {

    @FXML private lateinit var enabledCheckBox: CheckBox
    @FXML private lateinit var portTextField: TextField
    @FXML private lateinit var tokenTextField: TextField
    @FXML private lateinit var copyTokenButton: Button
    @FXML private lateinit var regenerateButton: Button
    @FXML private lateinit var statusLabel: Label
    @FXML private lateinit var applyButton: Button
    @FXML private lateinit var closeButton: Button
    @FXML private lateinit var claudeCodeTextArea: TextArea
    @FXML private lateinit var claudeDesktopTextArea: TextArea
    @FXML private lateinit var codexTextArea: TextArea
    @FXML private lateinit var copyClaudeCodeButton: Button
    @FXML private lateinit var copyClaudeDesktopButton: Button
    @FXML private lateinit var copyCodexButton: Button

    override fun initialize(location: URL?, resources: ResourceBundle?) {
        copyTokenButton.setOnAction { copy(tokenTextField.text) }
        copyClaudeCodeButton.setOnAction { copy(claudeCodeTextArea.text) }
        copyClaudeDesktopButton.setOnAction { copy(claudeDesktopTextArea.text) }
        copyCodexButton.setOnAction { copy(codexTextArea.text) }
        applyButton.setOnAction { apply() }
        regenerateButton.setOnAction { regenerateToken() }
        mcpService.status.addListener { _, _, status -> showStatus(status) }
    }

    override fun initialize(stage: Stage) {
        closeButton.setOnAction { stage.close() }
    }

    // called each time the window is shown
    fun refresh() {
        runAndShowError {
            val settings = mcpService.settings()
            enabledCheckBox.isSelected = settings.enabled
            portTextField.text = settings.port.toString()
            showClientSettings()
            showStatus(mcpService.status.get())
        }
    }

    private fun apply() {
        val port = portTextField.text.trim().toIntOrNull()?.takeIf { it in 1024..65535 }
        if (port == null) {
            Alert(Alert.AlertType.ERROR, "Порт - это число от 1024 до 65535").showAndWait()
            return
        }
        runAndShowError {
            mcpService.apply(enabledCheckBox.isSelected, port)
            showClientSettings()
        }
    }

    private fun regenerateToken() {
        val message = "Создать новый токен? Клиенты перестанут работать, пока вы не обновите их настройки."
        val answer = Alert(Alert.AlertType.CONFIRMATION, message, ButtonType.YES, ButtonType.NO)
            .showAndWait().getOrNull()
        if (answer != ButtonType.YES) return
        runAndShowError {
            mcpService.regenerateToken()
            showClientSettings()
        }
    }

    private fun showClientSettings() {
        val settings = mcpService.settings()
        tokenTextField.text = settings.token
        claudeCodeTextArea.text = claudeCodeCommand(settings)
        claudeDesktopTextArea.text = claudeDesktopConfig(settings)
        codexTextArea.text = codexConfig(settings)
    }

    private fun showStatus(status: McpStatus) {
        val (text, color) = when (status) {
            McpStatus.Disabled -> "Выключен" to "#757575"
            McpStatus.NoDb -> "Ждет базу данных" to "#757575"
            is McpStatus.Running -> "Работает: ${status.url}" to "#136b4a"
            is McpStatus.Failed -> status.message to "#c23b32"
        }
        statusLabel.text = text
        statusLabel.style = "-fx-text-fill: $color;"
    }

    private fun copy(text: String) {
        Clipboard.getSystemClipboard().setContent(ClipboardContent().apply { putString(text) })
    }
}
