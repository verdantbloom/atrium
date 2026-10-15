package atrium.features.share

import atrium.app.TopBarItemProps
import atrium.core.format.Format
import atrium.core.js.browser
import atrium.core.nav.Nav
import atrium.core.server.ApiProblem
import atrium.core.server.Server
import atrium.core.server.ShareLink
import atrium.core.server.ShareLinkUpdate
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Chip
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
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

/**
 * What the dialog knows: the chat's title, its link (null: not shared) and the link's address. The server shows the
 * address only when the link is made or gets a new one (it keeps just a hash), so it is known only from those answers.
 */
private data class DialogState(
    val title: String?,
    val link: ShareLink?,
    val url: String? = null,
)

/**
 * Create, copy, update (re-snapshot) and delete a chat's share link, and choose who can open it: the audience, the
 * people and groups of a `people` link, and an expiry. Changes save at once (`PATCH /share-links/{id}`).
 */
val ShareDialog =
    FC<ShareDialogProps>("ShareDialog") { props ->
        val auth = useStore(Auth)
        val (state, setState) = useState<DialogState?>(null)
        val (loadError, setLoadError) = useState<String?>(null)
        val (reload, setReload) = useState(0)
        val (busy, setBusy) = useState<String?>(null)
        val (confirming, setConfirming) = useState(false)
        val (notice, setNotice) = useState<String?>(null)
        val chatId = props.chatId
        // "Create link" goes once the link exists: the focus moves on to "Copy link", the next thing to do.
        val focusCopy = useRef(false)
        useEffect(state) {
            if (focusCopy.current != true || state?.link == null) return@useEffect
            focusCopy.current = false
            browser.document.querySelector("[data-testid=\"share-copy\"]")?.focus()
        }

        useEffect(chatId, reload) {
            setLoadError(null)
            try {
                coroutineScope {
                    val chat = async { Server.chats.getChat(chatId) }
                    val link =
                        async {
                            try {
                                Server.sharing.getChatShareLink(chatId)
                            } catch (e: ApiProblem) {
                                // 404: the chat has no link (yet).
                                if (e.status == 404) null else throw e
                            }
                        }
                    setState(DialogState(chat.await().title, link.await()))
                }
            } catch (e: ApiProblem) {
                setLoadError(e.text)
            }
        }

        val canShare = auth.me != null && Auth.can("chat.share")
        val link = state?.link
        val grants = link?.grants.orEmpty().map { ShareLogic.principalOf(it) }

        fun run(
            what: String,
            block: suspend () -> Unit,
        ) {
            if (busy != null) return
            setBusy(what)
            setNotice(null)
            AppScope.launch {
                try {
                    block()
                } catch (e: ApiProblem) {
                    setNotice(ShareLogic.changeProblem(e, grants))
                } finally {
                    setBusy(null)
                }
            }
        }

        fun linkChanged(next: ShareLink?) {
            val url = ShareLogic.urlAfter(next, state?.link?.id, state?.url)
            setState(state?.copy(link = next, url = url))
            ShareSignal.bump()
        }

        fun create() =
            run("create") {
                val created = Server.sharing.createChatShareLink(chatId)
                focusCopy.current = true
                linkChanged(created)
                Toasts.show("Link created", ToastKind.Ok)
            }

        fun refresh(l: ShareLink) =
            run("update") {
                linkChanged(Server.sharing.refreshShareLink(l.id))
                Toasts.show("Link updated with the latest messages", ToastKind.Ok)
            }

        fun newAddress(l: ShareLink) =
            run("address") {
                val next = Server.sharing.replaceShareLinkToken(l.id)
                focusCopy.current = true
                linkChanged(next)
                Toasts.show("The link has a new address; the old one no longer works", ToastKind.Ok)
            }

        fun delete(l: ShareLink) =
            run("delete") {
                Server.sharing.deleteShareLink(l.id)
                setConfirming(false)
                linkChanged(null)
                Toasts.show("Link deleted", ToastKind.Ok)
            }

        fun patch(
            l: ShareLink,
            body: ShareLinkUpdate,
            clear: Set<String> = emptySet(),
        ) = run("access") { linkChanged(Server.sharing.updateShareLink(l.id, body, clear)) }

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
                                onClick = { delete(link) }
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
                                onClick = { refresh(link) }
                                +"Update link"
                            }
                            val url = state.url
                            if (url != null) {
                                Button {
                                    variant = ButtonVariant.Primary
                                    icon = IconName.Copy
                                    extraClass = "share-copy-btn"
                                    testId = "share-copy"
                                    onClick = { AppScope.launch { copyText(url) } }
                                    +"Copy link"
                                }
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
                            title = ShareLogic.titleOf(link?.title ?: state.title)
                            +ShareLogic.titleOf(link?.title ?: state.title)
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
                                url = state.url
                                renewing = busy == "address"
                                disabled = !canShare || (busy != null && busy != "address")
                                onNewAddress = { newAddress(link) }
                            }
                            if (link.effectiveAudience != link.audience) {
                                div {
                                    asDynamic()["data-testid"] = "share-narrowed"
                                    Notice {
                                        kind = NoticeKind.Warn
                                        +(
                                            "Your account can no longer share this widely. The link works for " +
                                                "“${Audience.of(link.effectiveAudience).label.lowercase()}” until that is allowed again."
                                        )
                                    }
                                }
                            }
                            AccessEditor {
                                this.link = link
                                saving = busy == "access"
                                disabled = !canShare
                                onAudience = { a -> patch(link, ShareLinkUpdate(audience = a.value)) }
                                onGrants = { list -> patch(link, ShareLinkUpdate(grants = list.map { it.input })) }
                                onExpiry = { e ->
                                    val at = ShareLogic.expiresAt(e)
                                    if (at == null) {
                                        patch(link, ShareLinkUpdate(), clear = setOf("expiresAt"))
                                    } else {
                                        patch(link, ShareLinkUpdate(expiresAt = at))
                                    }
                                }
                            }
                        }
                        notice?.let {
                            div {
                                role = atrium.core.ui.role("alert")
                                asDynamic()["data-testid"] = "share-notice"
                                Notice {
                                    kind = NoticeKind.Error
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
    var link: ShareLink
    var url: String?
    var renewing: Boolean
    var disabled: Boolean
    var onNewAddress: () -> Unit
}

private val LinkBox =
    FC<LinkBoxProps>("ShareLinkBox") { props ->
        val fieldId = "share-link-" + useId()
        val l = props.link
        val url = props.url
        div {
            className = cx("share-link")
            if (url != null) {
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
                        value = url
                        asDynamic()["data-testid"] = "share-link"
                        onFocus = { e -> e.target.select() }
                    }
                    IconButton {
                        icon = IconName.External
                        label = "Open link in a new tab"
                        onClick = { browser.open(url, "_blank", "noopener") }
                    }
                }
            } else {
                div {
                    className = cx("share-link-hidden")
                    asDynamic()["data-testid"] = "share-address-hidden"
                    p {
                        className = cx("share-lede")
                        +(
                            "The address is shown only when the link is made. To share it again, give the link a " +
                                "new address: the old one stops working, who can open it stays the same."
                        )
                    }
                    Button {
                        variant = ButtonVariant.Secondary
                        size = ButtonSize.Sm
                        icon = IconName.Link
                        loading = props.renewing
                        disabled = props.disabled
                        testId = "share-new-address"
                        onClick = { props.onNewAddress() }
                        +"New address"
                    }
                }
            }
            p {
                className = cx("share-meta")
                asDynamic()["data-testid"] = "share-snapshot"
                +"Snapshot of ${if (l.messageCount == 1) "1 message" else "${l.messageCount} messages"} from "
                +"${Format.dateTime(Format.epochSeconds(l.snapshotAt))}. Update the link to include newer messages."
            }
            if (l.expired) {
                div {
                    asDynamic()["data-testid"] = "share-expired"
                    Notice {
                        kind = NoticeKind.Warn
                        +"This link has expired. Choose a new expiry to open it again."
                    }
                }
            }
        }
    }

private external interface AccessEditorProps : Props {
    var link: ShareLink
    var saving: Boolean
    var disabled: Boolean
    var onAudience: (Audience) -> Unit
    var onGrants: (List<Principal>) -> Unit
    var onExpiry: (Expiry) -> Unit
}

/** Who can open the link: the audience radio group, the people and groups of a `people` link, and the expiry. */
private val AccessEditor =
    FC<AccessEditorProps>("ShareAccessEditor") { props ->
        useStore(Auth)
        val group = "share-audience-" + useId()
        val l = props.link
        val audience = Audience.of(l.audience)
        val grants = l.grants.map { ShareLogic.principalOf(it) }
        val canUsers = Auth.can("sharing.with_users")
        val canGroups = Auth.can("sharing.with_groups")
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
                // The stored audience stays selectable (it is unchanged), the others need their permission.
                val allowed = option == audience || ShareLogic.allowed(option) { Auth.can(it) }
                val optionId = "$group-${option.name}"
                label {
                    key = react.Key(option.name)
                    htmlFor = id(optionId)
                    className = cx("share-option")
                    if (!allowed || props.disabled) asDynamic()["data-disabled"] = "true"
                    input {
                        id = id(optionId)
                        type = "radio".unsafeCast<InputType>()
                        name = group
                        value = option.name
                        checked = audience == option
                        // Not disabled while saving: that would drop the keyboard focus (changes wait instead).
                        disabled = !allowed || props.disabled
                        asDynamic()["data-testid"] = "share-audience-${option.value.value}"
                        onChange = { if (!props.saving && option != audience) props.onAudience(option) }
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
        if (audience == Audience.People && (canUsers || canGroups || grants.isNotEmpty())) {
            PeopleEditor {
                this.grants = grants
                this.canUsers = canUsers && !props.disabled
                this.canGroups = canGroups && !props.disabled
                saving = props.saving
                onChange = props.onGrants
            }
        } else if (grants.isNotEmpty()) {
            p {
                className = cx("share-meta")
                val who = if (grants.size == 1) "person or group" else "${grants.size} people and groups"
                +"The $who you added keep access if you go back to “Only people you add”."
            }
        }
        val expiryValue =
            if (l.expiresAt == null) {
                Expiry.Never.name
            } else {
                "custom"
            }
        SelectField {
            label = "Expiry"
            value = expiryValue
            inputId = "share-expiry"
            disabled = props.disabled
            hint =
                l.expiresAt?.let {
                    (if (l.expired) "Expired " else "Expires ") + Format.dateTime(Format.epochSeconds(it))
                }
            options =
                buildList {
                    if (l.expiresAt != null) add(SelectOption("custom", if (l.expired) "Expired" else "Expires on the date below"))
                    Expiry.entries.forEach { add(SelectOption(it.name, it.label)) }
                }
            onChange = { v -> Expiry.entries.firstOrNull { it.name == v }?.let { if (!props.saving) props.onExpiry(it) } }
        }
    }

private external interface PeopleEditorProps : Props {
    var grants: List<Principal>
    var canUsers: Boolean
    var canGroups: Boolean
    var saving: Boolean
    var onChange: (List<Principal>) -> Unit
}

/** The people and groups with access, with remove buttons and a directory search to add more. */
private val PeopleEditor =
    FC<PeopleEditorProps>("SharePeopleEditor") { props ->
        val me = useStore(Auth).me?.id
        val (query, setQuery) = useState("")
        val (results, setResults) = useState<List<Principal>?>(null)
        val (searchError, setSearchError) = useState<String?>(null)
        val canAdd = props.canUsers || props.canGroups

        useEffect(query) {
            val q = query.trim()
            if (q.length < 2) {
                setResults(null)
                setSearchError(null)
                return@useEffect
            }
            delay(250)
            try {
                val found = mutableListOf<Principal>()
                if (props.canUsers) {
                    found +=
                        Server.usersGroups
                            .searchDirectory(kind = ShareLogic.USER, q = q, limit = 8)
                            .items
                            .map { ShareLogic.principalOf(it) }
                }
                if (props.canGroups) {
                    found +=
                        Server.usersGroups
                            .searchDirectory(kind = ShareLogic.GROUP, q = q, limit = 8)
                            .items
                            .map { ShareLogic.principalOf(it) }
                }
                setResults(found.filterNot { !it.isGroup && it.id == me })
                setSearchError(null)
            } catch (e: ApiProblem) {
                setResults(emptyList())
                setSearchError(e.text)
            }
        }

        div {
            className = cx("share-people")
            div {
                className = cx("ui-field-label")
                +"People and groups with access"
            }
            if (props.grants.isEmpty()) {
                p {
                    className = cx("share-meta")
                    +"Nobody added yet. Only you${if (Auth.isAdmin) "" else " and administrators"} can open the link."
                }
            } else {
                div {
                    className = cx("share-people-chips")
                    asDynamic()["data-testid"] = "share-people"
                    for (g in props.grants) {
                        Chip {
                            key = react.Key("${g.type}:${g.id}")
                            label = g.name
                            icon = if (g.isGroup) IconName.Users else IconName.User
                            small = true
                            testId = "share-grant"
                            onRemove =
                                if (props.saving || !canAdd) {
                                    null
                                } else {
                                    { props.onChange(ShareLogic.withoutGrant(props.grants, g)) }
                                }
                        }
                    }
                }
            }
            if (canAdd && props.grants.size < ShareLogic.MAX_GRANTS) {
                TextField {
                    label =
                        if (props.canGroups &&
                            props.canUsers
                        ) {
                            "Add people or groups"
                        } else if (props.canGroups) {
                            "Add groups"
                        } else {
                            "Add people"
                        }
                    value = query
                    onChange = { setQuery(it) }
                    placeholder = if (props.canGroups) "Search people and your groups" else "Search by name or email"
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
                    val addable = list.filter { r -> props.grants.none { it.type == r.type && it.id == r.id } }
                    if (addable.isEmpty()) {
                        p {
                            className = cx("share-meta")
                            role = atrium.core.ui.role("status")
                            +"No matches."
                        }
                    } else {
                        ul {
                            className = cx("share-results")
                            ariaLabel = "Matching people and groups"
                            for (u in addable.take(10)) {
                                li {
                                    key = react.Key("${u.type}:${u.id}")
                                    button {
                                        type = "button".unsafeCast<ButtonType>()
                                        className = cx("share-result")
                                        disabled = props.saving
                                        asDynamic()["data-testid"] = "share-add-person"
                                        asDynamic()["data-kind"] = u.type
                                        onClick = {
                                            setQuery("")
                                            props.onChange(ShareLogic.withGrant(props.grants, u))
                                        }
                                        span {
                                            className = cx("share-result-name", "truncate")
                                            +(if (u.isGroup) "${u.name} (group)" else u.name)
                                        }
                                        span {
                                            className = cx("share-result-email", "truncate")
                                            +(u.sub ?: "")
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
