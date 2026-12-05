package su.nepom.budget.accountrevision

import kotlinx.datetime.Instant
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import su.nepom.budget.db.Session
import su.nepom.budget.db.dao.SimpleObjectDao
import su.nepom.budget.event.AccountRevisionStateContent
import su.nepom.budget.event.AiOrigin
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.Uuid

class AccountRevisionTransitionsTest {

    // undoRevisionState reads the real event log (session.eventDao), so it is covered by
    // SqliteAccountRevisionStateDaoTest instead - here only the DB-independent parts are tested.
    private class FakeDao : SimpleObjectDao<AccountRevisionStateContent> {
        val store = mutableMapOf<Uuid, AccountRevisionStateContent>()
        override val session: Session get() = throw NotImplementedError()
        override fun getAll(withHidden: Boolean): List<AccountRevisionStateContent> = store.values.toList()
        override fun getById(id: Uuid): AccountRevisionStateContent? = store[id]
        override fun count(): Int = store.size
        override fun save(entity: AccountRevisionStateContent, ai: AiOrigin?): AccountRevisionStateContent {
            store[entity.id.uuid] = entity
            return entity
        }
    }

    private val account = AccountId(Uuid.generate())

    @Test
    fun `there is no state before the first check`() {
        val dao = FakeDao()
        assertThat(currentRevisionState(dao, account)).isNull()
    }

    @Test
    fun `checking an account stores it as the single current state`() {
        val dao = FakeDao()
        applyRevisionState(dao, account, checkedAt = Instant.fromEpochSeconds(100))

        assertThat(dao.getAll(withHidden = false)).hasSize(1)
        assertThat(currentRevisionState(dao, account)?.checkedAt).isEqualTo(Instant.fromEpochSeconds(100))
    }

    @Test
    fun `a new check overwrites the previous state in place`() {
        val dao = FakeDao()
        applyRevisionState(dao, account, checkedAt = Instant.fromEpochSeconds(100))
        applyRevisionState(dao, account, checkedAt = Instant.fromEpochSeconds(200))

        assertThat(dao.getAll(withHidden = false)).hasSize(1)
        assertThat(currentRevisionState(dao, account)?.checkedAt).isEqualTo(Instant.fromEpochSeconds(200))
    }

    @Test
    fun `cancelling (checkedAt = null) also overwrites in place`() {
        val dao = FakeDao()
        applyRevisionState(dao, account, checkedAt = Instant.fromEpochSeconds(100))
        applyRevisionState(dao, account, checkedAt = null)

        assertThat(dao.getAll(withHidden = false)).hasSize(1)
        assertThat(currentRevisionState(dao, account)?.checkedAt).isNull()
    }
}
