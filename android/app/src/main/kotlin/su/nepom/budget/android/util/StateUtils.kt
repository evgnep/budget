package su.nepom.budget.android.util

import androidx.compose.runtime.MutableState

fun <T> MutableState<T>.set(modifier: T.() -> T) {
  value = value.modifier()
}