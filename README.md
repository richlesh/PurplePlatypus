![](app/src/main/resources/app_icon_256.png)

# PurplePlatypus

A lightweight desktop Markdown editor built with Java Swing, featuring a live preview pane that renders your Markdown as you type and an AI writing assistant powered by LLM APIs.

## Features

- **Split-pane editor** — Write Markdown on the left, see the rendered HTML preview on the right, with synchronized scrolling so the preview stays aligned with your position in the editor
- **Live preview** — The preview updates in real time as you type, with no manual refresh needed
- **AI writing assistant** — Built-in chat panel powered by LLM APIs to help draft, edit, and improve your markdown content
- **AI agent tools** — The AI can search the web (Brave Search or Tavily), fetch web pages, read and write files, and run shell commands in a working folder you control, asking you before every write and command
- **Improve Writing (AI)** — One-click command (Edit menu, ⌘/Ctrl+⌥/Alt+I) that sends the selected text, or the whole document if nothing is selected, to the AI to fix grammar, spelling, clarity, and flow while preserving meaning and Markdown structure; with a selection, only the selected text is sent and only the selection is replaced; the result comes back as a reviewable diff
- **Live spell checker** — Real-time spell and grammar checking powered by LanguageTool with support for 31 languages; spelling mistakes get a red squiggly underline and grammar/style issues a blue one; right-click a word for spelling suggestions and "Add to Dictionary", or right-click a grammar issue for its explanation and suggested fixes; language packs download on demand from Maven Central
- **Localization** — Full UI localization in English, Spanish, French, German, Italian, Japanese, and Simplified Chinese; select language in Settings; RTL content support (Arabic, Hebrew) in preview and AI chat
- **Multi-vendor LLM support** — Connect to OpenAI, Anthropic, Google, Amazon Bedrock, IBM watsonx, Microsoft Azure, DeepSeek, Alibaba, Cerebras, Groq, Meta, Mistral, Moonshot AI, Perplexity, xAI, or local Ollama models; also supports a Generic OpenAI API endpoint for any OpenAI-compatible service
- **Kiro CLI support** — Choose **Kiro CLI** as the AI vendor to chat through the [Kiro CLI](https://kiro.dev/docs/cli/) installed on your computer, using its login (`kiro-cli login`) or a Kiro API key; Kiro works in the chat's working folder with its own tools, limited to a list you set (read-only `read_file,grep_search` by default), and later messages continue the same Kiro session
- **Generic LLM vendor** — YAML-configurable API endpoint for any LLM service (corporate APIs, custom proxies, etc.) with OAuth/IAM token exchange, configurable request/response format, and single-shot or multi-turn conversation modes
- **Multi-window** — Open multiple editor windows with File > New
- **Window management** — Window menu with Minimize, Zoom, Previous/Next window navigation, Cascade All, and Tile All
- **Help menu** — Help menu with Check for Updates to see whether a newer version is available
- **Cross-platform** — Runs on macOS (ARM64), Windows (x64, ARM64), and Linux (x64, ARM64)
- **Native look and feel** — Uses the platform's native UI (Aqua on macOS, Windows 11 on Windows, GTK on Linux)
- **macOS integration** — Menu bar in the system menu bar, About and Settings in the application menu (AI Settings and License Key are in the Help menu), native file dialogs, Command key shortcuts
- **Outline sidebar** — A button at the left end of the toolbar (two vertical rectangles) opens a sidebar with the document's headings as a tree. Click a heading to jump to it in the editor; the heading containing the caret stays highlighted, and Option/Alt-clicking a heading's arrow opens or closes everything under it. Drag a heading to move its whole section, subsections included, to another place in the tree; the section's heading levels are adjusted to fit and one Undo reverses the move. Headings in code blocks and front matter are ignored, and the sidebar's visibility and width are remembered
- **Section folding** — Fold arrows in the editor's left margin collapse the section under a heading, subsections included; Edit > Fold All Sections, Unfold All Sections, and Fold/Unfold Section at Caret work from the menu. Blank lines before the next heading stay visible, headings in code blocks are ignored, and a search hit, Go to Line, or the outline opens a folded section that contains the target
- **Toolbar** — Status bar showing the full file path with document statistics, toggle buttons for word wrap, invisible characters, spell check, synchronized scrolling, preview, reload, AI panel and light/dark UI modes.
- **Dark mode** — Toggle between light and dark themes; dark mode applies to the editor, preview, AI chat, toolbar, and dialogs
- **Line numbers** — A line number gutter on the left side of the editor that stays in sync as you scroll and type
- **File operations** — Create new files, open existing `.md`/`.markdown`/`.txt`/`.textbundle`/`.textpack` files, and save your work
- **Recent files** — File > Recents menu shows recently opened documents; selecting one brings its window to front if already open
- **TextBundle support** — Open and export `.textbundle` packages with images in the `assets/` subfolder; `.textbundle` directories appear as selectable files in the Open dialog on all platforms
- **TextPack support** — Open and export `.textpack` files (compressed TextBundle archives); Save is disabled for files opened from a TextPack (use Save As or Export instead)
- **Autosave and crash recovery** — Unsaved work is written to a recovery copy every 15 seconds; if PurplePlatypus quits abnormally, the next launch offers to restore each document with its unsaved changes. Each time you save, a snapshot of the file is kept (the last 50 per file), and File > Version History... shows them with a preview and restores one as a single undoable edit. Everything is stored under `~/.config/glowingcat/purpleplatypus/autosave/` and can be turned off in Settings
- **Dirty checking** — Prompts to save unsaved changes when closing a window or quitting the application
- **Undo/Redo** — Full multi-level undo and redo support
- **Clipboard** — Cut, Copy, and Paste via the Edit menu; they follow keyboard focus, so ⌘/Ctrl+C copies from the preview, the AI chat conversation, or the AI chat input box when that pane is focused. Copying from the preview or AI chat conversation puts rich text (HTML plus plain text) on the clipboard so formatting survives pasting into Word, Mail, and similar apps
- **Markdown formatting** — Bold, Italic, Underline (Insert, `++text++`), Strikethrough, Superscript, Subscript, and Center via the Markdown menu (enabled when text is selected). Except for Center, these commands toggle: running one on text that already has that formatting removes it. Bold and Italic combine, so Bold on `*text*` gives `***text***`
- **Headings** — Insert Heading 1 through Heading 6 via the Markdown menu (replaces any existing heading prefix); Increase Heading (⌘/Ctrl+⌥/Alt+.) and Decrease Heading (⌘/Ctrl+⌥/Alt+,) add or remove one `#` on the heading lines in the selection
- **Horizontal Rule** — Insert a `---` separator via the Markdown menu
- **Footnotes** — Insert footnote references and definitions via the Markdown menu
- **Image drag-and-drop** — Drag GIF, JPEG, PNG, SVG, BMP, or WebP files onto the editor to insert markdown image links with relative paths; the caret tracks the pointer for precise placement
- **Paste images** — Paste a screenshot or any image from the clipboard (⌘/Ctrl+V, Edit > Paste, or the context menu) to save it as `images/paste-<date>.png` next to the document (`assets/` inside a `.textbundle`) and insert `![](images/paste-<date>.png)` with the caret between the brackets for the alt text; an existing file is never overwritten. Text or files on the clipboard paste as usual, and a document that hasn't been saved yet asks you to save it first
- **Paste rich text as Markdown** — Pasting formatted text from a web page, Word, or Google Docs converts it to Markdown: headings, bold, italic, strikethrough, links, lists (including Word's bulleted and numbered lists, with nesting), block quotes, code, tables, and images with a web address. Word's and Google Docs' extra markup is cleaned up, images that only exist as temporary local files are dropped, and text with no formatting, or code copied from an editor, pastes as plain text. Edit > Paste as Plain Text (⇧⌘/Ctrl+Shift+V) pastes the clipboard's plain text instead
- **Lightbox viewer** — Right-click an image, an SVG image embedded in an HTML export, or a Mermaid diagram to view it in a lightbox with zoom, pan, and download. Every image opens scaled to fill the window, small ones included, and zoom steps are relative to that fitted size
- **Links and Images** — Insert or edit markdown links and images via dialogs; the image Browse button accepts GIF, JPEG, PNG, SVG, BMP, and WebP files. In the Link dialog, leaving the display text blank inserts an autolink (`<https://example.com/>`). If the selected text looks like a URL (it starts with a scheme such as `https://`, with `mailto:`, or with `www.`), it fills the URL field and the Text field is left blank; any other selection fills the Text field
- **Links to other documents** — GitHub-style relative Markdown links such as `[text](other.md)` or `[text](docs/other.md#section)` open the target file in the preview and jump to the referenced heading; if that document is already open, its window is brought to the front instead
- **Wikipedia links** — Type `<<Unix>>` or `<<Forrest Gump>>` and the editor replaces it with `[Forrest Gump](https://en.wikipedia.org/wiki/Forrest_Gump)` as soon as the closing `>>` is typed; or select text and choose Edit > Convert to Wikipedia Link (⌘/Ctrl+⌥/Alt+W). Spaces become underscores, `#Section` links to a section, and characters that would break the link are percent-encoded. Nothing is converted inside code, after a backslash (`\<<Unix>>`), or when the title starts or ends with a space (`a << b >> c`); a single Undo restores the original text
- **Tables** — Insert or edit GFM pipe-style markdown tables via a visual dialog with dynamic row/column add/remove, clipboard operations, per-column alignment, and an editable row-header column (top-left corner cell).  Pandoc grid tables also supported.  Table cells word-wrap in the preview and exports.
- **Lists** — Convert lines to ordered, unordered, or task lists. Pressing Return in a list item starts the next item (`- `, `1. `, or `- [ ] `, keeping the indent); inserting an item in the middle of an ordered list renumbers the items after it, and Return on an empty item ends the list
- **Block formatting** — Block Quote, Inline Code, Block Code, Inline Math, Block Math, and Mermaid Graph. Block Quote, Inline Code, and Inline Math toggle; Block Quote on already quoted lines removes one level of `>`
- **Print** — Page Setup and Print (⌘/Ctrl+P) using the native system print dialog
- **Export** — Export to HTML, PDF, Word Document (DOCX), TextBundle, TextPack, RTF, or Plain Text formats
- **Import** — Import from HTML, Plain Text, RTF, or Word Document files, converting content to Markdown
- **Find** — Search with options for Match Case, Wrap Around, Search Backwards, Find in Selection, and Regular Expression (remembers the original selection for repeated searches)
- **Find All** — Opens a results window showing matching lines with highlighted text; click a match to jump to it in the editor
- **Count** — Quickly count the number of matches in the document or selection
- **Replace** — Find and replace with Replace, Replace and Find, and Replace All operations
- **Escape sequences in Find/Replace** — "Interpret Escapes" option processes `\t`, `\n`, `\r`, `\\`, and `\uXXXX` in find and replace fields
- **Search/Replace recents** — Save frequently used search and replace expressions with +/- buttons; recall them from a dropdown menu
- **Find in Preview** — Search for selected editor text in the rendered preview (⇧⌘F); right-click selected preview text for Copy Markdown, Copy HTML, or Find in Source
- **Internal link navigation** — Click internal anchor links (e.g. `[Section](#section)`) in the preview to jump to the corresponding heading in both the editor and preview; following a link disconnects synchronized scrolling and moves both panes to the target
- **Go Back** — Return to the location you were viewing before following an internal link (Search menu, ⌘/Ctrl+K); supports chained jumps
- **Go to Line** — Jump to a specific line number in the source (⇧⌘J)
- **Line ending conversion** — Detect and convert between Unix (`\n`) and Windows (`\r\n`) line endings via the Edit menu; line ending format is preserved on save
- **Convert Pandoc Table** (⌘/Ctrl+⌥/Alt+P) — Convert Pandoc grid-style tables to standard GFM pipe-style tables, joining cell text that wraps across lines so each row becomes one line and keeping `:` column alignment; when the selection or document contains a table drawn with Unicode box-drawing characters (┌─┬─┐ │ ├─┼─┤), the command becomes **Convert Box Drawing Table** and converts it the same way
- **Format Table** (⌘/Ctrl+⌥/Alt+T) — Auto-format the GFM table at the cursor, padding columns to uniform width respecting header alignment (left, center, right)
- **Validate Links** (⌘/Ctrl+⌥/Alt+L) — Check every link in the document and list the ones that don't resolve: missing heading anchors, missing local/relative files (including cross-file `#reference` anchors and file names whose case doesn't match), and unreachable web URLs; results appear in a non-modal dialog where you can click to jump to each problem link. Web checks send browser-like headers; 401 and 429 responses count as reachable. Other errors, including every 403 Forbidden, are reported as unreachable, though a 403 may be a false positive on sites behind bot-blocking CDNs such as Cloudflare or Akamai
- **Check Strict** — Markdown > Check Strict > GitHub or Markdown lists the parts of the selection, or the whole document, that github.com or the plain CommonMark spec won't render the way PurplePlatypus does: `~sub~`, `^sup^`, `++insert++`, `{width=…}` attributes, Pandoc grid tables, and `\(…\)` math for both; HTML that GitHub removes (`style` attributes, `<script>`, event handlers) and unknown emoji shortcodes for GitHub; and pipe tables, strikethrough, task lists, footnotes, bare URLs, math, Mermaid, alerts, emoji shortcodes, and front matter for Markdown. Click a problem to select it in the editor
- **Wrap Lines / Unwrap Lines** — Reflow the selected text to a chosen maximum line length, or join wrapped lines back together (with an option to preserve paragraph and heading breaks)
- **Sort Lines** — Sort the selected lines (Edit menu) numerically, ignoring whitespace, and/or case-insensitively. An optional "Using pattern" regex picks the part of each line to sort by: the entire match, or specific groups in a chosen order (e.g. `\2 \1`). Lines that don't match the pattern are kept after the sorted lines
- **Zap Gremlins** — Configurable substitution of Unicode characters (smart quotes, em-dashes, non-breaking spaces, etc.) with ASCII equivalents; user-editable rules saved to preferences
- **HTML Encode** — Convert non-ASCII characters and the HTML-special characters `< > & "` to HTML entities (named where available per HTML5, otherwise numeric code points)
- **Table of Contents** (⌘/Ctrl+⌥/Alt+C) — Create or update a localized Table of Contents section with internal links to headings; user-selectable depth (H2–H6) with nested lists for heading hierarchy. Numbered headings (`## 1. Title`, `### 1.2 Title`, `#### 1.2.1 Title`) are renumbered to match their order in the document; numbered H2s become an ordered list and deeper levels show their legal number (`- 1.2 [Title](#12-title)`), and links to a renumbered heading are updated to its new anchor. A number without a dot (`## 2026 Plans`) is treated as part of the title
- **Selection-aware editing** — Convert Pandoc Table, Zap Gremlins, and HTML Encode operate on the selection if text is selected, or the full document otherwise
- **Show invisible characters** — Toggle button in the toolbar to reveal spaces (dots), tabs (arrows), and line endings (paragraph marks)
- **Document statistics** — Live display of line count, word count, and character count in the toolbar, updated as you type
- **External change detection** — Detects when a file is modified on disk by another program and prompts to reload or keep current changes
- **Large file performance** — Preview updates and document statistics are debounced for large files; syntax highlighting is disabled above 1 MB; AI context is truncated above 20K characters

- **Markdown support** — CommonMark with extensions: GFM tables, strikethrough, task lists, autolink, footnotes, heading anchors, image attributes, insert (underline), and YAML front matter
- **GitHub-style alerts** — Callout blockquotes `> [!NOTE]`, `[!TIP]`, `[!IMPORTANT]`, `[!WARNING]`, and `[!CAUTION]` render as colored callout boxes in the preview, exports, and AI chat
- **Emoji shortcodes** — GitHub-style `:shortcode:` syntax (e.g. `:tada:`, `:rocket:`) renders as emoji, backed by the full gemoji dataset (~1,870 emoji) plus GitHub-custom shortcodes such as `:shipit:` and `:octocat:`
- **Emoji shortcode validation** — Unknown `:shortcode:` tokens are flagged in the editor with an orange squiggly underline; right-click an underlined shortcode for a list of similar valid shortcodes (prefix, contains, or spelled-like) to replace it with. The known set is the bundled gemoji dataset and can be refreshed on launch from `https://api.github.com/emojis`
- **Subscript & superscript syntax** — Inline `~subscript~` and `^superscript^` render as `<sub>`/`<sup>` (single tildes; `~~strikethrough~~` is preserved, and code spans are left literal)
- **Styled preview** — Clean, readable HTML output with custom CSS styling and MathJax support
- **Custom stylesheet** — Choose your own CSS file in Settings to restyle the preview, HTML export, and PDF export in every open window; the Export HTML and Export PDF dialogs have their own stylesheet chooser, which starts with the Settings choice. The file is added after the built-in style, so it can override it; its local `@import` rules are inlined, and `body.dark-mode` styles it in dark mode. `purpleplatypus-export --css FILE` does the same from the command line. Both export dialogs also have an **Embed PurplePlatypus Stylesheet** checkbox (on by default); turn it off to leave out every PurplePlatypus style (`preview.css` / `preview_dark.css`, your font settings, and the emoji, keyboard-symbol, code-highlighting, and lightbox styles, so the exported page has no lightbox) and use only your own stylesheet, or the browser's defaults if you have none (`--no-builtin-css` on the command line)
- **Math** — `$$…$$` and `\[…\]` display math, and `$…$` or `\(…\)` inline math. Inline `$…$` follows the Pandoc rule: the opening `$` must be followed by a non-space character and the closing `$` preceded by one and not followed by a digit, so prices such as `$2,495 (or $8,100)` stay plain text. Write `\$` for a literal dollar sign
- **Syntax highlighting** — Code blocks in the preview and AI chat are syntax-highlighted via highlight.js with automatic language detection and light/dark theme support
- **Live Spellcheck** - Live spell and grammar check with customizable dictionaries and language support
- **Mermaid diagrams** — Mermaid code blocks are rendered as diagrams in both the preview and AI chat panes and right-click to enlarge in lightbox format.
- **Figure captions** — An image alone in its paragraph that has alt text and is wider than 128px is rendered as a `<figure>` with a visible `<figcaption>` in the preview, HTML export, and PDF. Two or more images in the same paragraph (on one line or consecutive lines) are rendered side by side as a row of figures, each with its own caption; a `{width=32%}` attribute sizes the figure within the row. Images 128px wide or narrower (in any unit, e.g. `{width=1in}`) stay plain images, also within a row. `<br>` in the alt text starts a new caption line, and footnote references (`[^1]`) in the alt text become footnote links. Word export places the caption under the image, honoring `<br>`
- **Preview fallback** — On platforms where JavaFX WebView is unavailable (e.g. Windows ARM64), the preview gracefully falls back to a Swing-based HTML renderer with reduced functionality
- **Settings** — Font family and size for the editor and preview, the preview stylesheet, selection and toolbar button highlight colors, tabs, spell-check language and style checks, and UI language. **AI Settings** (Help menu) holds the LLM vendor, model, and API key, web search, the AI chat fonts, and chat bubble colors
- **Window state persistence** — Window size, divider positions, and panel visibility are remembered between sessions
- **License key** — Optional license key to support continued development; enter via Help > License Key... (also in the PurplePlatypus menu on Windows and Linux)
- **Emoji support** — Emoji are rendered as Twemoji SVG images in the preview and AI chat panes for consistent color, including BMP symbols such as ✔️, ☹️, and ⚠️ that platform fonts often draw in black-and-white; GitHub-only shortcodes with no Unicode character (e.g. `:shipit:`) render from their hosted GitHub image, with the known set refreshed on launch from `https://api.github.com/emojis`
- **Keyboard symbols** — Keyboard/modifier glyphs (⌘ ⇧ ⌥ ⌃, arrows, Return, Escape, Windows/Super, Caps Lock, Enter, Eject, and more) are rendered as inline SVG images built from system-font outlines, so they display and print correctly (including in PDF export) even in fonts that lack them

## AI Assistant

The built-in AI chat panel helps you write and improve markdown content:

- Draft new content (paragraphs, sections, lists, tables)
- Improve existing text (grammar, clarity, tone, structure)
- Add markdown formatting and suggest document organization
- Generate tables from descriptions
- Help with technical writing, blog posts, documentation, and READMEs

When the AI suggests a document change, you're given Allow/Reject buttons to accept or decline the changes. For diff-based edits, each change is previewed in its own block showing the resulting text, with added lines emphasized in bold so the actual changes stand out from the surrounding context.

The AI chat panel renders responses with full markdown support (tables, code blocks, math, links) via an embedded WebView with MathJax. A copy button on each AI response copies the raw markdown to the clipboard. For large documents, the AI returns efficient unified diffs instead of full replacements, reducing token usage and response time.

Configure your LLM provider in AI Settings, in the Help menu (vendor, model, and API key). For custom or corporate APIs, select the "Generic" vendor and use "Configure..." to define a YAML configuration with custom endpoints, headers, authentication, and response parsing.

### Agent Tools

The AI can use tools to answer a request:

- **Web search and web pages** — Search the web and fetch a page's text. Web search is set up in **AI Settings > Web Search**: choose Brave Search or Tavily, enter an API key, or click **Get API key...** to get one. Web search stays off until a key is entered. The providers are defined in the `searchProviders` section of `ai_vendors.yml`.
- **Files** — List, read, and write files in the working folder.
- **Shell commands** — Run a command in the working folder (120-second timeout).

Writing a file and running a command always ask first, with a green **Allow**, a blue **Always** (allows that tool for the rest of the session), and a red **Deny** button. Each tool call appears in the chat as a card showing its arguments and result. Searching, fetching pages, and listing or reading files don't ask.

The status pane at the bottom of the AI chat shows the **working folder** the tools are limited to. It starts as the open document's folder; click **Set Directory...** to choose another one for the session. Paths outside the folder are refused, including through `..` or symbolic links, and `~/.config/glowingcat`, `~/.ssh`, `~/.aws`, `~/.gnupg`, and keychains are always refused.

Tools work with OpenAI-compatible vendors (including Ollama models that support tools, such as `gpt-oss` and `qwen3`) and Anthropic. For OpenAI, requests that may use tools go through the Responses API (`/v1/responses`), since OpenAI's reasoning models only accept tools there; another OpenAI-compatible vendor that rejects tools on Chat Completions the same way is switched to it automatically. With the Generic (YAML) vendor, or a model that doesn't support tools, the AI answers without them. Kiro CLI uses its own tools instead (see below). A prompt stops after 25 tool rounds. The chat updates messages in place as the agent works, so the view doesn't flash or jump.

### Kiro CLI

The **Kiro CLI** vendor runs `kiro-cli chat --no-interactive` once for each message, in the chat's working folder (or an empty temporary folder when there is none). The prompt goes in on stdin, and a Kiro API key, if you enter one, goes in the `KIRO_API_KEY` environment variable, never on the command line. Kiro is an agent with its own tools, so AIChat's own tool loop and its Allow/Deny buttons are not used; because nobody is there to approve a request, Kiro can only use the tools listed in **AI Settings > Tools Kiro may use without asking** (`read_file,grep_search` by default). Follow-up messages continue the same Kiro session, a request stops after 30 minutes, and Kiro CLI sends text only. PurplePlatypus finds `kiro-cli` in `~/.local/bin`, `/opt/homebrew/bin`, `/usr/local/bin`, your `PATH`, or the `KIRO_CHAT_CLI_BIN` environment variable; **Kiro CLI path** in AI Settings overrides that.

## Generic LLM Vendor

The Generic vendor supports any LLM API through a YAML configuration file (`~/.config/glowingcat/generic.yml`):

- **Custom endpoints** — Define any REST API URL with variable substitution
- **Flexible authentication** — Bearer tokens, Basic auth, API keys, or OAuth/IAM token exchange
- **Token exchange** — Optional `Auth` section automatically fetches and caches access tokens (supports IBM IAM, OAuth2, etc.)
- **Conversation modes** — Single-shot (with server-side GUID tracking) or multi-turn (full history sent)
- **Response parsing** — JSONPath-like expressions to extract content from any response format
- **Model discovery** — Configurable models endpoint with custom field extraction
- **Variables** — `${AUTH_TOKEN}`, `${MODEL}`, `${PROMPT}`, `${MESSAGES}`, `${MESSAGES_NO_SYSTEM}`, `${SYSTEM_PROMPT}`, `${GUID}`

Sample configurations for Amazon Bedrock, Anthropic, IBM watsonx.ai, Microsoft Azure, and OpenAI are included in the `aichat/src/main/resources/config/` folder.

## Export Formats

- **HTML** — Fully styled HTML with CSS. The export dialog offers:
  - **Self-Contained** — turns on all five options below, so the file opens offline without loading anything from the web
  - **Embed Images** — local bitmaps (PNG, JPEG, GIF, WebP, BMP) become Base64 data URIs
  - **Embed SVG Images** — local and web SVG images are inlined as `<svg>` markup, with scripts and event handlers removed; otherwise they stay image links
  - **Embed Imported Stylesheets** — local `@import` stylesheets are inlined
  - **Convert Math to MathML** — formulas become MathML, so MathJax isn't loaded
  - **Convert Mermaid Diagrams to SVG** — diagrams are rendered at export time and embedded as SVG, so Mermaid isn't loaded
  - **Convert .md links to .html** — rewrites relative links to `.md`/`.markdown` files, keeping any `#fragment`

  Emoji are always downloaded from Twemoji and embedded (cached in `~/.config/glowingcat/purpleplatypus/emoji-cache/`). The lightbox script is always embedded when the document has images or diagrams.
  - **Custom stylesheet** — a CSS file added after the built-in style (see Custom stylesheet above); its text is embedded in the page
- **PDF** — Print-to-file via the system's PDF output, with print-friendly links (URLs shown in parentheses); the export dialog can pick a stylesheet
- **Word Document (DOCX)** — Export to `.docx` with:
  - Real Heading 1–6 styles (shown in Word's Navigation pane), each with a bookmark so internal `[text](#heading)` links jump to it; external links are clickable hyperlinks that show only the link text
  - Full-width tables with fixed, evenly sized columns, borders, shaded repeating header rows, column alignment, and inline formatting in cells
  - Images at their natural size, honoring `{width=…}` / `{height=…}` attributes (px, %, in, cm, pt; percentages are relative to the page text width) and scaled down to fit the page
  - SVG images and Mermaid diagrams embedded as SVG, so they stay sharp in Word 2016 and later, with a PNG fallback for older Word versions and other viewers
  - Emoji shortcodes as emoji characters; GitHub-only shortcodes such as `:shipit:` are downloaded and placed inline as images (left as text when offline)
  - `~subscript~` and `^superscript^`
  - Inline and multi-line `$$` block LaTeX math (converted to OMML)
  - The export runs in the background, so the editor stays responsive while diagrams render
- **TextBundle** — Standard `.textbundle` package with `text.md`, `info.json`, and images copied into `assets/` (preserving subfolder hierarchy)
- **TextPack** — Compressed `.textpack` file (zipped TextBundle) for easy sharing
- **RTF** — Rich Text Format with headings, bold, italic, strikethrough, code, lists, and block quotes
- **Plain Text** — Export markdown content as plain text with formatting stripped

### Command-line export

`purpleplatypus-export` runs the same exports without opening the editor. The output format comes from the output file's extension (`.html`, `.htm`, `.pdf`, `.docx`, `.rtf`, `.txt`, `.textbundle`, `.textpack`):

```bash
purpleplatypus-export -i notes.md -o notes.html --self-contained
purpleplatypus-export -i notes.md -o notes.docx
```

| Option | Effect |
|--------|--------|
| `--self-contained` | All five embedding options below |
| `--embed-images` | Embed local bitmap images |
| `--embed-svg` | Embed SVG images (local or web) as inline `<svg>` |
| `--embed-styles` | Embed local `@import` stylesheets |
| `--mathml` (or `--embed-math`) | Convert math to MathML |
| `--mermaid-svg` | Convert Mermaid diagrams to SVG |
| `--convert-links` | Change links to `.md` files into links to `.html` files |
| `--css FILE` | Stylesheet for HTML and PDF, instead of the one in Settings (`--css=` for the built-in style only) |
| `--no-builtin-css` | Leave out all PurplePlatypus styles (HTML and PDF); your `--css` or Settings stylesheet is still used |
| `--light`, `--dark` | Theme for HTML and PDF (default: the app's setting) |
| `-h`, `--help` / `--version` | Show help or the version |

The HTML options match the Export HTML dialog and are ignored for other formats. Options may start with one dash or two. The input can be a Markdown or text file, or a `.textbundle` folder. Fonts come from the app's settings. Converting math or Mermaid diagrams, Word export of diagrams, and PDF export need a graphical session. PDF export prints through the system's print service, so it needs a printer installed. The exit status is 0 on success, 1 if the export failed, and 2 for a bad command line.

Installed copies include the launcher next to the app, using the app's bundled Java:

| Platform | Launcher |
|----------|----------|
| macOS | `/Applications/PurplePlatypus.app/Contents/MacOS/purpleplatypus-export` |
| Windows | `purpleplatypus-export.exe` in the install folder |
| Linux | `/opt/purpleplatypus/bin/purpleplatypus-export` |

From a source build, run `mvn package` and then `scripts/purpleplatypus-export.sh` (or `scripts\purpleplatypus-export.bat` on Windows), which need Java 21 or later.

## Publishing to WordPress

[PurplePlatypus Markdown Importer](https://github.com/richlesh/purpleplatypus-markdown-importer) is a WordPress plugin that imports PurplePlatypus (or any GitHub-flavored) Markdown into posts and pages from the block editor. It supports the same Markdown extras as PurplePlatypus: `~sub~`, `^sup^`, `++insert++`, alerts, emoji shortcodes, math, Mermaid diagrams, highlighted code, `{width=…}` image attributes, and figure captions. It also has the same right-click lightbox.

- **Importing:** choose the Markdown file with its images, a folder, a ZIP file, or a TextPack exported from PurplePlatypus. Images go into the Media Library, and front matter can fill in the title, slug, date, tags, and categories.
- **Editing:** the Markdown is kept with the post, so you can edit it in WordPress with a live preview or import a new version later.
- **Requirements:** WordPress 7.2 and PHP 8.3 or newer.

Download the plugin zip from the [latest release](https://github.com/richlesh/purpleplatypus-markdown-importer/releases/latest).

## Settings Files

All settings are stored in `~/.config/glowingcat/`. The folder is readable only by your user account (`700`) and each file is `600`, because the AI settings and Generic vendor configuration can contain API keys and other secrets.

| File | Purpose |
|------|---------|
| `purpleplatypus-settings.json` | Editor settings, fonts, appearance, window state, recent files |
| `ai-settings.json` | LLM vendor, model, API key, web search provider and API keys, AI fonts, chat colors |
| `generic.yml` | Generic LLM vendor configuration |
| `purpleplatypus/user-dictionary.txt` | Words added to the spell checker |
| `purpleplatypus/autosave/` | Recovery copies of unsaved work (`recovery/`) and saved-version snapshots (`history/`) |
| `purpleplatypus/languages/` | Downloaded LanguageTool language packs |
| `glowingcat-ai-*.md` | Last AI system prompt, prompt, and response (developer mode only, when running from an IDE) |

Older versions kept these files directly in the home folder (`~/.purpleplatypus-settings.json`, `~/.glowingcat-ai-settings.json`, `~/.glowingcat-generic.yml`, `~/.purpleplatypus/`, and so on). They are moved to `~/.config/glowingcat/` automatically the first time they are used. Older builds will no longer see them after the move.

## Platform Support

| Platform | Preview | Status |
|----------|---------|--------|
| macOS ARM64 | JavaFX WebView | Full support |
| Windows x64 | JavaFX WebView | Full support |
| Windows ARM64 | Swing JEditorPane | Reduced (no MathJax/advanced CSS) |
| Linux x64 | JavaFX WebView | Full support |
| Linux ARM64 | JavaFX WebView | Full support |

### Windows installer

The Windows installer (`PurplePlatypus-<version>-x64.exe` / `-arm64.exe`) is built with Inno Setup and supports per-user and all-users installs:

| Switch | Installs for | Default folder | Admin rights |
|--------|--------------|----------------|--------------|
| *(none)* or `/CURRENTUSER` | Current user | `%LOCALAPPDATA%\Programs\PurplePlatypus` | Not required |
| `/ALLUSERS` | All users | `%ProgramFiles%\PurplePlatypus` | Required (UAC prompt) |

Standard Inno Setup switches also work, e.g. `/SILENT`, `/VERYSILENT`, `/DIR="path"`, `/LOG="file"`, and `/MERGETASKS="!desktopicon"` to skip the desktop shortcut. Installing over a previous MSI-based version removes the old install automatically.

## Requirements

- Java 21 or later
- Maven 3.6+

## Building

```bash
mvn compile
```

## Running

```bash
mvn install -q && mvn exec:java -pl app
```

Or run `com.glowingcat.Main` directly from your IDE.

## Tech Stack

- **Java Swing** — GUI framework
- **commonmark-java** — Markdown parsing and HTML rendering (with GFM tables, strikethrough, task lists, autolink, footnotes, heading anchors, image attributes, ins, and YAML front matter extensions)
- **RSyntaxTextArea** — Syntax-aware text editor component
- **JavaFX WebView** — HTML preview rendering with MathJax (with JEditorPane fallback)
- **highlight.js** — Syntax highlighting for code blocks in preview and AI chat
- **Mermaid** — Diagram rendering for flowcharts, sequence diagrams, and more
- **Apache POI** — Word Document (DOCX) export and import
- **SnuggleTeX** — LaTeX to OMML conversion for math in DOCX export
- **Gson** — JSON serialization for user preferences
- **SnakeYAML** — YAML parsing for Generic vendor configuration
- **LanguageTool** — Spell and grammar checking engine with multi-language support
- **java.net.http** — HTTP client for LLM API calls

## Class Diagram

A high-level overview of PurplePlatypus's main classes and their relationships:

```mermaid
classDiagram
    class Main {
        +main(String[] args) void
        +openFileInWindow(File file) void
    }

    class EditorWindow {
        -EditorPanel editorPanel
        -PreviewPanel previewPanel
        -AIChatPanel aiChatPanel
        -Preferences preferences
        -File currentFile
        -boolean dirty
        +loadFileContent(File file, String content) void
        +confirmClose() boolean
        +showPreferencesDialog() void
        +showAiSettingsDialog() void
        +showLicenseDialog() void
        +showAboutDialog() void
    }

    class EditorPanel {
        -RSyntaxTextArea textArea
        -RTextScrollPane scrollPane
        +getTextArea() RSyntaxTextArea
        +getScrollPane() RTextScrollPane
        +applyPreferences(Preferences prefs) void
    }

    class PreviewPanel {
        -WebView webView
        -JEditorPane fallbackPane
        +updatePreview(String md, File file, Preferences prefs) void
        +getStyledHtml(String html, File file, Preferences prefs, boolean export) String
        +scrollToRatio(double ratio) void
        +scrollToAnchor(String anchor) void
        +findInPreview(String text) boolean
        +forceFullReload() void
    }

    class Preferences {
        -List~String~ recentFiles
        -List~String~ searchRecents
        -List~String[]~ gremlins
        +load() Preferences
        +save() void
        +addRecentFile(String path) void
        +getEditorFontFamily() String
        +getSpellCheckLanguage() String
    }

    class Theme {
        +LIGHT Theme
        +DARK Theme
        +editorBackground Color
        +toolbarBackground Color
    }

    class FindDialog {
        -JTextArea textArea
        -boolean matchCase
        -boolean regex
        +findNext() void
        +findAll() void
        +focusSearchField() void
    }

    class ReplaceDialog {
        +replace() void
        +replaceAll() void
    }

    class DocxExporter {
        +export(Node docNode, File outputFile) void
        +insertMath(XWPFParagraph para, String latex, boolean display) boolean
    }

    class AIChatPanel {
        -LLMClient llmClient
        -DocumentRetriever retriever
        +builder() Builder
        +setLlmClient(LLMClient client) void
        +setDarkMode(boolean dark) void
        +updateFont() void
    }

    class LLMClient {
        <<interface>>
        +chat(List~Map~ messages, String systemPrompt) String
        +chatWithTools(String systemPrompt, List~AgentMessage~ messages, List~ToolSpec~ tools) Reply
    }

    class OpenAIClient {
        -String baseUrl
        -String apiKey
        -String model
        +chat(List~Map~ messages, String systemPrompt) String
    }

    class AnthropicClient {
        -String apiKey
        -String model
        +chat(List~Map~ messages, String systemPrompt) String
    }

    class GenericClient {
        -GenericVendorConfig config
        +chat(List~Map~ messages, String systemPrompt) String
        +getConfig() GenericVendorConfig
    }

    class LLMClientFactory {
        +create(AIChatPreferences prefs) LLMClient
    }

    class VendorRegistry {
        +getVendors() List~VendorInfo~
        +getVendor(String name) VendorInfo
        +getVendorNames() String[]
    }

    class GenericVendorConfig {
        -String guid
        +load() void
        +resetGuid() void
        +callPrompt(String token, String model, String prompt, ...) String
        +isValid() boolean
        +applyTrustStore() void
    }

    class AIChatPreferences {
        +getLlmVendor() String
        +getLlmModel() String
        +getLlmApiKey() String
        +getLlmEndpoint() String
        +load() AIChatPreferences
        +save() void
    }

    class DiffApplier {
        +apply(String original, String diff) String
    }

    class DocumentRetriever {
        +initialize(AIChatPreferences prefs) void
        +retrieve(String query) List~String~
        +isInitialized() boolean
    }

    class SpellCheckController {
        -SpellCheckService service
        -RSyntaxTextArea textArea
        +setEnabled(boolean enabled) void
        +isEnabled() boolean
        +setLanguage(String langCode) void
    }

    class SpellCheckService {
        +check(String text) List~SpellError~
        +setLanguage(String langCode) void
        +addToDictionary(String word) void
        +isReady() boolean
    }

    class FigureNodeRenderer {
        <<NodeRenderer>>
    }

    Main --> EditorWindow : creates
    EditorWindow *-- EditorPanel
    EditorWindow *-- PreviewPanel
    EditorWindow *-- AIChatPanel
    EditorWindow --> Preferences
    EditorWindow --> Theme
    EditorWindow --> FindDialog
    EditorWindow --> DocxExporter
    EditorWindow --> SpellCheckController
    EditorWindow --> FigureNodeRenderer
    ReplaceDialog --|> FindDialog
    AIChatPanel --> LLMClient
    AIChatPanel --> DiffApplier
    AIChatPanel --> DocumentRetriever
    AIChatPanel --> AIChatPreferences
    LLMClientFactory --> LLMClient : creates
    LLMClientFactory --> VendorRegistry
    OpenAIClient ..|> LLMClient
    AnthropicClient ..|> LLMClient
    GenericClient ..|> LLMClient
    GenericClient --> GenericVendorConfig
    SpellCheckController --> SpellCheckService
```

---

## License

GNU General Public License v3.0 — see [LICENSE](LICENSE) for details.

© 2026 Richard Lesh
