package atrium.features.images

import atrium.app.RouteProps
import atrium.app.Shortcuts
import atrium.core.js.browser
import atrium.core.nav.Link
import atrium.core.server.ApiProblem
import atrium.core.server.Image
import atrium.core.server.ImageJob
import atrium.core.server.ImageMode
import atrium.core.server.ImagesConfig
import atrium.core.server.JobStatus
import atrium.core.server.Server
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.state.useStore
import atrium.core.ui.Button
import atrium.core.ui.ButtonSize
import atrium.core.ui.ButtonVariant
import atrium.core.ui.ConfirmDialog
import atrium.core.ui.EmptyState
import atrium.core.ui.IconButton
import atrium.core.ui.IconName
import atrium.core.ui.LoadFailed
import atrium.core.ui.Modal
import atrium.core.ui.Notice
import atrium.core.ui.NoticeKind
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.Spinner
import atrium.core.ui.TabItem
import atrium.core.ui.Tabs
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.cx
import atrium.core.ui.role
import atrium.core.ui.toast
import kotlinx.coroutines.launch
import react.FC
import react.Props
import react.dom.html.ReactHTML.button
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
import web.html.ButtonType
import web.html.HTMLInputElement
import web.html.InputType

/** `/images`: create pictures from a description, change a picture, follow the jobs, and browse the ones you made. */
val ImagesPage =
    FC<RouteProps>("ImagesPage") {
        val me = useStore(Auth).me
        val cfg = useStore(ImagesConfigStore)
        val isAdmin = Auth.isAdmin
        val gates =
            listOf(ImagesLogic.FEATURE_GENERATE, ImagesLogic.FEATURE_EDIT, ImagesLogic.PERM_GENERATE, ImagesLogic.PERM_EDIT)
                .joinToString { k -> "${me?.features?.get(k)}${me?.permissions?.get(k)}" }

        // The configuration follows the session: an admin switching images on or off reaches /me (instance.changed).
        useEffect(gates) { ImagesConfigStore.reload() }

        val config = cfg.config
        val generate = config?.let { ImagesLogic.availability(it.generation.enabled, it.generation.available) }
        val edit = config?.let { ImagesLogic.availability(it.edit.enabled, it.edit.available) }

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
                val summary =
                    config?.let {
                        ImagesLogic.engineSummary(
                            it.generation.engine,
                            it.generation.model,
                            it.generation.defaultSize,
                        )
                    }
                if (isAdmin && !summary.isNullOrEmpty() && (generate != Availability.Off || edit != Availability.Off)) {
                    div {
                        className = cx("images-engine")
                        asDynamic()["data-testid"] = "images-engine"
                        span {
                            className = cx("images-engine-text")
                            +summary
                        }
                        Link {
                            to = "/admin/settings"
                            className = cx("images-link")
                            +"Image settings"
                        }
                    }
                }
            }
            when {
                config == null && cfg.error != null -> {
                    LoadFailed {
                        message = "Couldn't load the image settings: ${cfg.error.text}"
                        onRetry = { ImagesConfigStore.reload() }
                    }
                }

                config == null -> {
                    Skeleton { lines = 4 }
                }

                generate == Availability.Off && edit == Availability.Off -> {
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

                generate != Availability.On && edit != Availability.On -> {
                    div {
                        asDynamic()["data-testid"] = "images-not-allowed"
                        EmptyState {
                            icon = IconName.Lock
                            title = "You can't create images"
                            body = "Your account doesn't have permission to create or edit images. Ask an admin if you need it."
                        }
                    }
                }

                else -> {
                    Workbench {
                        this.config = config
                        this.generate = generate ?: Availability.Off
                        this.edit = edit ?: Availability.Off
                    }
                    LatestImages {
                        canEdit = edit == Availability.On
                    }
                    YourImages {
                        canEdit = edit == Availability.On
                    }
                }
            }
        }
    }

private external interface WorkbenchProps : Props {
    var config: ImagesConfig
    var generate: Availability
    var edit: Availability
}

/** The create / edit tabs and their forms. */
private val Workbench =
    FC<WorkbenchProps>("ImagesWorkbench") { props ->
        val draft = useStore(ImagesDraftStore)
        val (busy, setBusy) = useState(false)
        val (errors, setErrors) = useState<Map<String, String>>(emptyMap())
        val (problem, setProblem) = useState<String?>(null)
        val (picking, setPicking) = useState(false)
        val fileRef = useRef<HTMLInputElement>(null)
        val config = props.config
        val isEdit = draft.tab == ImageMode.Edit
        val available = if (isEdit) props.edit else props.generate
        val f = if (isEdit) draft.edit else draft.create
        val source = draft.source

        fun change(transform: (ImageForm) -> ImageForm) {
            if (isEdit) ImagesDraftStore.editForm(transform) else ImagesDraftStore.createForm(transform)
        }

        fun submit() {
            if (busy || available != Availability.On) return
            val autoAllowed = if (isEdit) config.edit.autoSize else config.generation.autoSize
            val form =
                if (isEdit) {
                    f.copy(
                        sourceImageIds = listOfNotNull(source?.imageId),
                        sourceFileIds = listOfNotNull(source?.fileId),
                    )
                } else {
                    f
                }
            val errs = ImagesLogic.validate(form, autoAllowed, config.maxN).toMutableMap()
            if (isEdit && source?.uploading == true) errs["source"] = "Wait until the picture has uploaded."
            setErrors(errs)
            if (errs.isNotEmpty()) {
                setProblem(errs["source"] ?: "Check the highlighted fields.")
                return
            }
            setProblem(null)
            setBusy(true)
            AppScope.launch {
                try {
                    ImageJobs.start(ImagesLogic.request(form))
                    toast(
                        if (isEdit) {
                            "Changing the image…"
                        } else if (form.n >
                            1
                        ) {
                            "Creating ${form.n} images…"
                        } else {
                            "Creating the image…"
                        },
                        ToastKind.Info,
                    )
                } catch (e: ApiProblem) {
                    val fieldErrs =
                        e.errors.associate { it.field to it.message }.filterKeys {
                            it in
                                setOf("prompt", "size", "n", "negativePrompt")
                        }
                    setErrors(fieldErrs)
                    setProblem(ImagesLogic.errorText(e, isEdit))
                } finally {
                    setBusy(false)
                }
            }
        }

        val tabId = if (isEdit) "edit" else "create"
        Tabs {
            items = listOf(TabItem("create", "Create"), TabItem("edit", "Edit"))
            selected = tabId
            onSelect = { id ->
                setErrors(emptyMap())
                setProblem(null)
                ImagesDraftStore.update { it.copy(tab = if (id == "edit") ImageMode.Edit else ImageMode.Generate) }
            }
            ariaLabel = "Create or edit"
            idPrefix = "images"
            extraClass = "images-tabs"
        }
        div {
            id = atrium.core.ui.id("images-panel-$tabId")
            role = role("tabpanel")
            asDynamic()["aria-labelledby"] = "images-tab-$tabId"
            className = cx("images-panel")
            if (available != Availability.On) {
                div {
                    className = cx("ui-card", "images-form")
                    asDynamic()["data-testid"] = "images-unavailable"
                    Notice {
                        kind = NoticeKind.Info
                        +(
                            when {
                                isEdit && available == Availability.Off -> "You can't edit images: editing is switched off on this server."
                                isEdit -> "You can't edit images. Ask an admin if you need it."
                                available == Availability.Off -> "Creating new images is switched off on this server."
                                else -> "You can't create new images. Ask an admin if you need it."
                            }
                        )
                    }
                }
                return@div
            }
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
                if (isEdit) {
                    div {
                        className = cx("images-source", "images-source--error".takeIf { errors["source"] != null })
                        asDynamic()["data-testid"] = "images-source"
                        if (source != null) {
                            source.previewUrl?.let { url ->
                                img {
                                    className = cx("images-source-img")
                                    src = url
                                    alt = "The image to change"
                                }
                            }
                            div {
                                className = cx("images-source-text")
                                span {
                                    className = cx("images-source-name")
                                    +source.name
                                }
                                span {
                                    className = cx("images-hint")
                                    role = role("status")
                                    +(
                                        when {
                                            source.uploading -> "Uploading… ${((source.progress ?: 0.0) * 100).toInt()} %"
                                            source.imageId != null -> "One of your images"
                                            else -> "Uploaded picture"
                                        }
                                    )
                                }
                            }
                            IconButton {
                                icon = IconName.Close
                                label = "Remove the chosen image"
                                size = ButtonSize.Sm
                                testId = "images-source-clear"
                                onClick = { ImagesDraftStore.clearSource() }
                            }
                        } else {
                            div {
                                className = cx("images-source-empty")
                                Button {
                                    variant = ButtonVariant.Secondary
                                    icon = IconName.Upload
                                    testId = "images-source-pick"
                                    onClick = { fileRef.current?.click() }
                                    +"Upload a picture"
                                }
                                Button {
                                    variant = ButtonVariant.Secondary
                                    icon = IconName.Image
                                    testId = "images-source-gallery"
                                    onClick = { setPicking(true) }
                                    +"Choose from your images"
                                }
                            }
                        }
                        input {
                            ref = fileRef
                            type = "file".unsafeCast<InputType>()
                            accept = ImagesLogic.SOURCE_TYPES.joinToString(",")
                            asDynamic().hidden = true
                            tabIndex = -1
                            ariaHidden = true
                            asDynamic()["data-testid"] = "images-file-input"
                            onChange = { e ->
                                val el = e.target.asDynamic()
                                val file = el.files?.item(0)
                                el.value = ""
                                if (file != null) {
                                    val why =
                                        ImagesLogic.sourceFileError(
                                            file.type as String,
                                            (file.size as Number).toDouble(),
                                            config.maxSourceBytes.toLong(),
                                        )
                                    if (why != null) {
                                        setErrors(mapOf("source" to why))
                                        setProblem(why)
                                    } else {
                                        setErrors(errors - "source")
                                        setProblem(null)
                                        ImagesDraftStore.uploadSource(file.unsafeCast<web.blob.Blob>())
                                    }
                                }
                            }
                        }
                    }
                }
                TextArea {
                    label = if (isEdit) "What should change?" else "Describe the image"
                    value = f.prompt
                    onChange = { v -> change { it.copy(prompt = v) } }
                    placeholder =
                        if (isEdit) "Make the sky stormy and add a small boat" else "A lighthouse on a cliff at dusk, painted in oils"
                    rows = 3
                    error = errors["prompt"]
                    inputId = if (isEdit) "images-edit-prompt" else "images-prompt"
                }
                val sizes =
                    ImagesLogic.sizeChoices(
                        if (isEdit) config.edit.defaultSize else config.generation.defaultSize,
                        if (isEdit) config.edit.autoSize else config.generation.autoSize,
                        isEdit,
                    )
                div {
                    className = cx("images-form-row")
                    SelectField {
                        label = "Size"
                        value = f.size
                        options = sizes.map { SelectOption(it.value, it.label) }
                        onChange = { v -> change { it.copy(size = v) } }
                        error = errors["size"].takeIf { f.size != ImagesLogic.CUSTOM }
                        inputId = if (isEdit) "images-edit-size" else "images-size"
                    }
                    SelectField {
                        label = "How many"
                        value = f.n.toString()
                        options = (1..config.maxN).map { SelectOption(it.toString(), if (it == 1) "1 image" else "$it images") }
                        onChange = { v -> change { it.copy(n = v.toIntOrNull() ?: 1) } }
                        error = errors["n"]
                        inputId = if (isEdit) "images-edit-count" else "images-count"
                    }
                    if (f.size == ImagesLogic.CUSTOM) {
                        TextField {
                            label = "Custom size"
                            value = f.customSize
                            onChange = { v -> change { it.copy(customSize = v) } }
                            placeholder = "1280x720"
                            hint = "Width x height in pixels, 64 to 4096 each."
                            error = errors["size"]
                            inputId = if (isEdit) "images-edit-custom-size" else "images-custom-size"
                        }
                    }
                    if (!isEdit) {
                        div {
                            className = cx("images-form-wide")
                            TextField {
                                label = "Leave out"
                                value = f.negativePrompt
                                onChange = { v -> change { it.copy(negativePrompt = v) } }
                                placeholder = "text, blur"
                                hint = "Optional. Only some image services use it."
                                error = errors["negativePrompt"]
                                inputId = "images-negative"
                            }
                        }
                    }
                }
                problem?.let { msg ->
                    div {
                        asDynamic()["data-testid"] = "images-form-error"
                        Notice {
                            kind = NoticeKind.Error
                            +msg
                        }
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
                        icon = if (isEdit) IconName.Pencil else IconName.Spark
                        testId = "images-submit"
                        +(if (isEdit) "Apply changes" else "Create")
                    }
                }
            }
        }
        GalleryPicker {
            open = picking
            onClose = { setPicking(false) }
            onPick = { image ->
                setPicking(false)
                setErrors(errors - "source")
                setProblem(null)
                ImagesDraftStore.startEdit(image)
            }
        }
    }

private external interface GalleryPickerProps : Props {
    var open: Boolean
    var onClose: () -> Unit
    var onPick: (Image) -> Unit
}

/** "Choose from your images": the gallery as buttons. */
private val GalleryPicker =
    FC<GalleryPickerProps>("ImagesGalleryPicker") { props ->
        val gallery = useStore(ImagesGallery)
        Modal {
            open = props.open
            title = "Choose one of your images"
            wide = true
            testId = "images-picker"
            onClose = props.onClose
            when {
                !gallery.loaded -> {
                    Skeleton { lines = 3 }
                }

                gallery.items.isEmpty() -> {
                    EmptyState {
                        icon = IconName.Image
                        title = "No images yet"
                        body = "Create one first, or upload a picture."
                    }
                }

                else -> {
                    ul {
                        className = cx("images-picker")
                        ariaLabel = "Your images"
                        for (image in gallery.items) {
                            li {
                                key = react.Key(image.id)
                                button {
                                    type = "button".unsafeCast<ButtonType>()
                                    className = cx("images-picker-item")
                                    ariaLabel = "Change: ${image.prompt}"
                                    asDynamic()["data-testid"] = "images-picker-item"
                                    onClick = { props.onPick(image) }
                                    img {
                                        src = image.contentUrl
                                        alt = image.prompt
                                        asDynamic().loading = "lazy"
                                    }
                                }
                            }
                        }
                    }
                    if (gallery.hasMore) {
                        Button {
                            variant = ButtonVariant.Secondary
                            size = ButtonSize.Sm
                            loading = gallery.loading
                            onClick = { ImagesGallery.loadMore() }
                            +"Show more"
                        }
                    }
                }
            }
        }
    }

private external interface SectionProps : Props {
    /** Editing is available (tiles get an Edit button). */
    var canEdit: Boolean
}

private fun statusLabel(job: ImageJob): Pair<String, TagTone?> =
    when (job.status) {
        JobStatus.Queued -> "Waiting" to TagTone.Muted
        JobStatus.Running -> (if (job.mode == ImageMode.Edit) "Changing…" else "Creating…") to null
        JobStatus.Succeeded -> "Done" to TagTone.Ok
        JobStatus.Failed -> "Failed" to TagTone.Danger
        JobStatus.Cancelled -> "Cancelled" to TagTone.Muted
        else -> job.status.value to TagTone.Muted
    }

private fun startEdit(image: Image) {
    ImagesDraftStore.startEdit(image)
    browser.scrollTo(0, 0)
}

/** "Latest images": the jobs started here, newest first, live. */
private val LatestImages =
    FC<SectionProps>("ImagesLatest") { props ->
        val jobs = useStore(ImageJobs)
        val (viewing, setViewing) = useState<Int?>(null)
        val (cancelling, setCancelling) = useState<String?>(null)
        if (jobs.isEmpty()) return@FC
        val shown = jobs.filter { it.status == JobStatus.Succeeded }.flatMap { j -> j.images.map { ShownImage.of(it) } }
        val working = ImagesLogic.unfinished(jobs).sumOf { it.request.n }
        section {
            className = cx("images-section")
            ariaLabel = "Latest images"
            asDynamic()["data-testid"] = "images-latest"
            h2 {
                className = cx("ui-section-label", "images-section-label")
                +"Latest images"
                if (working > 0) Spinner { small = true }
            }
            span {
                className = cx("sr-only")
                role = role("status")
                if (working > 0) +(if (working > 1) "Working on $working images…" else "Working on the image…")
            }
            ul {
                className = cx("images-jobs")
                for (job in jobs) {
                    val (label, tone) = statusLabel(job)
                    val finished = ImagesLogic.isFinished(job.status)
                    li {
                        key = react.Key(job.id)
                        className = cx("images-job")
                        asDynamic()["data-testid"] = "images-job"
                        asDynamic()["data-status"] = job.status.value
                        div {
                            className = cx("images-job-head")
                            Tag {
                                this.tone = tone
                                +label
                            }
                            if (job.mode == ImageMode.Edit) {
                                Tag {
                                    this.tone = TagTone.Muted
                                    icon = IconName.Pencil
                                    +"Edit"
                                }
                            }
                            span {
                                className = cx("images-job-prompt")
                                title = job.request.prompt
                                +job.request.prompt
                            }
                            if (!finished) {
                                Button {
                                    variant = ButtonVariant.Ghost
                                    size = ButtonSize.Sm
                                    icon = IconName.Stop
                                    loading = cancelling == job.id
                                    testId = "images-job-cancel"
                                    ariaLabel = "Cancel: ${job.request.prompt}"
                                    onClick = {
                                        setCancelling(job.id)
                                        AppScope.launch {
                                            try {
                                                ImageJobs.cancel(job.id)
                                            } finally {
                                                setCancelling(null)
                                            }
                                        }
                                    }
                                    +"Cancel"
                                }
                            }
                        }
                        when (job.status) {
                            JobStatus.Succeeded -> {
                                if (job.images.isEmpty()) {
                                    p {
                                        className = cx("images-hint")
                                        +"These images were deleted."
                                    }
                                } else {
                                    ul {
                                        className = cx("images-gallery")
                                        ariaLabel = "Images of this job"
                                        for (image in job.images) {
                                            val at = shown.indexOfFirst { it.image?.id == image.id }
                                            li {
                                                key = react.Key(image.id)
                                                className = cx("images-gallery-item")
                                                ImageTile {
                                                    item = shown[at]
                                                    hidePrompt = true
                                                    index = at
                                                    onOpen = { setViewing(at) }
                                                    onEdit = if (props.canEdit) ({ startEdit(image) }) else null
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            JobStatus.Failed -> {
                                div {
                                    asDynamic()["data-testid"] = "images-job-error"
                                    Notice {
                                        kind = NoticeKind.Error
                                        +ImagesLogic.jobErrorText(job.error)
                                    }
                                }
                            }

                            JobStatus.Cancelled -> {
                                p {
                                    className = cx("images-hint")
                                    +"Cancelled. Nothing was kept."
                                }
                            }

                            else -> {
                                ul {
                                    className = cx("images-gallery")
                                    ariaLabel = if (job.status == JobStatus.Queued) "Waiting to start" else "Working"
                                    for (i in 0 until job.request.n.coerceAtLeast(1)) {
                                        li {
                                            key = react.Key("pending-$i")
                                            className = cx("images-gallery-item")
                                            div {
                                                className = cx("images-tile", "images-tile--pending")
                                                Skeleton { height = 160 }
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
        ImageViewer {
            items = shown
            index = viewing
            onIndex = { setViewing(it) }
            onClose = { setViewing(null) }
            onEdit =
                if (props.canEdit) {
                    { item ->
                        setViewing(null)
                        item.image?.let { startEdit(it) }
                    }
                } else {
                    null
                }
        }
    }

/** Drop a deleted image from the gallery and the jobs shown. */
private fun forget(imageId: String) {
    ImagesGallery.edit { list -> list.filterNot { it.id == imageId } }
    ImageJobs.dropImage(imageId)
}

/** "Your images": every image of mine, newest first, a page at a time, with edit and delete. */
private val YourImages =
    FC<SectionProps>("ImagesYours") { props ->
        val gallery = useStore(ImagesGallery)
        val (viewing, setViewing) = useState<Int?>(null)
        val (deleting, setDeleting) = useState<Image?>(null)
        val (busy, setBusy) = useState(false)

        useEffect(Unit) { ImagesGallery.reload() }

        val shown = gallery.items.map { ShownImage.of(it) }
        section {
            className = cx("images-section")
            ariaLabel = "Your images"
            asDynamic()["data-testid"] = "images-yours"
            h2 {
                className = cx("ui-section-label", "images-section-label")
                +"Your images"
                if (gallery.items.isNotEmpty()) {
                    span {
                        className = cx("count")
                        +gallery.items.size.toString()
                        if (gallery.hasMore) +"+"
                    }
                }
            }
            when {
                gallery.error != null && gallery.items.isEmpty() -> {
                    LoadFailed {
                        message = "Couldn't load your images: ${gallery.error.text}"
                        onRetry = { ImagesGallery.reload() }
                    }
                }

                !gallery.loaded -> {
                    Skeleton { lines = 3 }
                }

                gallery.items.isEmpty() -> {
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
                        for ((i, image) in gallery.items.withIndex()) {
                            li {
                                key = react.Key(image.id)
                                className = cx("images-gallery-item")
                                ImageTile {
                                    item = shown[i]
                                    index = i
                                    onOpen = { setViewing(i) }
                                    onEdit = if (props.canEdit) ({ startEdit(image) }) else null
                                    onDelete = { setDeleting(image) }
                                }
                            }
                        }
                    }
                    if (gallery.hasMore) {
                        Button {
                            variant = ButtonVariant.Secondary
                            size = ButtonSize.Sm
                            loading = gallery.loading
                            testId = "images-more"
                            onClick = { ImagesGallery.loadMore() }
                            +"Show more"
                        }
                    }
                }
            }
        }
        ImageViewer {
            items = shown
            index = viewing
            onIndex = { setViewing(it) }
            onClose = { setViewing(null) }
            onEdit =
                if (props.canEdit) {
                    { item ->
                        setViewing(null)
                        item.image?.let { startEdit(it) }
                    }
                } else {
                    null
                }
        }
        ConfirmDialog {
            open = deleting != null
            title = "Delete this image?"
            message = "It's deleted for good, and chats that showed it will show a placeholder instead."
            confirmLabel = "Delete"
            danger = true
            this.busy = busy
            onCancel = { setDeleting(null) }
            onConfirm = {
                val target = deleting
                if (target != null && !busy) {
                    setBusy(true)
                    AppScope.launch {
                        try {
                            Server.images.deleteImage(target.id)
                            forget(target.id)
                            toast("Image deleted", ToastKind.Ok)
                        } catch (e: ApiProblem) {
                            if (e.isNotFound) forget(target.id) else toast("Couldn't delete the image: ${e.text}", ToastKind.Error)
                        } finally {
                            setBusy(false)
                            setDeleting(null)
                        }
                    }
                }
            }
        }
    }
