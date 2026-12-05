package su.nepom.budget.db.android.dao

import su.nepom.budget.db.android.AndroidSession
import su.nepom.budget.db.android.mapping.toContent
import su.nepom.budget.db.android.mapping.toRow
import su.nepom.budget.db.dao.CurrencyDao
import su.nepom.budget.event.CurrencyContent
import su.nepom.budget.model.Uuid

internal class AndroidCurrencyDao(session: AndroidSession) :
  AbstractAndroidCrudDao<CurrencyContent>(session), CurrencyDao {

  private val dao get() = session.room.currencies()

  override fun readAll(): List<CurrencyContent> = dao.getAll().map { it.toContent() }

  override fun readById(id: Uuid): CurrencyContent? = dao.getById(id.id)?.toContent()

  override fun readCount(): Int = dao.count()

  override fun write(entity: CurrencyContent) {
    val row = entity.toRow()
    if (dao.getById(row.uuid) == null) dao.insert(row) else dao.update(row)
  }

  override fun validateNew(new: CurrencyContent) {
    require(new.digitsAfterPoint >= 0) { "Digits after point must be non-negative" }
  }

  override fun validateUpdate(old: CurrencyContent, new: CurrencyContent) {
    require(new.digitsAfterPoint == old.digitsAfterPoint) { "You can't change digits after point" }
  }
}
