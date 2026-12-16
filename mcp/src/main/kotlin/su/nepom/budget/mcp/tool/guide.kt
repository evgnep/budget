package su.nepom.budget.mcp.tool

import su.nepom.budget.Global
import su.nepom.budget.db.Session
import su.nepom.budget.event.aiRulesText
import su.nepom.budget.mcp.framework.BudgetTool
import su.nepom.budget.utils.SecondsClock
import su.nepom.budget.utils.toLocalDate

internal const val SERVER_INSTRUCTIONS =
    "Личный бюджет пользователя (двойная запись). Используй этот сервер для вопросов о деньгах, счетах, " +
            "расходах, остатках и вкладах, а также когда пользователь просит сверку или приносит банковскую выписку " +
            "(\"сверься с бюджетом\", \"проверь по выписке\"). Сначала вызови get_guide: там описание системы, " +
            "правила пользователя и порядок сверки. Сам сервер данные не меняет: изменения операций можно " +
            "только предложить (propose_changes), пользователь принимает их в приложении."

private val guideText: String by lazy {
    requireNotNull(BudgetTool::class.java.getResourceAsStream("/guide.md")) { "No guide.md" }
        .use { it.readBytes().toString(Charsets.UTF_8) }
}

internal fun Session.guide(): String = buildString {
    append(guideText.trimEnd())
    append("\n\n## Сейчас\n")
    append("- Сегодня: ${SecondsClock.now().toLocalDate()}\n")
    append("- Текущий пользователь: ${Global.currentUser}\n")
    append("- Текущее место (компьютер): ${Global.currentPlace}\n")
    append("\n## Правила пользователя\n")
    append(aiRulesText().ifBlank { "Не заданы." })
    append('\n')
}

internal val getGuideTool = BudgetTool(
    name = "get_guide",
    description = "Вызови первым, до остальных инструментов этого сервера: описание личного бюджета, " +
            "правила пользователя, порядок сверки с банковской выпиской, сегодняшняя дата и текущий пользователь.",
    params = emptyList(),
) { guide() }
