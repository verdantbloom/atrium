package atrium.features.adminsettings

import atrium.core.api.ApiError
import atrium.core.api.Banner
import atrium.core.config.Config
import atrium.core.i18n.t
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import react.ChildrenBuilder
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.ol
import react.dom.html.ReactHTML.span
import react.useEffect
import react.useState
import kotlin.js.Date

val BANNER_TYPES =
    listOf(
        SelectOption("info", "Information"),
        SelectOption("success", "Good news"),
        SelectOption("warning", "Warning"),
        SelectOption("error", "Problem"),
    )

/** Banner checks by index: `"<i>.content"`. */
fun checkBanners(items: List<Banner>): FieldErrors =
    buildMap {
        items.forEachIndexed { i, b ->
            if (b.content.isBlank() && b.title.isNullOrBlank()) put("$i.content", "Write the announcement, or remove it.")
        }
    }

/** Suggestion checks by index: `"<i>.title"`, `"<i>.content"`. */
fun checkSuggestions(items: List<PromptSuggestion>): FieldErrors =
    buildMap {
        items.forEachIndexed { i, s ->
            if (s.title.firstOrNull().isNullOrBlank()) put("$i.title", "Give it a title.")
            if (s.content.isBlank()) put("$i.content", "Write the prompt.")
        }
    }

/** A suggestion as sent: titles trimmed, an empty second line dropped. */
fun PromptSuggestion.cleaned(): PromptSuggestion = PromptSuggestion(title.map { it.trim() }.filter { it.isNotEmpty() }, content.trim())

fun newBanner(): Banner =
    Banner(
        id = atrium.core.chat.newId(),
        type = "info",
        title = null,
        content = "",
        dismissible = true,
        timestamp =
            (
                Date.now() /
                    1000
            ).toLong(),
    )

/** Move item [i] by [delta] places. */
fun <T> List<T>.moved(
    i: Int,
    delta: Int,
): List<T> {
    val j = i + delta
    if (i !in indices || j !in indices) return this
    val m = toMutableList()
    val x = m.removeAt(i)
    m.add(j, x)
    return m
}

/** Admin › Settings › Interface: announcement banners and the prompt suggestions on the new-chat screen. */
val InterfaceSection =
    FC<Props>("AdminSettingsInterface") {
        div {
            className = cx("admin-settings-stack")
            BannersEditor {}
            SuggestionsEditor {}
        }
    }

private fun ChildrenBuilder.saveBar(
    id: String,
    dirty: Boolean,
    saving: Boolean,
    onDiscard: () -> Unit,
) {
    div {
        className = cx("admin-settings-savebar", "admin-settings-savebar--dirty".takeIf { dirty })
        span {
            className = cx("admin-settings-savebar-text")
            role = atrium.core.ui.role("status")
            +(if (dirty) "Unsaved changes" else "All changes saved")
        }
        Button {
            variant = ButtonVariant.Ghost
            disabled = !dirty || saving
            testId = "as-$id-discard"
            onClick = onDiscard
            +"Discard"
        }
        Button {
            variant = ButtonVariant.Primary
            submit = true
            loading = saving
            disabled = !dirty
            testId = "as-$id-save"
            +"Save"
        }
    }
}

private val BannersEditor =
    FC<Props>("AdminSettingsBanners") {
        val (original, setOriginal) = useState<List<Banner>?>(null)
        val (items, setItems) = useState<List<Banner>>(emptyList())
        val (loadError, setLoadError) = useState<ApiError?>(null)
        val (errors, setErrors) = useState<FieldErrors>(emptyMap())
        val (formError, setFormError) = useState<String?>(null)
        val (saving, setSaving) = useState(false)
        val (reload, setReload) = useState(0)
        val dirty = original != null && items != original
        useUnsavedMark("banners", dirty)

        useEffect(reload) {
            try {
                val b = AdminSettingsApi.banners()
                setOriginal(b)
                setItems(b)
                setLoadError(null)
            } catch (e: ApiError) {
                setLoadError(e)
            }
        }

        fun edit(
            i: Int,
            f: (Banner) -> Banner,
        ) {
            setItems { list -> list.mapIndexed { j, b -> if (j == i) f(b) else b } }
            setErrors { it - "$i.content" }
            setFormError(null)
        }

        if (loadError != null) {
            LoadProblem {
                error = atrium.core.server.ApiProblem(loadError.status, "legacy", loadError.detail)
                onRetry = { setReload { it + 1 } }
            }
            return@FC
        }
        if (original == null) {
            div {
                className = cx("admin-settings-section")
                Skeleton { lines = 3 }
            }
            return@FC
        }
        form {
            className = cx("admin-settings-form")
            noValidate = true
            asDynamic()["data-testid"] = "as-banners-form"
            onSubmit = { e ->
                e.preventDefault()
                val errs = checkBanners(items)
                setErrors(errs)
                if (errs.isNotEmpty()) {
                    setFormError(ConfigForm.FIX_FIELDS)
                } else if (!saving) {
                    setSaving(true)
                    AppScope.launch {
                        try {
                            val saved =
                                AdminSettingsApi.saveBanners(
                                    items.map { it.copy(title = it.title?.trim()?.ifEmpty { null }, content = it.content.trim()) },
                                )
                            setOriginal(saved)
                            setItems(saved)
                            toast("Banners saved", ToastKind.Ok)
                        } catch (e: ApiError) {
                            setFormError(e.detail)
                        }
                        setSaving(false)
                    }
                }
            }
            Section {
                title = t("admin-settings.banners", "Banners")
                description = t("admin-settings.banners-desc", "Announcements shown above every page. Markdown works in the text.")
                testId = "as-banners"
                if (items.isEmpty()) note("No banners. Add one to tell everyone about maintenance or news.")
                ol {
                    className = cx("admin-settings-cards")
                    items.forEachIndexed { i, b ->
                        li {
                            key = react.Key(b.id)
                            className = cx("admin-settings-card")
                            asDynamic()["data-testid"] = "as-banner-$i"
                            div {
                                className = cx("admin-settings-card-head")
                                span {
                                    className = cx("admin-settings-card-title")
                                    +"Banner ${i + 1}"
                                }
                                IconButton {
                                    icon = IconName.Up
                                    label = "Move banner ${i + 1} up"
                                    disabled = i == 0
                                    onClick = { setItems { it.moved(i, -1) } }
                                }
                                IconButton {
                                    icon = IconName.Down
                                    label = "Move banner ${i + 1} down"
                                    disabled = i == items.lastIndex
                                    onClick = { setItems { it.moved(i, 1) } }
                                }
                                IconButton {
                                    icon = IconName.Trash
                                    label = "Remove banner ${i + 1}"
                                    testId = "as-banner-$i-remove"
                                    onClick = {
                                        setItems { list -> list.filterIndexed { j, _ -> j != i } }
                                        setErrors(emptyMap())
                                    }
                                }
                            }
                            div {
                                className = cx("admin-settings-grid")
                                SelectField {
                                    label = "Kind"
                                    value = b.type
                                    options =
                                        if (BANNER_TYPES.any { it.value == b.type }) {
                                            BANNER_TYPES
                                        } else {
                                            BANNER_TYPES +
                                                SelectOption(b.type, b.type)
                                        }
                                    onChange = { v -> edit(i) { it.copy(type = v) } }
                                }
                                TextField {
                                    label = "Title"
                                    value = b.title.orEmpty()
                                    inputId = "as-banner-$i-title"
                                    hint = "Optional."
                                    onChange = { v -> edit(i) { it.copy(title = v) } }
                                }
                            }
                            TextArea {
                                label = "Text"
                                value = b.content
                                inputId = "as-banner-$i-content"
                                rows = 2
                                error = errors["$i.content"]
                                onChange = { v -> edit(i) { it.copy(content = v) } }
                            }
                            Toggle {
                                label = "People can close it"
                                checked = b.dismissible
                                onChange = { v -> edit(i) { it.copy(dismissible = v) } }
                            }
                        }
                    }
                }
                div {
                    className = cx("admin-settings-actions")
                    Button {
                        variant = ButtonVariant.Secondary
                        size = ButtonSize.Sm
                        icon = IconName.Plus
                        testId = "as-banner-add"
                        onClick = { setItems { it + newBanner() } }
                        +"Add banner"
                    }
                }
            }
            formError?.let {
                div {
                    asDynamic()["data-testid"] = "as-banners-error"
                    Notice {
                        kind = NoticeKind.Error
                        +it
                    }
                }
            }
            saveBar("banners", dirty, saving) {
                setItems(original)
                setErrors(emptyMap())
                setFormError(null)
            }
        }
    }

private val SuggestionsEditor =
    FC<Props>("AdminSettingsSuggestions") {
        val config = useStore(Config)
        val loaded = suggestionsOf(config?.defaultPromptSuggestions)
        val (original, setOriginal) = useState<List<PromptSuggestion>?>(null)
        val (items, setItems) = useState<List<PromptSuggestion>>(emptyList())
        val (errors, setErrors) = useState<FieldErrors>(emptyMap())
        val (formError, setFormError) = useState<String?>(null)
        val (saving, setSaving) = useState(false)
        val dirty = original != null && items != original
        useUnsavedMark("suggestions", dirty)

        // Read the current list fresh from /api/config when the section opens.
        react.useEffectOnce {
            val fresh =
                try {
                    suggestionsOf(Config.load().defaultPromptSuggestions)
                } catch (_: ApiError) {
                    loaded
                }
            setOriginal(fresh)
            setItems(fresh)
        }

        fun edit(
            i: Int,
            f: (PromptSuggestion) -> PromptSuggestion,
        ) {
            setItems { list -> list.mapIndexed { j, s -> if (j == i) f(s) else s } }
            setErrors { it - "$i.title" - "$i.content" }
            setFormError(null)
        }

        if (original == null) {
            div {
                className = cx("admin-settings-section")
                Skeleton { lines = 3 }
            }
            return@FC
        }
        form {
            className = cx("admin-settings-form")
            noValidate = true
            asDynamic()["data-testid"] = "as-suggestions-form"
            onSubmit = { e ->
                e.preventDefault()
                val cleaned = items.map { it.cleaned() }
                val errs = checkSuggestions(cleaned)
                setErrors(errs)
                if (errs.isNotEmpty()) {
                    setFormError(ConfigForm.FIX_FIELDS)
                } else if (!saving) {
                    setSaving(true)
                    AppScope.launch {
                        try {
                            AdminSettingsApi.saveSuggestions(cleaned)
                            val fresh = runCatching { suggestionsOf(Config.load().defaultPromptSuggestions) }.getOrDefault(cleaned)
                            setOriginal(fresh)
                            setItems(fresh)
                            toast("Suggestions saved", ToastKind.Ok)
                        } catch (e: ApiError) {
                            setFormError(e.detail)
                        }
                        setSaving(false)
                    }
                }
            }
            Section {
                title = t("admin-settings.suggestions", "Prompt suggestions")
                description = t("admin-settings.suggestions-desc", "Starters shown under the composer of a new chat, for everyone.")
                testId = "as-suggestions"
                if (items.isEmpty()) note("No suggestions. A new chat shows only the composer.")
                ol {
                    className = cx("admin-settings-cards")
                    items.forEachIndexed { i, s ->
                        li {
                            key = react.Key("s$i")
                            className = cx("admin-settings-card")
                            asDynamic()["data-testid"] = "as-suggestion-$i"
                            div {
                                className = cx("admin-settings-card-head")
                                span {
                                    className = cx("admin-settings-card-title")
                                    +"Suggestion ${i + 1}"
                                }
                                IconButton {
                                    icon = IconName.Up
                                    label = "Move suggestion ${i + 1} up"
                                    disabled = i == 0
                                    onClick = { setItems { it.moved(i, -1) } }
                                }
                                IconButton {
                                    icon = IconName.Down
                                    label = "Move suggestion ${i + 1} down"
                                    disabled = i == items.lastIndex
                                    onClick = { setItems { it.moved(i, 1) } }
                                }
                                IconButton {
                                    icon = IconName.Trash
                                    label = "Remove suggestion ${i + 1}"
                                    testId = "as-suggestion-$i-remove"
                                    onClick = {
                                        setItems { list -> list.filterIndexed { j, _ -> j != i } }
                                        setErrors(emptyMap())
                                    }
                                }
                            }
                            div {
                                className = cx("admin-settings-grid")
                                TextField {
                                    label = "Title"
                                    value = s.title.getOrElse(0) { "" }
                                    inputId = "as-suggestion-$i-title"
                                    error = errors["$i.title"]
                                    onChange = { v -> edit(i) { it.copy(title = listOf(v, it.title.getOrElse(1) { "" })) } }
                                }
                                TextField {
                                    label = "Second line"
                                    value = s.title.getOrElse(1) { "" }
                                    inputId = "as-suggestion-$i-subtitle"
                                    hint = "Optional."
                                    onChange = { v -> edit(i) { it.copy(title = listOf(it.title.getOrElse(0) { "" }, v)) } }
                                }
                            }
                            TextArea {
                                label = "Prompt"
                                value = s.content
                                inputId = "as-suggestion-$i-content"
                                rows = 2
                                error = errors["$i.content"]
                                onChange = { v -> edit(i) { it.copy(content = v) } }
                            }
                        }
                    }
                }
                div {
                    className = cx("admin-settings-actions")
                    Button {
                        variant = ButtonVariant.Secondary
                        size = ButtonSize.Sm
                        icon = IconName.Plus
                        testId = "as-suggestion-add"
                        onClick = { setItems { it + PromptSuggestion(listOf("", ""), "") } }
                        +"Add suggestion"
                    }
                }
            }
            formError?.let {
                div {
                    asDynamic()["data-testid"] = "as-suggestions-error"
                    Notice {
                        kind = NoticeKind.Error
                        +it
                    }
                }
            }
            saveBar("suggestions", dirty, saving) {
                setItems(original)
                setErrors(emptyMap())
                setFormError(null)
            }
        }
    }
