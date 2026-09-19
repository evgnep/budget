package su.nepom.budget.android.util

import kotlinx.coroutines.flow.MutableStateFlow

fun <T> MutableStateFlow<T>.set(modifier: T.() -> T) {
  value = value.modifier()
}