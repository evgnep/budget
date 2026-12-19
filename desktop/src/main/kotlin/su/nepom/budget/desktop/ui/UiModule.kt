package su.nepom.budget.desktop.ui

import dagger.Module
import su.nepom.budget.desktop.ui.account.AccountModule
import su.nepom.budget.desktop.ui.ai.AiModule
import su.nepom.budget.desktop.ui.balance.BalanceModule
import su.nepom.budget.desktop.ui.common.CommonModule
import su.nepom.budget.desktop.ui.configuration.ConfigurationModule
import su.nepom.budget.desktop.ui.conflict.ConflictModule
import su.nepom.budget.desktop.ui.cashflow.CashFlowModule
import su.nepom.budget.desktop.ui.coverage.CoverageModule
import su.nepom.budget.desktop.ui.currency.CurrencyModule
import su.nepom.budget.desktop.ui.dashboard.DashboardModule
import su.nepom.budget.desktop.ui.deposit.DepositModule
import su.nepom.budget.desktop.ui.distribution.DistributionModule
import su.nepom.budget.desktop.ui.event.EventModule
import su.nepom.budget.desktop.ui.history.HistoryModule
import su.nepom.budget.desktop.ui.interest.InterestModule
import su.nepom.budget.desktop.ui.money.MoneyModule
import su.nepom.budget.desktop.ui.slices.SlicesModule
import su.nepom.budget.desktop.ui.subaccount.SubaccountsModule
import su.nepom.budget.desktop.ui.sync.SyncModule
import su.nepom.budget.desktop.ui.taggroup.TagGroupModule
import su.nepom.budget.desktop.ui.transaction.TransactionModule

@Module(
    includes = [
        CommonModule::class,
        ConfigurationModule::class,
        CurrencyModule::class,
        AccountModule::class,
        AiModule::class,
        DashboardModule::class,
        DepositModule::class,
        TagGroupModule::class,
        ConflictModule::class,
        BalanceModule::class,
        MoneyModule::class,
        SlicesModule::class,
        CoverageModule::class,
        CashFlowModule::class,
        TransactionModule::class,
        HistoryModule::class,
        EventModule::class,
        SyncModule::class,
        SubaccountsModule::class,
        InterestModule::class,
        DistributionModule::class,
    ]
)
interface UiModule