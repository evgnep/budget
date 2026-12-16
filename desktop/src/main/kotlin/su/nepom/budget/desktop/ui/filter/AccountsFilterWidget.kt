package su.nepom.budget.desktop.ui.filter

import javafx.geometry.Pos
import javafx.scene.Node
import javafx.scene.control.Button
import javafx.scene.control.Label
import javafx.scene.layout.HBox
import javafx.stage.Window
import su.nepom.budget.desktop.service.AccountService
import su.nepom.budget.desktop.ui.transaction.AccountPicker
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind

class AccountsFilterWidget(
    id: String,
    private val accountPicker: AccountPicker,
    private val accountService: AccountService,
    private val owner: Window,
    // lets the host resolve any pending edit (e.g. Save/Discard prompt) before the picker opens
    private val guard: () -> Boolean = { true },
    // only accounts of this kind can be picked
    private val kind: AccountKind? = null,
) : AbstractFilterWidget<AccountsCondition>(id, AccountsCondition(emptySet())) {

    private val summaryLabel = Label()
    private val pickButton = Button("Выбрать...")

    override val node: Node = HBox(5.0, Label("Счета"), pickButton, summaryLabel).apply { alignment = Pos.CENTER_LEFT }

    val selected: Set<AccountId> get() = conditionProperty.value.accounts

    init {
        updateSummary()
        pickButton.setOnAction { pick() }
    }

    fun setSelected(accounts: Set<AccountId>) {
        updateCondition(AccountsCondition(accounts))
        updateSummary()
        flush()
    }

    override fun reset() {
        setSelected(emptySet())
    }

    private fun pick() {
        if (!guard()) return
        val picked = accountPicker.pick(owner, selected, multi = true, kind = kind) ?: return
        setSelected(picked)
    }

    private fun updateSummary() {
        val accounts = selected
        if (accounts.isEmpty()) {
            summaryLabel.text = "Все счета"
            return
        }
        val names = accounts.mapNotNull { accountService.accounts[it.uuid]?.content?.name }
        val shown = names.take(5).joinToString(", ")
        val tail = if (names.size > 5) ", ..." else ""
        summaryLabel.text = "Счетов: ${accounts.size}: $shown$tail"
    }
}
