package su.nepom.budget.accountrevision

import su.nepom.budget.Global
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
            // Events from other places come from sync, in another thread. Their own place already
            // wrote the revision state events, and the session can be used only in its thread.
            val local = events.filter { it.coords.source == Global.currentPlace }
            invalidateRevisions(session, local.mapNotNull { it.content as? TransactionContent })
        }
    }

    fun stop() {
        subscription?.unsubscribe()
        subscription = null
    }
}

/**
 * Invalidates revision checks of accounts which have one of [transactions] dated earlier than the check.
 * For a changed transaction both versions should be given.
 */
fun invalidateRevisions(session: Session, transactions: Collection<TransactionContent>) {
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
