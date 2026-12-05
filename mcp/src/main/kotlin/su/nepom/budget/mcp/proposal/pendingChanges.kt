package su.nepom.budget.mcp.proposal

import kotlinx.datetime.Instant
import su.nepom.budget.accountrevision.invalidateRevisions
import su.nepom.budget.db.Session
import su.nepom.budget.event.AiOrigin
import su.nepom.budget.event.TransactionContent
import su.nepom.budget.mcp.tool.Catalog
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.OperationType
import su.nepom.budget.model.RawMoney

internal val simpleTypes = setOf(OperationType.INCOME, OperationType.EXPENSE, OperationType.TRANSFER)

/**
 * Why the change can't be accepted now, or null if it can.
 */
fun Session.staleReason(change: ProposedChange): String? = staleReason(change, Catalog(this))

private fun Session.staleReason(change: ProposedChange, catalog: Catalog): String? {
    val before = change.before
    if (before != null && transactionDao.getById(before.id) != before) {
        return "Операция изменилась после предложения"
    }
    val after = change.after
    val oldAccounts = before?.items?.mapTo(mutableSetOf()) { it.account }.orEmpty()
    after.items.forEach { item ->
        val account = catalog.accounts[item.account.uuid] ?: return "Нет одного из счетов"
        if (account.hidden && item.account !in oldAccounts) return "Счёт \"${account.name}\" теперь скрыт"
    }
    if (after.items != before?.items && OperationType.calculate(after.items, catalog.accountHolders) !in simpleTypes) {
        return "Счета изменились: это больше не приход, расход или перевод"
    }
    return null
}

/**
 * @return reasons of changes which can't be accepted now, by number of the change
 */
fun Session.staleReasons(changes: List<ProposedChange>): Map<Int, String> {
    if (changes.isEmpty()) return emptyMap()
    val catalog = Catalog(this)
    return changes.mapNotNull { change -> staleReason(change, catalog)?.let { change.no to it } }.toMap()
}

/**
 * Saves all changes in one transaction, nothing is saved in case of any error.
 * The session must create events and must be able to write.
 */
fun Session.applyChanges(changes: List<ProposedChange>) = inTransaction {
    val stale = staleReasons(changes)
    check(stale.isEmpty()) {
        stale.entries.joinToString("; ", prefix = "Есть устаревшие изменения: ") { "№${it.key} - ${it.value}" }
    }
    changes.forEach { transactionDao.save(it.after, AiOrigin(it.comment, it.client)) }
    // here, because errors of db listeners are only logged
    invalidateRevisions(this, changes.flatMap { listOfNotNull(it.before, it.after) })
}

data class BalanceEffect(val account: AccountId, val now: RawMoney, val after: RawMoney)

/**
 * How rests of accounts change if all changes are accepted. Changes which can't be accepted are skipped.
 */
fun Session.balanceEffects(changes: List<ProposedChange>): List<BalanceEffect> {
    val stale = staleReasons(changes)
    val deltas = balanceDeltas(changes.filterNot { it.no in stale })
    if (deltas.isEmpty()) return emptyList()
    val rests = transactionDao.accountRest(deltas.keys, null)
    return deltas.map { (account, delta) ->
        val now = rests[account] ?: RawMoney.ZERO
        BalanceEffect(account, now, RawMoney(now.value + delta))
    }
}

/**
 * How [changes] move rests of accounts at the moment [upTo], null means "at all times".
 */
internal fun balanceDeltas(changes: List<ProposedChange>, upTo: Instant? = null): Map<AccountId, Long> {
    val result = mutableMapOf<AccountId, Long>()
    fun add(transaction: TransactionContent?, sign: Int) {
        if (transaction == null || transaction.deleted) return
        if (upTo != null && transaction.date > upTo) return
        transaction.items.forEach { result.merge(it.account, sign * it.money.value, Long::plus) }
    }
    changes.forEach {
        add(it.before, -1)
        add(it.after, 1)
    }
    return result
}
