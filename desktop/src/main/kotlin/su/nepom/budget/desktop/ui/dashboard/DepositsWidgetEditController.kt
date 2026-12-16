package su.nepom.budget.desktop.ui.dashboard

import jakarta.inject.Inject
import javafx.fxml.FXML
import javafx.fxml.Initializable
import javafx.scene.control.TextField
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.event.DepositsWidget
import su.nepom.budget.event.Widget
import java.net.URL
import java.util.*

@Suppress("unused")
class DepositsWidgetEditController @Inject constructor() : Controller, Initializable, WidgetEditController {

    private var initialWidget: DepositsWidget? = null

    @FXML private lateinit var nameTextField: TextField
    @FXML private lateinit var daysTextField: TextField
    @FXML private lateinit var ownerTextField: TextField

    override fun configure(existing: Widget?) {
        this.initialWidget = existing as? DepositsWidget
    }

    override fun initialize(location: URL?, resources: ResourceBundle?) {
        val widget = initialWidget ?: DepositsWidget(null)
        nameTextField.text = widget.name ?: ""
        daysTextField.text = widget.days.toString()
        ownerTextField.text = widget.owner ?: ""
    }

    override fun getWidget(): Widget? {
        val days = daysTextField.text?.trim()?.toIntOrNull()?.takeIf { it >= 0 } ?: return null
        val name = nameTextField.text?.trim().takeUnless { it.isNullOrEmpty() }
        val owner = ownerTextField.text?.trim().takeUnless { it.isNullOrEmpty() }
        return DepositsWidget(name, days, owner)
    }
}
