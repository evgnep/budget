package su.nepom.budget.model

fun userValidationError(user: String): String? =
    if (user.isNotBlank()) null else "Имя должно быть указано"