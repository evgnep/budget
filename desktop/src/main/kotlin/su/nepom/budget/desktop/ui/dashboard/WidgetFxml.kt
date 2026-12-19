package su.nepom.budget.desktop.ui.dashboard

import su.nepom.budget.event.AccountRevisionTasksWidget
import su.nepom.budget.event.AccountsRestWidget
import su.nepom.budget.event.CashFlowRemindersWidget
import su.nepom.budget.event.CurrencyRatesWidget
import su.nepom.budget.event.DepositsWidget
import su.nepom.budget.event.Widget

// fxml path of the card that renders this widget on the dashboard (see BudgetApplication.buildDashboardContent
// and DashboardDetailController.buildWidgetCard)
fun Widget.fxmlPath(): String = when (this) {
    is AccountsRestWidget -> "dashboard/accountsRestWidget.fxml"
    is CurrencyRatesWidget -> "dashboard/currencyRatesWidget.fxml"
    is AccountRevisionTasksWidget -> "dashboard/accountRevisionTasksWidget.fxml"
    is DepositsWidget -> "dashboard/depositsWidget.fxml"
    is CashFlowRemindersWidget -> "dashboard/cashFlowRemindersWidget.fxml"
}
