package su.nepom.budget.mcp.util

import io.github.oshai.kotlinlogging.KotlinLogging
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.createApplicationPlugin
import io.ktor.server.application.hooks.ResponseSent
import io.ktor.server.request.header
import io.ktor.server.request.httpMethod
import io.ktor.server.request.path
import io.ktor.server.response.header
import io.ktor.server.response.respondText
import java.security.MessageDigest

private val logger = KotlinLogging.logger {}

/**
 * Every request must have the token. Host and Origin are checked by the MCP SDK, here refusals are only logged.
 * The Authorization header must never get to the log.
 */
internal fun bearerAuth(token: String) = createApplicationPlugin("BudgetBearerAuth") {
    val expected = "Bearer $token".toByteArray()

    onCall { call ->
        val actual = call.request.header(HttpHeaders.Authorization).orEmpty().toByteArray()
        if (!MessageDigest.isEqual(expected, actual)) {
            logger.warn { "Refused ${call.request.httpMethod.value} ${call.request.path()}: no valid token" }
            call.response.header(HttpHeaders.WWWAuthenticate, "Bearer")
            call.respondText("Unauthorized", status = HttpStatusCode.Unauthorized)
        }
    }

    on(ResponseSent) { call ->
        if (call.response.status() == HttpStatusCode.Forbidden) logger.warn {
            "Refused ${call.request.httpMethod.value} ${call.request.path()}: " +
                    "Host '${call.request.header(HttpHeaders.Host)}', Origin '${call.request.header(HttpHeaders.Origin)}'"
        }
    }
}
