package su.nepom.budget.model

/** Part of the account in the distribution of interest. See docs/interest.md. */
enum class InterestRole(val label: String) {
  NONE("Не участвует"),
  SOURCE("Источник"),
  TARGET("Получатель"),
}
