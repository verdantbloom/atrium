package atrium.features.telemetry

import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.Group
import atrium.core.server.Paging
import atrium.core.server.Server
import atrium.core.server.UsageKind
import atrium.core.server.UsageSource
import atrium.core.session.ModelCatalog
import atrium.core.state.Store
import atrium.core.state.useStore
import atrium.core.ui.Chip
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.TextField
import atrium.core.ui.cx
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.p
import react.useEffect
import react.useState

/** A filter set by drilling into a row (a user or model), shown as a removable chip. */
data class PickedFilter(
    val id: String,
    val label: String,
)

/** The filters every admin usage view shares (rule 6): one row above the charts, scoping everything below it. */
data class UsageFilters(
    val preset: RangePreset = RangePreset.Month,
    val customFrom: String = "",
    val customTo: String = "",
    val model: PickedFilter? = null,
    val user: PickedFilter? = null,
    val groupId: String = "",
    val kind: String = "",
    val source: String = "",
) {
    /** The range to ask for, or the problem with the custom dates. */
    fun range(nowMs: Double = kotlin.js.Date.now()): Pair<UsageRange?, String?> =
        if (preset == RangePreset.Custom) Ranges.custom(customFrom, customTo) else Ranges.preset(preset, nowMs) to null

    val modelIds: List<String>? get() = model?.let { listOf(it.id) }
    val kinds: List<UsageKind>? get() = kind.takeIf { it.isNotEmpty() }?.let { listOf(UsageKind(it)) }
    val sources: List<UsageSource>? get() = source.takeIf { it.isNotEmpty() }?.let { listOf(UsageSource(it)) }
    val group: String? get() = groupId.takeIf { it.isNotEmpty() }
}

object UsageFilterStore : Store<UsageFilters>(UsageFilters())

/** Groups for the group filter (loaded once per visit). */
private object UsageGroups : Store<List<Group>?>(null)

/** The filter row: date range first (presets, then custom dates), then group, kind, source and drilled-in chips. */
val UsageFilterBar =
    FC<Props>("UsageFilterBar") {
        val f = useStore(UsageFilterStore)
        val groups = useStore(UsageGroups)
        val catalog = useStore(ModelCatalog)
        val (problem, setProblem) = useState<String?>(null)
        useEffect(Unit) {
            if (UsageGroups.value != null) return@useEffect
            try {
                UsageGroups.set(Paging.all { Server.usersGroups.listGroups(cursor = it, limit = 200) })
            } catch (_: ApiProblem) {
                UsageGroups.set(emptyList())
            }
        }
        useEffect(f) { setProblem(f.range().second) }
        div {
            className = cx("telemetry-filters")
            role = atrium.core.ui.role("group")
            ariaLabel = t("telemetry.filters", "Filters")
            div {
                className = cx("telemetry-filter", "telemetry-filter--range")
                asDynamic()["data-testid"] = "usage-range"
                SelectField {
                    label = t("telemetry.range", "Date range")
                    value = f.preset.id
                    inputId = "telemetry-range"
                    options = RangePreset.entries.map { SelectOption(it.id, it.label) }
                    onChange = { id ->
                        val p = RangePreset.of(id)
                        UsageFilterStore.update {
                            if (p == RangePreset.Custom && it.customFrom.isEmpty()) {
                                val r = Ranges.days(30)
                                it.copy(
                                    preset = p,
                                    customFrom = r.from.substring(0, 10),
                                    customTo = Ranges.dayOf(kotlin.js.Date.parse(r.to) - 86_400_000.0),
                                )
                            } else {
                                it.copy(preset = p)
                            }
                        }
                    }
                }
            }
            if (f.preset == RangePreset.Custom) {
                div {
                    className = cx("telemetry-filter")
                    asDynamic()["data-testid"] = "usage-from"
                    TextField {
                        label = t("telemetry.from", "From (UTC)")
                        type = "date"
                        value = f.customFrom
                        inputId = "telemetry-from"
                        onChange = { v -> UsageFilterStore.update { it.copy(customFrom = v) } }
                    }
                }
                div {
                    className = cx("telemetry-filter")
                    asDynamic()["data-testid"] = "usage-to"
                    TextField {
                        label = t("telemetry.to", "To (UTC)")
                        type = "date"
                        value = f.customTo
                        inputId = "telemetry-to"
                        error = problem
                        onChange = { v -> UsageFilterStore.update { it.copy(customTo = v) } }
                    }
                }
            }
            div {
                className = cx("telemetry-filter")
                asDynamic()["data-testid"] = "usage-model"
                SelectField {
                    label = t("telemetry.model", "Model")
                    value = f.model?.id ?: ""
                    inputId = "telemetry-model"
                    options =
                        buildList {
                            add(SelectOption("", t("telemetry.all-models", "All models")))
                            val known = catalog.models.map { it.id }.toSet()
                            f.model?.let { if (it.id !in known) add(SelectOption(it.id, it.label)) }
                            catalog.models.forEach { add(SelectOption(it.id, it.name)) }
                        }
                    onChange = { id ->
                        val label = ModelCatalog.byId(id)?.name ?: f.model?.label ?: id
                        UsageFilterStore.update { it.copy(model = if (id.isEmpty()) null else PickedFilter(id, label)) }
                    }
                }
            }
            div {
                className = cx("telemetry-filter")
                asDynamic()["data-testid"] = "usage-group"
                SelectField {
                    label = t("telemetry.group", "Group")
                    value = f.groupId
                    inputId = "telemetry-group"
                    options =
                        listOf(SelectOption("", t("telemetry.all-groups", "Everyone"))) +
                        groups.orEmpty().map { SelectOption(it.id, it.name) }
                    onChange = { v -> UsageFilterStore.update { it.copy(groupId = v) } }
                }
            }
            div {
                className = cx("telemetry-filter")
                asDynamic()["data-testid"] = "usage-kind"
                SelectField {
                    label = t("telemetry.kind", "Kind")
                    value = f.kind
                    inputId = "telemetry-kind"
                    options =
                        listOf(SelectOption("", t("telemetry.all-kinds", "All kinds"))) +
                        UsageKind.entries.map { SelectOption(it.value, kindLabel(it.value)) }
                    onChange = { v -> UsageFilterStore.update { it.copy(kind = v) } }
                }
            }
            div {
                className = cx("telemetry-filter")
                asDynamic()["data-testid"] = "usage-source"
                SelectField {
                    label = t("telemetry.source", "Source")
                    value = f.source
                    inputId = "telemetry-source"
                    options =
                        listOf(SelectOption("", t("telemetry.all-sources", "All sources"))) +
                        UsageSource.entries.map { SelectOption(it.value, sourceLabel(it.value)) }
                    onChange = { v -> UsageFilterStore.update { it.copy(source = v) } }
                }
            }
        }
        f.user?.let { u ->
            div {
                className = cx("telemetry-chips")
                Chip {
                    label = t("telemetry.user-chip", "User: {name}", "name" to u.label)
                    testId = "usage-user-chip"
                    onRemove = { UsageFilterStore.update { it.copy(user = null) } }
                }
            }
        }
        if (problem != null && f.preset != RangePreset.Custom) {
            p {
                className = cx("telemetry-error")
                +problem
            }
        }
    }
