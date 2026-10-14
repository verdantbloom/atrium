package atrium.features.skills

import atrium.app.RouteProps
import atrium.core.nav.Link
import atrium.core.nav.Nav
import atrium.core.server.ApiProblem
import atrium.core.server.Pager
import atrium.core.server.Server
import atrium.core.server.SkillSummary
import atrium.core.server.SkillUpdate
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
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.Skeleton
import atrium.core.ui.Tag
import atrium.core.ui.TagTone
import atrium.core.ui.TextField
import atrium.core.ui.ToastKind
import atrium.core.ui.Toggle
import atrium.core.ui.cx
import atrium.core.ui.role
import atrium.core.ui.toast
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import react.FC
import react.dom.html.ReactHTML.div
import react.dom.html.ReactHTML.h1
import react.dom.html.ReactHTML.li
import react.dom.html.ReactHTML.p
import react.dom.html.ReactHTML.span
import react.dom.html.ReactHTML.ul
import react.useEffect
import react.useMemo
import react.useState

private val SHOW = listOf(SelectOption("all", "All skills"), SelectOption("on", "Turned on"), SelectOption("off", "Turned off"))
private val OWNERS = listOf(SelectOption("all", "Anyone's"), SelectOption("mine", "Mine"), SelectOption("shared", "Shared with me"))

/** Workspace › Skills: search, filter, turn on and off, delete, import, and a way to each skill. */
val SkillsListPage =
    FC<RouteProps>("SkillsListPage") {
        val me = useStore(Auth).me
        val (typed, setTyped) = useState("")
        val (query, setQuery) = useState("")
        val (show, setShow) = useState("all")
        val (owner, setOwner) = useState("all")
        val (deleting, setDeleting) = useState<SkillSummary?>(null)
        val (busy, setBusy) = useState(false)
        val canCreate = me?.permissions?.get(SkillsLogic.PERM_SKILLS) == true
        val canImport = canCreate && me.permissions[SkillsLogic.PERM_IMPORT] == true

        // `q` needs 2–200 characters: shorter input doesn't search.
        useEffect(typed) {
            val t = typed.trim()
            if (t.length == 1) return@useEffect
            if (t.isNotEmpty()) delay(250)
            setQuery(t)
        }
        val pager =
            useMemo(query, show, owner) {
                Pager<SkillSummary>({ cursor ->
                    Server.skills.listSkills(
                        cursor = cursor,
                        limit = 50,
                        q = query.ifEmpty { null },
                        ownership = owner.takeIf { it != "all" },
                        enabled = if (show == "all") null else show == "on",
                    )
                }, key = { it.id })
            }
        val st = useStore(pager)
        useEffect(pager) { pager.reload() }

        fun replace(updated: SkillSummary) = pager.edit { list -> list.map { if (it.id == updated.id) updated else it } }

        fun toggle(s: SkillSummary) {
            val next = !s.enabled
            replace(s.copy(enabled = next))
            AppScope.launch {
                try {
                    val saved = Server.skills.updateSkill(s.id, SkillUpdate(enabled = next), ifMatch = s.version)
                    replace(s.copy(enabled = saved.enabled, version = saved.version, updatedAt = saved.updatedAt))
                    toast(if (next) "${s.name} is on" else "${s.name} is off", ToastKind.Ok)
                } catch (e: ApiProblem) {
                    replace(s)
                    toast(SkillsLogic.saveErrorText(e), ToastKind.Error)
                    if (e.code == ApiProblem.VERSION_MISMATCH) pager.reload()
                }
            }
        }

        val filtered = query.isNotEmpty() || show != "all" || owner != "all"

        div {
            className = cx("ui-page", "skills-page")
            asDynamic()["data-testid"] = "skills-page"
            div {
                className = cx("ui-page-head", "skills-head")
                div {
                    className = cx("skills-heading")
                    h1 {
                        className = cx("ui-page-title")
                        +"Skills"
                    }
                    p {
                        className = cx("ui-page-sub")
                        +"Instructions a model can load when a chat needs them."
                    }
                }
                div {
                    className = cx("skills-actions")
                    if (canImport) {
                        Button {
                            variant = ButtonVariant.Secondary
                            icon = IconName.Upload
                            testId = "skills-import-open"
                            onClick = { SkillsImport.open() }
                            +"Import"
                        }
                    }
                    if (canCreate) {
                        Button {
                            variant = ButtonVariant.Primary
                            icon = IconName.Plus
                            testId = "skills-new"
                            onClick = { Nav.go("/workspace/skills/new") }
                            +"New skill"
                        }
                    }
                }
            }
            div {
                className = cx("skills-toolbar")
                div {
                    className = cx("skills-search")
                    TextField {
                        label = "Search skills"
                        hideLabel = true
                        type = "search"
                        value = typed
                        placeholder = "Search name, id or description"
                        inputId = "skills-search"
                        hint = if (typed.trim().length == 1) "Type at least 2 characters." else null
                        onChange = { setTyped(it) }
                    }
                }
                div {
                    className = cx("skills-filter")
                    SelectField {
                        label = "Show"
                        hideLabel = true
                        value = show
                        options = SHOW
                        inputId = "skills-show"
                        onChange = { setShow(it) }
                    }
                }
                div {
                    className = cx("skills-filter")
                    SelectField {
                        label = "Owner"
                        hideLabel = true
                        value = owner
                        options = OWNERS
                        inputId = "skills-owner"
                        onChange = { setOwner(it) }
                    }
                }
            }
            when {
                st.error != null && st.items.isEmpty() -> {
                    LoadFailed {
                        message = "Couldn't load skills: ${st.error.text}"
                        onRetry = { pager.reload() }
                    }
                }

                !st.loaded -> {
                    Skeleton { lines = 5 }
                }

                st.items.isEmpty() -> {
                    EmptyState {
                        icon = IconName.Spark
                        title = if (filtered) "No skills match" else "No skills yet"
                        body =
                            when {
                                filtered -> "Try other words or clear the filters."
                                canCreate -> "Write down how to do something once and models can follow it. Or import a skill folder."
                                else -> "Skills others share with you show up here. Creating skills needs an admin's permission."
                            }
                    }
                }

                else -> {
                    p {
                        className = cx("skills-count")
                        role = role("status")
                        +(if (st.items.size == 1) "1 skill" else "${st.items.size}${if (st.hasMore) "+" else ""} skills")
                    }
                    ul {
                        className = cx("skills-list")
                        ariaLabel = "Skills"
                        for (skill in st.items) {
                            val writable = SkillsLogic.canWrite(skill.myAccess)
                            li {
                                key = react.Key(skill.id)
                                className = cx("skills-row", "skills-row--off".takeIf { !skill.enabled })
                                asDynamic()["data-testid"] = "skills-row"
                                asDynamic()["data-slug"] = skill.slug
                                div {
                                    className = cx("skills-row-main")
                                    Link {
                                        to = "/workspace/skills/${skill.id}"
                                        className = cx("skills-row-title")
                                        span {
                                            className = cx("skills-row-name")
                                            +skill.name
                                        }
                                        span {
                                            className = cx("skills-slug")
                                            +skill.slug
                                        }
                                    }
                                    p {
                                        className = cx("skills-row-description")
                                        +skill.description
                                    }
                                    div {
                                        className = cx("skills-row-meta")
                                        if (!skill.enabled) {
                                            Tag {
                                                tone = TagTone.Warn
                                                +"Off"
                                            }
                                        }
                                        for (t in skill.tags) {
                                            Tag {
                                                key = react.Key(t)
                                                tone = TagTone.Muted
                                                +"#$t"
                                            }
                                        }
                                        span {
                                            +listOfNotNull(
                                                if (skill.owner.id == me?.id) "yours" else "by ${skill.owner.name}",
                                                if (skill.fileCount == 1) "1 file" else "${skill.fileCount} files",
                                                SkillsLogic.accessSummary(skill.access),
                                                "updated ${ageOf(skill.updatedAt)}",
                                            ).joinToString(" · ")
                                        }
                                    }
                                }
                                div {
                                    className = cx("skills-row-actions")
                                    if (writable) {
                                        Toggle {
                                            label = "${skill.name} turned on"
                                            hideLabel = true
                                            checked = skill.enabled
                                            onChange = { toggle(skill) }
                                        }
                                    }
                                    IconButton {
                                        icon = IconName.Eye
                                        label = "Open ${skill.name}"
                                        onClick = { Nav.go("/workspace/skills/${skill.id}") }
                                    }
                                    if (SkillsLogic.isOwner(skill.myAccess)) {
                                        IconButton {
                                            icon = IconName.Trash
                                            label = "Delete ${skill.name}"
                                            testId = "skills-row-delete"
                                            onClick = { setDeleting(skill) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    if (st.hasMore) {
                        div {
                            className = cx("skills-actions")
                            Button {
                                variant = ButtonVariant.Secondary
                                size = ButtonSize.Sm
                                loading = st.loading
                                testId = "skills-more"
                                onClick = { pager.loadMore() }
                                +"Show more"
                            }
                        }
                    }
                }
            }
        }

        SkillImportDialog {}
        ConfirmDialog {
            open = deleting != null
            title = "Delete skill?"
            message =
                "\"${deleting?.name}\" and its files will be deleted for everyone it's shared with. Models that use it go on without it."
            confirmLabel = "Delete"
            danger = true
            this.busy = busy
            onCancel = { setDeleting(null) }
            onConfirm = {
                val s = deleting
                if (s != null && !busy) {
                    setBusy(true)
                    AppScope.launch {
                        try {
                            Server.skills.deleteSkill(s.id)
                            pager.edit { list -> list.filterNot { it.id == s.id } }
                            toast("Skill deleted", ToastKind.Ok)
                        } catch (e: ApiProblem) {
                            toast(SkillsLogic.saveErrorText(e), ToastKind.Error)
                        } finally {
                            setBusy(false)
                            setDeleting(null)
                        }
                    }
                }
            }
        }
    }
