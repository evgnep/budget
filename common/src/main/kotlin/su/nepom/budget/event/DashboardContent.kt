package su.nepom.budget.event

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import su.nepom.budget.Global
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.Place
import su.nepom.budget.model.Uuid

@Serializable
@SerialName("DashboardContentV1")
data class DashboardContentV1(
  override val id: Uuid,
  val owner: String,
  val name: String,
  val order: Int,
  val showEverywhere: Boolean = false,
  val showAtPlaces: List<Place>,
  val hideAtPlaces: List<Place>,
  val widgets: List<Widget>,
  override val isHidden: Boolean = false,
): StorableContent, ActualVersionContent {
  override val objectKind: ObjectKind get() = ObjectKind.DASHBOARD

}

@Serializable
sealed interface Widget

@Serializable
@SerialName("AccountsRestWidget")
data class AccountsRestWidget(
  val accountIds: List<AccountId>,
  val name: String?,
  val totalCurrency: CurrencyId?,
): Widget

@Serializable
@SerialName("CurrenciesRatesWidget")
data class CurrencyRatesWidget(
  val currencyIds: List<CurrencyId>,
  val name: String?,
  val baseCurrency: CurrencyId,
): Widget

/**
 * Accounts (kind MONEY, active revision schedule) that need a balance check. [owner] filters which
 * accounts show up: `null` - all of them; otherwise - accounts with that owner, or with no owner at
 * all. See docs/account-check.md.
 */
@Serializable
@SerialName("AccountRevisionTasksWidget")
data class AccountRevisionTasksWidget(
  val name: String?,
  val owner: String? = null,
): Widget

/**
 * Deposits which end in [days] days or have ended already. [owner] filters accounts like in
 * [AccountRevisionTasksWidget]. See docs/deposits.md.
 */
@Serializable
@SerialName("DepositsWidget")
data class DepositsWidget(
  val name: String?,
  val days: Int = 30,
  val owner: String? = null,
): Widget

/**
 * Rows of the cash flow plan [planId] with the flag "remind", which are overdue or are in [days] days.
 * See docs/cash-flow.md.
 */
@Serializable
@SerialName("CashFlowRemindersWidget")
data class CashFlowRemindersWidget(
  val name: String?,
  val planId: Uuid,
  val days: Int = 7,
): Widget

/**
 * Actual version of DashboardContent content
 */
typealias DashboardContent = DashboardContentV1

fun DashboardContent.isVisible(): Boolean = when {
  isHidden -> false
  showAtPlaces.contains(Global.currentPlace) -> true
  hideAtPlaces.contains(Global.currentPlace) -> false
  showEverywhere -> true
  owner == Global.currentUser -> true
  else -> false
}
