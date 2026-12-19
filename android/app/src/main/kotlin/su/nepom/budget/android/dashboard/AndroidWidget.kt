package su.nepom.budget.android.dashboard

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import su.nepom.budget.android.account.AccountExtendedContent
import su.nepom.budget.android.exchangerates.ExchangeRatesRepository
import su.nepom.budget.android.util.StateFlowStore
import su.nepom.budget.event.AccountRevisionTasksWidget
import su.nepom.budget.event.AccountsRestWidget
import su.nepom.budget.event.CashFlowRemindersWidget
import su.nepom.budget.event.CurrencyRatesWidget
import su.nepom.budget.event.DepositsWidget
import su.nepom.budget.event.Widget

// Android rendering of one dashboard Widget. New widget types get one new implementation of this
// interface plus one new branch in toAndroidWidget() below - nothing else changes.
interface AndroidWidget {
  val isHalfWidth: Boolean

  @Composable
  fun Content(modifier: Modifier)
}

// Widget types with no Android implementation yet map to null and are skipped by the caller.
fun Widget.toAndroidWidget(
  accounts: StateFlowStore<AccountExtendedContent>,
  ratesRepository: ExchangeRatesRepository,
): AndroidWidget? = when (this) {
  is AccountsRestWidget -> AccountsRestAndroidWidget(this, accounts, ratesRepository)
  is CurrencyRatesWidget -> null
  is AccountRevisionTasksWidget -> null
  is DepositsWidget -> null
  is CashFlowRemindersWidget -> null
}
