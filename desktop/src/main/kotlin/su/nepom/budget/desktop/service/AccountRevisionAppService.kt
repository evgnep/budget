package su.nepom.budget.desktop.service

import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.inject.Inject
import jakarta.inject.Singleton
import su.nepom.budget.accountrevision.AccountRevisionService

private val logger = KotlinLogging.logger { }

/**
 * Starts [AccountRevisionService] as soon as a database is available and keeps it running for the
 * lifetime of the app.
 */
@Singleton
class AccountRevisionAppService @Inject constructor(
    private val dbService: DbService,
) {
    private val service = AccountRevisionService()

    init {
        dbService.sessionProperty.addListener { _, _, _ -> onDbChanged() }
        onDbChanged()
    }

    private fun onDbChanged() {
        val session = dbService.session ?: return
        logger.info { "Starting account revision service" }
        service.stop()
        service.start(session)
    }

    fun onStop() {
        service.stop()
    }
}
