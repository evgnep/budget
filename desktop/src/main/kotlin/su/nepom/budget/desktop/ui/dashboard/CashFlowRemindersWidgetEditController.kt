package su.nepom.budget.desktop.ui.dashboard

import jakarta.inject.Inject
import javafx.fxml.FXML
import javafx.fxml.Initializable
import javafx.scene.control.ComboBox
import javafx.scene.control.TextField
import javafx.util.StringConverter
import su.nepom.budget.desktop.model.CashFlowPlanObservable
import su.nepom.budget.desktop.service.CashFlowService
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.event.CashFlowRemindersWidget
import su.nepom.budget.event.Widget
import java.net.URL
import java.util.*

@Suppress("unused")
class CashFlowRemindersWidgetEditController @Inject constructor(
    private val cashFlowService: CashFlowService,
) : Controller, Initializable, WidgetEditController {

    private var initialWidget: CashFlowRemindersWidget? = null

    @FXML private lateinit var nameTextField: TextField
    @FXML private lateinit var planComboBox: ComboBox<CashFlowPlanObservable>
    @FXML private lateinit var daysTextField: TextField

    override fun configure(existing: Widget?) {
        this.initialWidget = existing as? CashFlowRemindersWidget
    }

    override fun initialize(location: URL?, resources: ResourceBundle?) {
        val widget = initialWidget
        val plans = cashFlowService.plans
            .filter { !it.content.isHidden || it.content.uuid == widget?.planId }
            .sortedWith(compareBy({ it.content.orderNo }, { it.content.name.lowercase() }))
        planComboBox.items.setAll(plans)
        planComboBox.converter = object : StringConverter<CashFlowPlanObservable>() {
            override fun toString(value: CashFlowPlanObservable?) = value?.content?.name ?: ""
            override fun fromString(string: String?): CashFlowPlanObservable? = null
        }
        planComboBox.value = plans.firstOrNull { it.content.uuid == widget?.planId } ?: plans.firstOrNull()
        nameTextField.text = widget?.name ?: ""
        daysTextField.text = (widget?.days ?: 7).toString()
    }

    override fun getWidget(): Widget? {
        val plan = planComboBox.value ?: return null
        val days = daysTextField.text?.trim()?.toIntOrNull()?.takeIf { it >= 0 } ?: return null
        val name = nameTextField.text?.trim().takeUnless { it.isNullOrEmpty() }
        return CashFlowRemindersWidget(name, plan.content.uuid, days)
    }
}
