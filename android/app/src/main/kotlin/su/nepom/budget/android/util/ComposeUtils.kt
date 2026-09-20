package su.nepom.budget.android.util

import androidx.compose.runtime.Applier
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.coroutines.EmptyCoroutineContext

// Editable local copy of a StateFlow value, resynced when the flow emits a new value.
@Composable
fun <T> StateFlow<T>.collectAsMutableStateWithLifecycle(): MutableState<T> {
  val saved by collectAsStateWithLifecycle()
  return remember(saved) { mutableStateOf(saved) }
}

@Composable
fun <T> MutableStateFlow<T>.bindAsMutableStateWithLifecycle(): MutableState<T> {
  val current by collectAsStateWithLifecycle()
  return remember(this) {
    object : MutableState<T> {
      override var value: T
        get() = current
        set(v) {
          this@bindAsMutableStateWithLifecycle.value = v
        }

      override fun component1() = value
      override fun component2(): (T) -> Unit = { value = it }
    }
  }
}

private object UnitApplier : Applier<Unit> {
  override val current: Unit = Unit
  override fun down(node: Unit) {}
  override fun up() {}
  override fun insertTopDown(index: Int, instance: Unit) {}
  override fun insertBottomUp(index: Int, instance: Unit) {}
  override fun remove(index: Int, count: Int) {}
  override fun move(from: Int, to: Int, count: Int) {}
  override fun clear() {}
}

fun <T : Any> runComposable(content: @Composable () -> T): T {
  lateinit var res: T
  val recomposer = Recomposer(EmptyCoroutineContext)
  val composition = Composition(UnitApplier, recomposer)
  composition.setContent({
    res = content()
  })
  return res
}

@RequiresOptIn(
  message = "Не использовать внутри Composable",
  level = RequiresOptIn.Level.ERROR,
)
@Retention(AnnotationRetention.BINARY)
annotation class NonComposable