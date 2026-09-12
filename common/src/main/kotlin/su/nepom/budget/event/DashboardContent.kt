package su.nepom.budget.event

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import su.nepom.budget.db.Session
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid

@Serializable
@SerialName("DashboardContentV1")
data class DashboardContentV1(
  override val id: Uuid,
  val owner: String,
  val name: String,
  val order: Int,
  val showAtPlaces: List<String>,
  val hideAtPlaces: List<String>,
  val widgets: List<Widget>,
  override val isHidden: Boolean = false,
): StorableContent, ActualVersionContent {
  override val objectKind: ObjectKind get() = ObjectKind.DASHBOARD

}

@Serializable
sealed interface Widget

data class WidgetAccountBalance(
  val accountIds: List<AccountId>,
  val name: String?,
  val totalCurrency: CurrencyId?,
): Widget

/**
 * Actual version of DashboardContent content
 */
typealias DashboardContent = DashboardContentV1
