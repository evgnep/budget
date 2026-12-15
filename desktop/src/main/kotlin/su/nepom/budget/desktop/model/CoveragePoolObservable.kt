package su.nepom.budget.desktop.model

import javafx.beans.Observable
import su.nepom.budget.db.Session
import su.nepom.budget.desktop.util.db.ObservableEntity
import su.nepom.budget.desktop.util.db.ObservableEntityBuilder
import su.nepom.budget.desktop.util.db.ObservableEntityFactory
import su.nepom.budget.desktop.util.db.SimpleObjectWithIdProperty
import su.nepom.budget.event.CoveragePoolContent
import su.nepom.budget.event.CoverageRule
import su.nepom.budget.event.ImmediateCoverageRule
import su.nepom.budget.event.coveragePoolDao
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.Uuid

class CoveragePoolObservable(
  contentValue: CoveragePoolContent
) : ObservableEntity<CoveragePoolContent> {
  val contentProperty = SimpleObjectWithIdProperty(this, "content", contentValue)
  override val content: CoveragePoolContent get() = contentProperty.get()

  override val uuid: Uuid get() = content.uuid
  override val uuidObservable = contentProperty.map { it.uuid }
  val name = contentProperty.map { it.name }
  val orderNo = contentProperty.map { it.orderNo }
  val hidden = contentProperty.map { it.isHidden }

  override fun properties(): Array<Observable> = arrayOf(contentProperty)

  class Builder(source: CoveragePoolObservable) : ObservableEntityBuilder<CoveragePoolObservable> {
    private val id = source.content.uuid
    var name: String = source.content.name
    var accounts: List<AccountId> = source.content.accounts
    var rule: CoverageRule = source.content.rule
    var allowedTags: Set<String> = source.content.allowedTags
    var orderNo: Int = source.content.orderNo
    var hidden: Boolean = source.content.isHidden

    override fun buildContent() = CoveragePoolContent(id, name, accounts, rule, allowedTags, orderNo, hidden)

    override fun saveAndUpdate(session: Session, target: CoveragePoolObservable) {
      val content = buildContent()
      session.coveragePoolDao.save(content)
      target.contentProperty.set(content)
    }
  }

  class Factory : ObservableEntityFactory<CoveragePoolObservable, Builder> {
    override fun createNew(): CoveragePoolObservable =
      CoveragePoolObservable(CoveragePoolContent(Uuid.generate(), "", emptyList(), ImmediateCoverageRule))

    override fun builder(entity: CoveragePoolObservable) = Builder(entity)
  }
}
