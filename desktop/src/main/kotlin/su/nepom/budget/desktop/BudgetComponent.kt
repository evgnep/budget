package su.nepom.budget.desktop

import dagger.BindsInstance
import dagger.Component
import jakarta.inject.Singleton
import javafx.stage.Stage
import su.nepom.budget.desktop.service.AccountRevisionAppService
import su.nepom.budget.desktop.service.CurrenciesExchangeRatesAppService
import su.nepom.budget.desktop.service.DashboardService
import su.nepom.budget.desktop.service.DbService
import su.nepom.budget.desktop.service.EventStoreService
import su.nepom.budget.desktop.service.SettingsService
import su.nepom.budget.desktop.service.LocalSettingsService
import su.nepom.budget.desktop.service.McpService
import su.nepom.budget.desktop.ui.UiModule
import su.nepom.budget.desktop.ui.WindowManager
import su.nepom.budget.desktop.ui.about.AboutDialog
import su.nepom.budget.desktop.ui.account.AccountView
import su.nepom.budget.desktop.ui.ai.AiRulesView
import su.nepom.budget.desktop.ui.ai.McpDialog
import su.nepom.budget.desktop.ui.configuration.ConfigurationDialog
import su.nepom.budget.desktop.ui.currency.CurrencyView
import su.nepom.budget.desktop.ui.dashboard.DashboardView
import su.nepom.budget.desktop.ui.taggroup.TagGroupView
import su.nepom.budget.desktop.ui.sync.FirstImportDialog
import su.nepom.budget.desktop.ui.sync.SyncView
import su.nepom.budget.desktop.util.UtilModule
import su.nepom.budget.desktop.util.fx.FxmlService

@Component(
    modules = [
        UiModule::class,
        UtilModule::class,
    ]
)
@Singleton
interface BudgetComponent {
    fun configurationDialog(): ConfigurationDialog

    fun aboutDialog(): AboutDialog

    fun mcpDialog(): McpDialog

    fun firstImportDialog(): FirstImportDialog

    fun mcpService(): McpService

    fun mainStage(): Stage

    fun dbService(): DbService

    fun eventStoreService(): EventStoreService

    fun currenciesExchangeRatesAppService(): CurrenciesExchangeRatesAppService

    fun accountRevisionAppService(): AccountRevisionAppService

    fun settingsService(): SettingsService

    fun localSettingsService(): LocalSettingsService

    fun currencyView(): CurrencyView

    fun accountView(): AccountView

    fun dashboardView(): DashboardView

    fun tagGroupView(): TagGroupView

    fun aiRulesView(): AiRulesView

    fun dashboardService(): DashboardService

    fun syncView(): SyncView

    fun windowManager(): WindowManager

    fun fxmlService(): FxmlService

    @Component.Builder
    interface Builder {
        @BindsInstance
        fun mainStage(stage: Stage): Builder
        fun build(): BudgetComponent
    }
}