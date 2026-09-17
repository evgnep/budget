package su.nepom.budget.desktop.ui.transaction.detail

import javafx.scene.Node
import su.nepom.budget.desktop.model.AccountObservable
import su.nepom.budget.event.TransactionContentItem

// common surface every structured operation-type controller (income/expense, transfer, exchange,
// currency transfer) exposes to OperationFormCoordinator - lets the coordinator switch tabs, carry
// values between them and delegate item building/syncing without knowing each form's own fields.
interface OperationTypeForm {

  // builds the items this form currently represents, or null while the form is incomplete
  // (missing account/amount/...) - the coordinator only writes itemsProperty when this is non-null
  fun buildItems(): List<TransactionContentItem>?

  // populates the form's own fields from items (called when the master selection changes, or a
  // matching operation type is detected while syncing from raw "Проводки" rows)
  fun syncFrom(items: List<TransactionContentItem>)

  fun reset()

  // history / read-only view: hide every control that lets the user edit
  fun applyReadOnly()

  // refresh currency labels / rate texts - called after any field change, not only this form's own
  fun refreshLabels()

  // the form's main account (income/expense "Деньги", transfer "Со счёта", exchange/currency
  // transfer's first leg) - used to carry a value when switching tabs
  fun primaryAccount(): AccountObservable?
  fun setPrimaryAccount(account: AccountObservable?)

  // the form's second account (income/expense "Бюджет", transfer "На счёт") - null for exchange
  // and currency transfer, which have no single counterpart account
  fun secondaryAccount(): AccountObservable? = null
  fun setSecondaryAccount(account: AccountObservable?) {}

  fun amountText(): String = ""
  fun setAmountText(text: String) {}

  // last field before descriptionEditField in Tab order, for Shift+Tab
  fun lastFieldBeforeDescription(): Node

  // extra validation problems only this form knows about (currently: unresolved currency-exchange
  // rate on the currency transfer form) - empty when not applicable
  fun validationProblems(): List<String> = emptyList()

  // set by the coordinator once, right after configure() - called whenever this form's own fields
  // change so the coordinator can recompute derived state and write itemsProperty
  var onChanged: (() -> Unit)?
}
