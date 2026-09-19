package su.nepom.budget.android.main

import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val mainModule = module {
  viewModelOf(::MainViewModel)
}