package atrium.features.adminsettings

import atrium.core.format.Format
import atrium.core.i18n.t
import atrium.core.server.ApiProblem
import atrium.core.server.Server
import atrium.core.server.UsageBreakdown
import atrium.core.server.UsageSummary
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.TextField
import atrium.core.ui.cx
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import react.FC
import react.Props
import react.dom.html.ReactHTML.a
import react.dom.html.ReactHTML.dd
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.dl
import react.dom.html.ReactHTML.dt
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.table
import react.dom.html.ReactHTML.tbody
import react.dom.html.ReactHTML.td
import react.dom.html.ReactHTML.th
import react.dom.html.ReactHTML.thead
import react.dom.html.ReactHTML.tr
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useState
import kotlin.js.Date

private val PRICES = path("prices")

val TELEMETRY_RULES =
    listOf(
        NumberRule(path("retentionDays"), "Keep records", min = 31.0, max = 3650.0),
        NumberRule(path("rollupRetentionDays"), "Keep daily totals", min = 31.0, max = 7300.0),
    )

/** One price row as edited (numbers as typed). */
data class PriceRow(
    val model: String = "",
    val input: String = "",
    val output: String = "",
    val cached: String = "",
    val perUnit: String = "",
)

private fun num(e: JsonElement?): String =
    when {
        e == null || e is JsonNull -> ""
        else -> e.strOrNumber.orEmpty()
    }

/** The price rows of a draft (rows still being typed stay text). */
fun priceRowsOf(d: JsonObject?): List<PriceRow> =
    (d?.at(PRICES) as? JsonArray).orEmpty().mapNotNull { e ->
        val o = e as? JsonObject ?: return@mapNotNull null
        PriceRow(
            o["model"].str.orEmpty(),
            num(o["inputPerMillion"]),
            num(o["outputPerMillion"]),
            num(o["cachedInputPerMillion"]),
            num(o["perUnit"]),
        )
    }

/** Rows as the draft keeps them while editing (strings). */
fun priceRowsJson(rows: List<PriceRow>): JsonArray =
    JsonArray(
        rows.map {
            JsonObject(
                mapOf(
                    "model" to JsonPrimitive(it.model),
                    "inputPerMillion" to JsonPrimitive(it.input),
                    "outputPerMillion" to JsonPrimitive(it.output),
                    "cachedInputPerMillion" to JsonPrimitive(it.cached),
                    "perUnit" to JsonPrimitive(it.perUnit),
                ),
            )
        },
    )

/**
 * The price rows to send: numbers (empty is 0, or null for the cached price), with errors keyed
 * `prices.<i>.<field>`. Rows that are wholly empty are dropped.
 */
fun finishPrices(d: JsonObject): Pair<JsonObject, FieldErrors> {
    val rows = priceRowsOf(d).filterNot { it == PriceRow() }
    val errors = LinkedHashMap<String, String>()
    val out =
        rows.mapIndexed { i, r ->
            fun price(
                field: String,
                text: String,
                nullable: Boolean,
            ): JsonElement {
                val tx = text.trim().replace(',', '.')
                if (tx.isEmpty()) return if (nullable) JsonNull else JsonPrimitive(0)
                val v = tx.toDoubleOrNull()
                if (v == null || v < 0) {
                    errors["prices.$i.$field"] = "A price of 0 or more."
                    return JsonNull
                }
                return JsonPrimitive(v)
            }
            val model = r.model.trim()
            if (model.isEmpty()) errors["prices.$i.model"] = "A model id, or a prefix ending in *."
            if (model.length > 201) errors["prices.$i.model"] = "At most 201 characters."
            JsonObject(
                mapOf(
                    "model" to JsonPrimitive(model),
                    "inputPerMillion" to price("inputPerMillion", r.input, false),
                    "outputPerMillion" to price("outputPerMillion", r.output, false),
                    "cachedInputPerMillion" to price("cachedInputPerMillion", r.cached, true),
                    "perUnit" to price("perUnit", r.perUnit, false),
                ),
            )
        }
    return d.put(PRICES, JsonArray(out)) to errors
}

/** Micro-units of the currency as money (`12.34 USD`). */
fun money(
    micros: Long?,
    currency: String,
): String = if (micros == null) "–" else "${(micros / 10_000.0).let { kotlin.math.round(it) / 100.0 }} $currency"

/** Admin › Settings › Usage: what is recorded, prices for cost estimates, and the last 30 days at a glance. */
val TelemetrySection =
    FC<Props>("AdminSettingsTelemetry") {
        val form = useKnobForm("telemetry", "telemetry", TELEMETRY_RULES)
        div {
            className = cx("admin-settings-stack")
            UsageOverview {}
            FormFrame {
                this.form = form
                testId = "as-telemetry-form"
                onSave = { form.saveKnob(finish = ::finishPrices) }
                Section {
                    title = t("admin-settings.telemetry.recording", "Recording usage")
                    description =
                        t(
                            "admin-settings.telemetry.recording-desc",
                            "One record per model call, search, image, speech and tool call. Never the prompts or replies.",
                        )
                    testId = "as-telemetry-recording"
                    toggleRow(
                        form,
                        path("usageTrackingEnabled"),
                        "Record usage",
                        "Off stops new records (metrics for your observability stack still work).",
                    )
                    FieldGrid {
                        numberInput(form, path("retentionDays"), "Keep records (days)", hint = "31 to 3650.")
                        numberInput(form, path("rollupRetentionDays"), "Keep daily totals (days)", hint = "31 to 7300.")
                    }
                    toggleRow(
                        form,
                        path("showUsageToUsers"),
                        "People see their own usage",
                        "In their settings, per model, for the last 30 days.",
                    )
                    toggleRow(form, path("showCostToUsers"), "Show them the cost too")
                }
                Section {
                    title = t("admin-settings.telemetry.prices", "Prices")
                    description =
                        t(
                            "admin-settings.telemetry.prices-desc",
                            "Prices per million tokens give estimated costs. A model id, or a prefix ending in * (the longest match wins).",
                        )
                    testId = "as-telemetry-prices"
                    FieldGrid {
                        textInput(form, path("currency"), "Currency", hint = "An ISO 4217 code shown next to costs; nothing is converted.")
                    }
                    PricesEditor { this.form = form }
                }
            }
        }
    }

private external interface PricesProps : Props {
    var form: ConfigForm
}

private val PricesEditor =
    FC<PricesProps>("AdminSettingsPrices") { props ->
        val form = props.form
        val rows = priceRowsOf(form.draft)
        val locked = form.locked(PRICES)

        fun write(next: List<PriceRow>) = form.set(PRICES, priceRowsJson(next))

        fun edit(
            i: Int,
            f: (PriceRow) -> PriceRow,
        ) = write(rows.mapIndexed { j, r -> if (j == i) f(r) else r })
        form.error(PRICES)?.let { fieldProblem(it) }
        if (rows.isEmpty()) note(t("admin-settings.telemetry.no-prices", "No prices: costs aren't shown."))
        ul {
            className = cx("admin-settings-cards")
            rows.forEachIndexed { i, r ->
                li {
                    key = react.Key("p$i")
                    className = cx("admin-settings-card", "admin-settings-price")
                    asDynamic()["data-testid"] = "as-price-$i"
                    div {
                        className = cx("admin-settings-grid")
                        for ((field, label, value) in listOf(
                            Triple("model", "Model", r.model),
                            Triple("inputPerMillion", "Input / million", r.input),
                            Triple("outputPerMillion", "Output / million", r.output),
                            Triple("cachedInputPerMillion", "Cached input / million", r.cached),
                            Triple("perUnit", "Per unit", r.perUnit),
                        )) {
                            TextField {
                                key = react.Key(field)
                                this.label = label
                                this.value = value
                                inputId = "as-price-$i-$field"
                                disabled = locked
                                autoComplete = "off"
                                hint = if (field == "cachedInputPerMillion") "Empty: the input price." else null
                                error = form.error(path("prices", "$i", field))
                                onChange = { v ->
                                    edit(i) {
                                        when (field) {
                                            "model" -> it.copy(model = v)
                                            "inputPerMillion" -> it.copy(input = v)
                                            "outputPerMillion" -> it.copy(output = v)
                                            "cachedInputPerMillion" -> it.copy(cached = v)
                                            else -> it.copy(perUnit = v)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    IconButton {
                        icon = IconName.Trash
                        label = "Remove price ${i + 1}"
                        disabled = locked
                        onClick = { write(rows.filterIndexed { j, _ -> j != i }) }
                    }
                }
            }
        }
        Button {
            variant = ButtonVariant.Secondary
            size = ButtonSize.Sm
            icon = IconName.Plus
            testId = "as-price-add"
            disabled = locked || rows.size >= 500
            onClick = { write(rows + PriceRow()) }
            +t("admin-settings.telemetry.add-price", "Add price")
        }
    }

/** The last 30 days: totals and the busiest models, people or groups, plus a CSV download. */
private val UsageOverview =
    FC<Props>("AdminSettingsUsage") {
        val (by, setBy) = useState("model")
        val (summary, setSummary) = useState<UsageSummary?>(null)
        val (breakdown, setBreakdown) = useState<UsageBreakdown?>(null)
        val (problem, setProblem) = useState<ApiProblem?>(null)
        val to = Date().toISOString()
        val from = Date(Date.now() - 30 * 86_400_000.0).toISOString()
        useEffect(by) {
            try {
                coroutineScope {
                    val s = async { Server.telemetry.getUsageSummary(from = from, to = to) }
                    val b = async { Server.telemetry.getUsageBreakdown(by, from = from, to = to, limit = 10) }
                    setSummary(s.await())
                    setBreakdown(b.await())
                }
                setProblem(null)
            } catch (e: ApiProblem) {
                setProblem(e)
            }
        }
        Section {
            title = t("admin-settings.telemetry.usage", "Last 30 days")
            description = t("admin-settings.telemetry.usage-desc", "Requests, tokens and estimated costs across this Atrium.")
            testId = "as-usage"
            problemNotice(problem, "as-usage-error")
            if (summary == null && problem == null) {
                Skeleton { lines = 3 }
            }
            summary?.let { s ->
                val tt = s.totals
                dl {
                    className = cx("admin-settings-stats")
                    for ((label, value) in listOf(
                        "Requests" to "${tt.requests}",
                        "Errors" to "${tt.errors}",
                        "Input tokens" to "${tt.inputTokens}",
                        "Output tokens" to "${tt.outputTokens}",
                        "People" to "${tt.activeUsers}",
                        "Estimated cost" to money(tt.costMicros?.toLong(), s.currency),
                    )) {
                        div {
                            key = react.Key(label)
                            className = cx("admin-settings-stat")
                            dt { +label }
                            dd { +value }
                        }
                    }
                }
                span {
                    className = cx("admin-settings-text")
                    +t(
                        "admin-settings.telemetry.until",
                        "Counted up to {when}.",
                        "when" to Format.dateTime(Format.epochSeconds(s.dataUntil)),
                    )
                }
            }
            div {
                className = cx("admin-settings-try-row")
                SelectField {
                    label = t("admin-settings.telemetry.by", "Busiest")
                    value = by
                    inputId = "as-usage-by"
                    options =
                        listOf(
                            SelectOption("model", "Models"),
                            SelectOption("user", "People"),
                            SelectOption("group", "Groups"),
                            SelectOption("kind", "Kinds"),
                        )
                    onChange = { setBy(it) }
                }
                a {
                    className = cx("ui-btn", "ui-btn--sm")
                    href = Server.telemetry.exportUsageUrl(from = from, to = to)
                    asDynamic()["download"] = "atrium-usage.csv"
                    asDynamic()["data-testid"] = "as-usage-export"
                    +t("admin-settings.telemetry.export", "Download CSV")
                }
            }
            breakdown?.let { b ->
                if (b.items.isEmpty()) {
                    note(t("admin-settings.telemetry.empty", "Nothing recorded in these 30 days yet."))
                } else {
                    div {
                        className = cx("admin-settings-table-wrap")
                        table {
                            className = cx("admin-settings-table")
                            asDynamic()["data-testid"] = "as-usage-table"
                            thead {
                                tr {
                                    for (h in listOf("Name", "Requests", "Errors", "Input tokens", "Output tokens", "Cost")) th { +h }
                                }
                            }
                            tbody {
                                for (row in b.items) {
                                    tr {
                                        key = react.Key(row.key ?: "none")
                                        td { +(row.label ?: row.key ?: "–") }
                                        td { +"${row.requests}" }
                                        td { +"${row.errors}" }
                                        td { +"${row.inputTokens}" }
                                        td { +"${row.outputTokens}" }
                                        td { +money(row.costMicros?.toLong(), summary?.currency ?: "") }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
