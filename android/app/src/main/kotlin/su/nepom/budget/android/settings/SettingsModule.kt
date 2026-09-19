package su.nepom.budget.android.settings

import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val settingsModule = module {
  singleOf(::MainSettingsRepository)
  viewModelOf(::SettingsViewModel)
}