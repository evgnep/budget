package su.nepom.budget.desktop.ui.transaction

import dagger.Binds
import dagger.Module
import dagger.multibindings.ClassKey
import dagger.multibindings.IntoMap
import su.nepom.budget.desktop.ui.transaction.detail.CurrencyTransferFormController
import su.nepom.budget.desktop.ui.transaction.detail.ExchangeFormController
import su.nepom.budget.desktop.ui.transaction.detail.ItemsTableEditor
import su.nepom.budget.desktop.ui.transaction.detail.SimpleAmountFormController
import su.nepom.budget.desktop.ui.transaction.detail.TransactionDetailController
import su.nepom.budget.desktop.ui.transaction.detail.TransferFormController
import su.nepom.budget.desktop.util.fx.Controller

@Module
interface TransactionModule {
    @Binds
    @IntoMap
    @ClassKey(TransactionController::class)
    fun transactionController(v: TransactionController): Controller

    @Binds
    @IntoMap
    @ClassKey(TransactionDetailController::class)
    fun transactionDetailController(v: TransactionDetailController): Controller

    @Binds
    @IntoMap
    @ClassKey(AccountPickerController::class)
    fun accountPickerController(v: AccountPickerController): Controller

    @Binds
    @IntoMap
    @ClassKey(ItemsTableEditor::class)
    fun itemsTableEditor(v: ItemsTableEditor): Controller

    @Binds
    @IntoMap
    @ClassKey(SimpleAmountFormController::class)
    fun simpleAmountFormController(v: SimpleAmountFormController): Controller

    @Binds
    @IntoMap
    @ClassKey(TransferFormController::class)
    fun transferFormController(v: TransferFormController): Controller

    @Binds
    @IntoMap
    @ClassKey(ExchangeFormController::class)
    fun exchangeFormController(v: ExchangeFormController): Controller

    @Binds
    @IntoMap
    @ClassKey(CurrencyTransferFormController::class)
    fun currencyTransferFormController(v: CurrencyTransferFormController): Controller
}
