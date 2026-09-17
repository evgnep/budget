package su.nepom.budget.desktop.ui.transaction.detail

import javafx.scene.control.TextField
import su.nepom.budget.desktop.model.AccountObservable
import su.nepom.budget.desktop.service.CurrencyService
import su.nepom.budget.utils.evalMoneyFormula
import su.nepom.budget.utils.format
import su.nepom.budget.utils.toRawMoney

fun digitsOf(account: AccountObservable?, currencyService: CurrencyService): Int =
  account?.let { currencyService.currencies[it.content.currency.uuid]?.content?.digitsAfterPoint } ?: 2

fun currencyName(account: AccountObservable, currencyService: CurrencyService): String =
  currencyService.currencies[account.content.currency.uuid]?.content?.name ?: "-"

fun accountComboText(account: AccountObservable, currencyService: CurrencyService): String =
  "${account.content.name}, ${currencyName(account, currencyService)}"

// returns the formula result rounded to the currency scale, or the original text if it is empty
// or not a valid formula
fun evaluateAmountFormula(text: String, digits: Int): String {
  if (text.isBlank()) return text
  val value = evalMoneyFormula(text) ?: return text
  return runCatching { value.toRawMoney(digits).format(digits) }.getOrDefault(text)
}

// on focus loss, replace the field text with the evaluated formula result
fun installFormulaEvaluation(field: TextField, digits: () -> Int) {
  field.focusedProperty().addListener { _, wasFocused, focused ->
    if (wasFocused && !focused && field.isEditable) {
      val evaluated = evaluateAmountFormula(field.text.orEmpty(), digits())
      if (evaluated != field.text) field.text = evaluated
    }
  }
}
