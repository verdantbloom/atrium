package atrium.features.channels

import atrium.core.i18n.t
import atrium.core.nav.Nav
import atrium.core.server.AccessControl
import atrium.core.server.ApiProblem
import atrium.core.server.ChannelCreate
import atrium.core.server.EveryoneAccess
import atrium.core.server.Server
import atrium.core.session.Auth
import atrium.core.state.AppScope
import atrium.core.ui.Button
import atrium.core.ui.ButtonVariant
import atrium.core.ui.Modal
import atrium.core.ui.SelectField
import atrium.core.ui.SelectOption
import atrium.core.ui.TextArea
import atrium.core.ui.TextField
import atrium.core.ui.cx
import atrium.core.ui.toastError
import kotlinx.coroutines.launch
import react.FC
import react.Fragment
import react.Props
import react.create
import react.dom.html.ReactHTML.div
import react.useEffect
import react.useState

external interface CreateChannelDialogProps : Props {
    var open: Boolean
    var onClose: () -> Unit
}

/**
 * "New channel" (needs `workspace.channels`): a name the server normalises (rule 1, previewed as `#name`), a
 * description, and who can join: only people the owner adds (private, the default) or everyone signed in (with
 * `sharing.channels_public`). Opens the new channel.
 */
val CreateChannelDialog =
    FC<CreateChannelDialogProps>("ChannelsCreateDialog") { props ->
        val (name, setName) = useState("")
        val (description, setDescription) = useState("")
        val (everyone, setEveryone) = useState(EveryoneAccess.None.value)
        val (nameError, setNameError) = useState<String?>(null)
        val (descriptionError, setDescriptionError) = useState<String?>(null)
        val (touched, setTouched) = useState(false)
        val (saving, setSaving) = useState(false)
        val allowPublic = Auth.can("sharing.channels_public")

        useEffect(props.open) {
            if (!props.open) return@useEffect
            setName("")
            setDescription("")
            setEveryone(EveryoneAccess.None.value)
            setNameError(null)
            setDescriptionError(null)
            setTouched(false)
        }

        val problem = ChannelsLogic.nameProblem(name)
        val normalized = ChannelsLogic.normalizeName(name)

        fun create() {
            setTouched(true)
            if (problem != null) {
                setNameError(problem)
                return
            }
            setSaving(true)
            AppScope.launch {
                try {
                    val channel =
                        Server.channels.createChannel(
                            ChannelCreate(
                                name = name.trim(),
                                description = description.ifBlank { null },
                                access = AccessControl(EveryoneAccess(everyone), emptyList()),
                            ),
                        )
                    ChannelDirectory.upsert(channel)
                    props.onClose()
                    Nav.go("/channels/${channel.id}")
                } catch (e: ApiProblem) {
                    when {
                        e.code == "channels.name_taken" -> {
                            setNameError(t("channels.name-taken", "Another channel is already called #{name}.", "name" to normalized))
                        }

                        e.code == ApiProblem.VALIDATION_FAILED -> {
                            setNameError(e.fieldError("name")?.message)
                            setDescriptionError(e.fieldError("description")?.message)
                            if (e.fieldError("name") == null && e.fieldError("description") == null) toastError(e)
                        }

                        else -> {
                            toastError(e)
                        }
                    }
                } finally {
                    setSaving(false)
                }
            }
        }

        Modal {
            open = props.open
            title = t("channels.new", "New channel")
            onClose = props.onClose
            testId = "channels-create-dialog"
            footer =
                Fragment.create {
                    Button {
                        variant = ButtonVariant.Ghost
                        onClick = props.onClose
                        +t("channels.cancel", "Cancel")
                    }
                    Button {
                        variant = ButtonVariant.Primary
                        loading = saving
                        testId = "channels-create-submit"
                        onClick = ::create
                        +t("channels.create", "Create channel")
                    }
                }
            div {
                className = cx("channels-form")
                TextField {
                    label = t("channels.name", "Name")
                    value = name
                    onChange = {
                        setName(it)
                        setNameError(null)
                    }
                    placeholder = "release-team"
                    inputId = "channels-create-name"
                    autoFocus = true
                    required = true
                    error = nameError ?: problem?.takeIf { touched || name.isNotBlank() }
                    hint =
                        if (problem == null &&
                            normalized.isNotEmpty()
                        ) {
                            t("channels.name-preview", "It will be #{name}", "name" to normalized)
                        } else {
                            null
                        }
                }
                TextArea {
                    label = t("channels.description", "Description")
                    value = description
                    onChange = {
                        setDescription(it)
                        setDescriptionError(null)
                    }
                    rows = 3
                    placeholder = t("channels.description-ph", "What is this channel about? (optional)")
                    inputId = "channels-create-description"
                    error =
                        descriptionError
                            ?: if (description.length > 1000) t("channels.description-long", "Use at most 1,000 characters.") else null
                }
                SelectField {
                    label = t("channels.who", "Who can join")
                    value = everyone
                    inputId = "channels-create-access"
                    options =
                        listOfNotNull(
                            SelectOption(EveryoneAccess.None.value, t("channels.private", "Only people I add (private)")),
                            SelectOption(
                                EveryoneAccess.Read.value,
                                t("channels.public", "Everyone signed in can read and post"),
                            ).takeIf { allowPublic },
                        )
                    disabled = !allowPublic
                    hint =
                        if (allowPublic) {
                            t("channels.who-hint", "You can add people and groups in the channel's settings.")
                        } else {
                            t("channels.who-private", "Add people and groups in the channel's settings once it exists.")
                        }
                    onChange = { setEveryone(it) }
                }
            }
        }
    }
