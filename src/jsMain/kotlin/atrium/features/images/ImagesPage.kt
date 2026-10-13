package atrium.features.images

import atrium.app.RouteProps
import atrium.app.Shortcuts
import atrium.core.api.ApiError
import atrium.core.auth.Session
import atrium.core.config.Config
import atrium.core.format.Format
import atrium.core.js.browser
import atrium.core.nav.Link
import atrium.core.seams.MessageImage
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.Spinner
import atrium.core.ui.TabItem
import atrium.core.ui.Tabs
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.cx
import atrium.core.ui.role
import atrium.core.ui.toast
import kotlinx.coroutines.await
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import react.FC
import react.Props
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.form
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.h2
import react.dom.html.ReactHTML.img
import react.dom.html.ReactHTML.input
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.section
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useRef
import react.useState
import web.html.HTMLInputElement
import web.html.InputType
import kotlin.js.Promise

/** Largest picture the edit form reads from disk (it is sent inline as a data URL). */
private const val MAX_EDIT_BYTES = 20L * 1024 * 1024

private val sizeOptions =
    ImagesLogic.SIZES.map { SelectOption(it, if (it.isEmpty()) "Server default" else it.replace("x", " × ")) }

private val countOptions = ImagesLogic.COUNTS.map { SelectOption(it.toString(), if (it == 1) "1 image" else "$it images") }

/** `/images`: create pictures from a description, change a picture, and browse the ones you made. */
val ImagesPage =
    FC<RouteProps>("ImagesPage") {
        val user = useStore(Session).user
        val config = useStore(Config)
        val availability = ImagesLogic.availability(config, user)
        val isAdmin = user?.isAdmin == true
        val (adminConfig, setAdminConfig) = useState<JsonObject?>(null)

        useEffect(isAdmin) {
            if (!isAdmin) return@useEffect
            try {
                setAdminConfig(ImagesApi.adminConfig())
            } catch (_: ApiError) {
                // The summary line is a nicety; the page works without it.
            }
        }

        div {
            className = cx("ui-page", "images-page")
            asDynamic()["data-testid"] = "images-page"
            div {
                className = cx("ui-page-head", "images-head")
                div {
                    className = cx("images-head-text")
                    h1 {
                        className = cx("ui-page-title")
                        +"Images"
                    }
                    p {
                        className = cx("ui-page-sub")
                        +"Describe a picture and get it drawn, or change one you already have."
                    }
                }
                if (adminConfig != null && availability != Availability.Off) {
                    div {
                        className = cx("images-engine")
                        asDynamic()["data-testid"] = "images-engine"
                        span {
                            className = cx("images-engine-text")
                            +ImagesLogic.engineSummary(adminConfig)
                        }
                        Link {
                            to = "/admin/settings"
                            className = cx("images-link")
                            +"Image settings"
                        }
                    }
                }
            }
            when (availability) {
                Availability.Off -> {
                    div {
                        asDynamic()["data-testid"] = "images-off"
                        EmptyState {
                            icon = IconName.Image
                            title = "Image creation is off"
                            body =
                                if (isAdmin) {
                                    "Connect an image service and switch image creation on in the admin settings."
                                } else {
                                    "An admin hasn't switched it on for this server yet."
                                }
                            if (isAdmin) {
                                Link {
                                    to = "/admin/settings"
                                    className = cx("ui-btn", "ui-btn--sm", "images-link-btn")
                                    +"Open admin settings"
                                }
                            }
                        }
                    }
                }

                Availability.NotAllowed -> {
                    EmptyState {
                        icon = IconName.Lock
                        title = "You can't create images"
                        body = "Your account doesn't have permission to create images. Ask an admin if you need it."
                    }
                }

                Availability.On -> {
                    Workbench {
                        editOff = adminConfig?.let { !ImagesLogic.editEnabled(it) } == true
                    }
                    YourImages {}
                }
            }
        }
    }

external interface WorkbenchProps : Props {
    /** An admin can see that editing is switched off on the server. */
    var editOff: Boolean
}

/** The create/edit tabs, their forms and the latest results. */
private val Workbench =
    FC<WorkbenchProps>("ImagesWorkbench") { props ->
        val draft = useStore(ImagesStore)
        val (busy, setBusy) = useState(false)
        val (pending, setPending) = useState(0)
        val (error, setError) = useState<String?>(null)
        val (viewing, setViewing) = useState<Int?>(null)
        val fileRef = useRef<HTMLInputElement>(null)

        fun submit() {
            if (busy) return
            val edit = draft.mode == ImagesMode.Edit
            val prompt = (if (edit) draft.editPrompt else draft.prompt).trim()
            val source = draft.source
            when {
                edit && source == null -> {
                    setError("Choose the image to change first.")
                    return
                }

                prompt.isEmpty() -> {
                    setError(if (edit) "Say what should change." else "Describe the image first.")
                    return
                }

                !ImagesLogic.validSize(draft.size) -> {
                    setError("Pick a size like 512x512.")
                    return
                }
            }
            setError(null)
            setBusy(true)
            setPending(if (edit) 1 else draft.count)
            AppScope.launch {
                try {
                    val images =
                        if (edit) {
                            val image = source!!
                            val ref = image.fileId ?: ImagesLogic.fileIdOf(image.url) ?: image.url
                            ImagesApi.edit(EditImageForm(JsonPrimitive(ref), prompt, size = draft.size.ifEmpty { null }))
                        } else {
                            ImagesApi.generate(
                                CreateImageForm(
                                    prompt,
                                    n = draft.count.takeIf { it > 1 },
                                    size = draft.size.ifEmpty { null },
                                    negativePrompt = draft.leaveOut.trim().ifEmpty { null },
                                ),
                            )
                        }
                    val results = images.map { MessageImage(it.url, it.name, it.id) }
                    ImagesStore.update { it.copy(latest = results, latestPrompt = prompt) }
                    ImagesSignal.bump()
                    if (results.isEmpty()) setError("The image service sent nothing back. Try again or change the description.")
                } catch (e: ApiError) {
                    setError(ImagesLogic.errorText(e, edit))
                } finally {
                    setBusy(false)
                }
            }
        }

        fun pickFile(file: dynamic) {
            if (file == null) return
            val type = (file.type as? String).orEmpty()
            if (!type.startsWith("image/") || type == "image/svg+xml") {
                setError("That isn't a picture. Choose a PNG, JPEG, WebP or GIF file.")
                return
            }
            if ((file.size as Number).toLong() > MAX_EDIT_BYTES) {
                setError("That picture is too big (${Format.bytes((file.size as Number).toLong())}). The limit is 20 MB.")
                return
            }
            AppScope.launch {
                try {
                    val url = readDataUrl(file)
                    setError(null)
                    ImagesStore.update { it.copy(source = MessageImage(url, file.name as? String)) }
                } catch (_: Throwable) {
                    setError("Couldn't read that file.")
                }
            }
        }

        val mode = draft.mode
        Tabs {
            items = listOf(TabItem("create", "Create"), TabItem("edit", "Edit"))
            selected = if (mode == ImagesMode.Edit) "edit" else "create"
            onSelect = { id ->
                setError(null)
                ImagesStore.update { it.copy(mode = if (id == "edit") ImagesMode.Edit else ImagesMode.Create) }
            }
            ariaLabel = "Create or edit"
            idPrefix = "images"
            extraClass = "images-tabs"
        }
        div {
            id = atrium.core.ui.id("images-panel-${if (mode == ImagesMode.Edit) "edit" else "create"}")
            role = role("tabpanel")
            asDynamic()["aria-labelledby"] = "images-tab-${if (mode == ImagesMode.Edit) "edit" else "create"}"
            className = cx("images-panel")
            form {
                className = cx("ui-card", "images-form")
                noValidate = true
                asDynamic()["data-testid"] = "images-form"
                onSubmit = { e ->
                    e.preventDefault()
                    submit()
                }
                onKeyDown = { e ->
                    if (e.key == "Enter" && (e.ctrlKey || e.metaKey)) {
                        e.preventDefault()
                        submit()
                    }
                }
                if (mode == ImagesMode.Create) {
                    TextArea {
                        label = "Describe the image"
                        value = draft.prompt
                        onChange = { v -> ImagesStore.update { it.copy(prompt = v) } }
                        placeholder = "A lighthouse on a cliff at dusk, painted in oils"
                        rows = 3
                        inputId = "images-prompt"
                    }
                    div {
                        className = cx("images-form-row")
                        SelectField {
                            label = "Size"
                            value = draft.size
                            options = sizeOptions
                            onChange = { v -> ImagesStore.update { it.copy(size = v) } }
                        }
                        SelectField {
                            label = "How many"
                            value = draft.count.toString()
                            options = countOptions
                            onChange = { v -> ImagesStore.update { it.copy(count = v.toIntOrNull() ?: 1) } }
                        }
                        div {
                            className = cx("images-form-wide")
                            TextField {
                                label = "Leave out"
                                value = draft.leaveOut
                                onChange = { v -> ImagesStore.update { it.copy(leaveOut = v) } }
                                placeholder = "text, blur"
                                hint = "Optional. Not every image service uses it."
                                inputId = "images-leave-out"
                            }
                        }
                    }
                } else {
                    if (props.editOff) {
                        Notice {
                            kind = NoticeKind.Warn
                            +"Editing is switched off on this server. Turn it on in the admin image settings to use it."
                        }
                    }
                    div {
                        className = cx("images-source")
                        asDynamic()["data-testid"] = "images-source"
                        val source = draft.source
                        if (source != null) {
                            img {
                                className = cx("images-source-img")
                                src = source.url
                                alt = "The image to change"
                            }
                            div {
                                className = cx("images-source-text")
                                span {
                                    className = cx("images-source-name")
                                    +(source.name ?: "Chosen image")
                                }
                                Button {
                                    variant = ButtonVariant.Ghost
                                    size = ButtonSize.Sm
                                    icon = IconName.Refresh
                                    testId = "images-source-change"
                                    onClick = { fileRef.current?.click() }
                                    +"Choose another"
                                }
                            }
                            IconButton {
                                icon = IconName.Close
                                label = "Remove the chosen image"
                                size = ButtonSize.Sm
                                testId = "images-source-clear"
                                onClick = { ImagesStore.update { it.copy(source = null) } }
                            }
                        } else {
                            div {
                                className = cx("images-source-empty")
                                Button {
                                    variant = ButtonVariant.Secondary
                                    icon = IconName.Upload
                                    testId = "images-source-pick"
                                    onClick = { fileRef.current?.click() }
                                    +"Choose an image"
                                }
                                span {
                                    className = cx("images-hint")
                                    +"Or use Edit on one of your images below."
                                }
                            }
                        }
                        input {
                            ref = fileRef
                            type = "file".unsafeCast<InputType>()
                            accept = "image/png,image/jpeg,image/webp,image/gif"
                            asDynamic().hidden = true
                            tabIndex = -1
                            ariaHidden = true
                            asDynamic()["data-testid"] = "images-file-input"
                            onChange = { e ->
                                val el = e.target.asDynamic()
                                pickFile(el.files?.item(0))
                                el.value = ""
                            }
                        }
                    }
                    TextArea {
                        label = "What should change?"
                        value = draft.editPrompt
                        onChange = { v -> ImagesStore.update { it.copy(editPrompt = v) } }
                        placeholder = "Make the sky stormy and add a small boat"
                        rows = 3
                        inputId = "images-edit-prompt"
                    }
                    div {
                        className = cx("images-form-row")
                        SelectField {
                            label = "Size"
                            value = draft.size
                            options = sizeOptions
                            onChange = { v -> ImagesStore.update { it.copy(size = v) } }
                        }
                    }
                }
                error?.let { msg ->
                    Notice {
                        kind = NoticeKind.Error
                        +msg
                    }
                }
                div {
                    className = cx("images-form-actions")
                    span {
                        className = cx("images-hint", "images-hint--keys")
                        +"${Shortcuts.label("Mod+Enter")} to start"
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        submit = true
                        loading = busy
                        icon = if (mode == ImagesMode.Edit) IconName.Pencil else IconName.Spark
                        testId = "images-submit"
                        +(if (mode == ImagesMode.Edit) "Apply changes" else "Create")
                    }
                }
            }
        }
        span {
            className = cx("sr-only")
            role = role("status")
            if (busy) +(if (pending > 1) "Creating $pending images…" else "Creating the image…")
        }
        if (busy || draft.latest.isNotEmpty()) {
            section {
                className = cx("images-section")
                ariaLabel = "Latest"
                asDynamic()["data-testid"] = "images-latest"
                h2 {
                    className = cx("ui-section-label", "images-section-label")
                    +"Latest"
                    if (busy) Spinner { small = true }
                }
                if (busy) {
                    ul {
                        className = cx("images-gallery")
                        ariaLabel = "Working"
                        for (i in 0 until pending.coerceAtLeast(1)) {
                            li {
                                key = react.Key("pending-$i")
                                className = cx("images-gallery-item")
                                div {
                                    className = cx("images-tile", "images-tile--pending")
                                    Skeleton { height = 200 }
                                }
                            }
                        }
                    }
                } else {
                    val prompt = draft.latestPrompt
                    ul {
                        className = cx("images-gallery")
                        ariaLabel = "Latest images"
                        for ((i, image) in draft.latest.withIndex()) {
                            li {
                                key = react.Key(image.url)
                                className = cx("images-gallery-item")
                                ImageTile {
                                    this.image = image
                                    index = i
                                    this.prompt = prompt
                                    onOpen = { setViewing(i) }
                                    onEdit = {
                                        ImagesStore.startEdit(image.copy(name = prompt))
                                        browser.scrollTo(0, 0)
                                    }
                                }
                            }
                        }
                    }
                    ImageViewer {
                        images = draft.latest
                        index = viewing
                        onIndex = { setViewing(it) }
                        onClose = { setViewing(null) }
                        prompts = draft.latest.map { prompt }
                    }
                }
            }
        }
    }

/** Every generated image of the user (files named by the server), newest first, with paging, edit and delete. */
private val YourImages =
    FC<Props>("ImagesYours") {
        val signal = useStore(ImagesSignal)
        val (files, setFiles) = useState<List<StoredFile>?>(null)
        val (page, setPage) = useState(1)
        val (more, setMore) = useState(false)
        val (error, setError) = useState<String?>(null)
        val (loadingMore, setLoadingMore) = useState(false)
        val (viewing, setViewing) = useState<Int?>(null)
        val (deleting, setDeleting) = useState<StoredFile?>(null)
        val (busy, setBusy) = useState(false)
        val (reload, setReload) = useState(0)

        useEffect(signal, reload) {
            try {
                val first = ImagesApi.files(1)
                setFiles(first.items)
                setPage(1)
                setMore(first.items.size >= ImagesApi.FILES_PAGE_SIZE)
                setError(null)
            } catch (e: ApiError) {
                setError(e.detail)
            }
        }

        fun loadMore() {
            setLoadingMore(true)
            AppScope.launch {
                try {
                    val next = ImagesApi.files(page + 1)
                    setFiles((files.orEmpty() + next.items).distinctBy { it.id })
                    setPage(page + 1)
                    setMore(next.items.size >= ImagesApi.FILES_PAGE_SIZE)
                } catch (e: ApiError) {
                    toast(e.detail, ToastKind.Error)
                } finally {
                    setLoadingMore(false)
                }
            }
        }

        val images = files.orEmpty().filter { ImagesLogic.isGenerated(it) }.sortedByDescending { it.createdAt }
        val asImages = images.map { MessageImage("/api/v1/files/${it.id}/content", it.meta.name, it.id) }
        val prompts = images.map { ImagesLogic.promptOf(it.meta.data) }

        section {
            className = cx("images-section")
            ariaLabel = "Your images"
            asDynamic()["data-testid"] = "images-yours"
            h2 {
                className = cx("ui-section-label", "images-section-label")
                +"Your images"
                if (files != null && images.isNotEmpty()) {
                    span {
                        className = cx("count")
                        +images.size.toString()
                        if (more) +"+"
                    }
                }
            }
            when {
                error != null -> {
                    Notice {
                        kind = NoticeKind.Error
                        +"Couldn't load your images: $error"
                    }
                    Button {
                        variant = ButtonVariant.Secondary
                        size = ButtonSize.Sm
                        icon = IconName.Refresh
                        onClick = { setReload(reload + 1) }
                        +"Try again"
                    }
                }

                files == null -> {
                    Skeleton { lines = 3 }
                }

                images.isEmpty() && !more -> {
                    EmptyState {
                        icon = IconName.Image
                        title = "No images yet"
                        body = "Images you create here or in a chat show up here."
                    }
                }

                else -> {
                    ul {
                        className = cx("images-gallery")
                        ariaLabel = "Your images"
                        for ((i, file) in images.withIndex()) {
                            li {
                                key = react.Key(file.id)
                                className = cx("images-gallery-item")
                                ImageTile {
                                    image = asImages[i]
                                    index = i
                                    prompt = prompts[i]
                                    onOpen = { setViewing(i) }
                                    onEdit = {
                                        ImagesStore.startEdit(asImages[i].copy(name = prompts[i] ?: Format.dateTime(file.createdAt)))
                                        browser.scrollTo(0, 0)
                                    }
                                    onDelete = { setDeleting(file) }
                                }
                            }
                        }
                    }
                    if (more) {
                        Button {
                            variant = ButtonVariant.Secondary
                            size = ButtonSize.Sm
                            loading = loadingMore
                            testId = "images-more"
                            onClick = { loadMore() }
                            +"Show more"
                        }
                    }
                }
            }
        }
        ImageViewer {
            this.images = asImages
            index = viewing
            onIndex = { setViewing(it) }
            onClose = { setViewing(null) }
            this.prompts = prompts
        }
        ConfirmDialog {
            open = deleting != null
            title = "Delete this image?"
            message = "It's deleted for good, and chats that showed it can no longer display it."
            confirmLabel = "Delete"
            danger = true
            this.busy = busy
            onCancel = { setDeleting(null) }
            onConfirm = {
                val target = deleting
                if (target != null) {
                    setBusy(true)
                    AppScope.launch {
                        try {
                            ImagesApi.delete(target.id)
                            setFiles(files.orEmpty().filterNot { it.id == target.id })
                            ImagesStore.update { d -> d.copy(latest = d.latest.filterNot { it.fileId == target.id }) }
                            toast("Image deleted", ToastKind.Ok)
                        } catch (e: ApiError) {
                            toast(e.detail, ToastKind.Error)
                        } finally {
                            setBusy(false)
                            setDeleting(null)
                        }
                    }
                }
            }
        }
    }

/** Read a browser `File` as a `data:` URL. */
private suspend fun readDataUrl(file: dynamic): String =
    Promise<String> { resolve, reject ->
        val reader = js("new FileReader()")
        reader.onload = { resolve(reader.result.unsafeCast<String>()) }
        reader.onerror = { reject(Exception("read failed")) }
        reader.readAsDataURL(file)
    }.await()
