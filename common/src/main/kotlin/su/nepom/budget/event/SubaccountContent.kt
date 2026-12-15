package su.nepom.budget.event

import kotlinx.datetime.LocalDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import su.nepom.budget.db.Session
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid

@Serializable
@SerialName("SubaccountContentV1")
data class SubaccountContentV1(
  override val id: Uuid,
  val accountId: AccountId,
  val name: String,
  val rest: RawMoney,
  override val isHidden: Boolean = false,
  // the money can be taken from this date (end of a deposit); null - at once. See docs/coverage.md
  val availableFrom: LocalDate? = null,
  // the money can be taken before availableFrom, usually losing interest
  val earlyWithdrawal: Boolean = false,
): StorableContent, ActualVersionContent {
  override val objectKind: ObjectKind get() = ObjectKind.SUBACCOUNT
}

/**
 * Actual version of Sabaccount content
 */
typealias SubaccountContent = SubaccountContentV1

fun SubaccountContent.validate(session: Session) {
  val account = requireNotNull(session.accountDao.getById(accountId.uuid)) {
    "Account ${accountId.uuid} not found"
  }
  require(account.kind == AccountKind.MONEY) {
    "Subaccounts are only allowed for MONEY accounts, but account ${accountId.uuid} is ${account.kind}"
  }
}