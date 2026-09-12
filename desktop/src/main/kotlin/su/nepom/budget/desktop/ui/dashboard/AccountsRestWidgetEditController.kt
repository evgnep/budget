package su.nepom.budget.desktop.ui.dashboard

import jakarta.inject.Inject
import javafx.collections.transformation.FilteredList
import javafx.fxml.FXML
import javafx.fxml.Initializable
import javafx.scene.control.Button
import javafx.scene.control.ComboBox
import javafx.scene.control.Label
import javafx.scene.control.TextField
import javafx.stage.Stage
import javafx.util.StringConverter
import su.nepom.budget.desktop.model.CurrencyObservable
import su.nepom.budget.desktop.service.CurrencyService
import su.nepom.budget.desktop.ui.transaction.AccountPicker
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.StageAwareController
import su.nepom.budget.event.AccountsRestWidget
import su.nepom.budget.event.Widget
import su.nepom.budget.model.AccountId
import java.net.URL
import java.util.*

@Suppress("unused")
class AccountsRestWidgetEditController @Inject constructor(
    private val accountPicker: AccountPicker,
    private val currencyService: CurrencyService,
) : Controller, Initializable, StageAwareController, WidgetEditController {

    private lateinit var stage: Stage
    private var accountIds: Set<AccountId> = emptySet()
    private var initialWidget: AccountsRestWidget? = null

    private val visibleCurrencies = FilteredList(currencyService.currencies) { !it.content.hidden }

    @FXML private lateinit var accountsButton: Button
    @FXML private lateinit var accountsLabel: Label
    @FXML private lateinit var nameTextField: TextField
    @FXML private lateinit var totalCurrencyComboBox: ComboBox<CurrencyObservable>
    @FXML private lateinit var clearTotalCurrencyButton: Button

    private val currencyConverter = object : StringConverter<CurrencyObservable>() {
        override fun toString(currency: CurrencyObservable?) = currency?.content?.name ?: ""
        override fun fromString(string: String?): CurrencyObservable? = null
    }

    // called by the FXMLLoader's controller factory, before @FXML fields are injected - see
    // FxmlService.load. The actual population of fields happens in initialize().
    override fun configure(existing: Widget?) {
        this.initialWidget = existing as? AccountsRestWidget
        this.accountIds = initialWidget?.accountIds?.toSet() ?: emptySet()
    }

    override fun initialize(location: URL?, resources: ResourceBundle?) {
        totalCurrencyComboBox.items = visibleCurrencies
        totalCurrencyComboBox.converter = currencyConverter
        clearTotalCurrencyButton.setOnAction { totalCurrencyComboBox.value = null }

        accountsButton.setOnAction {
            val picked = accountPicker.pick(stage, accountIds) ?: return@setOnAction
            accountIds = picked
            updateAccountsLabel()
        }

        initialWidget?.let { widget ->
            nameTextField.text = widget.name ?: ""
            totalCurrencyComboBox.value = widget.totalCurrency?.let { currencyService.currencies[it.uuid] }
        }
        updateAccountsLabel()
    }

    override fun initialize(stage: Stage) {
        this.stage = stage
    }

    override fun getWidget(): Widget? {
        if (accountIds.isEmpty()) return null
        val name = nameTextField.text?.trim().takeUnless { it.isNullOrEmpty() }
        val totalCurrency = totalCurrencyComboBox.value?.content?.id
        return AccountsRestWidget(accountIds.toList(), name, totalCurrency)
    }

    private fun updateAccountsLabel() {
        accountsLabel.text = "Выбрано счетов: ${accountIds.size}"
    }
}
