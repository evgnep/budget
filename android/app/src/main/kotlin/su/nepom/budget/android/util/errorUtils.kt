package su.nepom.budget.android.util

import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Composable
fun Modifier.borderError(
    error: String?,
    width: Dp = 1.dp,
    color: Color = MaterialTheme.colorScheme.outline,
    shape: Shape = RectangleShape
): Modifier = border(
    width,
    colorError(error, color),
    shape,
)

@Composable
fun colorError(error: String?, color: Color): Color =
    if (error != null) MaterialTheme.colorScheme.error else color

fun supportingTextError(error: String?) = @Composable {
    if (error != null) Text(error)
}
