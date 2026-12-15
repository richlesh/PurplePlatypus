/*
 * (c) 2026 Glowing Cat Software
 */

/**
 * StrictChecker.java
 *
 * Finds the parts of a Markdown document that won't render the same way on
 * GitHub, or under the plain CommonMark spec, as they do in PurplePlatypus.
 * Used by the Markdown > Check Strict commands.
 */
package com.glowingcat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.commonmark.ext.autolink.AutolinkExtension;
import org.commonmark.ext.footnotes.FootnoteDefinition;
import org.commonmark.ext.footnotes.FootnoteReference;
import org.commonmark.ext.footnotes.FootnotesExtension;
import org.commonmark.ext.footnotes.InlineFootnote;
import org.commonmark.ext.front.matter.YamlFrontMatterBlock;
import org.commonmark.ext.front.matter.YamlFrontMatterExtension;
import org.commonmark.ext.gfm.strikethrough.Strikethrough;
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension;
import org.commonmark.ext.gfm.tables.TableBlock;
import org.commonmark.ext.gfm.tables.TableCell;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.ext.image.attributes.ImageAttributes;
import org.commonmark.ext.image.attributes.ImageAttributesExtension;
import org.commonmark.ext.ins.Ins;
import org.commonmark.ext.ins.InsExtension;
import org.commonmark.ext.task.list.items.TaskListItemMarker;
import org.commonmark.ext.task.list.items.TaskListItemsExtension;
import org.commonmark.node.BlockQuote;
import org.commonmark.node.FencedCodeBlock;
import org.commonmark.node.Heading;
import org.commonmark.node.HtmlBlock;
import org.commonmark.node.HtmlInline;
import org.commonmark.node.Image;
import org.commonmark.node.Link;
import org.commonmark.node.Node;
import org.commonmark.node.Paragraph;
import org.commonmark.node.SourceSpan;
import org.commonmark.node.Text;
import org.commonmark.parser.IncludeSourceSpans;
import org.commonmark.parser.Parser;

/**
 * Checks Markdown against what GitHub renders, or against the CommonMark spec.
 * Results point at source offsets so the editor can jump to them.
 */
final class StrictChecker {

    private StrictChecker() {}

    /** What the document is checked against. */
    enum Profile {
        /** GitHub Flavored Markdown as github.com renders it. */
        GITHUB,
        /** The CommonMark spec with no extensions. */
        MARKDOWN
    }

    /**
     * One problem: the source range it covers, and the {@code Messages} key (with
     * arguments) that describes it.
     */
    record Issue(int offset, int length, String key, Object... args) {}

    private static final Parser PARSER = Parser.builder()
            .extensions(List.of(
                    TablesExtension.create(),
                    StrikethroughExtension.create(),
                    TaskListItemsExtension.create(),
                    AutolinkExtension.create(),
                    FootnotesExtension.create(),
                    ImageAttributesExtension.create(),
                    InsExtension.create(),
                    YamlFrontMatterExtension.create()))
            .includeSourceSpans(IncludeSourceSpans.BLOCKS_AND_INLINES)
            .build();

    private static final Pattern ALERT = Pattern.compile("^\\s*\\[!(NOTE|TIP|IMPORTANT|WARNING|CAUTION)\\]",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern TASK_MARKER = Pattern.compile("^\\s*(?:[-*+]|\\d+[.)])\\s+(\\[[ xX]\\])");
    private static final Pattern GRID_TABLE_LINE = Pattern.compile("^\\s*\\+[-=:+]*[-=]+[-=:+]*\\+\\s*$");
    private static final Pattern SUPERSCRIPT = Pattern.compile("(?<!\\\\)\\^([^\\^\\s]+)\\^");
    /** Shortcodes must contain a letter, so times such as 10:30:45 aren't read as one. */
    private static final Pattern SHORTCODE = Pattern.compile(":([a-z0-9_+\\-]*[a-z][a-z0-9_+\\-]*):",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern LATEX_DELIMS = Pattern.compile("(?s)(?<!\\\\)\\\\\\((.+?)\\\\\\)|(?<!\\\\)\\\\\\[(.+?)\\\\\\]");
    private static final Pattern HTML_BAD_TAG = Pattern.compile(
            "<(script|style|iframe|frame|frameset|object|embed|applet|form|input|button|textarea|select|link|meta|base)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern HTML_STYLE = Pattern.compile("\\sstyle\\s*=", Pattern.CASE_INSENSITIVE);
    private static final Pattern HTML_EVENT = Pattern.compile("\\son[a-z]+\\s*=", Pattern.CASE_INSENSITIVE);
    private static final Pattern HTML_JS = Pattern.compile("javascript:", Pattern.CASE_INSENSITIVE);

    /** Checks {@code text} and returns the problems found, in document order. */
    static List<Issue> check(String text, Profile profile) {
        List<Issue> issues = new ArrayList<>();
        Node doc = PARSER.parse(text);
        walk(doc, text, profile, issues);
        issues.sort(Comparator.comparingInt(Issue::offset));
        return issues;
    }

    private static void walk(Node node, String text, Profile p, List<Issue> out) {
        boolean md = p == Profile.MARKDOWN;
        boolean gh = p == Profile.GITHUB;

        if (node instanceof YamlFrontMatterBlock) {
            if (md) add(out, firstLine(node, text), "strict.frontMatter");
            return;
        }
        if (node instanceof TableBlock && md) add(out, firstLine(node, text), "strict.pipeTable");
        if (node instanceof TaskListItemMarker && md) {
            // The marker has no source position; find "[ ]" / "[x]" at the start of its list item
            SourceSpan item = first(node.getParent());
            if (item != null) {
                Matcher m = TASK_MARKER.matcher(slice(text, item));
                if (m.find()) out.add(new Issue(item.getInputIndex() + m.start(1), m.end(1) - m.start(1), "strict.taskList"));
            }
        }
        if ((node instanceof FootnoteReference || node instanceof FootnoteDefinition
                || node instanceof InlineFootnote) && md) {
            add(out, firstLine(node, text), "strict.footnote");
        }
        if (node instanceof Strikethrough s) {
            if ("~".equals(s.getOpeningDelimiter()) && !containsSpace(node, text)) {
                // PurplePlatypus reads ~text~ as subscript
                add(out, node, gh ? "strict.subscript.github" : "strict.subscript.markdown");
            } else if (md) {
                add(out, node, "strict.strikethrough");
            }
        }
        if (node instanceof Ins) add(out, node, "strict.insert");
        if (node instanceof Image image) {
            for (Node c = image.getFirstChild(); c != null; c = c.getNext()) {
                if (c instanceof ImageAttributes) {
                    // The image's source stops before its {...}; include it
                    SourceSpan s = first(image);
                    List<SourceSpan> all = image.getSourceSpans();
                    if (s != null) {
                        SourceSpan last = all.get(all.size() - 1);
                        int end = last.getInputIndex() + last.getLength();
                        if (end < text.length() && text.charAt(end) == '{') {
                            int close = text.indexOf('}', end);
                            if (close > 0) end = close + 1;
                        }
                        out.add(new Issue(s.getInputIndex(), end - s.getInputIndex(), "strict.imageAttributes"));
                    }
                }
            }
        }
        if (node instanceof Link && md) {
            SourceSpan s = first(node);
            if (s != null && s.getInputIndex() < text.length()) {
                char c = text.charAt(s.getInputIndex());
                if (c != '[' && c != '<') add(out, node, "strict.bareUrl");
            }
        }
        if (node instanceof FencedCodeBlock code && md) {
            String info = code.getInfo() == null ? "" : code.getInfo().trim().toLowerCase(Locale.ROOT);
            String lang = info.split("\\s+")[0];
            if (lang.equals("mermaid")) add(out, firstLine(node, text), "strict.mermaid");
            if (lang.equals("math")) add(out, firstLine(node, text), "strict.mathBlock");
        }
        if (node instanceof BlockQuote && md && node.getFirstChild() instanceof Paragraph para) {
            SourceSpan s = first(para);
            if (s != null && ALERT.matcher(slice(text, s)).find()) add(out, firstLine(node, text), "strict.alert");
        }
        if ((node instanceof HtmlBlock || node instanceof HtmlInline) && gh) {
            checkHtml(node, text, out);
        }
        if (node instanceof Paragraph para && isGridTable(para, text)) {
            add(out, firstLine(node, text), "strict.gridTable");
            return;
        }
        if (node instanceof Paragraph || node instanceof Heading || node instanceof TableCell) {
            checkInlineText(node, text, p, out);
        }
        for (Node c = node.getFirstChild(); c != null; c = c.getNext()) {
            walk(c, text, p, out);
        }
    }

    // --- Checks on the plain text of a paragraph, heading or table cell ---

    /**
     * Builds a copy of the block's source in which only text is kept (code spans, HTML,
     * link destinations and Markdown punctuation become spaces), then looks for math,
     * superscript, LaTeX delimiters and emoji shortcodes in it.
     */
    private static void checkInlineText(Node block, String text, Profile p, List<Issue> out) {
        List<SourceSpan> spans = block.getSourceSpans();
        if (spans.isEmpty()) return;
        int start = spans.get(0).getInputIndex();
        SourceSpan last = spans.get(spans.size() - 1);
        int end = Math.min(text.length(), last.getInputIndex() + last.getLength());
        if (end <= start) return;
        char[] masked = new char[end - start];
        java.util.Arrays.fill(masked, ' ');
        // Keep line breaks so per-line checks still see lines
        for (int i = start; i < end; i++) if (text.charAt(i) == '\n') masked[i - start] = '\n';
        copyText(block, text, start, masked);
        String m = new String(masked);

        boolean md = p == Profile.MARKDOWN;
        if (md) {
            for (int[] r : mathRanges(m)) out.add(new Issue(start + r[0], r[1] - r[0], "strict.math"));
        } else {
            checkGitHubDollars(m, start, out);
        }
        Matcher lx = LATEX_DELIMS.matcher(m);
        while (lx.find()) out.add(new Issue(start + lx.start(), lx.end() - lx.start(), "strict.latexDelims"));
        Matcher sup = SUPERSCRIPT.matcher(m);
        while (sup.find()) out.add(new Issue(start + sup.start(), sup.end() - sup.start(), "strict.superscript"));
        Matcher sc = SHORTCODE.matcher(m);
        while (sc.find()) {
            boolean known = EmojiShortcodeValidator.isValid(sc.group(1));
            if (md && known) {
                out.add(new Issue(start + sc.start(), sc.end() - sc.start(), "strict.emoji"));
            } else if (!md && !known) {
                out.add(new Issue(start + sc.start(), sc.end() - sc.start(), "strict.emojiUnknown"));
            }
            if (sc.end() > sc.start() + 1) sc.region(sc.end() - 1, m.length()); // allow :a::b:
        }
    }

    /** Copies the source of every Text node under {@code node} into {@code masked}. */
    private static void copyText(Node node, String text, int base, char[] masked) {
        for (Node c = node.getFirstChild(); c != null; c = c.getNext()) {
            if (c instanceof Text) {
                for (SourceSpan s : c.getSourceSpans()) {
                    for (int i = 0; i < s.getLength(); i++) {
                        int at = s.getInputIndex() + i;
                        if (at >= base && at - base < masked.length && at < text.length()) {
                            masked[at - base] = text.charAt(at);
                        }
                    }
                }
            } else if (!(c instanceof org.commonmark.node.Code) && !(c instanceof HtmlInline)) {
                copyText(c, text, base, masked);
            }
        }
    }

    /**
     * Ranges of math in text, using the same rules as PurplePlatypus: {@code $$...$$}, and
     * {@code $...$} where the opening {@code $} is followed by a non-space, the closing one is
     * preceded by a non-space and not followed by a digit. {@code \$} is a literal dollar.
     */
    static List<int[]> mathRanges(String t) {
        List<int[]> ranges = new ArrayList<>();
        int n = t.length();
        int i = 0;
        while (i < n) {
            if (t.charAt(i) != '$' || isEscaped(t, i)) {
                i++;
                continue;
            }
            if (i + 1 < n && t.charAt(i + 1) == '$') {
                int close = t.indexOf("$$", i + 2);
                if (close > 0) {
                    ranges.add(new int[] {i, close + 2});
                    i = close + 2;
                } else {
                    i += 2;
                }
                continue;
            }
            int close = -1;
            if (i + 1 < n && !Character.isWhitespace(t.charAt(i + 1))) {
                for (int j = i + 1; j < n && t.charAt(j) != '\n'; j++) {
                    if (t.charAt(j) == '$' && !isEscaped(t, j)) {
                        close = j;
                        break;
                    }
                }
            }
            if (close > 0 && !Character.isWhitespace(t.charAt(close - 1))
                    && (close + 1 >= n || (!Character.isDigit(t.charAt(close + 1)) && t.charAt(close + 1) != '$'))) {
                ranges.add(new int[] {i, close + 1});
                i = close + 1;
            } else {
                i++;
            }
        }
        return ranges;
    }

    /**
     * GitHub reads any unescaped {@code $} on a line that has math as a math delimiter, so a
     * dollar amount next to a formula turns into a broken formula. Flags such dollar signs.
     */
    private static void checkGitHubDollars(String m, int base, List<Issue> out) {
        int lineStart = 0;
        while (lineStart <= m.length()) {
            int lineEnd = m.indexOf('\n', lineStart);
            if (lineEnd < 0) lineEnd = m.length();
            String line = m.substring(lineStart, lineEnd);
            List<int[]> math = mathRanges(line);
            if (!math.isEmpty()) {
                for (int i = 0; i < line.length(); i++) {
                    if (line.charAt(i) != '$' || isEscaped(line, i)) continue;
                    final int at = i;
                    boolean inMath = math.stream().anyMatch(r -> at >= r[0] && at < r[1]);
                    if (!inMath) out.add(new Issue(base + lineStart + i, 1, "strict.dollar"));
                }
            }
            lineStart = lineEnd + 1;
        }
    }

    private static boolean isEscaped(String t, int i) {
        int backslashes = 0;
        for (int j = i - 1; j >= 0 && t.charAt(j) == '\\'; j--) backslashes++;
        return backslashes % 2 == 1;
    }

    // --- HTML ---

    private static void checkHtml(Node node, String text, List<Issue> out) {
        for (SourceSpan s : node.getSourceSpans()) {
            String src = slice(text, s);
            Matcher t = HTML_BAD_TAG.matcher(src);
            while (t.find()) {
                out.add(new Issue(s.getInputIndex() + t.start(), t.end() - t.start(), "strict.htmlTag",
                        t.group(1).toLowerCase(Locale.ROOT)));
            }
            find(out, s, src, HTML_STYLE, "strict.htmlStyle");
            find(out, s, src, HTML_EVENT, "strict.htmlEvent");
            find(out, s, src, HTML_JS, "strict.htmlJs");
        }
    }

    private static void find(List<Issue> out, SourceSpan s, String src, Pattern p, String key) {
        Matcher m = p.matcher(src);
        while (m.find()) {
            int lead = m.group().length() - m.group().stripLeading().length();
            out.add(new Issue(s.getInputIndex() + m.start() + lead, m.end() - m.start() - lead, key));
        }
    }

    // --- Helpers ---

    private static boolean isGridTable(Paragraph para, String text) {
        SourceSpan s = first(para);
        return s != null && GRID_TABLE_LINE.matcher(slice(text, s)).matches();
    }

    private static boolean containsSpace(Node node, String text) {
        for (SourceSpan s : node.getSourceSpans()) {
            if (slice(text, s).chars().anyMatch(Character::isWhitespace)) return true;
        }
        return false;
    }

    private static SourceSpan first(Node node) {
        List<SourceSpan> spans = node.getSourceSpans();
        return spans.isEmpty() ? null : spans.get(0);
    }

    private static String slice(String text, SourceSpan s) {
        int a = Math.min(text.length(), s.getInputIndex());
        int b = Math.min(text.length(), a + s.getLength());
        return text.substring(a, b);
    }

    /** Wrapper so a block can be reported by its first line only. */
    private record FirstLine(SourceSpan span) {}

    private static Object firstLine(Node node, String text) {
        SourceSpan s = first(node);
        return s == null ? node : new FirstLine(s);
    }

    /** Adds an issue covering a node's source (all of its spans), or the first line given by {@link #firstLine}. */
    private static void add(List<Issue> out, Object where, String key) {
        int start, end;
        if (where instanceof FirstLine fl) {
            start = fl.span().getInputIndex();
            end = start + fl.span().getLength();
        } else {
            List<SourceSpan> spans = ((Node) where).getSourceSpans();
            if (spans.isEmpty()) return;
            start = spans.get(0).getInputIndex();
            SourceSpan last = spans.get(spans.size() - 1);
            end = last.getInputIndex() + last.getLength();
        }
        out.add(new Issue(start, Math.max(0, end - start), key));
    }
}
