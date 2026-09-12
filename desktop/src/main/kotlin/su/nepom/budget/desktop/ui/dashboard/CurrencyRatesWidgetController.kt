package su.nepom.budget.desktop.ui.dashboard

import jakarta.inject.Inject
import javafx.application.Platform
import javafx.fxml.FXML
import javafx.geometry.Pos
import javafx.scene.Node
import javafx.scene.control.Label
import javafx.scene.layout.GridPane
import javafx.scene.layout.HBox
import javafx.scene.layout.VBox
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import su.nepom.budget.db.Db
import su.nepom.budget.db.Session
import su.nepom.budget.db.dao.AccountDao
import su.nepom.budget.desktop.service.AccountService
import su.nepom.budget.desktop.service.CurrenciesExchangeRatesAppService
import su.nepom.budget.desktop.service.CurrencyService
import su.nepom.budget.desktop.service.DbService
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.Disposable
import su.nepom.budget.desktop.util.fx.WeakListeners
import su.nepom.budget.desktop.util.fx.runAndShowError
import su.nepom.budget.event.CurrenciesExchangeRatesContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.event.CurrencyRatesWidget
import su.nepom.budget.event.Widget
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.RawMoney
import su.nepom.budget.utils.format
import su.nepom.budget.utils.toBigDecimal
import java.time.format.DateTimeFormatter
import kotlin.math.roundToLong

/**
 * Renders a "CurrencyRatesWidget" dashboard card: one row per selected currency, comparing the
 * external rate (from [CurrenciesExchangeRatesAppService]) to the internal rate (the ratio of the
 * live rests of the paired currency-exchange accounts, see [AccountDao.getCurrencyExchangeAccounts]).
 * If the rate would be below 1, the row is shown swapped (base currency first) so the printed
 * number always reads as "1 X = N Y" with N >= 1.
 */
class CurrencyRatesWidgetController @Inject constructor(
    private val dbService: DbService,
    private val currencyService: CurrencyService,
    private val accountService: AccountService,
    private val currenciesExchangeRatesAppService: CurrenciesExchangeRatesAppService,
) : Controller, Disposable, WidgetController {
    override var isEditMode: Boolean = false

    @FXML private lateinit var root: VBox
    @FXML private lateinit var nameLabel: Label
    @FXML private lateinit var baseCaptionLabel: Label
    @FXML private lateinit var ratesGrid: GridPane
    @FXML private lateinit var dateLabel: Label

    private val weakListeners = WeakListeners()
    private val scope = CoroutineScope(Dispatchers.Default)

    private var widget: CurrencyRatesWidget? = null

    override fun setWidget(widget: Widget) {
        this.widget = widget as CurrencyRatesWidget
    }

    @FXML
    private fun initialize() {
        val widget = this.widget ?: return
        weakListeners.addListenerAndCallNow(dbService.sessionProperty) { _, _, session ->
            if (session != null) {
                weakListeners.subscribe(session.db, Db.SubscribeKind.ACCOUNT, Db.SubscribeKind.ACCOUNT_REST, Db.SubscribeKind.CURRENCY) {
                    Platform.runLater { updateWidget(widget) }
                }
            }
            updateWidget(widget)
        }
    }

    override fun dispose() {
        weakListeners.dispose()
        scope.cancel()
    }

    private fun updateWidget(widget: CurrencyRatesWidget) {
        val base = currencyService.currencies[widget.baseCurrency.uuid]?.content
        nameLabel.text = widget.name ?: "Курс валют"
        if (base == null) {
            baseCaptionLabel.text = ""
            renderRows(emptyList())
            dateLabel.isVisible = false
            dateLabel.isManaged = false
            return
        }
        baseCaptionLabel.text = "относительно ${base.name}"

        val session = dbService.session
        val quoteCurrencyIds = widget.currencyIds.filter { it.uuid != base.id.uuid }
        // internal rate reads live account rests through the FX-thread-bound session, so it has to
        // be computed here (not inside the coroutine below, which runs off the FX thread)
        val internalRates = quoteCurrencyIds.associateWith { id -> session?.let { internalRateFor(it, id, base.id) } }

        scope.launch {
            val rates = currenciesExchangeRatesAppService.ratesFor(java.time.LocalDate.now())
            val rows = quoteCurrencyIds.mapNotNull { id -> buildRow(id, base, rates, internalRates[id]) }
            Platform.runLater {
                renderRows(rows)
                dateLabel.text = rates?.let { "внешний курс на ${it.date.format(DATE_FORMAT)}" } ?: ""
                dateLabel.isVisible = rates != null
                dateLabel.isManaged = rates != null
            }
        }
    }

    // ratio of the live rests of the two paired currency-exchange accounts, ie "1 unit of x =
    // ? unit of base"; null if there is no such pair, more than one pair, or the x-account rest is 0
    private fun internalRateFor(session: Session, x: CurrencyId, base: CurrencyId): Double? {
        val pair = runAndShowError { session.accountDao.getCurrencyExchangeAccounts(x, base) }
            .getOrNull() as? AccountDao.CurrencyExchangeAccount.Success ?: return null
        val xCurrency = currencyService.currencies[x.uuid]?.content ?: return null
        val baseCurrency = currencyService.currencies[base.uuid]?.content ?: return null
        val xAccount = accountService.accounts[pair.one.id.uuid] ?: return null
        val baseAccount = accountService.accounts[pair.two.id.uuid] ?: return null
        val xRest = xAccount.restProperty.get().toBigDecimal(xCurrency.digitsAfterPoint).toDouble()
        if (xRest == 0.0) return null
        val baseRest = baseAccount.restProperty.get().toBigDecimal(baseCurrency.digitsAfterPoint).toDouble()
        return -(baseRest / xRest)
    }

    private fun buildRow(
        currencyId: CurrencyId,
        base: CurrencyContent,
        rates: CurrenciesExchangeRatesContent?,
        internalRaw: Double?,
    ): RateRow? {
        val currency = currencyService.currencies[currencyId.uuid]?.content ?: return null
        val rateCurrency = rates?.rates?.get(currency.officialCode.lowercase())
        val rateBase = rates?.rates?.get(base.officialCode.lowercase())
        if (rateCurrency == null || rateBase == null || rateCurrency == 0.0) return null
        val externalRaw = rateBase / rateCurrency // 1 unit of currency = externalRaw units of base

        val swap = externalRaw < 1.0
        val quoteCurrency = if (swap) base else currency
        val valueCurrency = if (swap) currency else base
        val externalValue = if (swap) 1.0 / externalRaw else externalRaw
        val internalValue = internalRaw?.takeIf { it != 0.0 }?.let { if (swap) 1.0 / it else it }

        val valueCurrencyText = valueCurrency.symbol.takeIf { it.isNotEmpty() } ?: valueCurrency.name
        return RateRow(
            quoteText = "1${quoteCurrency.symbol.takeIf { it.isNotEmpty() } ?: quoteCurrency.name} =",
            externalText = formatRate(externalValue),
            internalText = internalValue?.let { formatRate(it) },
            valueCurrencyText = valueCurrencyText,
        )
    }

    private fun formatRate(value: Double): String {
        val scaled = (value * 100.0).roundToLong()
        return RawMoney(scaled).format(RATE_DIGITS)
    }

    private fun renderRows(rows: List<RateRow>) {
        ratesGrid.children.removeIf { (GridPane.getRowIndex(it) ?: 0) != 0 }
        rows.forEachIndexed { index, row ->
            val rowIndex = index + 1
            val quoteLabel = Label(row.quoteText).apply { styleClass.add("account-rest-name") }
            val externalNode = buildValueCell(row.externalText, row.valueCurrencyText)
            val internalNode = if (row.internalText != null) buildValueCell(row.internalText, row.valueCurrencyText)
                else Label("—").apply { styleClass.add("account-rest-currency") }
            ratesGrid.addRow(rowIndex, quoteLabel, externalNode, internalNode)
        }
    }

    private fun buildValueCell(value: String, currencyText: String): Node {
        val valueLabel = Label(value).apply { styleClass.add("account-rest-value") }
        val currencyLabel = Label(currencyText).apply { styleClass.add("account-rest-currency") }
        return HBox(6.0, valueLabel, currencyLabel).apply { alignment = Pos.BASELINE_RIGHT }
    }

    private data class RateRow(
        val quoteText: String,
        val externalText: String,
        val internalText: String?,
        val valueCurrencyText: String,
    )

    private companion object {
        const val RATE_DIGITS = 2
        val DATE_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")
    }
}
