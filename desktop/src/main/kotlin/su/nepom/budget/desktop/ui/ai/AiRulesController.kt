package su.nepom.budget.desktop.ui.ai

import jakarta.inject.Inject
import javafx.beans.property.SimpleStringProperty
import javafx.fxml.FXML
import javafx.fxml.Initializable
import javafx.scene.control.Alert
import javafx.scene.control.Button
import javafx.scene.control.ButtonType
import javafx.scene.control.TextArea
import su.nepom.budget.desktop.service.DbService
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.runAndShowError
import su.nepom.budget.event.AiRulesContent
import su.nepom.budget.event.aiRulesDao
import su.nepom.budget.event.aiRulesText
import java.net.URL
import java.util.*
import kotlin.jvm.optionals.getOrNull

@Suppress("unused")
class AiRulesController @Inject constructor(
    private val dbService: DbService,
) : Controller, Initializable {

    @FXML private lateinit var rulesTextArea: TextArea
    @FXML private lateinit var okButton: Button
    @FXML private lateinit var cancelButton: Button

    // text in the db at the moment when the form was filled
    private val loadedText = SimpleStringProperty("")

    private val isChanged get() = rulesTextArea.text != loadedText.get()

    override fun initialize(location: URL?, resources: ResourceBundle?) {
        val unchanged = rulesTextArea.textProperty().isEqualTo(loadedText)
        okButton.disableProperty().bind(unchanged)
        cancelButton.disableProperty().bind(unchanged)
        okButton.setOnAction { save() }
        cancelButton.setOnAction { load() }
        load()
    }

    // called each time the form is shown, not saved changes of the user are kept
    fun refresh() {
        if (!isChanged) load()
    }

    private fun load() {
        val text = dbService.session?.let { session -> runAndShowError { session.aiRulesText() }.getOrNull() }
        loadedText.set(text.orEmpty())
        rulesTextArea.text = loadedText.get()
        rulesTextArea.isDisable = text == null
    }

    private fun save() {
        val session = dbService.session ?: return
        runAndShowError {
            // sync could change the text while the user was editing it
            if (session.aiRulesText() == loadedText.get() ||
                confirm("Инструкции изменились, пока вы их редактировали. Перезаписать?")
            ) {
                session.aiRulesDao.save(AiRulesContent(rulesTextArea.text))
                loadedText.set(rulesTextArea.text)
            }
        }
    }

    private fun confirm(message: String): Boolean =
        Alert(Alert.AlertType.CONFIRMATION, message, ButtonType.YES, ButtonType.NO)
            .showAndWait().getOrNull() == ButtonType.YES
}
