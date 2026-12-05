package su.nepom.budget.desktop.ui.interest

import jakarta.inject.Inject
import javafx.collections.FXCollections
import javafx.fxml.FXML
import javafx.scene.Node
import javafx.scene.control.Button
import javafx.scene.control.ComboBox
import javafx.scene.control.Label
import javafx.scene.control.ScrollPane
import javafx.scene.layout.VBox
import javafx.stage.Stage
import javafx.util.StringConverter
import su.nepom.budget.desktop.model.AccountObservable
import su.nepom.budget.desktop.service.AccountService
import su.nepom.budget.desktop.service.CurrencyService
import su.nepom.budget.desktop.util.fx.Controller
import su.nepom.budget.desktop.util.fx.FxmlService
import su.nepom.budget.desktop.util.fx.StageAwareController
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.InterestRole
import su.nepom.budget.model.Uuid

/** Window with a block per source of interest, see docs/interest.md. */
@Suppress("unused")
class InterestDistributionController @Inject constructor(
    private val accountService: AccountService,
    private val currencyService: CurrencyService,
    private val fxmlService: FxmlService,
) : Controller, StageAwareController {

    @FXML
    private lateinit var sourceComboBox: ComboBox<AccountObservable>

    @FXML
    private lateinit var addSourceButton: Button

    @FXML
    private lateinit var scrollPane: ScrollPane

    @FXML
    private lateinit var blocksBox: VBox

    @FXML
    private lateinit var emptyLabel: Label

    private lateinit var stage: Stage

    private val shownSources = mutableSetOf<Uuid>()

    override fun initialize(stage: Stage) {
        this.stage = stage
        val budgetAccounts = accountService.accounts
            .filter { it.content.kind == AccountKind.BUDGET && !it.content.hidden }
            .sortedWith(compareBy({ currencyName(it) }, { it.content.orderNo }, { it.content.name }))

        sourceComboBox.items = FXCollections.observableArrayList(budgetAccounts)
        sourceComboBox.converter = object : StringConverter<AccountObservable>() {
            override fun toString(account: AccountObservable?) =
                account?.let { "${it.content.name} (${currencyName(it)})" } ?: ""

            override fun fromString(string: String?): AccountObservable? = null
        }
        addSourceButton.setOnAction {
            sourceComboBox.value?.let { source -> addBlock(source)?.let { scrollTo(it) } }
        }
        budgetAccounts.filter { it.content.interestRole == InterestRole.SOURCE }.forEach { addBlock(it) }
    }

    private fun currencyName(account: AccountObservable): String =
        currencyService.currencies[account.content.currency.uuid]?.content?.name ?: "-"

    private fun addBlock(source: AccountObservable): Node? {
        if (!shownSources.add(source.uuid)) return null
        var block: DistributionBlockController? = null
        val node = fxmlService.load<Node>("interest/distributionBlock.fxml", stage, null) {
            block = it as DistributionBlockController
        }
        // widgets of the block exist only after the load
        requireNotNull(block).configure(source.content)
        blocksBox.children.add(node)
        emptyLabel.isVisible = false
        emptyLabel.isManaged = false
        return node
    }

    private fun scrollTo(node: Node) {
        scrollPane.applyCss()
        scrollPane.layout()
        val hidden = blocksBox.height - scrollPane.viewportBounds.height
        if (hidden > 0) scrollPane.vvalue = (node.boundsInParent.minY / hidden).coerceAtMost(1.0)
    }
}
