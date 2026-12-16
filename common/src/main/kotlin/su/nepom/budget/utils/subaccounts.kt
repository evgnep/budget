package su.nepom.budget.utils

import su.nepom.budget.event.SubaccountContent
import su.nepom.budget.model.RawMoney

/**
 * Subaccounts of one account with the computed rest of the automatic one: the rest of the account
 * minus the other visible subaccounts. It can be less than zero. An account should have only one
 * automatic subaccount; if there are more (after sync), the first by name gets the money.
 */
fun withAutoRest(subaccounts: Collection<SubaccountContent>, accountRest: RawMoney): List<SubaccountContent> {
  val auto = subaccounts.filter { it.autoRest && !it.isHidden }
    .minWithOrNull(compareBy({ it.name }, { it.uuid.id }))
  val manual = subaccounts.filter { !it.autoRest && !it.isHidden }.sumOf { it.rest.value }
  return subaccounts.map {
    when {
      !it.autoRest -> it
      it === auto -> it.copy(rest = RawMoney(accountRest.value - manual))
      else -> it.copy(rest = RawMoney.ZERO)
    }
  }
}
