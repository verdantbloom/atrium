# Atrium user guide

A short tour of what you can do. Labels in quotes are the ones on screen. **Mod** means Ctrl, or ⌘ on a Mac.

## Getting in

- Sign in at `/auth` with your email and password, or with **LDAP** or a **"Continue with …"** button when your admin
  set those up. If sign-up is open, use the sign-up link (`/auth?mode=signup`).
- On a brand-new server the first screen is **"Set up Atrium"**: the account you create there is the administrator.
- New accounts may need an admin's approval: you then see **"Waiting for approval"**. It checks every 15 seconds,
  or press "Check now".
- Signing out in one tab signs you out in all of them.

## The screen

- **Sidebar** (left; a drawer on phones, toggle with **Mod+Shift+S**). The **Chats** tab has "New chat", "Notes",
  "Images", the chat search, **Pinned**, **Projects**, your chats by day, and "Archived". The **Workspace** tab has
  Models, Knowledge, Prompts, Tools and Skills. Your account menu (bottom) opens Settings, Admin (admins),
  Keyboard shortcuts, Licences and Sign out.
- **Status bar** (bottom): "Connected", "Connecting…" or "Offline", and the Atrium and server versions.
- **Search** (**Mod+K**): recent chats when empty, then chats, commands and pages as you type.
- **Command palette** (**Mod+/**): every action and page ("Go to …", "Settings: …"), arrow keys and Enter.

## Chatting

- Start with "New chat" (**Mod+Shift+O**), pick a model in the top bar, type, and press **Enter** (Shift+Enter for a
  new line; on touch screens use the send button). You can turn "Send with Enter" off in Settings › General; then
  **Mod+Enter** sends.
- While a reply streams, **Stop** keeps what has arrived. Under the last answer, **Suggestions** offer follow-ups.
  Chats get a title and tags automatically.
- On a message: **Copy**, **Edit** (your messages: sending the edit makes a new version, the old one stays), **Regenerate**
  (another answer to the same question), **Delete**, and on replies **Read aloud**. Browse versions with **‹ 1/2 ›**.
- **Model picker**: search models, "Recent", "Set as default", and "Compare models" to ask several at once (when
  allowed).
- **Temporary chat**: the "Temporary chat" switch (or the "New temporary chat" command) starts a chat that isn't saved
  or listed anywhere.
- **Composer extras**, shown when the server, your permissions and the model allow them:
  - **"Attach files"**, paste, or drop files anywhere on the chat.
  - **`/`** at the start of a line inserts one of your prompts; **`#`** (or "Use knowledge") attaches a knowledge
    collection or a file.
  - **"Search the web"**, **"Run code"**, **"Tools"**, **"Create image"**, **"Attach a note"**.
  - **"Dictate"**: speak, then "Done, transcribe" (Escape cancels).
- **Answers** render Markdown, tables, code (with "Copy" and "Download"), and maths (`$…$`, `$$…$$`, `\(…\)`,
  `\[…\]`). When an answer used files, knowledge or the web, numbered citations and an "N sources" button open the
  sources panel. Reasoning models show "Thinking…", then "Thought for N seconds".
- **Images from other websites** in an answer aren't loaded until you press **"Show image from <host>"**, so a reply
  can't send your conversation to a server just by naming an image.
- **Long chats** load the latest messages first; "Show earlier messages" loads more.

## Organising chats

- **Search** ("Search chats…") looks in titles and message text; Escape clears it.
- **Pin** a chat with Shift-click (or its menu). **Rename** with F2, **Delete** with the Delete key.
- **Projects** group chats: create, nest, rename, delete; drag chats in, or use "Move to project…".
- **Archive** hides a chat from the list; `/archived` lists, restores and deletes archived chats.
- **Share** ("Share chat" in the top bar): "Create link", then choose who can open it ("Only people you add",
  "Everyone signed in" or "Anyone with the link"). "Update link" refreshes the snapshot at the same address. Readers
  see a read-only copy and can "Continue this chat" in their own account. Settings › Shared links lists all your links.

## Notes

`/notes` lists your notes and the ones shared with you (filters "All", "Mine", "Shared with me"). The editor saves
as you type, shows the cursors and names of people editing with you, and keeps your changes while offline ("Offline:
changes are kept here until you reconnect"). Share a note with people or groups ("Can read" / "Can edit"), download
it as Markdown, or use it in a chat ("Use in chat", or "Attach a note" in the composer).

## Knowledge

Workspace › Knowledge holds document collections the models can search. Create one (private or for everyone), then
"Add files", "Upload a folder…" or drop files; each file is read and indexed ("Reading the text…"). "Sync with a
folder" uploads only new and changed files. Folders inside a collection organise files. "Chat with it" starts a chat
that uses the collection; in any chat, `#` attaches it.

## Workspace

- **Models**: your own assistants on top of a base model: name, picture, system prompt, suggested prompts, knowledge,
  tools, capabilities, default features and parameters. Choose who can use or edit each one. "Chat with it", Clone,
  hide from the model picker, Import and Export.
- **Prompts**: reusable texts with a `/command` for the composer; variables such as `{{USER_NAME}}` and
  `{{CLIPBOARD}}` are filled in when you insert one. Prompts keep versions ("Make live" restores an older one).
- **Skills**: instructions (Markdown) that models can load.
- **Tools**: the OpenAPI and MCP tool servers available to you (admins add them and "Check connection").

## Images

"Create image" in the composer, or the `/images` page: describe the picture, choose the size and how many (1–4), or
choose a picture and describe a change to edit it. "Your images" keeps them; the viewer (← and → to move) can open,
copy, edit and download each one.

## Settings

Open from the account menu (a dialog; a full page on phones):

| Tab | What's there |
|---|---|
| Account | Profile picture, name, password, your API key (create, show, copy, replace, delete) |
| General | Default model, "Send with Enter", notification sound, language |
| System prompt | A system prompt for all your chats |
| Personalisation | "Use memories in chats"; add, edit, search and delete memories |
| Voice | Voice, speed, "Play a sample", "Send after dictation" |
| Chats | Export (a JSON file) and import chats, archive all, delete all |
| Shared links | Every link you shared: copy, delete, delete all |
| About | Versions and licences |

## Keyboard

| Keys | Does |
|---|---|
| Mod+K | Search chats, commands and pages |
| Mod+/ | Command palette |
| Mod+Shift+O | New chat |
| Mod+Shift+S | Show or hide the sidebar |
| Enter / Shift+Enter | Send / new line (composer) |
| Mod+Enter | Send; save an edited message, a memory or an image prompt |
| ↑ ↓, Enter or Tab, Escape | Move, pick, close in the `/` and `#` lists and in menus |
| F2, Delete, Shift-click | Rename, delete, pin the focused chat in the sidebar |
| Escape | Close a dialog, menu or the phone drawer; cancel an edit or a recording |

Shortcuts with Mod or Alt also work while you're typing. "Keyboard shortcuts" in the account menu lists them all.

## When something goes wrong

- **"Can't reach the server"** at start-up: the server is down or unreachable; "Try again" once it's back.
- **"Offline"** in the status bar: the live connection dropped. Replies still stream over HTTP ("Live connection is
  down: streaming this reply over HTTP."), and notes keep your edits until it reconnects.
- **"Chat unavailable"**: the chat doesn't exist or you can't open it; "Start a new chat".

The `/licences` page lists the open-source components Atrium is built with.
