package su.nepom.budget.desktop.ui.transaction.detail

import su.nepom.budget.desktop.ui.transaction.AccountPicker
import javafx.application.Platform
import javafx.beans.property.SimpleObjectProperty
import javafx.scene.control.Button
import javafx.scene.control.ComboBox
import javafx.stage.Stage
import javafx.util.StringConverter
import org.controlsfx.control.SearchableComboBox
import su.nepom.budget.desktop.model.AccountObservable
import su.nepom.budget.desktop.service.AccountService
import su.nepom.budget.desktop.service.CurrencyService
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.CurrencyId

// a "pick account" control: SearchableComboBox ("name, currency", filters as you type in its
// own popup search field - see ControlsFX SearchableComboBoxSkin) + "..." button that opens the
// picker dialog + "x" button that clears, with currency/kind limits for both the combo
// suggestions and the picker.
class AccountField(
  private val combo: SearchableComboBox<AccountObservable>,
  private val button: Button,
  private val clearButton: Button,
  private val kindProvider: () -> AccountKind?,
  private val currencyProvider: () -> CurrencyId?,
  private val accountService: AccountService,
  private val currencyService: CurrencyService,
  private val accountPicker: AccountPicker,
  private val stage: () -> Stage,
) {
  val account = SimpleObjectProperty<AccountObservable?>(this, "account", null)
  val pickButton: Button get() = button
  val removeButton: Button get() = clearButton
  val comboBox: ComboBox<AccountObservable> get() = combo

  // guards against the combo's value-sync listener feeding back into account
  private var applyingAccount = false

  // after Enter/Tab the skin clears its internal search field, which rebuilds its internal
  // filtered items list, resets its own selection and, via the bidirectional value binding,
  // bounces our value back to null right after a real pick - and restoring it immediately,
  // in the same listener call, retriggers the very same cascade synchronously (confirmed via
  // logging: an endless null/restore ping-pong within one call stack). Coalesce reactions to
  // a single deferred check on the next pulse instead, once the cascade has settled.
  private var settlePending = false

  init {
    // keep Tab within the meaningful sequence of fields (date/accounts/amount/description/flag) -
    // the "..." picker and "x" clear buttons stay reachable by mouse only
    button.isFocusTraversable = false
    clearButton.isFocusTraversable = false
    combo.converter = object : StringConverter<AccountObservable>() {
      override fun toString(a: AccountObservable?): String =
        a?.let { accountComboText(it, currencyService) } ?: ""
      override fun fromString(text: String?): AccountObservable? = null
    }
    // populate suggestions lazily (not in init - kindProvider/currencyProvider may read
    // sibling AccountFields that are still being constructed at that point), right before
    // the popup shows. A click never focuses combo itself - the skin's own internal
    // delegate combo box gets the click, so combo.focusedProperty() never fired for mouse
    // use; combo.showingProperty() fires reliably either way. Deferred via runLater: a
    // click actually lands on the skin's internal delegate combo box, which is still
    // mid-way through its own show()/popup-population when this listener fires (nested via
    // the skin's own showingProperty cross-wiring) - mutating combo.items synchronously
    // there corrupted an in-progress iteration over it (IndexOutOfBoundsException).
    combo.showingProperty().addListener { _, _, showing ->
      if (showing) Platform.runLater { combo.items.setAll(matchingAccounts()) }
    }
    combo.valueProperty().addListener { _, _, v ->
      if (applyingAccount) return@addListener
      if (v != null) {
        account.set(v)
        return@addListener
      }
      if (account.get() == null || settlePending) return@addListener
      settlePending = true
      Platform.runLater {
        settlePending = false
        val settled = combo.value
        if (settled != null) {
          if (settled !== account.get()) account.set(settled)
        } else if (account.get() != null) {
          applyingAccount = true
          combo.value = account.get()
          applyingAccount = false
        }
      }
    }

    account.addListener { _, _, v ->
      // don't touch combo.items here - mutating it while a selection is still being
      // committed (e.g. right after Enter/click, from the combo's own value listener
      // above) made the library's internal filtered list lose the selection and bounce
      // the value back to null. The item list only needs refreshing before the user
      // opens the dropdown, which the focus listener above already covers.
      applyingAccount = true
      combo.value = v
      applyingAccount = false
    }
    clearButton.disableProperty().bind(account.isNull)
    clearButton.setOnAction { account.set(null) }
    button.setOnAction {
      val pre = account.get()?.let { setOf(AccountId(it.uuid)) } ?: emptySet()
      val picked = accountPicker.pick(
        stage(), pre, multi = false,
        currency = currencyProvider(), kind = kindProvider(),
      ) ?: return@setOnAction
      val id = picked.firstOrNull() ?: return@setOnAction
      account.set(accountService.accounts[id.uuid])
    }
  }

  private fun matchingAccounts(): List<AccountObservable> {
    val kind = kindProvider()
    val currency = currencyProvider()
    return accountService.accounts
      .filter { !it.content.hidden }
      .filter { kind == null || it.content.kind == kind }
      .filter { currency == null || it.content.currency == currency }
      .sortedBy { it.content.name }
  }

  val value: AccountObservable? get() = account.get()
  fun set(a: AccountObservable?) = account.set(a)

  // history / read-only view: hide the picker/clear buttons, disable the combo
  fun applyReadOnly() {
    pickButton.isVisible = false
    pickButton.isManaged = false
    removeButton.isVisible = false
    removeButton.isManaged = false
    comboBox.isDisable = true
  }

  // lock the field against editing while some other control drives its value (e.g. "Использовать
  // счета обмена" auto-filling the exchange accounts) - unlike applyReadOnly, this keeps the
  // buttons visible/enabled-looking except forced off, so it can be reversed with unlock()
  fun setLocked(locked: Boolean) {
    comboBox.isDisable = locked
    pickButton.isDisable = locked
    // removeButton's disableProperty is bound to account.isNull (see init above) - setting
    // isDisable directly on a bound property throws, so unbind/rebind instead
    if (locked) {
      removeButton.disableProperty().unbind()
      removeButton.isDisable = true
    } else {
      removeButton.disableProperty().bind(account.isNull)
    }
  }
}
