package su.nepom.budget.desktop.util.fx

import javafx.application.Platform
import javafx.scene.control.Alert
import javafx.scene.control.ButtonType
import su.nepom.budget.accountrevision.applyRevisionState
import su.nepom.budget.accountrevision.undoRevisionState
import su.nepom.budget.db.Db
import su.nepom.budget.db.dao.SimpleObjectDao
import su.nepom.budget.desktop.service.DbService
import su.nepom.budget.event.AccountRevisionStateContent
import su.nepom.budget.model.AccountId
import su.nepom.budget.utils.SecondsClock
import kotlin.jvm.optionals.getOrNull

/**
 * Asks the user to confirm, then marks [accountId] as revision-checked "now" - shared by every UI
 * entry point that offers this action (balances table, account-rest widget, revision-tasks
 * widget), so the confirmation isn't reimplemented three times. See docs/account-check.md.
 */
fun confirmAndMarkRevisionChecked(
  dao: SimpleObjectDao<AccountRevisionStateContent>,
  accountId: AccountId,
  accountName: String,
) {
  val confirmed = Alert(
    Alert.AlertType.CONFIRMATION,
    "Отметить счёт \"$accountName\" проверенным?",
    ButtonType.YES, ButtonType.NO,
  ).showAndWait().getOrNull() == ButtonType.YES
  if (!confirmed) return
  runAndShowError { applyRevisionState(dao, accountId, checkedAt = SecondsClock.now()) }
}

/**
 * Asks the user to confirm, then undoes the current revision check of [accountId] - shared by
 * every UI entry point that offers this action. See docs/account-check.md.
 */
fun confirmAndUndoRevisionChecked(
  dao: SimpleObjectDao<AccountRevisionStateContent>,
  accountId: AccountId,
  accountName: String,
) {
  val confirmed = Alert(
    Alert.AlertType.CONFIRMATION,
    "Отменить проверку счёта \"$accountName\"?",
    ButtonType.YES, ButtonType.NO,
  ).showAndWait().getOrNull() == ButtonType.YES
  if (!confirmed) return
  runAndShowError { undoRevisionState(dao, accountId) }
}
