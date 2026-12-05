package su.nepom.budget.desktop.service

import io.github.oshai.kotlinlogging.KotlinLogging
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javafx.beans.property.ReadOnlyObjectProperty
import javafx.beans.property.ReadOnlyObjectWrapper
import su.nepom.budget.desktop.BuildInfo
import su.nepom.budget.mcp.BudgetMcpServer
import su.nepom.budget.mcp.proposal.ProposalStore
import java.net.InetAddress
import java.net.ServerSocket
import java.security.SecureRandom
import java.util.Base64

private val logger = KotlinLogging.logger { }

private val portRange = 20000..45000

sealed interface McpStatus {
    data object Disabled : McpStatus
    data object NoDb : McpStatus
    data class Running(val url: String) : McpStatus
    data class Failed(val message: String) : McpStatus
}

/**
 * Runs the MCP server inside the app: it must use the same database object as the UI.
 * Must be called from the FX thread only.
 */
@Singleton
class McpService @Inject constructor(
    private val dbService: DbService,
    private val localSettingsService: LocalSettingsService,
) {
    private var server: BudgetMcpServer? = null

    // lives longer than the server: changes stay when the server is restarted
    val proposals = ProposalStore()

    private val statusBacked = ReadOnlyObjectWrapper<McpStatus>(McpStatus.Disabled)

    val status: ReadOnlyObjectProperty<McpStatus> = statusBacked.readOnlyProperty

    init {
        dbService.sessionProperty.addListener { _, _, _ ->
            proposals.clear()
            restart()
        }
        restart()
    }

    /**
     * Current settings. Port and token are chosen on the first call and then kept.
     */
    fun settings(): McpSettings {
        val current = localSettingsService.mcp
        val complete = current.copy(
            port = if (current.port == 0) chooseFreePort() else current.port,
            token = current.token.ifBlank { generateToken() },
        )
        if (complete != current) localSettingsService.mcp = complete
        return complete
    }

    fun apply(enabled: Boolean, port: Int) {
        val current = settings()
        val updated = current.copy(enabled = enabled, port = port)
        // apply without changes restarts only a server which does not work, e.g. the port was busy
        if (updated == current && (server != null || !enabled)) return
        localSettingsService.mcp = updated
        restart()
    }

    fun regenerateToken() {
        localSettingsService.mcp = settings().copy(token = generateToken())
        restart()
    }

    fun onStop() = stop()

    private fun restart() {
        stop()
        if (!localSettingsService.mcp.enabled) {
            statusBacked.set(McpStatus.Disabled)
            return
        }
        val db = dbService.db
        if (db == null) {
            statusBacked.set(McpStatus.NoDb)
            return
        }
        val settings = settings()
        try {
            val started = BudgetMcpServer.start(db, settings.port, settings.token, BuildInfo.version, proposals)
            server = started
            statusBacked.set(McpStatus.Running(started.url))
        } catch (e: Exception) {
            logger.error(e) { "Can't start MCP server on port ${settings.port}" }
            statusBacked.set(McpStatus.Failed("Не удалось запустить на порту ${settings.port}: ${e.message}"))
        }
    }

    private fun stop() {
        try {
            server?.close()
        } catch (e: Exception) {
            logger.error(e) { "Can't stop MCP server" }
        }
        server = null
    }

    private fun chooseFreePort(): Int = portRange.shuffled().first { isFree(it) }

    private fun isFree(port: Int): Boolean =
        runCatching { ServerSocket(port, 1, InetAddress.getByName("127.0.0.1")).close() }.isSuccess

    private fun generateToken(): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also { SecureRandom().nextBytes(it) })
}
