package su.nepom.budget.mcp.tool

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import su.nepom.budget.mcp.util.ToolError

/**
 * Arguments of a tool call.
 */
internal class ToolArgs(
    private val values: JsonObject,
    // name and version of the client which calls the tool, empty if unknown
    val client: String = "",
) {

    fun checkNames(allowed: Set<String>) {
        val unknown = values.keys - allowed
        if (unknown.isNotEmpty()) throw ToolError(
            "Неизвестные параметры: ${unknown.joinToString()}. " +
                    if (allowed.isEmpty()) "У этого инструмента нет параметров" else "Есть: ${allowed.joinToString()}"
        )
    }

    private fun value(name: String): JsonElement? = values[name]?.takeIf { it !is JsonNull }

    fun has(name: String): Boolean = value(name) != null

    fun string(name: String): String? = value(name)?.let { asString(name, it) }

    fun required(name: String): String = string(name) ?: throw ToolError("Нужен параметр $name")

    fun strings(name: String): List<String> = value(name)?.let { element ->
        if (element !is JsonArray) throw ToolError("Параметр $name должен быть списком строк")
        element.map { asString(name, it) }
    }.orEmpty()

    fun ints(name: String): List<Int> = value(name)?.let { element ->
        if (element !is JsonArray) throw ToolError("Параметр $name должен быть списком целых чисел")
        element.map { asInt(name, it) }
    }.orEmpty()

    fun requiredObject(name: String): JsonObject =
        value(name) as? JsonObject ?: throw ToolError("Нужен параметр $name - объект")

    fun objects(name: String): List<JsonObject> = value(name)?.let { element ->
        (element as? JsonArray)?.map { it as? JsonObject ?: throw ToolError("В списке $name нужны объекты") }
            ?: throw ToolError("Параметр $name должен быть списком объектов")
    }.orEmpty()

    fun boolean(name: String): Boolean? = value(name)?.let {
        (it as? JsonPrimitive)?.takeIf { p -> !p.isString }?.booleanOrNull
            ?: throw ToolError("Параметр $name должен быть true или false")
    }

    fun int(name: String): Int? = value(name)?.let { asInt(name, it) }

    private fun asInt(name: String, element: JsonElement): Int =
        (element as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
            ?: throw ToolError("Параметр $name должен быть целым числом")

    private fun asString(name: String, element: JsonElement): String =
        (element as? JsonPrimitive)?.takeIf { it.isString }?.content
            ?: throw ToolError("Параметр $name должен быть строкой")
}
