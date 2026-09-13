package su.nepom.budget.db.sqlite

import kotlinx.datetime.Instant
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import su.nepom.budget.accountrevision.applyRevisionState
import su.nepom.budget.accountrevision.currentRevisionState
import su.nepom.budget.accountrevision.undoRevisionState
import su.nepom.budget.event.AccountRevisionStateContent
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.Uuid

internal class SqliteAccountRevisionStateDaoTest : AbstractDbTest() {
    private val dao by lazy { session.simpleObjectDao<AccountRevisionStateContent>(ObjectKind.ACCOUNT_REVISION_STATE) }
    private val account = AccountId(Uuid.generate())

    @Test
    fun `checking an account keeps a single record, overwritten in place`() {
        applyRevisionState(dao, account, checkedAt = Instant.fromEpochSeconds(100))
        session.commit()
        applyRevisionState(dao, account, checkedAt = Instant.fromEpochSeconds(200))
        session.commit()

        assertThat(dao.getAll(withHidden = false)).hasSize(1)
        assertThat(currentRevisionState(dao, account)?.checkedAt).isEqualTo(Instant.fromEpochSeconds(200))
    }

    @Test
    fun `undo restores the previous state from the event log`() {
        applyRevisionState(dao, account, checkedAt = Instant.fromEpochSeconds(100))
        session.commit()
        applyRevisionState(dao, account, checkedAt = Instant.fromEpochSeconds(200))
        session.commit()

        undoRevisionState(dao, account)
        session.commit()

        assertThat(currentRevisionState(dao, account)?.checkedAt).isEqualTo(Instant.fromEpochSeconds(100))
        assertThat(dao.getAll(withHidden = false)).hasSize(1)
    }

    @Test
    fun `undo does nothing when there is no earlier state`() {
        applyRevisionState(dao, account, checkedAt = Instant.fromEpochSeconds(100))
        session.commit()

        undoRevisionState(dao, account)
        session.commit()

        assertThat(currentRevisionState(dao, account)?.checkedAt).isEqualTo(Instant.fromEpochSeconds(100))
    }
}
