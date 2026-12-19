package su.nepom.budget.desktop.ui.cashflow

import jakarta.inject.Inject
import javafx.application.Platform
import javafx.geometry.Insets
import javafx.scene.control.ButtonType
import javafx.scene.control.CheckBox
import javafx.scene.control.Dialog
import javafx.scene.control.Label
import javafx.scene.layout.VBox
import javafx.stage.Window
import kotlinx.datetime.toKotlinLocalDate
import su.nepom.budget.desktop.service.AccountService
import su.nepom.budget.desktop.service.CashFlowService
import su.nepom.budget.desktop.service.CurrencyService
import su.nepom.budget.desktop.service.DbService
import su.nepom.budget.desktop.ui.coverage.label
import su.nepom.budget.desktop.util.formatDate
import su.nepom.budget.desktop.util.fx.runAndShowError
import su.nepom.budget.desktop.util.toLocalDate
import su.nepom.budget.event.TransactionContent
import su.nepom.budget.event.cashFlowRowDao
import su.nepom.budget.utils.CashFlowCandidate
import su.nepom.budget.utils.findCashFlowCandidates
import su.nepom.budget.utils.format
import java.time.LocalDate

// Rules are in docs/cash-flow.md

/**
 * After a transaction is saved: asks which rows of cash flow plans it made done and marks them.
 */
class CashFlowReconciler @Inject constructor(
    private val dbService: DbService,
    private val accountService: AccountService,
    private val currencyService: CurrencyService,
    private val cashFlowService: CashFlowService,
) {
    /** Must be called on the FX thread, the dialog opens a bit later. */
    fun offer(owner: Window?, transaction: TransactionContent) {
        if (transaction.deleted) return
        Platform.runLater { offerNow(owner, transaction) }
    }

    private fun offerNow(owner: Window?, transaction: TransactionContent) {
        val session = dbService.session ?: return
        val today = LocalDate.now()
        val candidates = runAndShowError {
            findCashFlowCandidates(
                today = today.toKotlinLocalDate(),
                transactionDate = transaction.date.toLocalDate().toKotlinLocalDate(),
                items = transaction.items,
                plans = cashFlowService.plans.map { it.content },
                rows = cashFlowService.rows.map { it.content },
                accounts = accountService.accounts.map { it.content },
                converter = cashFlowService.converter(session, today),
            )
        }.getOrNull().orEmpty()
        if (candidates.isEmpty()) return

        val checkboxes = candidates.map { candidate ->
            CheckBox(describe(candidate)).apply { isSelected = candidates.size == 1 }
        }
        val dialog = Dialog<ButtonType>().apply {
            initOwner(owner)
            title = "Денежный поток"
            dialogPane.content = VBox(8.0).apply {
                padding = Insets(10.0)
                children += Label("Отметить исполненными строки плана?")
                children += checkboxes
            }
            dialogPane.buttonTypes.addAll(ButtonType.OK, ButtonType.CANCEL)
            isResizable = true
        }
        if (dialog.showAndWait().orElse(null) != ButtonType.OK) return
        // rows could be changed while the dialog was open: such rows are skipped
        val chosen = candidates.filterIndexed { index, candidate ->
            checkboxes[index].isSelected && cashFlowService.rows[candidate.ref.row.uuid]?.content == candidate.ref.row
        }
        if (chosen.isEmpty()) return
        runAndShowError {
            session.inTransaction { chosen.forEach { session.cashFlowRowDao.save(it.ref.done(transaction.uuid)) } }
        }
    }

    private fun describe(candidate: CashFlowCandidate): String {
        val row = candidate.ref.row
        val currency = currencyService.currencies[(row.currency ?: candidate.plan.currency).uuid]?.content
        val amount = row.amount?.let { "${it.format(currency?.digitsAfterPoint ?: 2)} ${currency.label()}" } ?: "долг по карте"
        return "${candidate.plan.name}, ${candidate.date.formatDate()}, ${row.description}, $amount"
    }
}
