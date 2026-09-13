package su.nepom.budget.accountrevision

import su.nepom.budget.db.Db
import su.nepom.budget.db.Session
import su.nepom.budget.event.AccountRevisionStateContent
import su.nepom.budget.event.TransactionContent
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.ObjectKind

/**
 * Watches transaction changes and invalidates ("слёт") an account's revision check as soon as a
 * created/edited/deleted transaction is dated earlier than the moment of the check. Runs for the
 * whole app lifetime, independent of any open UI window. See docs/account-check.md.
 */
class AccountRevisionService {
    private var subscription: Db.Subscription? = null

    fun start(session: Session) {
        subscription = session.db.subscribe(Db.SubscribeKind.TRANSACTION) { events ->
            onTransactionEvents(session, events.mapNotNull { it.content as? TransactionContent })
        }
    }

    fun stop() {
        subscription?.unsubscribe()
        subscription = null
    }

    private fun onTransactionEvents(session: Session, transactions: List<TransactionContent>) {
        if (transactions.isEmpty()) return
        val affectedAccounts = transactions.flatMapTo(mutableSetOf<AccountId>()) { tx -> tx.items.map { it.account } }
        val dao = session.simpleObjectDao<AccountRevisionStateContent>(ObjectKind.ACCOUNT_REVISION_STATE)
        for (accountId in affectedAccounts) {
            val state = currentRevisionState(dao, accountId) ?: continue
            val checkedAt = state.checkedAt ?: continue
            val invalidated = transactions.any { tx ->
                tx.date < checkedAt && tx.items.any { it.account == accountId }
            }
            if (invalidated) applyRevisionState(dao, accountId, checkedAt = null)
        }
    }
}
