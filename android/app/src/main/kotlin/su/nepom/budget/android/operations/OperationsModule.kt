package su.nepom.budget.android.operations

import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val operationsModule = module {
  singleOf(::OperationsRepository)
  viewModelOf(::OperationsViewModel)
}
