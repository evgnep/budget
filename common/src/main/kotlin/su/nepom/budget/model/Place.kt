package su.nepom.budget.model

import kotlinx.serialization.Serializable

@JvmInline
@Serializable
value class Place(val code: String) {
    override fun toString() = code

    val validationError: String? get() =
        if (validPattern.matches(code)) null
        else "От 3 до 20 латинских букв и цифр"

    companion object {
        val NULL = Place("")

        val validPattern = Regex("[A-Za-z0-9]{3,20}")

    }
}