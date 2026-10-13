package atrium.features.share

import atrium.app.TopBarItemProps
import atrium.core.api.ApiError
import atrium.core.api.Chat
import atrium.core.api.ChatsApi
import atrium.core.auth.Session
import atrium.core.format.Format
import atrium.core.js.browser
import atrium.core.nav.Nav
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.state.useStoreSelect
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Chip
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.Skeleton
import atrium.core.ui.Spinner
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toasts
import atrium.core.ui.cx
import atrium.core.ui.id
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.FC
import react.Fragment
import react.Props
import react.create
import react.dom.html.ReactHTML.button
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.fieldset
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.label
import react.dom.html.ReactHTML.legend
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useId
import react.useRef
import react.useState
import web.html.ButtonType
import web.html.InputType

/** The top-bar "Share" button on a saved chat (`/c/<id>`); it also hosts the dialog the command palette opens. */
val ShareTopBarButton =
    FC<TopBarItemProps>("ShareTopBarButton") { props ->
        val chatId = chatIdOf(props.location.path)
        val open = useStore(ShareDialogState)
        // Leaving the chat closes its dialog (the shell may also remount the top bar, e.g. on resize: keep it then).
        useEffect(chatId) {
            try {
                awaitCancellation()
            } finally {
                val open = ShareDialogState.value
                if (open != null && open != chatIdOf(Nav.value.path)) ShareDialogState.close()
            }
        }
        if (chatId == null) return@FC
        IconButton {
            icon = IconName.Share
            label = "Share chat"
            testId = "share-open"
            hasPopup = true
            expanded = open == chatId
            onClick = { ShareDialogState.open(chatId) }
        }
        if (open == chatId) {
            ShareDialog {
                this.chatId = chatId
                onClose = {
                    ShareDialogState.close()
                    // Opened from the command palette, the dialog has nothing to give the focus back to: the button.
                    browser.setTimeout({
                        val active: dynamic = browser.document.activeElement
                        if (active == null || active == browser.document.body) {
                            browser.document.querySelector("[data-testid=\"share-open\"]")?.focus()
                        }
                    }, 0)
                }
            }
        }
    }

external interface ShareDialogProps : Props {
    var chatId: String
    var onClose: () -> Unit
}

/** What the dialog knows about the chat's link. */
private data class LinkState(
    val chat: Chat,
    val grants: List<AccessGrant> = emptyList(),
    /** When the snapshot was taken (epoch seconds), if known. */
    val snapshotAt: Long? = null,
)

/**
 * Create, copy, update (re-snapshot) and delete a chat's share link, and choose who can open it. The audience and
 * the people list save as soon as they change.
 */
val ShareDialog =
    FC<ShareDialogProps>("ShareDialog") { props ->
        val user = useStoreSelect(Session) { it.user }
        val (state, setState) = useState<LinkState?>(null)
        val (loadError, setLoadError) = useState<String?>(null)
        val (reload, setReload) = useState(0)
        val (busy, setBusy) = useState<String?>(null)
        val (confirming, setConfirming) = useState(false)
        val (accessNotice, setAccessNotice) = useState<String?>(null)
        val chatId = props.chatId
        // "Create link" goes once the link exists: the focus moves on to "Copy link", the next thing to do.
        val focusCopy = useRef(false)
        useEffect(state) {
            if (focusCopy.current != true || state?.chat?.shareId == null) return@useEffect
            focusCopy.current = false
            browser.document.querySelector("[data-testid=\"share-copy\"]")?.focus()
        }

        useEffect(chatId, reload) {
            setLoadError(null)
            try {
                val chat = ChatsApi.get(chatId)
                val shareId = chat.shareId
                if (shareId == null) {
                    setState(LinkState(chat))
                } else {
                    coroutineScope {
                        val grants = async { ShareApi.access(chatId) }
                        val snapshot = async { runCatching { ShareApi.snapshot(shareId).updatedAt }.getOrNull() }
                        setState(LinkState(chat, grants.await(), snapshot.await()))
                    }
                }
            } catch (e: ApiError) {
                setLoadError(e.detail)
            }
        }

        val canShare = user?.can("chat", "share") == true
        val shareId = state?.chat?.shareId
        val link = shareId?.let { ShareLogic.linkFor(pageOrigin(), it) }

        fun run(
            what: String,
            block: suspend () -> Unit,
        ) {
            if (busy != null) return
            setBusy(what)
            AppScope.launch {
                try {
                    block()
                } catch (e: ApiError) {
                    Toasts.show(e.detail, ToastKind.Error)
                } finally {
                    setBusy(null)
                }
            }
        }

        fun create() =
            run("create") {
                val chat = ShareApi.share(chatId)
                val snapshotAt = chat.shareId?.let { runCatching { ShareApi.snapshot(it).updatedAt }.getOrNull() }
                focusCopy.current = true
                setState(LinkState(chat, emptyList(), snapshotAt))
                ShareSignal.bump()
                Toasts.show("Link created", ToastKind.Ok)
            }

        fun updateSnapshot() =
            run("update") {
                val chat = ShareApi.share(chatId)
                val snapshotAt = chat.shareId?.let { runCatching { ShareApi.snapshot(it).updatedAt }.getOrNull() }
                setState(state?.copy(chat = chat, snapshotAt = snapshotAt) ?: LinkState(chat, snapshotAt = snapshotAt))
                ShareSignal.bump()
                Toasts.show("Link updated with the latest messages", ToastKind.Ok)
            }

        fun delete() =
            run("delete") {
                ShareApi.unshare(chatId)
                setConfirming(false)
                setState(state?.let { LinkState(it.chat.copy(shareId = null)) })
                setAccessNotice(null)
                ShareSignal.bump()
                Toasts.show("Link deleted", ToastKind.Ok)
            }

        fun saveAccess(
            audience: Audience,
            people: List<String>,
        ) {
            val current = state ?: return
            run("access") {
                ShareApi.updateAccess(chatId, ShareLogic.grantsFor(audience, people, current.grants))
                val saved = ShareApi.access(chatId)
                setState(current.copy(grants = saved))
                val missing = people.filterNot { it in ShareLogic.peopleOf(saved) }
                setAccessNotice(
                    when {
                        ShareLogic.audienceOf(saved) != audience -> "The server didn't allow \"${audience.label}\" for your account."
                        missing.isNotEmpty() -> "The server didn't allow adding people for your account."
                        else -> null
                    },
                )
            }
        }

        Modal {
            open = true
            title = "Share chat"
            onClose = props.onClose
            testId = "share-dialog"
            footer =
                Fragment.create {
                    when {
                        state == null -> {
                            Button {
                                variant = ButtonVariant.Ghost
                                onClick = props.onClose
                                +"Close"
                            }
                        }

                        link == null -> {
                            Button {
                                variant = ButtonVariant.Ghost
                                onClick = props.onClose
                                +"Cancel"
                            }
                            Button {
                                variant = ButtonVariant.Primary
                                icon = IconName.Link
                                disabled = !canShare
                                loading = busy == "create"
                                testId = "share-create"
                                onClick = { create() }
                                +"Create link"
                            }
                        }

                        confirming -> {
                            span {
                                className = cx("share-confirm-text")
                                +"Delete this link?"
                            }
                            Button {
                                variant = ButtonVariant.Ghost
                                onClick = { setConfirming(false) }
                                testId = "share-delete-cancel"
                                +"Keep it"
                            }
                            Button {
                                variant = ButtonVariant.Danger
                                icon = IconName.Trash
                                loading = busy == "delete"
                                testId = "share-delete-confirm"
                                onClick = { delete() }
                                +"Delete link"
                            }
                        }

                        else -> {
                            Button {
                                variant = ButtonVariant.Ghost
                                icon = IconName.Trash
                                extraClass = "share-delete-btn"
                                testId = "share-delete"
                                disabled = busy != null
                                onClick = { setConfirming(true) }
                                +"Delete link"
                            }
                            Button {
                                variant = ButtonVariant.Secondary
                                icon = IconName.Refresh
                                loading = busy == "update"
                                disabled = !canShare || (busy != null && busy != "update")
                                testId = "share-update"
                                onClick = { updateSnapshot() }
                                +"Update link"
                            }
                            Button {
                                variant = ButtonVariant.Primary
                                icon = IconName.Copy
                                extraClass = "share-copy-btn"
                                testId = "share-copy"
                                onClick = { AppScope.launch { copyText(link) } }
                                +"Copy link"
                            }
                        }
                    }
                }

            when {
                loadError != null -> {
                    Notice {
                        kind = NoticeKind.Error
                        +"Couldn't load this chat: $loadError"
                    }
                    Button {
                        variant = ButtonVariant.Secondary
                        size = ButtonSize.Sm
                        icon = IconName.Refresh
                        onClick = { setReload(reload + 1) }
                        +"Try again"
                    }
                }

                state == null -> {
                    Skeleton { lines = 3 }
                }

                else -> {
                    div {
                        className = cx("share-dialog")
                        asDynamic()["data-testid"] = "share-dialog-body"
                        p {
                            className = cx("share-chat-title", "truncate")
                            title = ShareLogic.titleOf(state.chat.title)
                            +ShareLogic.titleOf(state.chat.title)
                        }
                        if (link == null) {
                            p {
                                className = cx("share-lede")
                                +(
                                    "Create a read-only link to this chat as it is now. " +
                                        "Messages you send later stay private until you update the link."
                                )
                            }
                            if (!canShare) {
                                Notice {
                                    kind = NoticeKind.Warn
                                    +"Sharing is turned off for your account. Ask an administrator to allow it."
                                }
                            }
                        } else {
                            LinkBox {
                                this.link = link
                                snapshotAt = state.snapshotAt
                            }
                            AccessEditor {
                                grants = state.grants
                                saving = busy == "access"
                                onChange = { audience, people -> saveAccess(audience, people) }
                            }
                            accessNotice?.let {
                                Notice {
                                    kind = NoticeKind.Warn
                                    +it
                                }
                            }
                        }
                    }
                }
            }
        }
    }

private external interface LinkBoxProps : Props {
    var link: String
    var snapshotAt: Long?
}

private val LinkBox =
    FC<LinkBoxProps>("ShareLinkBox") { props ->
        val fieldId = "share-link-" + useId()
        div {
            className = cx("share-link")
            label {
                htmlFor = id(fieldId)
                className = cx("ui-field-label")
                +"Link"
            }
            div {
                className = cx("share-link-row")
                input {
                    id = id(fieldId)
                    className = cx("ui-input", "share-link-input")
                    type = "text".unsafeCast<InputType>()
                    readOnly = true
                    value = props.link
                    asDynamic()["data-testid"] = "share-link"
                    onFocus = { e -> e.target.select() }
                }
                IconButton {
                    icon = IconName.External
                    label = "Open link in a new tab"
                    onClick = {
                        atrium.core.js.browser
                            .open(props.link, "_blank", "noopener")
                    }
                }
            }
            p {
                className = cx("share-meta")
                asDynamic()["data-testid"] = "share-snapshot"
                val at = props.snapshotAt
                +(if (at != null) "Snapshot from ${Format.dateTime(at)}. " else "")
                +"Update the link to include newer messages."
            }
        }
    }

private external interface AccessEditorProps : Props {
    var grants: List<AccessGrant>
    var saving: Boolean
    var onChange: (Audience, List<String>) -> Unit
}

/** Who can open the link: the audience radio group and the people added by name. */
private val AccessEditor =
    FC<AccessEditorProps>("ShareAccessEditor") { props ->
        val user = useStoreSelect(Session) { it.user }
        val group = "share-audience-" + useId()
        val audience = ShareLogic.audienceOf(props.grants)
        val people = ShareLogic.peopleOf(props.grants)
        val canAdd = ShareLogic.canAddPeople(user)
        fieldset {
            className = cx("share-audience")
            asDynamic()["data-testid"] = "share-audience"
            legend {
                className = cx("ui-field-label")
                +"Who can open it"
                if (props.saving) {
                    span {
                        className = cx("share-saving")
                        Spinner {
                            small = true
                            label = "Saving"
                        }
                    }
                }
            }
            for (option in Audience.entries) {
                val allowed = ShareLogic.allowed(user, option)
                val optionId = "$group-${option.name}"
                label {
                    key = react.Key(option.name)
                    htmlFor = id(optionId)
                    className = cx("share-option")
                    if (!allowed) asDynamic()["data-disabled"] = "true"
                    input {
                        id = id(optionId)
                        type = "radio".unsafeCast<InputType>()
                        name = group
                        value = option.name
                        checked = audience == option
                        // Not disabled while saving: that would drop the keyboard focus (changes wait instead).
                        disabled = !allowed
                        asDynamic()["data-testid"] = "share-audience-${option.name.lowercase()}"
                        onChange = { if (!props.saving) props.onChange(option, people) }
                    }
                    span {
                        className = cx("share-option-text")
                        span {
                            className = cx("share-option-label")
                            +option.label
                        }
                        span {
                            className = cx("share-option-hint")
                            +(if (allowed) option.hint else "Not allowed for your account.")
                        }
                    }
                }
            }
        }
        if (canAdd || people.isNotEmpty()) {
            PeopleEditor {
                this.people = people
                this.canAdd = canAdd
                saving = props.saving
                onChange = { next -> props.onChange(audience, next) }
            }
        }
    }

private external interface PeopleEditorProps : Props {
    var people: List<String>
    var canAdd: Boolean
    var saving: Boolean
    var onChange: (List<String>) -> Unit
}

/** Names of the people with access (resolved from their ids), with remove buttons and a search to add more. */
private val PeopleEditor =
    FC<PeopleEditorProps>("SharePeopleEditor") { props ->
        val me = useStoreSelect(Session) { it.user?.id }
        val (names, setNames) = useState<Map<String, ShareUser>>(emptyMap())
        val (query, setQuery) = useState("")
        val (results, setResults) = useState<List<ShareUser>?>(null)
        val (searchError, setSearchError) = useState<String?>(null)
        val peopleKey = props.people.joinToString(",")

        useEffect(peopleKey) {
            val missing = props.people.filterNot { it in names }
            if (missing.isEmpty()) return@useEffect
            val found = missing.map { id -> id to runCatching { ShareApi.userInfo(id) }.getOrNull() }
            setNames { known -> known + found.mapNotNull { (id, u) -> u?.let { id to it } } }
        }

        useEffect(query) {
            val q = query.trim()
            if (q.length < 2) {
                setResults(null)
                setSearchError(null)
                return@useEffect
            }
            delay(250)
            try {
                val users = ShareApi.searchUsers(q)
                setNames { known -> known + users.associateBy { it.id } }
                setResults(users.filter { it.id != me && it.role != "pending" })
                setSearchError(null)
            } catch (e: ApiError) {
                setResults(emptyList())
                setSearchError(e.detail)
            }
        }

        div {
            className = cx("share-people")
            div {
                className = cx("ui-field-label")
                +"People with access"
            }
            if (props.people.isEmpty()) {
                p {
                    className = cx("share-meta")
                    +"Nobody added yet."
                }
            } else {
                div {
                    className = cx("share-people-chips")
                    asDynamic()["data-testid"] = "share-people"
                    for (pid in props.people) {
                        val u = names[pid]
                        Chip {
                            key = react.Key(pid)
                            label = u?.name?.ifEmpty { null } ?: u?.email?.ifEmpty { null } ?: "Unknown person"
                            icon = IconName.User
                            small = true
                            onRemove =
                                if (props.saving) {
                                    null
                                } else {
                                    { props.onChange(props.people - pid) }
                                }
                        }
                    }
                }
            }
            if (props.canAdd) {
                TextField {
                    label = "Add people"
                    value = query
                    onChange = { setQuery(it) }
                    placeholder = "Search by name or email"
                    autoComplete = "off"
                    inputId = "share-people-search"
                    hideLabel = true
                }
                searchError?.let {
                    p {
                        className = cx("ui-field-error")
                        +it
                    }
                }
                results?.let { list ->
                    val addable = list.filter { it.id !in props.people }
                    if (addable.isEmpty()) {
                        p {
                            className = cx("share-meta")
                            +"No matching people."
                        }
                    } else {
                        ul {
                            className = cx("share-results")
                            ariaLabel = "Matching people"
                            for (u in addable.take(6)) {
                                li {
                                    key = react.Key(u.id)
                                    button {
                                        type = "button".unsafeCast<ButtonType>()
                                        className = cx("share-result")
                                        disabled = props.saving
                                        asDynamic()["data-testid"] = "share-add-person"
                                        onClick = {
                                            setQuery("")
                                            props.onChange(props.people + u.id)
                                        }
                                        span {
                                            className = cx("share-result-name", "truncate")
                                            +u.name.ifEmpty { u.email }
                                        }
                                        span {
                                            className = cx("share-result-email", "truncate")
                                            +u.email
                                        }
                                        span {
                                            className = cx("share-result-add")
                                            +"Add"
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
