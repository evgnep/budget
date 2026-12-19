package su.nepom.budget.desktop.model

import javafx.beans.Observable
import su.nepom.budget.desktop.util.db.ObservableEntity
import su.nepom.budget.desktop.util.db.SimpleObjectWithIdProperty
import su.nepom.budget.event.CashFlowRowContent
import su.nepom.budget.model.Uuid

/** A row of a cash flow plan. Rows are changed by dialogs, so there is no builder. */
class CashFlowRowObservable(
  contentValue: CashFlowRowContent
) : ObservableEntity<CashFlowRowContent> {
  val contentProperty = SimpleObjectWithIdProperty(this, "content", contentValue)
  override val content: CashFlowRowContent get() = contentProperty.get()

  override val uuid: Uuid get() = content.uuid
  override val uuidObservable = contentProperty.map { it.uuid }

  override fun properties(): Array<Observable> = arrayOf(contentProperty)
}
