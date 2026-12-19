package su.nepom.budget.desktop.model

import javafx.beans.Observable
import kotlinx.datetime.LocalDate
import su.nepom.budget.db.Session
import su.nepom.budget.desktop.util.db.ObservableEntity
import su.nepom.budget.desktop.util.db.ObservableEntityBuilder
import su.nepom.budget.desktop.util.db.ObservableEntityFactory
import su.nepom.budget.desktop.util.db.SimpleObjectWithIdProperty
import su.nepom.budget.event.CashFlowPlanContent
import su.nepom.budget.event.cashFlowPlanDao
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.CurrencyId
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid

class CashFlowPlanObservable(
  contentValue: CashFlowPlanContent
) : ObservableEntity<CashFlowPlanContent> {
  val contentProperty = SimpleObjectWithIdProperty(this, "content", contentValue)
  override val content: CashFlowPlanContent get() = contentProperty.get()

  override val uuid: Uuid get() = content.uuid
  override val uuidObservable = contentProperty.map { it.uuid }
  val name = contentProperty.map { it.name }
  val orderNo = contentProperty.map { it.orderNo }
  val hidden = contentProperty.map { it.isHidden }

  override fun properties(): Array<Observable> = arrayOf(contentProperty)

  class Builder(source: CashFlowPlanObservable) : ObservableEntityBuilder<CashFlowPlanObservable> {
    private val id = source.content.uuid
    var name: String = source.content.name
    var currency: CurrencyId = source.content.currency
    var accounts: List<AccountId> = source.content.accounts
    var threshold: RawMoney = source.content.threshold
    var horizon: LocalDate? = source.content.horizon
    var orderNo: Int = source.content.orderNo
    var hidden: Boolean = source.content.isHidden

    override fun buildContent() = CashFlowPlanContent(id, name, currency, accounts, threshold, horizon, orderNo, hidden)

    override fun saveAndUpdate(session: Session, target: CashFlowPlanObservable) {
      val content = buildContent()
      session.cashFlowPlanDao.save(content)
      target.contentProperty.set(content)
    }
  }

  /** [defaultCurrency] is the currency of a new plan. */
  class Factory(private val defaultCurrency: () -> CurrencyId?) : ObservableEntityFactory<CashFlowPlanObservable, Builder> {
    override fun createNew(): CashFlowPlanObservable = CashFlowPlanObservable(
      CashFlowPlanContent(
        Uuid.generate(), "",
        // the form does not let to save a plan without a currency
        defaultCurrency() ?: CurrencyId(Uuid.NULL),
      )
    )

    override fun builder(entity: CashFlowPlanObservable) = Builder(entity)
  }
}
