<div style="float: left;margin-right:10pt;">

![](assets/app_icon_256.png){width=256}

</div>

# PurplePlatypus User Guide

**Version 1.23.0**

PurplePlatypus is a lightweight desktop Markdown editor with a live preview pane, an AI writing assistant, and live spell checking. It runs on macOS, Windows, and Linux.

---

<div style="clear: left;">

## Table of Contents

- [Getting Started](#getting-started)
- [The Editor Window](#the-editor-window)
- [File Menu Items](#file-menu-items)
- [Edit Menu Items](#edit-menu-items)
- [Search Menu Items](#search-menu-items)
- [Markdown Menu Items](#markdown-menu-items)
- [Live Preview](#live-preview)
- [AI Writing Assistant](#ai-writing-assistant)
- [Spell Checking](#spell-checking)
- [Import and Export](#import-and-export)
- [Printing](#printing)
- [Window Management](#window-management)
- [Help Menu Items](#help-menu-items)
- [Settings](#settings)
- [Keyboard Shortcuts](#keyboard-shortcuts)
- [File Locations](#file-locations)
- [Platform Support](#platform-support)
- [Supported Languages (UI)](#supported-languages-ui)
- [Troubleshooting](#troubleshooting)
- [Obtaining a License and Entering It in the License Dialog](#obtaining-a-license-and-entering-it-in-the-license-dialog)
- [License](#license)

</div>

---

## Getting Started

When you launch PurplePlatypus, a new editor window opens with a split-pane layout:

- **Left pane** — The Markdown source editor with line numbers
- **Right pane** — A live HTML preview that updates as you type

Start typing Markdown in the editor, and the preview will render it in real time. You can open existing files, create new documents, and use the AI assistant to help with your writing.

### Supported File Formats

PurplePlatypus can open the following file types:

- `.md` — Markdown
- `.markdown` — Markdown (alternate extension)
- `.txt` — Plain text
- `.textbundle` — TextBundle package (Markdown with bundled images)
- `.textpack` — TextPack (compressed TextBundle archive)

---

## The Editor Window

### Layout

The editor window consists of:

1. **Menu bar** — File, Edit, Search, Markdown, Window, and Help menus (on macOS the menu bar is in the system menu bar)
2. **Toolbar** — File path display, document statistics, and toggle buttons
3. **Outline sidebar** — The document's headings as a tree (far left, toggleable)
4. **Editor pane** — Markdown source with line numbers
5. **Preview pane** — Rendered HTML preview (right)
6. **AI Chat panel** — AI writing assistant (far right, toggleable)

<div style="text-align: center;">

![Editor Window](assets/EditorWindow.png){width=75%}

</div>

### Toolbar

The toolbar at the top shows:

- **Outline** — At the far left, a button with two vertical rectangles shows or hides the [outline sidebar](#outline-sidebar)
- **File path** — Full path to the current file
- **Document statistics** — Live line count, word count, and character count (e.g., `L: 42  W: 350  C: 2100`)
- **Toggle buttons** (left to right):
  - **Word Wrap** — Toggle line wrapping in the editor
  - **Invisible Characters** — Show spaces (dots), tabs (arrows), and line endings (¶)
  - **Spell Check** — Enable/disable live spell checking
  - **Synchronized Scrolling** — Link editor and preview scroll positions
  - **Preview** — Show/hide the preview pane
  - **Reload** — Force refresh the preview. Shift-click it to also reload linked CSS, scripts, and images
  - **AI Assistant** — Show/hide the AI chat panel
  - **Dark Mode** — Toggle between light and dark themes
  
<div style="text-align: center;">

![Toolbar](assets/Toolbar.png){width=75%}

</div>

### Outline Sidebar

Click the sidebar button at the left end of the toolbar to show the document's headings (H1 to H6) as a tree, nested by level. The sidebar is closed by default; its visibility and width are remembered between sessions.

- **Go to a heading** — Click it. The editor scrolls to the heading and takes focus, and the preview follows if synchronized scrolling is on. With the keyboard, use the arrow keys to move through the tree and Return to jump and return to the editor.
- **Follow the caret** — The heading whose section contains the caret is highlighted as you type and move around.
- **Collapse and expand** — Use the arrows next to headings that have subsections. Option-click (Alt-click on Windows and Linux) an arrow to open or close that heading and every heading under it: a closed heading opens with all its subheadings, an open one closes them all. Collapsed headings stay collapsed while you edit.
- **Move a section** — Drag a heading to a new place in the tree. A thin line shows where it will land. The whole section moves with it: the text below the heading up to the next heading of the same or a higher level, including its subsections.

When you drop a section, its heading levels change to fit its new neighbours:

| Drop it | Result |
|---------|--------|
| Between two H2 headings | It becomes an H2; an H3 inside it stays an H3 |
| Inside an H2 that has no subsections | It becomes an H3, and its own subsections go down a level |
| Between two H3 headings, from an H2 | It becomes an H3 and its subsections shift the same amount |

Some details:

- A section can't be dropped inside itself, and a move that would push a heading past H6 or above H1 is refused.
- Sections are kept separated by a blank line, and `#` lines inside code blocks are never changed.
- One Undo (⌘Z / Ctrl+Z) reverses the whole move, including the level changes.
- Headings inside fenced code blocks and YAML front matter are not listed.

![Outline sidebar listing the headings of demo/demo.md next to the editor and preview](assets/outline_sidebar.png)


---

## File Menu Items

### Creating and Opening Files

| Action | Shortcut |
|--------|----------|
| New window | ⌘N / Ctrl+N |
| Open file | ⌘O / Ctrl+O |
| Close window | ⌘W / Ctrl+W |

When you open a file, PurplePlatypus detects its line ending format (Unix `\n` or Windows `\r\n`) and preserves it when saving.  

> Note: You may switch the line ending format using the Edit menu item "Convert to Windows/Unix Line Endings"

### Saving Files

| Action | Shortcut |
|--------|----------|
| Save | ⌘S / Ctrl+S |
| Save As | ⇧⌘S / Ctrl+Shift+S |

PurplePlatypus tracks unsaved changes (indicated by a modified window title). If you try to close a window with unsaved changes, you'll be prompted to Save, Don't Save, or Cancel.

> **Note:** Files opened from a TextPack (.textpack) cannot be saved directly back to the archive. Use Save As or Export instead.

### Recent Files

The File menu -> Recents submenu shows your recently opened documents (up to 20). Selecting a recent file opens it, or brings its window to front if it's already open. You can clear the recents list from this menu.

### Autosave and Version History

PurplePlatypus protects your work in two ways. Both can be turned off with **Keep recovery copies and version history** in Settings.

**Recovery after a crash.** While a document has unsaved changes, a recovery copy of it is written every 15 seconds. The copy is deleted when you save, reload, or close the document (including choosing *Don't Save*). If PurplePlatypus quits abnormally, the next launch shows **Recover Unsaved Changes** with the documents that were left:

- **Restore Selected** — Opens each selected document in its own window with its unsaved changes, ready to Save. Documents that were saved before keep their file name, so Save writes back to the original file. A note on the entry tells you if the file on disk has changed since the copy was made.
- **Discard All** — Deletes all the recovery copies.
- **Later** — Keeps them for the next launch. Documents you leave unselected when restoring are also kept.

**Version history.** Each time you save, a snapshot of the file is kept: the 50 most recent per file, and not repeated when nothing changed. The first time you save a file that already exists, what was on disk is kept as a version too. Choose **File -> Version History...** to see the versions of the open file, newest first. Select one to preview it, and click **Restore This Version** to put it in the editor. The restore is one change you can undo, and it doesn't save the file; the version that matches the editor's current text is marked.

Snapshots of files that haven't been saved for 90 days are deleted at startup. Everything is stored in `~/.config/glowingcat/purpleplatypus/autosave/` (`recovery/` for crash recovery, `history/` for versions), readable only by your user account. Snapshots are kept on your computer only; they are not synchronized or uploaded.

![Version History dialog listing saved versions of a document, with a preview of the selected version](assets/version_history.png)


### External Change Detection

If another program modifies a file you have open, PurplePlatypus will detect the change when the window is activated and prompt you to **Reload** (load the external changes) or **Keep Current** (ignore the external changes).

---

## Edit Menu Items

### Basic Editing

| Action | Shortcut |
|--------|----------|
| Undo | ⌘Z / Ctrl+Z |
| Redo | ⌘Y / Ctrl+Y |
| Cut | ⌘X / Ctrl+X |
| Copy | ⌘C / Ctrl+C |
| Paste | ⌘V / Ctrl+V |
| Paste as Plain Text | ⇧⌘V / Ctrl+Shift+V |

PurplePlatypus supports full multi-level undo and redo.

Cut, Copy, and Paste follow keyboard focus. When the preview, the AI chat conversation, or the AI chat input box has focus, ⌘C / Ctrl+C copies from that pane. Copying from the preview or the AI chat conversation puts rich text (HTML plus plain text) on the clipboard, so formatting survives pasting into Word, Mail, and similar apps.

In the editor, Paste also handles formatted text and images from the clipboard; see [Paste Rich Text as Markdown](#paste-rich-text-as-markdown) and [Paste Images](#paste-images). **Paste as Plain Text** (Edit menu, or the editor's context menu) pastes only the clipboard's plain text.

Right-click selected text in the editor for two more commands:

- **Copy as HTML** — Copies the selection rendered as HTML
- **Copy Text Only** — Copies the selection with the Markdown formatting removed

### Folding Sections

Each heading can fold the section below it, so you can collapse a long document to its headings. Click the arrow in the gutter next to a heading (between the line numbers and the text) to fold or unfold its section. Folding a section also hides its subsections.

The Edit menu has three commands:

- **Fold All Sections** — Collapses every section
- **Unfold All Sections** — Opens them all
- **Fold/Unfold Section at Caret** — Toggles the innermost section that contains the caret

Details:

- A folded section hides everything from the line below its heading up to the last non-blank line before the next heading of the same or a higher level. The blank lines before that next heading stay visible.
- If the caret is in a section when you fold it, it moves to the heading line.
- Opening the outline, Go to Line, or a search that finds text inside a folded section unfolds it.
- Headings inside fenced code blocks and YAML front matter don't fold. Fold state is kept while you edit; it is not saved with the document.
- Line numbers skip the hidden lines, and folding doesn't change the file or the preview.

![Folded sections in the editor, shown with arrows in the gutter](assets/folded_sections.png)


### Line Ending Conversion

Use Edit menu -> Convert to Windows/Unix Line Endings to switch between `\r\n` and `\n` formats. The menu item label changes depending on the current format.

### Wrap Lines and Unwrap Lines

- **Wrap Lines...** — Reflows the selected text so no line is longer than the maximum line length you enter.
- **Unwrap Lines...** — Joins wrapped lines back together. Turn on **Preserve paragraphs/headings** to keep blank-line paragraph breaks and headings on their own lines.

### Sort Lines

Edit menu -> Sort Lines... sorts the selected lines. Options:

- **Sort numerically** — Compare numbers by value, so 10 sorts after 9
- **Ignore whitespace** — Ignore all spaces and tabs when comparing lines
- **Case-insensitive** — Ignore upper and lower case
- **Using pattern** — Sort by the part of each line that matches a regular expression: either the **Entire Match**, or **Matched Groups** in the order you give (for example `\2 \1` sorts by the second group, then the first)

Lines that don't match the pattern are kept after the sorted lines.

<div style="text-align: center;">

![Sort Lines Dialog](assets/SortLinesDialog.png){width=75%}

</div>

### Convert Pandoc Table

Converts Pandoc grid-style tables to standard GFM (GitHub Flavored Markdown) pipe-style tables. Cell text that wraps across several lines is joined so each row becomes one line, and `:` column alignment is kept. If text is selected, only tables within the selection are converted; otherwise the entire document is processed. Shortcut: ⌥⌘P / Ctrl+Alt+P.

When the selection or document contains a table drawn with Unicode box-drawing characters (`┌─┬─┐ │ ├─┼─┤`), the menu item becomes **Convert Box Drawing Table** and converts that table the same way.

### Convert to Wikipedia Link

Turns the selected text into a link to its English Wikipedia article. Selecting `Forrest Gump` and choosing Edit -> Convert to Wikipedia Link (⌥⌘W / Ctrl+Alt+W) gives:

```markdown
[Forrest Gump](https://en.wikipedia.org/wiki/Forrest_Gump)
```

You can also type the title between double angle brackets. As soon as you type the closing `>>`, the editor replaces `<<Forrest Gump>>` with the same link.

- Spaces become underscores, as in Wikipedia's own URLs. `<<Unix#History>>` links to the History section of the article.
- Parentheses are kept when they are balanced (`<<Mercury (planet)>>`); `?`, `%`, `"`, and unbalanced parentheses are percent-encoded so the link isn't broken.
- The title isn't looked up, so check the spelling.
- Nothing is converted inside code blocks or inline code, after a backslash (`\<<Unix>>`), when the title starts or ends with a space (`a << b >> c`), or when it is longer than 100 characters or spans more than one line. The menu item is disabled for such selections.
- A single Undo (⌘Z / Ctrl+Z) restores the original text.

### Create Table of Contents

Edit menu -> Create Table of Contents... (⌥⌘C / Ctrl+Alt+C) inserts a localized **Table of Contents** section with links to the document's headings, or updates the existing one. Choose the deepest heading level to include (H2 through H6). Deeper headings become nested lists.

Numbered headings such as `## 1. Title`, `### 1.2 Title`, and `#### 1.2.1 Title` are renumbered to match their order in the document. Numbered H2 headings become an ordered list, deeper levels show their full number (`- 1.2 [Title](#12-title)`), and links to a renumbered heading are updated to its new anchor. A number without a dot (`## 2026 Plans`) is treated as part of the title.

### Format Table

Auto-formats the GFM pipe-style table at the cursor position, padding columns to uniform width while respecting header alignment markers (`:---`, `:---:`, `---:`). Shortcut: ⌥⌘T / Ctrl+Alt+T.

### Validate Links

Edit menu -> Validate Links... (⌥⌘L / Ctrl+Alt+L) checks every link in the document and lists the ones that don't work:

- Links to headings (`#anchor`) with no matching heading
- Links to local files that don't exist, including `other.md#heading` links whose heading is missing, and file names whose upper/lower case doesn't match
- Web links that can't be reached

The results window lists each problem with its line, type, text, target, and the reason. Double-click a row, or select it and click **Go to Link**, to jump to that link in the editor. The window doesn't block the editor, so you can fix links while it is open.

> [!NOTE]
> Web checks send browser-like headers, and 401 (login required) and 429 (too many requests) responses count as reachable. A 403 (Forbidden) is reported as unreachable, but on sites protected by Cloudflare or Akamai it may be a false positive; the reason column says so.

<div style="text-align: center;">

![Validate Links Results](assets/ValidateLinksDialog.png){width=75%}

</div>

### Count

Edit menu -> Count... shows the number of lines, words, code points, and bytes in the selection, or in the whole document if nothing is selected.

### Improve Writing (AI)

Edit menu -> Improve Writing (AI) (⌥⌘I / Ctrl+Alt+I) sends the selected text, or the whole document if nothing is selected, to the AI assistant to fix grammar, spelling, clarity, and flow while keeping its meaning and Markdown structure. With a selection, the AI is sent only that text, never the rest of the document, and only the selection is replaced. The result comes back as a reviewable change in the AI chat panel; see [Changing Your Document](#changing-your-document).

### HTML Encode

Converts non-ASCII characters and the HTML-special characters `< > & "` to HTML entities. Named entities are used where available per the HTML5 standard (e.g., `&mdash;`); otherwise numeric code points are used (e.g., `&#x2603;`). If text is selected, only the selection is processed.

### Zap Gremlins

Opens a dialog to configure Unicode character substitutions. Common replacements include:

- Smart quotes → straight quotes
- Em-dashes → hyphens
- Non-breaking spaces → regular spaces
- Other Unicode characters → ASCII equivalents

Your rules are saved per user and remembered between sessions. If text is selected, only the selection is processed.

---

### Drag-and-Drop

Drag files from your desktop or file manager onto the editor:

- **Images** (GIF, JPEG, PNG, SVG, BMP, WebP) are inserted as Markdown image links, `![name](path)`.
- **Any other file** (for example another Markdown document) is inserted as a link, `[name](path)`.

Paths are relative to the current document's folder. The caret follows your mouse pointer so you can place the link precisely, and keyboard focus returns to the editor after the drop.

### Paste Images

Paste a screenshot, or any image copied from another program, with ⌘V / Ctrl+V, Edit -> Paste, or the context menu. PurplePlatypus saves the image as a PNG and inserts a link to it:

```markdown
![](images/paste-2026-12-16.png)
```

- The image is saved in an `images` folder next to the document (`assets` inside a `.textbundle`). The folder is created if needed.
- The file is named `paste-` and the date. An existing file is never overwritten: a second paste on the same day becomes `paste-2026-12-16-2.png`.
- The caret lands between the brackets so you can type the alt text, which is also the figure caption.
- If text is selected, the link replaces it. One Undo removes the link; the saved file stays on disk.
- A document that hasn't been saved yet has no folder, so you are asked to save it first.
- When the clipboard also holds text (as it does when you copy from Word) or files copied in a file manager, those paste as usual.

### Paste Rich Text as Markdown

When the clipboard holds formatted text, pasting into the editor converts it to Markdown. This works for text copied from web pages, Word, Google Docs, and most other programs that put HTML on the clipboard.

| Source | Pasted as |
|--------|-----------|
| Headings | `#` to `######` |
| Bold, italic, strikethrough | `**bold**`, `*italic*`, `~~strike~~` |
| Links | `[text](url)` |
| Bulleted and numbered lists | `- item`, `1. item`, nested lists keep their levels |
| Block quotes, code | `> quote`, `` `code` `` |
| Tables | GFM pipe tables; a table without a header row uses its first row |
| Images with a web address | `![alt](https://...)` |

Some details:

- Word's and Google Docs' own markup is cleaned up. This includes Word's bulleted and numbered paragraphs, which are real lists in the result, and Google Docs' bold and italic that are set by style instead of tags.
- Images that only exist on your computer as temporary files, which is what Word and some browsers give you, can't be linked. They are left out, keeping their alt text if they have any.
- Text with no formatting pastes as plain text, so a sentence copied from a styled web page doesn't pick up stray backslashes. Code copied from an editor or IDE, including from PurplePlatypus's own editor, also pastes as it is, without a code fence.
- Angle brackets in pasted text (`<` and `>`) are left unescaped unless Markdown needs a backslash: before a `<` that could start an HTML tag or autolink, and before a `>` at the start of a line. Code blocks are never changed.
- To paste only the plain text, use Edit -> **Paste as Plain Text** (⇧⌘V / Ctrl+Shift+V).
- One Undo removes the whole paste.

![Formatted text pasted into a new window, converted to Markdown in the editor and rendered in the preview](assets/paste_rich_text.png)


---

## Search Menu Items

### Find

Open with Search menu -> Find (⌘F / Ctrl+F). 

Options:

- **Find in Selection** — Restrict search to the selected text
- **Search Backwards** — Search toward the beginning of the document
- **Match Case** — Case-sensitive search
- **Wrap Around** — Continue searching from the beginning when reaching the end

- **Regular Expression** — Use regex patterns
- **Interpret Escapes** — Process `\t`, `\n`, `\r`, `\\`, and `\uXXXX` escape sequences

Actions:
- **Find Next** — Finds and highlights the next match in the editor.
- **Find All** — Opens a results window showing all matching lines with highlighted text. Click a match to jump to it in the editor.
- **Count** — Shows the number of matches in the document or selection.

- **Search Save** - Search phrases can be saved using the "+" button next to the search field.  Search phrases can be removed from memory using the "-" button.  Search phrases can be recalled using the "▾" button.

<div style="text-align: center;">

![Find Dialog](assets/FindDialog.png){width=75%}

</div>

### Replace

Open with Search menu -> Replace (⌘R / Ctrl+R). Provides all same options as find plus these new actions:

- **Replace** — Replace the current match
- **Replace and Find** — Replace and advance to the next match
- **Replace All** — Replace all matches at once

### Search/Replace Recents

Use the "+" button to save frequently used search or replace phrases. Use the "-" button to remove the current search or replace phrase. Use the "▾" button to recall saved phrases.

<div style="text-align: center;">

![Replace Dialog](assets/ReplaceDialog.png){width=75%}

</div>

### Find in Preview

Select text in the editor, then use Search menu -> Find in Preview (⇧⌘F / Ctrl+Shift+F) to highlight that text in the rendered preview.

Right-click selected text in the preview for these commands:

- **Copy Markdown** — Copies the Markdown source of the selection
- **Copy HTML** — Copies the selection's HTML
- **Find in Source** — Selects the matching text in the editor


### Go to Line

Use Search menu -> Go to Line (⇧⌘J / Ctrl+Shift+J) to jump to a specific line number.

### Go Back

After following a link to a heading in the preview (see [Links in the Preview](#links-in-the-preview)), use Search menu -> Go Back (⌘K / Ctrl+K) to return to where you were. You can go back through several jumps in a row.

---

## Markdown Menu Items

The **Markdown** menu provides formatting commands. Inline formatting commands (Bold, Italic, etc.) require text to be selected.

### Inline Formatting

Selecting text, then choosing one of these menu items will format the selected text according to GFM rules.

| Format | Shortcut | Syntax |
|--------|----------|--------|
| Bold | ⌘B / Ctrl+B | `**text**` |
| Italic | ⌘I / Ctrl+I | `*text*` |
| Underline (Insert) | ⌘U / Ctrl+U | `++text++` |
| Strikethrough | — | `~~text~~` |
| Superscript | — | `<sup>text</sup>` |
| Subscript | — | `<sub>text</sub>` |
| Center | ⇧⌘C / Ctrl+Shift+C | `<div style="text-align: center;">` |
| Inline Code | ⌥⌘\` / Ctrl+Alt+\` | `` `code` `` |
| Inline Math | ⌥⌘M / Ctrl+Alt+M | `$math$` |

Except for Center, these commands are toggles: running one on text that already has that formatting removes it, whether the markers are inside the selection or just outside it. Bold and Italic combine, so Bold on `*text*` gives `***text***`, and Italic on `***text***` gives `**text**`. The result stays selected, so you can apply another format right away.

### Block Formatting

Selecting text, then choosing one of these menu items will format the selected block of text according to GFM rules.

| Format | Shortcut | Description |
|--------|----------|-------------|
| Block Quote | ⇧⌘B / Ctrl+Shift+B | Prefix lines with `> ` |
| Block Code | ⇧⌥⌘\` / Ctrl+Alt+Shift+\` | Wrap in `&#x60;&#x60;&#x60;` fences |
| Block Math | ⇧⌥⌘M / Ctrl+Alt+Shift+M | Wrap in `$$` fences |
| Mermaid Graph | — | Wrap in `&#x60;&#x60;&#x60;mermaid ` fence |

Block Quote is a toggle: if every selected line is already quoted, one level of `>` is removed from each line.

### Callouts

Markdown menu -> Callouts inserts a GitHub-style alert: **Note**, **Tip**, **Important**, **Warning**, or **Caution**. Selected lines become the body of the callout; otherwise an empty one is inserted, ready for typing.

```markdown
> [!TIP]
> Shift-click Reload to also reload linked stylesheets.
```

Callouts render as colored boxes in the preview, in exports, and in the AI chat.

### Headings

Headings can be added or selected text converted to a heading using the six standard heading menu items.

| Heading | Shortcut |
|---------|----------|
| Heading 1 | ⌘1 / Ctrl+1 |
| Heading 2 | ⌘2 / Ctrl+2 |
| Heading 3 | ⌘3 / Ctrl+3 |
| Heading 4 | ⌘4 / Ctrl+4 |
| Heading 5 | ⌘5 / Ctrl+5 |
| Heading 6 | ⌘6 / Ctrl+6 |

Heading commands replace any existing heading prefix on the current line.

Below Heading 6, two more commands change a heading by one level:

| Command | Shortcut | Effect |
|---------|----------|--------|
| Increase Heading | ⌥⌘. / Ctrl+Alt+. | Adds a `#`: `## Title` becomes `### Title` |
| Decrease Heading | ⌥⌘, / Ctrl+Alt+, | Removes a `#`: `### Title` becomes `## Title` |

- They work on every line the selection touches, or on the caret's line when nothing is selected, and one Undo reverses the whole change.
- A plain text line counts as level 0: Increase Heading turns it into a Heading 1, and Decrease Heading on a Heading 1 turns it back into plain text. A heading stops at Heading 6.
- Blank lines, list items, quotes, tables, indented code, and everything inside fenced code blocks are left alone.
- Indentation and closing `#` marks (`## Title ##`) are kept.
- The keys are the ones that type `≥` and `≤` with Option on a Mac keyboard. ⇧⌘, and ⇧⌘. are the Previous Window and Next Window commands.

### Horizontal Rule

The Horizontal Rule menu item inserts a horizontal rule at the current cursor position.

| Action | Shortcut |
|--------|----------|
| Insert `---` | ⌘- / Ctrl+- |

### Lists

These commands convert the selected lines (or the current line) into the specified list format.

| List Type | Shortcut |
|-----------|----------|
| Ordered List | ⇧⌘O / Ctrl+Shift+O |
| Unordered List | ⇧⌘U / Ctrl+Shift+U |
| Task List | ⇧⌘T / Ctrl+Shift+T |

#### Continuing Lists

Press Return at the end of a list item to start the next one:

| You type Return after | The next line starts with |
|-----------------------|---------------------------|
| `- item`, `* item`, `+ item` | the same marker |
| `1. item` or `1) item` | the next number |
| `- [ ] task` or `- [x] task` | `- [ ] ` (a new, unchecked task) |

- A nested item keeps its indent.
- Return in the middle of an item splits it: the text after the caret moves to the new item.
- When you insert an item in the middle of an ordered list, the numbers of the items after it go up by one. A list that uses the same number for every item (`1. 1. 1.`) keeps that style.
- Return on an empty item (just the marker) removes the marker and ends the list.
- Return inside a fenced code block, with text selected, or with the caret before the marker is a plain line break.
- One Undo reverses the new item together with any renumbering.

### Links, Images, and Tables

Each command opens a dialog for entering the details of the item. If the cursor is on an existing link or image, the dialog opens with its details so you can edit it.

| Action          | Shortcut           |
| --------------- | ------------------ |
| Insert Link     | ⌘L / Ctrl+L        |
| Insert Image    | ⌘G / Ctrl+G        |
| Insert Table    | ⌘T / Ctrl+T        |
| Insert Footnote | ⇧⌥⌘F / Ctrl+Alt+Shift+F |

#### Link Dialog

- If the selected text looks like a URL (it starts with a scheme such as `https://`, with `mailto:`, or with `www.`), it fills the **URL** field and the **Text** field is left blank. Any other selection fills the **Text** field.
- Leave **Text** blank to insert an autolink, such as `<https://example.com/>`.

#### Image Dialog

Enter the alt text and choose the image file. The **Browse...** button accepts GIF, JPEG, PNG, SVG, BMP, and WebP files. **Source** shows the image file's own width and height in pixels, which helps in choosing a size. The optional **Width** and **Height** fields, side by side on one line, add a size such as `{width=50%}` or `{height=2in}`, and **Center** centers the image.

#### Table Dialog

The table dialog provides a spreadsheet-like interface for creating and editing GFM pipe-style tables:

- Double-click column or row headers to rename them.
- Use ⌘/Ctrl+C, X, V for clipboard operations within the table.
- Choose column alignment (None, Left, Center, Right) using the small icon button in the far right of each header cell.
- Add or remove rows and columns identified by selecting a cell using the "+" and "-" buttons.
- Turn on **Column Headers** to use the first row as the table's header row, and **Row Headers** to use the first column as row headers. With row headers on, double-click the top-left corner cell to edit the heading of the row-header column.

<div style="text-align: center;">

![Table Dialog](assets/TableDialog.png){width=75%}

</div>

### Check Strict

Markdown menu -> Check Strict -> **GitHub** or **Markdown** lists the parts of the selection (or of the whole document, if nothing is selected) that won't render the way they do in PurplePlatypus:

- **GitHub** — checks against GitHub Flavored Markdown as github.com renders it.
- **Markdown** — checks against the plain CommonMark specification, with no extensions.

| Flagged | GitHub | Markdown |
|---------|:------:|:--------:|
| `~subscript~`, `^superscript^`, `++insert++` | ✓ | ✓ |
| `{width=…}` image attributes | ✓ | ✓ |
| Pandoc grid tables | ✓ | ✓ |
| `\(…\)` and `\[…\]` math | ✓ | ✓ |
| HTML that GitHub removes (`style` attributes, `<script>`, event handlers, `javascript:` links) | ✓ | |
| A `$` on a line with math, which GitHub reads as a math delimiter | ✓ | |
| Unknown `:emoji:` shortcodes | ✓ | |
| Pipe tables, strikethrough, task lists, footnotes, bare URLs, YAML front matter | | ✓ |
| `$math$`, `$$math$$`, Mermaid diagrams, callouts, emoji shortcodes | | ✓ |

Text in code spans, code blocks, and link addresses is never flagged. Click a problem in the results window to select it in the editor.

<div style="text-align: center;">

![Check Strict Results](assets/CheckStrictDialog.png){width=75%}

</div>

---

## Live Preview

The preview pane renders your Markdown as HTML in real time with these features:

### Markdown Extensions

PurplePlatypus uses CommonMark with the following extensions:

- GFM tables (pipe-style)
- Strikethrough (`~~text~~`)
- Task lists (`- [ ]` and `- [x]`)
- Autolinks
- Footnotes
- Heading anchors
- Image attributes
- Insert/underline (`++text++`)
- YAML front matter
- Subscript (`~text~`) and superscript (`^text^`). A single tilde is subscript; `~~text~~` is still strikethrough
- GitHub-style alerts (`> [!NOTE]`, `[!TIP]`, `[!IMPORTANT]`, `[!WARNING]`, `[!CAUTION]`)
- Emoji shortcodes (`:tada:`, `:rocket:`), using GitHub's emoji names, including GitHub-only ones such as `:shipit:`

### Rendered Features

- **MathJax** — Inline (`$...$` or `\(...\)`) and display (`$$...$$` or `\[...\]`) math expressions are rendered with MathJax. Inline `$` follows the Pandoc rule: the opening `$` must be followed by a non-space character, and the closing `$` must be preceded by one and not followed by a digit. Prices such as `$5 and $10` therefore stay plain text. Write `\$` for a literal dollar sign.
- **Mermaid diagrams** — Code blocks with the `mermaid` language tag are rendered as diagrams (flowcharts, sequence diagrams, etc.).
- **Syntax highlighting** — Code blocks are syntax-highlighted via highlight.js with automatic language detection.
- **Image sizes** — `{width=…}` and `{height=…}` after an image set its size, in pixels (`{width=200}`), percent (`{width=50%}`), or other units (`in`, `cm`, `mm`, `pt`, `em`). Give only one side to keep the image's proportions.
- **Figure captions** — An image alone in its paragraph that has alt text and is wider than 128 pixels is shown as a figure, with the alt text as a caption below it. Two or more images in the same paragraph are shown side by side, each with its own caption; `{width=32%}` sizes an image within the row. Images 128 pixels wide or less stay plain images, also within a row. `<br>` in the alt text starts a new caption line, and footnote references (`[^1]`) in the alt text become footnote links.
- **Lightbox viewer** — Right-click an image or a Mermaid diagram to open it in a lightbox. Every image opens scaled to fill the window, small ones included. Zoom in and out with the buttons or the mouse wheel, drag to pan, use the fit button to fit it to the window again, and click **Download** to save the image or diagram (diagrams save as SVG).
- **Emoji** — Emoji, including symbols such as ✔️ and ⚠️ that fonts often draw in black and white, are shown as color Twemoji images. Unknown `:shortcodes:` get an orange squiggly underline in the editor; right-click one for similar valid shortcodes.
- **Keyboard symbols** — Symbols such as ⌘ ⇧ ⌥ ⌃ are drawn as small images, so they display and print correctly even in fonts that lack them.

<div style="text-align: center;">

![Lightbox Viewer](assets/Lightbox.png){width=75%}

</div>

### Links in the Preview

- **Web links** open in your default browser.
- **Links to headings** (`[Section](#section)`) move both the editor and the preview to that heading. Following one turns off synchronized scrolling; use Search menu -> [Go Back](#go-back) to return.
- **Links to other documents** such as `[text](other.md)` or `[text](docs/other.md#section)` open that document and jump to the heading. If the document is already open in a window, that window comes to the front with its editor focused instead of opening a second copy. Links to other kinds of local files open them in the system's default app.

### Synchronized Scrolling

When enabled (via the toolbar toggle), the preview scrolls to match your position in the editor, keeping your current section visible in both panes.

### Performance

For large files, preview updates are debounced (500ms delay after you stop typing) to maintain editor responsiveness. Syntax highlighting in the editor is disabled for files over 1 MB.

---

## AI Writing Assistant

PurplePlatypus includes an AI chat panel. You connect it to a large language model (LLM) service of your choice, and it can read your current document, suggest changes you can review, search the web, and work with files in a folder you choose. PurplePlatypus does not include an AI service of its own: you supply an account and an API key with a vendor (or run a local model with Ollama, or use the Kiro CLI installed on your computer).

### Opening the Chat Panel

Show or hide the chat panel with the **AI** toolbar button or **Help -> AI Assistant**. The panel sits at the right edge of the window and has three parts:

- The **conversation** at the top.
- The **input box** at the bottom, with **Send** and **Clear** buttons.
- A **status area** under the input box that shows how much text is being sent and the folder the AI may use.

![AI Assistant panel with the message box, Send and Clear buttons](assets/aichat_panel.png)

### Setting Up a Vendor and API Key

Open **Help -> AI Settings...** (on Windows and Linux it is also in the **PurplePlatypus** menu). The **AI Settings** dialog has an **LLM Connection** section:

| Field | What to enter |
|-------|---------------|
| **Vendor** | The company or service that provides the model. |
| **Model** | The model to use. After you pick a vendor and enter an API key, the list is filled in from the vendor automatically. You can also type a model name. |
| **API Key** | The secret key from your vendor account. It is shown as dots. |
| **Endpoint** | Shown only for the **Generic OpenAI API** vendor. The base URL of an OpenAI-compatible server, for example `http://myserver:8000/v1`. |
| **Kiro CLI path** | Shown only for the **Kiro CLI** vendor. Leave it empty to find `kiro-cli` automatically. See [Using Kiro CLI](#using-kiro-cli). |
| **Tools Kiro may use without asking** | Shown only for the **Kiro CLI** vendor. A comma-separated list of Kiro's tool names, `read_file,grep_search` by default. |
| **Get API key...** | A link that opens the vendor's page for creating a key. Not shown for Generic and Generic OpenAI API. |
| **Configure...** | Shown only for the **Generic** vendor. Opens the YAML editor described under [Generic (YAML) Vendor](#generic-yaml-vendor). |

Steps:

1. Choose a **Vendor**. Changing the vendor clears the API Key field and the model list.
2. Click **Get API key...** if you need a key, sign in at the vendor's site, create a key, and copy it.
3. Paste the key into **API Key**. Half a second after you stop typing, PurplePlatypus asks the vendor for its list of models and fills in **Model**.
4. Choose a **Model** and click **OK**.

![AI Settings dialog](assets/AISettingsDialog.png){width=50%}

The model list is only fetched when an API key is present. The exceptions are **Ollama**, **Generic OpenAI API** and **Kiro CLI**, which are fetched without a key. If the list stays empty, check the key, the endpoint, and your network connection; you can still type a model name into the **Model** field by hand.

Clicking **OK** saves your settings and the next message you send uses the new vendor, model, and key. **Cancel** discards the changes.

### Supported Vendors

| Vendor | How it connects | Notes |
|--------|-----------------|-------|
| Alibaba | OpenAI-compatible | |
| Amazon Bedrock | OpenAI-compatible | |
| Anthropic | Native Anthropic API | |
| Cerebras | OpenAI-compatible | |
| DeepSeek | OpenAI-compatible | |
| Generic | YAML-configured | For custom or corporate APIs. See below. |
| Generic OpenAI API | OpenAI-compatible, custom endpoint | Enter the **Endpoint**. |
| Google | OpenAI-compatible | |
| Groq | OpenAI-compatible | |
| IBM watsonx | OpenAI-compatible | |
| Kiro CLI | Runs the `kiro-cli` program on your computer | Uses your `kiro-cli` login, or an API key. Kiro uses its own tools. See below. |
| Meta | OpenAI-compatible | |
| Microsoft Azure | OpenAI-compatible | The built-in address contains the placeholder `YOUR_RESOURCE_NAME`. Use **Generic** or **Generic OpenAI API** with your own resource address. |
| Mistral | OpenAI-compatible | |
| Moonshot AI | OpenAI-compatible | |
| Ollama (local) | OpenAI-compatible | Talks to `http://localhost:11434/v1`. Runs models on your own computer; no API key is needed. |
| OpenAI | OpenAI-compatible | |
| Perplexity | OpenAI-compatible | |
| xAI | OpenAI-compatible | |

The default vendor and model for a new installation are **OpenAI** and `gpt-4o`.

### Using a Local Model with Ollama

1. Install and start [Ollama](https://ollama.com) and download a model (for example `ollama pull qwen3`).
2. In **AI Settings...**, choose **Ollama (local)**. Leave **API Key** empty.
3. Choose one of your installed models in **Model**.

Models that do not support tool calls (for example some small models) answer without web search, files, or commands.

### Using Kiro CLI

The **Kiro CLI** vendor runs the [Kiro CLI](https://kiro.dev/docs/cli/) installed on your computer, with no window of its own, once for each message you send.

1. Install Kiro CLI and sign in once in a terminal with `kiro-cli login`.
2. In **AI Settings...**, choose **Kiro CLI**. Leave **API Key** empty to use that login. The **Model** list is filled in from `kiro-cli` (for example `auto` and the Claude models); leave it empty to use Kiro's default.
3. Click **OK**.

Instead of signing in, you can paste a Kiro API key (see [Kiro headless mode](https://kiro.dev/docs/cli/headless/)). It is passed to `kiro-cli` as the `KIRO_API_KEY` environment variable, never on its command line. If `kiro-cli` is already signed in, it uses that login and ignores the key; AI Settings warns you when that happens. Run `kiro-cli logout` to use the key.

PurplePlatypus looks for `kiro-cli` in `~/.local/bin`, `/opt/homebrew/bin`, `/usr/local/bin` and the folders on your `PATH`, or in the `KIRO_CHAT_CLI_BIN` environment variable. If it is somewhere else, enter its full path in **Kiro CLI path**.

**Tools.** Kiro is an agent with its own tools, so the [agent tools](#agent-tools) described below, and their **Allow** and **Deny** buttons, are not used. Kiro runs in the chat's working folder (the open document's folder, or the one chosen with **Set Directory...**), or in an empty folder when there is none. Because nobody is there to approve a request, Kiro can only use the tools listed in **Tools Kiro may use without asking**; it is refused anything else. The default, `read_file,grep_search`, lets it read and search files but not change them or run commands. Add `fs_write` to let it edit files, or enter `*` to allow every tool, including running commands. Leave the field empty to allow no tools.

**Conversation.** The first message of a chat sends the instructions and your message. Each later message is sent on its own and continues the same Kiro session, so Kiro remembers the conversation. After **Clear**, a cancelled request or an error, the next message starts a new session with the whole conversation so far. A request stops after 30 minutes. Kiro CLI sends text only.

### Generic (YAML) Vendor

Choose **Generic** and click **Configure...** to open the **Generic Vendor Configuration** window, a text editor holding a YAML description of your service's HTTP API. Use it for custom, corporate, or non-OpenAI APIs.

- **URI, Method, Headers, Body** describe the request. Variables you can use are `${AUTH_TOKEN}` (your API key, or the token fetched by the optional `Auth` section), `${MODEL}`, `${PROMPT}` (the current message), `${MESSAGES}` (the whole conversation as a JSON list), `${MESSAGES_NO_SYSTEM}`, `${SYSTEM_PROMPT}`, and `${GUID}` (a conversation ID that is renewed when you click **Clear**).
- **ConversationMode** is `single-shot` (the server keeps the history; only the current prompt is sent with the GUID) or `multi-turn` (the whole history is sent each time).
- **Response: ContentPath** says where the answer is in the reply, for example `choices[0].message.content`.
- **Models** describes how to list models. **Embedding** optionally names an embedding endpoint.
- **Auth** optionally exchanges your API key for a temporary access token (OAuth or IBM IAM style) and caches it until it expires.
- **TrustStore** optionally names a certificate store for corporate proxies or self-signed certificates.

Click **OK** to save, **Cancel** to discard, or **Reset to Defaults** to restore the template. The configuration is stored in `~/.config/glowingcat/generic.yml`. The first time the chat panel runs, it also copies example configurations for Amazon Bedrock, Anthropic, IBM watsonx, Microsoft Azure, and OpenAI into a folder named **AI Config Examples** on your Desktop (if you have a Desktop folder and the folder does not already exist).

With the Generic vendor the AI answers in plain chat only; the agent tools listed below are not used.

### Web Search (Optional)

The AI can search the web only after you set up a search provider. In **AI Settings...** under **Web Search**:

1. Choose a **Provider**: **Brave Search** or **Tavily**.
2. Click **Get API key...** to open the provider's key page, then paste the key into **API Key**.

Until a key is entered, web search is off for the AI. Each provider keeps its own key.

### Appearance

The **Appearance** section of the dialog controls **Font** and **Size** for the conversation, **Code Font** and **Code Size** for code blocks, and the colors of the **User Bubble** and **AI Bubble** with their **Text** colors. Click a color swatch to open a color chooser. The chat colors are saved with the AI settings, not with PurplePlatypus's own Settings.

### Talking to the AI

Type in the input box and press **Enter** to send. Press **Shift+Enter** to start a new line. **Clear** erases the conversation (and starts a new conversation ID for Generic vendors). While the AI is working, a **Thinking...** indicator with a cancel button (✕) appears; click it to stop the request.

Each message you send also carries, for that one request only:

- The current date and time.
- The current document's path and text (see [Limits](#limits)).

The conversation history keeps only your own words and the AI's answers, not this extra context.

Responses are formatted for reading:

- Markdown, including headings, lists, tables, task lists, strikethrough, and links.
- Syntax-highlighted code blocks. Blocks longer than 15 lines start collapsed, with a **Show** / **Hide** control.
- Math written between `$...$`, `$$...$$`, `\(...\)` or `\[...\]`, rendered with MathJax.
- Mermaid diagrams written in a code block labeled `mermaid`.
- Emoji shortcodes such as `:tada:`, subscript `~x~`, superscript `^x^`, and GitHub-style callouts such as `> [!NOTE]`.
- A **copy** button on each answer that copies the raw Markdown. Code blocks have their own copy button.
- Images and diagrams can be opened in a lightbox viewer.
- Light and dark themes follow the app's theme. Right-click an image or diagram to open it in the lightbox.

Select text in the conversation and use Edit -> Copy (**Cmd+C** / **Ctrl+C**) to copy it. If the chat view cannot start its embedded browser component, a basic text view is used instead and code blocks have no highlighting, copy buttons, or Show/Hide.

The AI's replies and the chat panel follow PurplePlatypus's display language (English, German, French, Italian, Japanese, Spanish, or Chinese; see [Supported Languages (UI)](#supported-languages-ui)).

### Changing Your Document

The AI can propose edits to the open document in two ways.

- **Reviewable changes.** For most edits the AI returns a unified diff. The chat shows each changed region as a preview (added lines are marked, with counts such as *Change 1 (+3/-1)*) and **Accept** and **Reject** buttons. **Accept** applies the changes to the document; **Reject** discards them. If a diff cannot be applied cleanly, you see a **Diff Error** message; ask the AI to regenerate the changes.
- **Full replacement.** When the AI answers with a complete new version of the text, it is applied to the document immediately, with no Accept/Reject step, and the chat shows the AI's explanation (or "Updated the source code."). Use **Edit -> Undo** to go back.

![Proposed change with Accept and Reject – suggested file: assets/aichat_accept_reject.png](assets/aichat_accept_reject.png)

### Agent Tools

When the vendor and model support tool calls (OpenAI-compatible vendors and Anthropic), the AI can use these tools. **Kiro CLI** uses its own tools instead; see [Using Kiro CLI](#using-kiro-cli). Each call appears in the chat as a card showing what was requested and the result.

| Tool | What it does | Asks first? |
|------|--------------|-------------|
| Web search | Searches the web with Brave Search or Tavily (needs a key). Returns titles, links, and snippets. | No |
| Web fetch | Downloads an `http` or `https` page and returns its text (first 30,000 characters). | No |
| List directory | Lists files and folders in the working folder (up to 500 entries). | No |
| Read file | Reads a text file in the working folder (first 60,000 characters). | No |
| Write file | Creates or overwrites a text file in the working folder. | **Yes** |
| Run command | Runs a shell command in the working folder, with a 120-second time limit. Output is cut at 20,000 characters. | **Yes** |

When approval is needed, the card offers three buttons:

- **Allow** - allow this one call.
- **Always** - allow this tool for the rest of the current session.
- **Deny** - refuse the call. The AI is told it was denied.

![Tool approval card – suggested file: assets/aichat_tool_card.png](assets/aichat_tool_card.png)

**Working folder.** File tools and commands work only inside one folder, shown in the status area as **Folder: ...**. It starts as the folder of the open document. If nothing is saved yet it shows *Folder: none (save the document or click Set Directory)*. Click **Set Directory...** to choose another folder; that choice lasts for the session. Paths that lead outside the folder, including through `..` or symbolic links, are refused. These locations are always refused: `~/.config/glowingcat`, `~/.ssh`, `~/.aws`, `~/.gnupg`, and `~/Library/Keychains`. If no folder is available, the file tools and commands are unavailable, but web fetch still works.

A single request stops after 25 rounds of tool calls ("Stopped after 25 tool steps without a final answer."). If the model rejects tool calls, the chat shows "This model doesn't support tools, so it is answering without web search, files or commands." and later requests skip tools.

### Limits

- The status line shows `Document: N bytes` and `System: N bytes  RAG: N bytes`, so you can see how much is being sent. When a document is over 20,000 characters it shows `(truncated to 20,000 for LLM)`. In PurplePlatypus the text really is shortened: see [PurplePlatypus Specifics](#purpleplatypus-specifics).
- The Anthropic client asks for up to 128,000 output tokens.
- Tool limits are listed in the table above.
- You are responsible for any usage charges from your vendor. A long conversation is resent each turn, so costs grow as the conversation does; use **Clear** to start fresh.

### Privacy and What Is Sent

- Your messages, the current document text, any extra context from the app, and your conversation are sent to the vendor you selected (or to your own server for Ollama and custom endpoints). Check your vendor's privacy and retention terms before sending confidential material.
- The **Web fetch** tool contacts whatever site the AI asks for, and **Web search** sends the search text to Brave Search or Tavily.
- API keys are stored in `~/.config/glowingcat/ai-settings.json`. The folder and the files in it are readable only by your user account (on systems that support file permissions), and the AI's file tools can never read that folder. The keys are stored as plain text, so do not copy or share the file.
- For troubleshooting, the app writes the most recent system prompt, request, and response as plain-text files named `glowingcat-ai-system-prompt.md`, `glowingcat-ai-prompt.md`, and `glowingcat-ai-response.md` in `~/.config/glowingcat`. They stay on your computer, can contain your document text, and are overwritten by the next request.
- With **Kiro CLI**, the same information goes to Kiro's service through the `kiro-cli` program, and Kiro can read the files in the chat's working folder with the tools you allow.
- If you use a corporate or self-hosted model, the Generic vendor lets you send data only to your own server.

### Troubleshooting AI Chat

| Symptom | What to try |
|---------|-------------|
| Model list is empty | Check the API key and, for Generic OpenAI API, the Endpoint. Check that you are online. You can type a model name by hand. |
| *Error (...)* shown in the chat | The vendor rejected the request. The message includes the error type and text, for example an invalid key, an unknown model, or an exhausted quota. |
| *Failed to apply diff* | Ask the AI to regenerate the change. |
| Code blocks have no colors or buttons | The embedded browser component could not start, so the basic renderer is in use. The console shows the reason. |
| The AI cannot search the web | Choose a provider and enter its API key under **Web Search** in AI Settings. |
| *kiro-cli was not found* | Install Kiro CLI, or enter its full path in **Kiro CLI path** in AI Settings. |
| *kiro-cli failed (exit ...)* | The message includes Kiro's own error. Run `kiro-cli whoami` in a terminal to check that you are signed in, or check the API key. |
| The AI cannot read or write files | Save the document or click **Set Directory...** to choose a working folder, and check that the model supports tool calls. |

### PurplePlatypus Specifics

- **Edit -> Improve Writing (AI)** (⌥⌘I / Ctrl+Alt+I) sends the selected text, or the whole document if nothing is selected, with a ready-made request to fix grammar, spelling, clarity, and flow while keeping the meaning and Markdown structure. With a selection, the AI is sent only that text, never the rest of the document, and only the selection is replaced. The result comes back as a reviewable change in the chat panel, with **Accept** and **Reject** buttons.
- Good requests: drafting paragraphs, sections, lists, or tables; improving grammar, clarity, and tone; adding Markdown formatting; suggesting how to organize the document; and writing blog posts, documentation, and READMEs.
- For large documents the AI uses unified diffs instead of full replacements, which reduces token use and response time. Each change is previewed in its own block showing the resulting text, with added lines in bold.
- Documents over 20,000 characters are shortened before sending: the AI receives about 10,000 characters on each side of the caret with a note of what was omitted, and a notice appears once.
- The working folder starts as the folder of the open document.
- The registration reminder (splash screen) can appear after every 10th message you send until a license is entered; see [Obtaining a License and Entering It in the License Dialog](#obtaining-a-license-and-entering-it-in-the-license-dialog).
- The Dark Mode toolbar toggle switches the chat panel's theme too.

---

## Spell Checking

PurplePlatypus includes live spell and grammar checking powered by LanguageTool.

### Enabling Spell Check

Toggle spell checking using the **Spell Check** button in the toolbar. When enabled:

- Spelling mistakes get a red squiggly underline, and grammar and style issues a blue one.
- Right-click a misspelled word for suggestions and **Add to Dictionary**.
- Right-click a grammar issue to see LanguageTool's explanation and suggested fixes.
- The check runs automatically after a short delay (500ms) when you stop typing.

### Markdown-Aware Filtering

The spell checker skips Markdown syntax elements so you won't get false positives on:

- Code blocks and inline code
- URLs and links
- Image references
- YAML front matter
- HTML tags

### Language Support

PurplePlatypus supports **31 spell-check languages**. English is bundled; all other languages are downloaded on demand from Maven Central the first time you select them.

Available languages:

| Code | Language | Code | Language |
|------|----------|------|----------|
| ar | Arabic | km | Khmer |
| ast | Asturian | nl | Dutch |
| be | Belarusian | fa | Persian |
| br | Breton | pl | Polish |
| ca | Catalan | pt | Portuguese |
| crh | Crimean Tatar | ro | Romanian |
| da | Danish | ru | Russian |
| de | German | sk | Slovak |
| el | Greek | sl | Slovenian |
| en | English (American) | sv | Swedish |
| eo | Esperanto | ta | Tamil |
| es | Spanish | tl | Tagalog |
| fr | French | uk | Ukrainian |
| ga | Irish | zh | Chinese |
| gl | Galician | | |
| it | Italian | | |
| ja | Japanese | | |

Change the spell-check language in PurplePlatypus menu -> Settings -> Spell Check Language.

### Style Checks

Turn on **Enable style & grammar checks (picky mode)** in Settings to also flag style issues such as wordiness and redundancy, not just spelling and basic grammar.

### User Dictionary

Right-click a highlighted word and choose "Add to Dictionary" to add it to your personal dictionary. User dictionary entries are stored in `~/.config/glowingcat/purpleplatypus/user-dictionary.txt`.

---

## Import and Export

### Import

Import files into the editor by converting them to Markdown:

| Format | Menu Item |
|--------|-----------|
| HTML | File menu -> Import -> HTML |
| Plain Text | File menu -> Import -> Plain Text |
| RTF | File menu -> Import -> RTF |
| Word Document (.docx) | File menu -> Import -> Word Document |

### Export

Export your Markdown to various formats:

| Format | Shortcut | Description |
|--------|----------|-------------|
| HTML | ⇧⌥⌘L / Ctrl+Alt+Shift+L | Fully styled HTML with CSS; see [HTML Export Options](#html-export-options) |
| PDF | ⇧⌥⌘P / Ctrl+Alt+Shift+P | Print-quality PDF (URLs shown in parentheses); asks for an optional [stylesheet](#custom-stylesheets), and whether to embed PurplePlatypus's own |
| TextBundle | ⇧⌥⌘B / Ctrl+Alt+Shift+B | .textbundle package with images in assets/ |
| TextPack | ⇧⌥⌘Z / Ctrl+Alt+Shift+Z | Compressed .textpack (zipped TextBundle) |
| RTF | ⇧⌥⌘R / Ctrl+Alt+Shift+R | Rich Text with headings, bold, italic, lists |
| Word Document | ⇧⌥⌘W / Ctrl+Alt+Shift+W | .docx; see [Word Export](#word-export) |
| Plain Text | ⇧⌥⌘T / Ctrl+Alt+Shift+T | Formatting stripped |

### HTML Export Options

Before asking for the file name, Export HTML asks which of these options to use:

- **Self-Contained** — Turns on the five options below, so the file opens offline without loading anything from the web
  - **Embed Images** — Local PNG, JPEG, GIF, WebP, and BMP images are written into the file
  - **Embed SVG Images** — SVG images, local or on the web, are written into the page as SVG markup (with scripts and event handlers removed); otherwise they stay image links
  - **Embed Imported Stylesheets** — Local stylesheets loaded with `@import` are written into the file
  - **Convert Math to MathML** — Formulas are converted to MathML, which browsers display without MathJax
  - **Convert Mermaid Diagrams to SVG** — Diagrams are drawn during the export and written into the file as SVG
- **Convert .md links to .html** — Links to `.md` and `.markdown` files are changed to `.html`, keeping any `#heading`
- **Embed PurplePlatypus Stylesheet** — On by default. Turn it off to leave out every PurplePlatypus style: the built-in style (`preview.css`, or `preview_dark.css` in dark mode), your font settings, and the styles for emoji, keyboard symbols, code highlighting, and the lightbox. Only your custom stylesheet applies, or the browser's defaults if you have none. Without its styles the lightbox can't work, so it isn't included. Emoji images have no size without a style, so add a rule such as `img.emoji { height: 1.2em; }` to your stylesheet. Math (MathML) and Mermaid diagrams keep the styling they are generated with, and a `{width=…}` or `{height=…}` size stays on its image. The PDF export dialog has the same checkbox.
- **Custom stylesheet** — A CSS file added after the built-in style; see [Custom Stylesheets](#custom-stylesheets). The field starts with the stylesheet from Settings; click **Clear** to export with only the built-in style. The file's CSS is written into the page, so the exported file doesn't need the stylesheet next to it. Relative `url(...)` references in it are left as written, so use web addresses or `data:` URLs for fonts and images, or keep them in the same relative place next to the HTML file.

<div style="text-align: center;">

![Export HTML Dialog](assets/ExportHTMLDialog.png){width=50%}

</div>

Emoji are always downloaded and embedded; downloads are cached so later exports work offline. When the document has images or diagrams, the lightbox is included, so right-click works in the exported page too.

### Word Export

Word export produces a `.docx` with:

- Real Heading 1–6 styles, which appear in Word's Navigation pane, and working links to headings
- Full-width tables with borders, shaded repeating header rows, and column alignment
- Images at their natural size, or the size from `{width=…}` / `{height=…}`, scaled down to fit the page
- SVG images and Mermaid diagrams embedded as SVG, so they stay sharp in Word 2016 and later, with a PNG fallback for older versions
- Captions under images, the same as figure captions in the preview
- Inline and display math converted to Word equations
- Emoji, `~subscript~`, and `^superscript^`

The export runs in the background, so you can keep editing while diagrams are drawn.

### Command-Line Export

The `purpleplatypus-export` program runs the same exports without opening the editor. The output format comes from the output file's extension (`.html`, `.htm`, `.pdf`, `.docx`, `.rtf`, `.txt`, `.textbundle`, `.textpack`):

```bash
purpleplatypus-export -i notes.md -o notes.html --self-contained
purpleplatypus-export -i notes.md -o notes.docx
```

| Option | Effect |
|--------|--------|
| `--self-contained` | All five embedding options |
| `--embed-images` | Embed Images |
| `--embed-svg` | Embed SVG Images |
| `--embed-styles` | Embed Imported Stylesheets |
| `--mathml` (or `--embed-math`) | Convert Math to MathML |
| `--mermaid-svg` | Convert Mermaid Diagrams to SVG |
| `--convert-links` | Convert .md links to .html |
| `--css FILE` | Stylesheet for HTML and PDF, instead of the one in Settings (`--css=` with no file uses only the built-in style) |
| `--no-builtin-css` | Leave out all PurplePlatypus styles (HTML and PDF); your `--css` or Settings stylesheet is still used |
| `--light`, `--dark` | Theme for HTML and PDF (default: your setting) |
| `-h`, `--help` / `--version` | Show help or the version |

Options may start with one dash or two. The input can be a Markdown or text file, or a `.textbundle` folder, and fonts come from your settings. Converting math or diagrams, and PDF export, need a graphical session; PDF export also needs a printer installed, because it prints to a file. The program is installed next to the app:

| Platform | Location |
|----------|----------|
| macOS | `/Applications/PurplePlatypus.app/Contents/MacOS/purpleplatypus-export` |
| Windows | `purpleplatypus-export.exe` in the install folder |
| Linux | `/opt/purpleplatypus/bin/purpleplatypus-export` |

### Publishing to WordPress

The [PurplePlatypus Markdown Importer](https://github.com/richlesh/purpleplatypus-markdown-importer) plugin imports PurplePlatypus Markdown into WordPress posts and pages from the block editor, with the same Markdown extras, image captions, and lightbox. Choose a Markdown file with its images, a folder, a ZIP file, or a TextPack exported from PurplePlatypus. It requires WordPress 7.2 and PHP 8.3 or newer.

### TextBundle and TextPack

**TextBundle** is a standard package format that bundles your Markdown file with its images:

- The Markdown content is stored as `text.md`
- Images are copied into an `assets/` subfolder (preserving any subfolder hierarchy)
- An `info.json` metadata file is included

**TextPack** is a compressed (zipped) TextBundle for easy sharing. Files opened from a TextPack cannot be saved directly back; use Save As or Export instead.

---

## Printing

| Action | Shortcut |
|--------|----------|
| Page Setup | — |
| Print | ⌘P / Ctrl+P |

Printing uses the native system print dialog. In the PDF output, links include the URL in parentheses for readability in print.

---

## Window Management

### Multi-Window

PurplePlatypus supports multiple editor windows. Each File menu -> New (⌘N) opens a new window. The application exits when the last window is closed.

### Window Menu Items

| Action | Shortcut |
|--------|----------|
| Minimize | ⌘M / Ctrl+M |
| Zoom | — |
| Previous Window | ⇧⌘, / Ctrl+Shift+, |
| Next Window | ⇧⌘. / Ctrl+Shift+. |
| Cascade All | — |
| Tile All | — |

The Window menu also lists all open windows; select one to bring it to the front. The window's editor takes keyboard focus, so you can type right away. Following a link to a document that is already open in a window (see [Links in the Preview](#links-in-the-preview)) does the same.

---

## Help Menu Items

| Item | What it does |
|------|--------------|
| Online Documentation | Opens this guide on the web |
| Contact Support... | Opens the support contact form |
| Submit a Bug Report... | Opens the GitHub issue tracker |
| Submit Feature Request... | Opens the GitHub issue tracker |
| Purchase License Key... | Opens the store page |
| License Key... | Enter your license key (see [Obtaining a License](#obtaining-a-license-and-entering-it-in-the-license-dialog)) |
| Check for Updates... | Checks whether a newer version is available |
| AI Settings... | Opens the AI settings (see [Setting Up a Vendor and API Key](#setting-up-a-vendor-and-api-key)) |
| AI Assistant | Shows or hides the AI chat panel |

---

## Settings

Open Settings from PurplePlatypus menu -> Settings... (on all platforms).

### Fonts

| Setting | Default |
|---------|---------|
| Markdown Source font | Monospaced, 14pt |
| Preview Text font | SansSerif, 14pt |
| Preview Code font | Monospaced, 13pt |

### Editor

| Setting | Default |
|---------|---------|
| Selection Color | #B482FF (purple) |
| Use Tabs | Off (spaces) |
| Spaces for Tab | 4 |
| Spell Check Language | English |
| Enable style & grammar checks (picky mode) | Off |
| Keep recovery copies and version history | On |

### Appearance

| Setting | Default |
|---------|---------|
| Button Highlight Color | #B482FF (purple) |
| Language | System default |

<div style="text-align: center;">

![Settings Dialog](assets/SettingsDialog.png){width=50%}

</div>

### Preview Stylesheet

| Setting | Default |
|---------|---------|
| Preview Stylesheet | None (built-in style only) |

Click **Choose...** to pick a CSS file, or **Clear** to go back to the built-in style. The stylesheet applies to the preview, HTML export, and PDF export in all open windows, and OK is refused if the file can't be found. See [Custom Stylesheets](#custom-stylesheets).

### Custom Stylesheets

A custom stylesheet restyles the preview and the HTML and PDF exports without touching the built-in style. Set one for everything in Settings, or choose a different one for a single HTML or PDF export in the export dialog. (Word, RTF, and plain text exports don't use stylesheets.)

Both export dialogs also have an **Embed PurplePlatypus Stylesheet** checkbox. Turn it off to leave every PurplePlatypus style out of that export, and use only your stylesheet, or the browser's defaults if you have none. This affects only the export; the preview and your settings don't change.

How it works:

- The CSS file is added after the built-in style, so your rules win when they have the same specificity. To change something the built-in style already sets, write a rule for the same element, or make yours more specific.
- Local `@import` rules in your file are written into the page, relative to the stylesheet's own folder. Imports of web addresses are kept as they are.
- In dark mode the page's `body` has the class `dark-mode`; write `body.dark-mode h1 { ... }` for dark-mode rules.
- The preview picks up a changed file when you press **Reload** in the toolbar; after changing the setting in Settings, all open windows update at once.
- A file that is missing or unreadable is ignored in the preview, and an export refuses it with a message.

A small example:

```css
body { max-width: 42em; margin: 0 auto; font-family: Georgia, serif; }
h1, h2, h3 { font-family: "Helvetica Neue", sans-serif; color: #5b2a86; }
body.dark-mode h1, body.dark-mode h2, body.dark-mode h3 { color: #c9a7ff; }
blockquote { border-left: 4px solid #b482ff; }
```

![Preview with demo/lavender.css applied – suggested file: assets/custom_stylesheet_preview.png](assets/custom_stylesheet_preview.png)


In a saved HTML export, relative `url(...)` references in your stylesheet are kept as written. In the preview and in PDF export they are read relative to the stylesheet's folder.

### Window State

PurplePlatypus automatically saves and restores:

- Window size and position
- Split pane divider positions
- Preview pane visibility
- AI panel visibility
- Dark mode state

---

## Keyboard Shortcuts

> On macOS, ⌘ is the Command key. On Windows and Linux, use Ctrl instead. ⇧ = Shift, ⌥ = Alt/Option.

### File

| Action | macOS | Windows/Linux |
|--------|-------|---------------|
| New | ⌘N | Ctrl+N |
| Open | ⌘O | Ctrl+O |
| Close | ⌘W | Ctrl+W |
| Save | ⌘S | Ctrl+S |
| Save As | ⇧⌘S | Ctrl+Shift+S |
| Print | ⌘P | Ctrl+P |
| Quit | ⌘Q | Ctrl+Q |

### Edit

| Action | macOS | Windows/Linux |
|--------|-------|---------------|
| Undo | ⌘Z | Ctrl+Z |
| Redo | ⌘Y | Ctrl+Y |
| Cut | ⌘X | Ctrl+X |
| Copy | ⌘C | Ctrl+C |
| Paste | ⌘V | Ctrl+V |
| Paste as Plain Text | ⇧⌘V | Ctrl+Shift+V |
| Improve Writing (AI) | ⌥⌘I | Ctrl+Alt+I |
| Convert Pandoc Table | ⌥⌘P | Ctrl+Alt+P |
| Convert to Wikipedia Link | ⌥⌘W | Ctrl+Alt+W |
| Create/Update Table of Contents | ⌥⌘C | Ctrl+Alt+C |
| Format Table | ⌥⌘T | Ctrl+Alt+T |
| Validate Links | ⌥⌘L | Ctrl+Alt+L |

### Search

| Action | macOS | Windows/Linux |
|--------|-------|---------------|
| Find | ⌘F | Ctrl+F |
| Replace | ⌘R | Ctrl+R |
| Find in Preview | ⇧⌘F | Ctrl+Shift+F |
| Go to Line | ⇧⌘J | Ctrl+Shift+J |
| Go Back | ⌘K | Ctrl+K |

### Markdown Formatting

| Action | macOS | Windows/Linux |
|--------|-------|---------------|
| Bold | ⌘B | Ctrl+B |
| Italic | ⌘I | Ctrl+I |
| Underline | ⌘U | Ctrl+U |
| Center | ⇧⌘C | Ctrl+Shift+C |
| Link | ⌘L | Ctrl+L |
| Image | ⌘G | Ctrl+G |
| Table | ⌘T | Ctrl+T |
| Footnote | ⇧⌥⌘F | Ctrl+Alt+Shift+F |
| Inline Code | ⌥⌘\` | Ctrl+Alt+\` |
| Block Code | ⇧⌥⌘\` | Ctrl+Alt+Shift+\` |
| Inline Math | ⌥⌘M | Ctrl+Alt+M |
| Block Math | ⇧⌥⌘M | Ctrl+Alt+Shift+M |
| Block Quote | ⇧⌘B | Ctrl+Shift+B |
| Ordered List | ⇧⌘O | Ctrl+Shift+O |
| Unordered List | ⇧⌘U | Ctrl+Shift+U |
| Task List | ⇧⌘T | Ctrl+Shift+T |
| Heading 1–6 | ⌘1–⌘6 | Ctrl+1–Ctrl+6 |
| Increase Heading | ⌥⌘. | Ctrl+Alt+. |
| Decrease Heading | ⌥⌘, | Ctrl+Alt+, |
| Horizontal Rule | ⌘- | Ctrl+- |

### Export

| Action | macOS | Windows/Linux |
|--------|-------|---------------|
| Export HTML | ⇧⌥⌘L | Ctrl+Alt+Shift+L |
| Export PDF | ⇧⌥⌘P | Ctrl+Alt+Shift+P |
| Export TextBundle | ⇧⌥⌘B | Ctrl+Alt+Shift+B |
| Export TextPack | ⇧⌥⌘Z | Ctrl+Alt+Shift+Z |
| Export RTF | ⇧⌥⌘R | Ctrl+Alt+Shift+R |
| Export Word | ⇧⌥⌘W | Ctrl+Alt+Shift+W |
| Export Plain Text | ⇧⌥⌘T | Ctrl+Alt+Shift+T |

### Window

| Action | macOS | Windows/Linux |
|--------|-------|---------------|
| Minimize | ⌘M | Ctrl+M |
| Previous Window | ⇧⌘, | Ctrl+Shift+, |
| Next Window | ⇧⌘. | Ctrl+Shift+. |

---

## File Locations

| File | Location | Purpose |
|------|----------|---------|
| App settings | `~/.config/glowingcat/purpleplatypus-settings.json` | Editor settings, fonts, appearance, window state, recent files |
| AI settings | `~/.config/glowingcat/ai-settings.json` | LLM vendor, model, API key, web search provider and key, AI fonts, chat colors |
| Generic vendor config | `~/.config/glowingcat/generic.yml` | Custom LLM API configuration |
| User dictionary | `~/.config/glowingcat/purpleplatypus/user-dictionary.txt` | Custom words added to spell checker |
| Language packs | `~/.config/glowingcat/purpleplatypus/languages/` | Downloaded LanguageTool language JARs |
| Emoji cache | `~/.config/glowingcat/purpleplatypus/emoji-cache/` | Emoji images downloaded for HTML export |
| Autosave | `~/.config/glowingcat/purpleplatypus/autosave/` | Recovery copies of unsaved work and snapshots of saved versions |

The `~/.config/glowingcat` folder and its settings files are readable only by your user account, because the AI settings can contain API keys. Settings files from older versions, stored directly in your home folder, are moved here automatically the first time the app runs.

---

## Platform Support

| Platform | Preview Engine | Status |
|----------|----------------|--------|
| macOS ARM64 | JavaFX WebView | Full support |
| Windows x64 | JavaFX WebView | Full support |
| Windows ARM64 | Swing JEditorPane | Reduced (no MathJax/Mermaid/advanced CSS) |
| Linux x64 | JavaFX WebView | Full support |
| Linux ARM64 | JavaFX WebView | Full support |

### Platform-Specific Notes

**macOS:**
- Menu bar is displayed in the system menu bar
- About, Settings, and Quit are in the PurplePlatypus menu; AI Settings and License Key are in the Help menu
- Native file dialogs
- Command (⌘) key shortcuts

**Windows:**
- Native Windows look and feel
- PurplePlatypus menu contains About, Settings, AI Settings, License Key, and Quit (AI Settings and License Key are also in the Help menu)

**Linux:**
- GTK look and feel
- Same menu structure as Windows

### Preview Fallback

On platforms where JavaFX WebView is unavailable (e.g., Windows ARM64), the preview gracefully falls back to a Swing-based HTML renderer. This provides basic rendering but without MathJax, Mermaid diagrams, or advanced CSS styling.

---

## Supported Languages (UI)

PurplePlatypus's user interface is localized in 7 languages:

| Code | Language |
|------|----------|
| en | English (default) |
| es | Spanish (Español) |
| fr | French (Français) |
| de | German (Deutsch) |
| it | Italian (Italiano) |
| ja | Japanese (日本語) |
| zh | Simplified Chinese (中文) |

Change the UI language in PurplePlatypus menu -> Settings... -> Language. A restart is required for the change to take effect.

---

## Troubleshooting

### Large File Performance

- For files over 1 MB, syntax highlighting is automatically disabled in the editor for performance
- Preview updates are debounced so that the editor remains responsive
- A warning dialog appears when opening very large files

### AI Context Truncation

For documents over 20,000 characters, the AI assistant receives a truncated portion of your document centered around your cursor position. A notification informs you when this occurs.

### Spell Check Language Download

When switching to a new spell-check language, PurplePlatypus downloads the required LanguageTool language pack from Maven Central. This requires an internet connection and may take a moment. Once downloaded, language packs are cached locally in `~/.config/glowingcat/purpleplatypus/languages/` and won't need to be downloaded again.

### Preview Not Rendering

If the preview pane is blank or not updating:

1. Click the **Reload** button in the toolbar
2. Check that the Preview toggle is enabled
3. On Windows ARM64, the preview uses a simplified renderer — some features like MathJax and Mermaid won't be available

### Resetting Settings

To reset all settings to defaults, delete the settings files:

- `~/.config/glowingcat/purpleplatypus-settings.json` (app settings)
- `~/.config/glowingcat/ai-settings.json` (AI settings)

---

### Feature Requests and Bug Reporting

You may report issues and request new features using our [GitHub issue tracker](https://github.com/richlesh/PurplePlatypus/issues).

---
## Obtaining a License and Entering It in the License Dialog

PurplePlatypus is free and open source software (GNU General Public License v3.0). A license key is optional. It supports the continued development of the software, and entering one removes the registration reminders: the splash screen shown when the app starts and the reminder that appears periodically (every 10th time you use certain features, such as sending an AI chat message) while the app is unlicensed.

### How to Obtain a License Key

1. Open the purchase page in your web browser. You can reach it from the **License Key** dialog (click the link **Donate at Glowing Cat Software to get a license key.**) or, from **Help -> Purchase License Key...**.
2. Complete the purchase using **the email address you want the key tied to**. The key is generated from that address, so use one you can still find later.
3. Keep the license key you receive and the email address you used. Together they are your license.

The key is **16 characters** (letters and digits), usually written in four groups of four: `XXXX-XXXX-XXXX-XXXX`.

### Entering Your License Key

1. Open the **License Key** dialog from the menu (see [Where to Find the License Key Dialog](#where-to-find-the-license-key-dialog)).
2. Type or paste the **email address** you used for the purchase into the first field.
3. Type or paste the **16-character license key** into the second field. You can paste it with or without dashes, in upper or lower case. The dialog adds the dashes and capital letters for you.
4. When the email and key match, the **Save** button becomes active. Click **Save**.
5. A confirmation ("License saved. Thank you!") appears, and the dialog closes. The registration reminder is gone from now on, and **About** shows that the app is licensed.

<div style="text-align: center;">

![LicenseKeyDialog](assets/LicenseKeyDialog.png){width=50%}

</div>

Use **Cancel** to close the dialog without saving.

The email address is not case-sensitive and extra spaces before or after it are ignored. Your license key is checked on your own computer, so no internet connection is needed to enter it.

### Where Your License Is Stored

Your email address and license key are saved in the app's settings file, in a folder named `glowingcat` inside the `.config` folder of your home folder:

| System | Location |
|--------|----------|
| macOS and Linux | `~/.config/glowingcat/<appname>-settings.json` |
| Windows | `.config\glowingcat\<appname>-settings.json` in your user folder (`C:\Users\<you>`) |

PurplePlatypus uses `purpleplatypus-settings.json`. The key is remembered between sessions. To move a license to another computer, enter the same email and key there. To remove a license from this computer, delete the license entries from the settings file while the app is closed (or delete the settings file, which also resets your other settings).

### Where to Find the License Key Dialog

The menu location depends on the app:

| App | Menu path |
|-----|-----------|
| PurplePlatypus | **Help -> License Key...** (macOS, Windows, Linux). On Windows and Linux it is also in the **PurplePlatypus** menu. **Help -> Purchase License Key...** opens the purchase page. |

### Troubleshooting

| Problem | What to do |
|---------|-----------|
| **Save** stays gray | The email and key do not match. Check that the email is exactly the address used for the purchase (watch for typos and for a different address than the one you expected), and that the key has 16 characters. |
| Pasted key looks different | That is normal: the dialog removes characters that are not letters or digits, makes letters uppercase, and adds a dash after every fourth character. |
| The reminder still appears after saving | Close and reopen the app, then open **About** to confirm it says the app is licensed. Re-enter the email and key if it does not. |
| The license is gone after reinstalling or on a new computer | Settings live in your home folder, not in the app. Enter the same email and key again. |
| You cannot find your key | Search your mailbox for the purchase receipt. If it is not there, contact Glowing Cat Software at [glowingcatsoftware.com](https://glowingcatsoftware.com) or through the app's GitHub issue tracker. |

### Why Support Open Source?

PurplePlatypus is released under the GNU General Public License v3.0, which means it is free to use, study, modify, and share. Open source software like this is often maintained by small teams or individuals who rely on community support to keep improving it.

Purchasing a license key, even though the software is free, directly funds:

- **Ongoing development**: new features, platform support, and other enhancements
- **Bug fixes and maintenance**: keeping the app stable across macOS, Windows, and Linux
- **Long-term sustainability**: ensuring the project remains actively maintained

If PurplePlatypus is useful to you, considering a license purchase is a meaningful way to help sustain the open source ecosystem.

---

## License

PurplePlatypus is © 2026 Glowing Cat Software, released under the GNU General Public License v3.0.
