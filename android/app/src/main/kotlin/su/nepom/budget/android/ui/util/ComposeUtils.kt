package su.nepom.budget.android.ui.util

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow

// Editable local copy of a StateFlow value, resynced when the flow emits a new value.
@Composable
fun <T> StateFlow<T>.collectAsMutableStateWithLifecycle(): MutableState<T> {
    val saved by collectAsStateWithLifecycle()
    return remember(saved) { mutableStateOf(saved) }
}
