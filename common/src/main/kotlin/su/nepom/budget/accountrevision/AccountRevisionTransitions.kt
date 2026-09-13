package su.nepom.budget.accountrevision

import kotlinx.datetime.Instant
import su.nepom.budget.db.dao.SimpleObjectDao
import su.nepom.budget.event.AccountRevisionStateContent
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.ObjectKind

/** Current revision state of [accountId], or `null` if it was never checked. */
fun currentRevisionState(
    dao: SimpleObjectDao<AccountRevisionStateContent>,
    accountId: AccountId,
): AccountRevisionStateContent? = dao.getById(accountId.uuid)

/**
 * Applies a new revision state to [accountId] (checked at [checkedAt], or `null` to mark it as not
 * checked / invalidated). Overwrites the account's single record in place - see docs/account-check.md.
 */
fun applyRevisionState(
    dao: SimpleObjectDao<AccountRevisionStateContent>,
    accountId: AccountId,
    checkedAt: Instant?,
) {
    dao.save(AccountRevisionStateContent(accountId, checkedAt))
}

/**
 * Undoes the current revision state of [accountId] by restoring whatever it was before the last
 * change, read from the event log (the previous-but-one event for this object - the last one is
 * the current state itself). Does nothing if there is no earlier state to revert to.
 */
fun undoRevisionState(dao: SimpleObjectDao<AccountRevisionStateContent>, accountId: AccountId) {
    val events = dao.session.eventDao.getEventsForObject(accountId.uuid, ObjectKind.ACCOUNT_REVISION_STATE)
    val previous = events.getOrNull(1)?.content as? AccountRevisionStateContent ?: return
    dao.save(previous)
}
