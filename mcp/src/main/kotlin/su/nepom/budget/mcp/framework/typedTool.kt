@file:OptIn(ExperimentalSerializationApi::class)

package su.nepom.budget.mcp.framework

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialInfo
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.SerialKind
import kotlinx.serialization.descriptors.StructureKind
import kotlinx.serialization.descriptors.elementNames
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.add
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.serializer
import su.nepom.budget.db.Session
import su.nepom.budget.mcp.util.ToolError

/**
 * Description of a tool argument, an agent sees it in the schema of the tool.
 */
@SerialInfo
@Target(AnnotationTarget.PROPERTY)
internal annotation class Description(val text: String)

/**
 * An object inside the arguments of a tool. It has the schema of [T], but it is checked and read only by
 * [decode]. So a tool can report errors of every object of a list.
 */
@Serializable(with = UnparsedSerializer::class)
internal class Unparsed<T>(val json: JsonObject, private val serializer: KSerializer<T>) {
    fun decode(): T = decodeArgs(serializer, ToolArgs(json))
}

internal class UnparsedSerializer<T>(private val target: KSerializer<T>) : KSerializer<Unparsed<T>> {
    override val descriptor: SerialDescriptor get() = target.descriptor

    override fun deserialize(decoder: Decoder) =
        Unparsed((decoder as JsonDecoder).decodeJsonElement().jsonObject, target)

    override fun serialize(encoder: Encoder, value: Unparsed<T>) = error("Only for arguments of tools")
}

/**
 * A tool with typed arguments [A] and answer [R]. The schema of the tool is built from [A]:
 * a property without a default value is a required argument. Objects inside [A] must be [Unparsed].
 */
internal inline fun <reified A, reified R> typedTool(
    name: String,
    description: String,
    readOnly: Boolean = true,
    noinline run: Session.(A) -> R,
): BudgetTool = typedTool(name, description, readOnly, serializer<A>(), serializer<R>()) { args, _ -> run(args) }

/**
 * The same as [typedTool], but [run] also gets the name of the client which calls the tool.
 */
internal inline fun <reified A, reified R> clientTool(
    name: String,
    description: String,
    readOnly: Boolean = true,
    noinline run: Session.(A, String) -> R,
): BudgetTool = typedTool(name, description, readOnly, serializer<A>(), serializer<R>(), run)

internal fun <A, R> typedTool(
    name: String,
    description: String,
    readOnly: Boolean,
    argsSerializer: KSerializer<A>,
    answerSerializer: KSerializer<R>,
    run: Session.(A, String) -> R,
): BudgetTool {
    val params = params(argsSerializer.descriptor).map { it.param }
    return BudgetTool(name, description, params, readOnly) { args ->
        val answer = run(decodeArgs(argsSerializer, args), args.client)
        Json.encodeToString(answerSerializer, answer)
    }
}

private fun <T> decodeArgs(serializer: KSerializer<T>, args: ToolArgs): T {
    val params = params(serializer.descriptor)
    args.checkNames(params.mapTo(linkedSetOf()) { it.param.name })
    // these checks give clear messages, errors of the serialization library are hard to understand
    params.forEach {
        if (args.has(it.param.name)) it.type.check(args, it.param.name)
        else if (it.param.required) throw ToolError("Нужен параметр ${it.param.name}")
    }
    val values = JsonObject(args.values.filterValues { it !is JsonNull })
    return Json.decodeFromJsonElement(serializer, values)
}

private class ArgType(val schema: JsonObjectBuilder.() -> Unit, val check: ToolArgs.(String) -> Unit)

private class TypedParam(val param: BudgetTool.Param, val type: ArgType)

private val stringType = ArgType({ put("type", "string") }) { string(it) }
private val intType = ArgType({ put("type", "integer") }) { int(it) }
private val booleanType = ArgType({ put("type", "boolean") }) { boolean(it) }

private fun listSchema(item: ArgType): JsonObjectBuilder.() -> Unit = {
    put("type", "array")
    putJsonObject("items", item.schema)
}

private val stringsType = ArgType(listSchema(stringType)) { strings(it) }
private val intsType = ArgType(listSchema(intType)) { ints(it) }

private fun enumType(values: List<String>) = ArgType({
    put("type", "string")
    putJsonArray("enum") { values.forEach { add(it) } }
}) { name ->
    if (string(name) !in values) throw ToolError("$name: нужно одно из ${values.joinToString()}")
}

private fun objectType(descriptor: SerialDescriptor): ArgType {
    val params = params(descriptor).map { it.param }
    return ArgType({
        put("type", "object")
        putJsonObject("properties") { params.forEach { putJsonObject(it.name, it.schema) } }
        putJsonArray("required") { params.filter { it.required }.forEach { add(it.name) } }
    }) { requiredObject(it) }
}

private fun objectsType(item: SerialDescriptor) = ArgType(listSchema(objectType(item))) { objects(it) }

private fun params(descriptor: SerialDescriptor): List<TypedParam> =
    (0 until descriptor.elementsCount).map { param(descriptor, it) }

private fun param(args: SerialDescriptor, index: Int): TypedParam {
    val name = args.getElementName(index)
    val element = args.getElementDescriptor(index)
    val type = when (element.kind) {
        PrimitiveKind.STRING -> stringType
        PrimitiveKind.INT -> intType
        PrimitiveKind.BOOLEAN -> booleanType
        SerialKind.ENUM -> enumType(element.elementNames.toList())
        StructureKind.CLASS -> objectType(element)
        StructureKind.LIST if element.getElementDescriptor(0).kind == PrimitiveKind.STRING ->
            stringsType
        StructureKind.LIST if element.getElementDescriptor(0).kind == PrimitiveKind.INT -> intsType
        StructureKind.LIST if element.getElementDescriptor(0).kind == StructureKind.CLASS ->
            objectsType(element.getElementDescriptor(0))
        else -> error("Unsupported type of the argument $name: ${element.serialName}")
    }
    val description = args.getElementAnnotations(index).filterIsInstance<Description>().singleOrNull()
        ?: error("No description of the argument $name")
    val param = BudgetTool.Param(name, required = !args.isElementOptional(index)) {
        type.schema(this)
        put("description", description.text)
    }
    return TypedParam(param, type)
}
