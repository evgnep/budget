package su.nepom.budget.utils

import su.nepom.budget.event.AccountContent
import su.nepom.budget.event.TagGroupContent
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.RawMoney

// Rules are in docs/slices.md

const val SLICE_NOT_SPECIFIED = "не указан"

/** A way to split accounts into parts. */
sealed interface SliceDimension {
  val label: String

  /** The part of the account; [currencyName] gives the name of a currency. */
  fun keyOf(account: AccountContent, currencyName: (CurrencyId) -> String): String

  data object Currency : SliceDimension {
    override val label get() = "Валюта"
    override fun keyOf(account: AccountContent, currencyName: (CurrencyId) -> String) = currencyName(account.currency)
  }

  data object Owner : SliceDimension {
    override val label get() = "Владелец"
    override fun keyOf(account: AccountContent, currencyName: (CurrencyId) -> String) =
      account.owner?.trim()?.ifEmpty { null } ?: SLICE_NOT_SPECIFIED
  }

  data class Group(val group: TagGroupContent) : SliceDimension {
    override val label get() = group.name
    override fun keyOf(account: AccountContent, currencyName: (CurrencyId) -> String) =
      group.valueOf(account)?.takeIf { group.appliesTo(account) } ?: SLICE_NOT_SPECIFIED
  }
}

/** An account with its rest and the rest in the target currency (null if there is no rate). */
class SliceAccount(val account: AccountContent, val rest: RawMoney, val value: Double?)

/**
 * A part of the money. [key] is the value of the dimension of this level ("" for the root), [value] is
 * the sum of the accounts in the target currency, accounts without a rate are not counted.
 * Children are the parts of the next dimension; on the last level there are no children, only [accounts].
 */
class SliceNode(
  val key: String,
  val value: Double,
  val children: List<SliceNode>,
  val accounts: List<SliceAccount>,
)

/**
 * Splits [accounts] by [dimensions] in this order. Children are sorted by value, the largest first,
 * "не указан" is always the last. Accounts are sorted by name.
 */
fun buildSlices(
  accounts: List<SliceAccount>,
  dimensions: List<SliceDimension>,
  currencyName: (CurrencyId) -> String,
): SliceNode = node("", accounts, dimensions, currencyName)

private fun node(
  key: String,
  accounts: List<SliceAccount>,
  dimensions: List<SliceDimension>,
  currencyName: (CurrencyId) -> String,
): SliceNode {
  val children = dimensions.firstOrNull()?.let { dimension ->
    accounts.groupBy { dimension.keyOf(it.account, currencyName) }
      .map { (childKey, list) -> node(childKey, list, dimensions.drop(1), currencyName) }
      .sortedWith(compareBy<SliceNode> { it.key == SLICE_NOT_SPECIFIED }.thenByDescending { it.value }.thenBy { it.key })
  }.orEmpty()
  return SliceNode(
    key = key,
    value = accounts.sumOf { it.value ?: 0.0 },
    children = children,
    accounts = accounts.sortedBy { it.account.name.lowercase() },
  )
}
