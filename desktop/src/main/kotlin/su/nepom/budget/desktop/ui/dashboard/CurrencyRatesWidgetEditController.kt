package su.nepom.budget.desktop.ui.dashboard

import jakarta.inject.Inject
import javafx.collections.transformation.FilteredList
import javafx.fxml.FXML
import javafx.fxml.Initializable
import javafx.scene.control.ComboBox
import javafx.scene.control.TextField
import javafx.util.StringConverter
import org.controlsfx.control.CheckComboBox
import su.nepom.budget.desktop.model.CurrencyObservable
import su.nepom.budget.desktop.service.CurrencyService
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.event.CurrencyRatesWidget
import su.nepom.budget.event.Widget
import java.net.URL
import java.util.*

@Suppress("unused")
class CurrencyRatesWidgetEditController @Inject constructor(
    private val currencyService: CurrencyService,
) : Controller, Initializable, WidgetEditController {

    private var initialWidget: CurrencyRatesWidget? = null

    private val visibleCurrencies = FilteredList(currencyService.currencies) { !it.content.hidden }

    @FXML private lateinit var currenciesCheckComboBox: CheckComboBox<CurrencyObservable>
    @FXML private lateinit var baseCurrencyComboBox: ComboBox<CurrencyObservable>
    @FXML private lateinit var nameTextField: TextField

    private val currencyConverter = object : StringConverter<CurrencyObservable>() {
        override fun toString(currency: CurrencyObservable?) = currency?.content?.name ?: ""
        override fun fromString(string: String?): CurrencyObservable? = null
    }

    // called by the FXMLLoader's controller factory, before @FXML fields are injected - see
    // FxmlService.load. The actual population of fields happens in initialize().
    override fun configure(existing: Widget?) {
        this.initialWidget = existing as? CurrencyRatesWidget
    }

    override fun initialize(location: URL?, resources: ResourceBundle?) {
        currenciesCheckComboBox.items.setAll(visibleCurrencies)
        currenciesCheckComboBox.converter = currencyConverter

        baseCurrencyComboBox.items = visibleCurrencies
        baseCurrencyComboBox.converter = currencyConverter

        initialWidget?.let { widget ->
            nameTextField.text = widget.name ?: ""
            widget.currencyIds.forEach { id ->
                currencyService.currencies[id.uuid]?.let { currenciesCheckComboBox.checkModel.check(it) }
            }
            baseCurrencyComboBox.value = currencyService.currencies[widget.baseCurrency.uuid]
        }
    }

    override fun getWidget(): Widget? {
        val base = baseCurrencyComboBox.value ?: return null
        val currencyIds = currenciesCheckComboBox.checkModel.checkedItems.map { it.content.id }
        if (currencyIds.isEmpty()) return null
        val name = nameTextField.text?.trim().takeUnless { it.isNullOrEmpty() }
        return CurrencyRatesWidget(currencyIds, name, base.content.id)
    }
}
