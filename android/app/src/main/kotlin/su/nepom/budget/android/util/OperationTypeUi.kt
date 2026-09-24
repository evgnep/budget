package su.nepom.budget.android.util

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.JoinInner
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.ui.graphics.vector.ImageVector
import su.nepom.budget.model.OperationType

fun operationTypeIcon(type: OperationType): ImageVector = when (type) {
  OperationType.EXPENSE -> Icons.Filled.ArrowDownward
  OperationType.INCOME -> Icons.Filled.ArrowUpward
  OperationType.TRANSFER -> Icons.Filled.SwapHoriz
  OperationType.CURRENCY_EXCHANGE -> Icons.Filled.Autorenew
  OperationType.CURRENCY_TRANSFER -> Icons.Filled.JoinInner
  OperationType.MIXED -> Icons.Filled.SwapHoriz // unreachable, MIXED is rendered as "M" in OperationsPanel
}

fun operationTypeLabel(type: OperationType): String = when (type) {
  OperationType.INCOME -> "Приход"
  OperationType.EXPENSE -> "Расход"
  OperationType.TRANSFER -> "Перевод"
  OperationType.CURRENCY_EXCHANGE -> "Обмен"
  OperationType.CURRENCY_TRANSFER -> "Валюта"
  OperationType.MIXED -> "Смешанная"
}
