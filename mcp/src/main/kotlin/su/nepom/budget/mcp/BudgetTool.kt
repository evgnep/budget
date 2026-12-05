package su.nepom.budget.mcp

import io.modelcontextprotocol.kotlin.sdk.types.ToolSchema
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import su.nepom.budget.db.Session

/**
 * A tool of the server. [run] is called in the thread of the db session and returns the text of the answer.
 */
internal class BudgetTool(
    val name: String,
    val description: String,
    val params: List<Param>,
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

internal fun stringParam(name: String, description: String, values: List<String> = emptyList()) =
    BudgetTool.Param(name) {
        put("type", "string")
        put("description", description)
        if (values.isNotEmpty()) putJsonArray("enum") { values.forEach { add(it) } }
    }

internal fun stringsParam(name: String, description: String) = BudgetTool.Param(name) {
    put("type", "array")
    putJsonObject("items") { put("type", "string") }
    put("description", description)
}

internal fun booleanParam(name: String, description: String) = BudgetTool.Param(name) {
    put("type", "boolean")
    put("description", description)
}

internal fun intParam(name: String, description: String) = BudgetTool.Param(name) {
    put("type", "integer")
    put("description", description)
}
