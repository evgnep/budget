package su.nepom.budget.android.dashboard

import org.koin.core.module.dsl.singleOf
import org.koin.dsl.module

val dashboardModule = module {
  singleOf(::DashboardRepository)
}
