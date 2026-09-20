package su.nepom.budget.android.account

import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module

val accountModule = module {
  singleOf(::AccountRepository)
}
