package su.nepom.budget.android.di

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider

// Small helper so each ViewModel companion can build its own Factory without boilerplate.
fun <VM : ViewModel> viewModelFactory(create: () -> VM): ViewModelProvider.Factory =
  object : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = create() as T
  }
