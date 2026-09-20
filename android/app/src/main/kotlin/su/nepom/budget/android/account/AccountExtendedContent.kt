package su.nepom.budget.android.account

import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.model.Id
import su.nepom.budget.model.ObjectWithId
import java.math.BigDecimal

data class AccountExtendedContent(
  val account: AccountContent,
  val rest: BigDecimal,
  val currency: CurrencyContent,
): ObjectWithId {
  override val id: Id get() = account.id
}
