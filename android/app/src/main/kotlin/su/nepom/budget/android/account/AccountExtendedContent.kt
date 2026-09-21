package su.nepom.budget.android.account

import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.model.ContentHolder
import su.nepom.budget.model.Id
import su.nepom.budget.model.ObjectWithId
import su.nepom.budget.model.RawMoney
import java.math.BigDecimal

// dailyBalance is "остаток на день" (see docs/budget.md), null when the account has no active budget.
data class AccountExtendedContent(
  val account: AccountContent,
  val rest: BigDecimal,
  val currency: CurrencyContent,
  val dailyBalance: RawMoney? = null,
): ObjectWithId, ContentHolder<AccountContent> {
  override val id: Id get() = account.id

  override val content = account
}
