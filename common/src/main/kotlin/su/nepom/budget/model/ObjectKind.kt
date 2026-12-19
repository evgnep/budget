package su.nepom.budget.model

import su.nepom.budget.db.Session
import su.nepom.budget.event.ActualVersionContent
import su.nepom.budget.event.CashFlowPlanContent
import su.nepom.budget.event.CashFlowRowContent
import su.nepom.budget.event.CoveragePoolContent
import su.nepom.budget.event.StorableContent
import su.nepom.budget.event.SubaccountContent
import su.nepom.budget.event.TagGroupContent
import su.nepom.budget.event.validate

enum class ObjectKind(
  val label: String,
  val toActualVersionConverter: (StorableContent) -> ActualVersionContent =
    { throw UnsupportedOperationException("No converter for ${it::class}") },
  /**
   * Validate given object
   */
  val validator: ActualVersionContent.(Session) -> Unit = { _, _ -> },
  /**
   * If true, this kind has no own DAO/table. It is stored in the shared `simple_object` table
   * (see `SqliteSimpleObjectDao`), keyed by [ObjectKind] name, with content as polymorphic JSON.
   * Adding a new simple kind needs no schema change - just a new `StorableContent` subtype.
   * Also, it uses universal conflict resolver (see `JsonDetailController`).
   */
  val simpleObject: Boolean = false,
  /**
   * If true, sync conflicts for this kind are resolved automatically (any variant is fine),
   * without asking the user.
   */
  val autoResolve: Boolean = false,
) {
  CURRENCY("Валюта"),
  ACCOUNT("Счёт"),
  TRANSACTION("Операция"),
  SUBACCOUNT("Субсчёт", simpleObject = true, validator = { (this as SubaccountContent).validate(it) }),
  CURRENCY_EXCHANGE_RATE("Курс валют", simpleObject = true, autoResolve = true),
  DASHBOARD("Дашборд", simpleObject = true),
  ACCOUNT_REVISION_STATE("Ревизия счёта", simpleObject = true, autoResolve = true),
  AI_RULES("Инструкции для AI", simpleObject = true),
  DISTRIBUTION("Распределение бюджета", simpleObject = true),
  TAG_GROUP("Группа тегов", simpleObject = true, validator = { (this as TagGroupContent).validate() }),
  COVERAGE_POOL("Пул обеспечения", simpleObject = true, validator = { (this as CoveragePoolContent).validate() }),
  CASH_FLOW_PLAN("План потока", simpleObject = true, validator = { (this as CashFlowPlanContent).validate() }),
  CASH_FLOW_ROW("Строка плана потока", simpleObject = true, validator = { (this as CashFlowRowContent).validate() }),
  ;
}