package su.nepom.budget.mcp.framework

import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.putJsonObject
import su.nepom.budget.db.Session

/**
 * A tool of the server. [run] is called in the thread of the db session and returns the text of the answer.
 */
internal class BudgetTool(
    val name: String,
    val description: String,
    val params: List<Param>,
    // false for tools which change the list of proposed changes
    val readOnly: Boolean = true,
    val run: Session.(ToolArgs) -> String,
) {
    class Param(
        val name: String,
        val required: Boolean = false,
        val schema: JsonObjectBuilder.() -> Unit,
    )

    val inputSchema: ToolSchema
        get() = ToolSchema(
            properties = buildJsonObject {
                params.forEach { putJsonObject(it.name, it.schema) }
            },
            required = params.filter { it.required }.map { it.name },
        )
}
