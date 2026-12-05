package su.nepom.budget.mcp

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull

/**
 * Arguments of a tool call.
 */
internal class ToolArgs(private val values: JsonObject) {

    fun checkNames(allowed: Set<String>) {
        val unknown = values.keys - allowed
        if (unknown.isNotEmpty()) throw ToolError(
            "Неизвестные параметры: ${unknown.joinToString()}. " +
                    if (allowed.isEmpty()) "У этого инструмента нет параметров" else "Есть: ${allowed.joinToString()}"
        )
    }

    private fun value(name: String): JsonElement? = values[name]?.takeIf { it !is JsonNull }

    fun string(name: String): String? = value(name)?.let { asString(name, it) }

    fun strings(name: String): List<String> = value(name)?.let { element ->
        if (element !is JsonArray) throw ToolError("Параметр $name должен быть списком строк")
        element.map { asString(name, it) }
    }.orEmpty()

    fun boolean(name: String): Boolean? = value(name)?.let {
        (it as? JsonPrimitive)?.takeIf { p -> !p.isString }?.booleanOrNull
            ?: throw ToolError("Параметр $name должен быть true или false")
    }

    fun int(name: String): Int? = value(name)?.let {
        (it as? JsonPrimitive)?.takeIf { p -> !p.isString }?.intOrNull
            ?: throw ToolError("Параметр $name должен быть целым числом")
    }

    private fun asString(name: String, element: JsonElement): String =
        (element as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: throw ToolError("Параметр $name должен быть строкой")
}
