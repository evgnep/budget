package su.nepom.budget.desktop.ui.transaction

import jakarta.inject.Inject
import javafx.stage.Window
import su.nepom.budget.desktop.ui.filter.TagGroupFilterWidget
import su.nepom.budget.desktop.util.fx.FxmlService
import su.nepom.budget.event.TagGroupValueFilter
import su.nepom.budget.model.AccountId
import su.nepom.budget.model.AccountKind
import su.nepom.budget.model.CurrencyId

class AccountPicker @Inject constructor(
    private val fxmlService: FxmlService,
) {
    /**
     * The filter of one tag group set by the caller: it replaces the filter made from the saved group
     * (or is added if the group is not saved yet) and starts with [initial].
     */
    class GroupFilter(val source: TagGroupFilterWidget.Source, val initial: TagGroupValueFilter)

    /**
     * Opens a modal dialog to search and pick accounts. Returns null if cancelled.
     * [currency] and [kind], when set, hard-limit the list on top of the user filters.
     */
    fun pick(
        owner: Window?,
        preselected: Set<AccountId> = emptySet(),
        multi: Boolean = true,
        currency: CurrencyId? = null,
        kind: AccountKind? = null,
        groupFilter: GroupFilter? = null,
    ): Set<AccountId>? =
        AccountPickerDialog(fxmlService, owner, preselected, multi, currency, kind, groupFilter).result
}
