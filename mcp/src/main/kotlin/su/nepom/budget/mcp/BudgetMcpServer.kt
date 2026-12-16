package su.nepom.budget.mcp

import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.server.application.install
import io.ktor.server.cio.CIO
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.modelcontextprotocol.kotlin.sdk.server.Server
import io.modelcontextprotocol.kotlin.sdk.server.ServerOptions
import io.modelcontextprotocol.kotlin.sdk.server.ServerSession
import io.modelcontextprotocol.kotlin.sdk.server.mcpStreamableHttp
import io.modelcontextprotocol.kotlin.sdk.types.CallToolResult
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.ListToolsRequest
import io.modelcontextprotocol.kotlin.sdk.types.ListToolsResult
import io.modelcontextprotocol.kotlin.sdk.types.Method
import io.modelcontextprotocol.kotlin.sdk.types.ServerCapabilities
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.modelcontextprotocol.kotlin.sdk.types.ToolAnnotations
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import su.nepom.budget.db.Db
import su.nepom.budget.db.Session
import su.nepom.budget.mcp.proposal.ProposalStore
import su.nepom.budget.mcp.framework.BudgetTool
import su.nepom.budget.mcp.tool.SERVER_INSTRUCTIONS
import su.nepom.budget.mcp.framework.ToolArgs
import su.nepom.budget.mcp.tool.changeTools
import su.nepom.budget.mcp.tool.getBalancesTool
import su.nepom.budget.mcp.tool.getGuideTool
import su.nepom.budget.mcp.tool.listAccountsTool
import su.nepom.budget.mcp.tool.listDepositsTool
import su.nepom.budget.mcp.tool.listTransactionsTool
import su.nepom.budget.mcp.util.ToolError
import su.nepom.budget.mcp.util.bearerAuth
import kotlin.time.Duration.Companion.hours
import kotlin.time.TimeSource

private val logger = KotlinLogging.logger {}

private const val SERVER_NAME = "budget"

/**
 * MCP server (Streamable HTTP) which reads the budget and collects proposed changes. It listens to the
 * local host only.
 */
class BudgetMcpServer private constructor(
    private val dbSession: Session,
    private val version: String,
    proposals: ProposalStore,
) : AutoCloseable {
    private lateinit var engine: EmbeddedServer<*, *>

    var port: Int = 0
        private set

    val url: String get() = url(port)

    private val tools = listOf(
        getGuideTool, listAccountsTool, getBalancesTool(proposals), listTransactionsTool, listDepositsTool,
    ) + changeTools(proposals)

    private fun listen(requestedPort: Int, token: String) {
        engine = embeddedServer(CIO, host = HOST, port = requestedPort) {
            install(bearerAuth(token))
            mcpStreamableHttp(path = PATH, sessionIdleTimeout = 24.hours) { createMcpServer() }
        }
        engine.start(wait = false)
        port = runBlocking { engine.engine.resolvedConnectors().first().port }
    }

    private fun createMcpServer(): Server {
        val server = Server(
            Implementation(name = SERVER_NAME, version = version),
            ServerOptions(ServerCapabilities(tools = ServerCapabilities.Tools(listChanged = false))),
            SERVER_INSTRUCTIONS,
        )
        tools.forEach { server.add(it) }
        // there is one Server for every client connection, so this is its only session
        server.onConnect { server.sessions.values.forEach { server.logSession(it) } }
        return server
    }

    private fun Server.logSession(session: ServerSession) {
        val id = session.sessionId
        logger.info { "[$id] New connection" }
        session.onInitialized {
            logger.info { "[$id] Initialized by ${session.clientName().orUnknown()}" }
        }
        session.setRequestHandler<ListToolsRequest>(Method.Defined.ToolsList) { _, _ ->
            logger.info { "[$id] ${session.clientName().orUnknown()} asked for the list of tools" }
            ListToolsResult(tools = tools.values.map { it.tool })
        }
        session.onClose { logger.info { "[$id] Connection closed" } }
    }

    private fun ServerSession.clientName(): String? = clientVersion?.let { "${it.name} ${it.version}" }

    private fun String?.orUnknown() = this ?: "unknown client"

    private fun Server.add(tool: BudgetTool) {
        addTool(
            name = tool.name,
            description = tool.description,
            inputSchema = tool.inputSchema,
            toolAnnotations = ToolAnnotations(
                readOnlyHint = tool.readOnly,
                destructiveHint = if (tool.readOnly) null else false,
                openWorldHint = false,
            ),
        ) { request ->
            val client = sessions.values.firstOrNull { it.sessionId == sessionId }?.clientName()
            logged("[$sessionId] ${client.orUnknown()}, tool ${tool.name}", request.arguments) {
                dbSession.coroDbOp {
                    val args = ToolArgs(request.arguments ?: JsonObject(emptyMap()), client.orEmpty())
                    args.checkNames(tool.params.mapTo(mutableSetOf()) { it.name })
                    tool.run(this, args)
                }
            }
        }
    }

    private suspend fun logged(title: String, params: Any?, block: suspend () -> String): CallToolResult {
        logger.info { "$title, params: $params" }
        val start = TimeSource.Monotonic.markNow()
        return try {
            val answer = block()
            logger.info { "$title, ${start.elapsedNow()}, answer: $answer" }
            result(answer)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ToolError) {
            logger.info { "$title, ${start.elapsedNow()}, error: ${e.message}" }
            result(e.message.orEmpty(), isError = true)
        } catch (e: Exception) {
            logger.error(e) { "$title, ${start.elapsedNow()}, failed" }
            result("Внутренняя ошибка: ${e.message}", isError = true)
        }
    }

    private fun result(text: String, isError: Boolean = false) =
        CallToolResult(content = listOf(TextContent(text = text)), isError = isError)

    override fun close() {
        if (::engine.isInitialized) engine.stop(gracePeriodMillis = 0, timeoutMillis = 2000)
        runBlocking { dbSession.coroDbOp { close() } }
        logger.info { "MCP server stopped" }
    }

    companion object {
        private const val HOST = "127.0.0.1"
        private const val PATH = "/mcp"

        fun url(port: Int) = "http://$HOST:$port$PATH"

        /**
         * @param port 0 means any free port
         * @param proposals gets changes which agents propose; it can live longer than the server
         * @throws Exception if the server can't listen to the port
         */
        fun start(
            db: Db,
            port: Int,
            token: String,
            version: String,
            proposals: ProposalStore = ProposalStore(),
        ): BudgetMcpServer {
            require(token.isNotBlank()) { "Token must not be empty" }
            val server = BudgetMcpServer(db.createSession("MCP", createEvents = false), version, proposals)
            try {
                server.listen(port, token)
            } catch (e: Throwable) {
                runCatching { server.close() }
                throw e
            }
            logger.info { "MCP server $version listens ${server.url}" }
            return server
        }
    }
}
