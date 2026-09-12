package su.nepom.budget.db.android.dao

import su.nepom.budget.db.android.AndroidSession
import su.nepom.budget.db.android.mapping.tagsFromDb
import su.nepom.budget.db.android.mapping.toContent
import su.nepom.budget.db.android.mapping.toRow
import su.nepom.budget.db.dao.AccountDao
import su.nepom.budget.event.AccountContent
import su.nepom.budget.model.Uuid

internal class AndroidAccountDao(session: AndroidSession) :
    AbstractAndroidCrudDao<AccountContent>(session), AccountDao {

    private val dao get() = session.room.accounts()

    override fun readAll(): List<AccountContent> = dao.getAll().map { it.toContent() }

    override fun readById(id: Uuid): AccountContent? = dao.getById(id.id)?.toContent()

    override fun readCount(): Int = dao.count()

    override fun write(entity: AccountContent) = dao.upsert(entity.toRow())

    override fun getAllTags(): Set<String> = session.doReadOp {
        dao.allTags().flatMapTo(sortedSetOf()) { it.tagsFromDb() }
    }

    override fun validateUpdate(old: AccountContent, new: AccountContent) {
        require(new.currency.uuid == old.currency.uuid) { "You can't change currency" }
        require(new.kind == old.kind) { "You can't change kind" }
    }
}
