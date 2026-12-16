package su.nepom.budget.desktop.model

import javafx.beans.Observable
import kotlinx.datetime.LocalDate
import su.nepom.budget.db.Session
import su.nepom.budget.desktop.util.db.ObservableEntity
import su.nepom.budget.desktop.util.db.ObservableEntityBuilder
import su.nepom.budget.desktop.util.db.ObservableEntityFactory
import su.nepom.budget.desktop.util.db.SimpleObjectWithIdProperty
import su.nepom.budget.event.DepositInfo
import su.nepom.budget.event.InterestPayment
import su.nepom.budget.event.SubaccountContent
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.ObjectKind
import su.nepom.budget.model.RawMoney
import su.nepom.budget.model.Uuid

class SubaccountObservable(
  contentValue: SubaccountContent
) : ObservableEntity<SubaccountContent> {
  val contentProperty = SimpleObjectWithIdProperty(this, "content", contentValue)
  override val content: SubaccountContent get() = contentProperty.get()

  override val uuid: Uuid get() = content.uuid
  override val uuidObservable = contentProperty.map { it.uuid }
  val name = contentProperty.map { it.name }
  val accountId = contentProperty.map { it.accountId }
  val rest = contentProperty.map { it.rest }
  val hidden = contentProperty.map { it.isHidden }

  private val deposit = contentProperty.map { it.deposit }

  override fun properties(): Array<Observable> =
    arrayOf(uuidObservable, name, accountId, rest, hidden, deposit)

  class Builder(source: SubaccountObservable) : ObservableEntityBuilder<SubaccountObservable> {
    private val id = source.content.uuid
    val accountId = source.content.accountId
    var name: String = source.content.name
    var rest: RawMoney = source.content.rest
    var hidden: Boolean = source.content.isHidden

    var autoRest: Boolean = source.content.autoRest

    private val deposit = source.content.deposit
    var isDeposit: Boolean = deposit != null
    var endDate: LocalDate? = deposit?.endDate
    var openDate: LocalDate? = deposit?.openDate
    var rate: Double? = deposit?.rate
    var floatingRate: Boolean = deposit?.floatingRate == true
    var interestPayment: InterestPayment? = deposit?.interestPayment
    var interestToDeposit: Boolean = deposit?.interestToDeposit == true
    var autoRenewal: Boolean = deposit?.autoRenewal == true
    var replenishment: Boolean = deposit?.replenishment == true
    var freeWithdrawal: Boolean = deposit?.freeWithdrawal == true
    var earlyWithdrawal: Boolean = deposit?.earlyWithdrawal == true
    var comment: String = deposit?.comment ?: ""

    override fun buildContent() =
      SubaccountContent(id, accountId, name, if (autoRest) RawMoney.ZERO else rest, hidden, buildDeposit(), autoRest)

    private fun buildDeposit(): DepositInfo? {
      if (!isDeposit || autoRest) return null
      return DepositInfo(
        endDate = requireNotNull(endDate) { "Не задана дата окончания вклада" },
        openDate = openDate,
        rate = rate,
        floatingRate = floatingRate,
        interestPayment = interestPayment,
        interestToDeposit = interestToDeposit,
        autoRenewal = autoRenewal,
        replenishment = replenishment,
        freeWithdrawal = freeWithdrawal,
        earlyWithdrawal = earlyWithdrawal && !freeWithdrawal,
        comment = comment.trim(),
      )
    }

    override fun saveAndUpdate(session: Session, target: SubaccountObservable) {
      val content = buildContent()
      session.simpleObjectDao<SubaccountContent>(ObjectKind.SUBACCOUNT).save(content)
      target.contentProperty.set(content)
    }
  }

  // accountId is set by the owning screen once it knows which account the "new" button is for
  class Factory : ObservableEntityFactory<SubaccountObservable, Builder> {
    var accountId: AccountId = AccountId(Uuid.NULL)

    override fun createNew(): SubaccountObservable =
      SubaccountObservable(SubaccountContent(Uuid.generate(), accountId, "", RawMoney.ZERO, false))

    override fun builder(entity: SubaccountObservable) = Builder(entity)
  }
}
