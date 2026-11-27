package com.stocksim.app.data.repo

import com.stocksim.app.core.model.AppSettings
import com.stocksim.app.data.local.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn

/** DataStore 支撑的设置仓库；[settings] 以 AppSettings() 默认值起步，避免首帧空设置。 */
class SettingsRepositoryImpl(
    private val store: SettingsStore,
    scope: CoroutineScope
) : SettingsRepository {

    override val settings: StateFlow<AppSettings> =
        store.observe().stateIn(scope, SharingStarted.Eagerly, AppSettings())

    override suspend fun update(transform: (AppSettings) -> AppSettings) {
        val current = store.current()
        store.write(transform(current))
    }
}
