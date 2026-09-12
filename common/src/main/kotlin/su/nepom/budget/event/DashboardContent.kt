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
