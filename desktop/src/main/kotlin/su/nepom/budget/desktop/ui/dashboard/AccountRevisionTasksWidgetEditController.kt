package su.nepom.budget.desktop.ui.dashboard

import jakarta.inject.Inject
import javafx.fxml.FXML
import javafx.fxml.Initializable
import javafx.scene.control.TextField
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.event.AccountRevisionTasksWidget
import su.nepom.budget.event.Widget
import java.net.URL
import java.util.*

@Suppress("unused")
class AccountRevisionTasksWidgetEditController @Inject constructor() : Controller, Initializable, WidgetEditController {

    private var initialWidget: AccountRevisionTasksWidget? = null

    @FXML private lateinit var nameTextField: TextField
    @FXML private lateinit var ownerTextField: TextField

    // called by the FXMLLoader's controller factory, before @FXML fields are injected - see
    // FxmlService.load. The actual population of fields happens in initialize().
    override fun configure(existing: Widget?) {
        this.initialWidget = existing as? AccountRevisionTasksWidget
    }

    override fun initialize(location: URL?, resources: ResourceBundle?) {
        initialWidget?.let { widget ->
            nameTextField.text = widget.name ?: ""
            ownerTextField.text = widget.owner ?: ""
        }
    }

    override fun getWidget(): Widget {
        val name = nameTextField.text?.trim().takeUnless { it.isNullOrEmpty() }
        val owner = ownerTextField.text?.trim().takeUnless { it.isNullOrEmpty() }
        return AccountRevisionTasksWidget(name, owner)
    }
}
