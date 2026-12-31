/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import com.vladsch.flexmark.html2md.converter.FlexmarkHtmlConverter;
import com.vladsch.flexmark.util.data.MutableDataSet;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Comment;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;

import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pasting formatted text from a web page, Word, or Google Docs: the HTML on the clipboard is
 * converted to Markdown.
 * <p>
 * Before conversion the HTML is cleaned of what those programs add: Word's conditional
 * comments, {@code <o:p>} tags and "fake" lists (paragraphs with a bullet character in a
 * span), Google Docs' bold wrapper and bold/italic spans (styles instead of tags), and images
 * that point to a temporary file. Text that has no formatting once converted is not
 * converted at all, so copying plain text from a styled page still pastes plain text.
 */
final class RichPaste {

    private RichPaste() {}

    /** Larger clipboards are pasted as plain text rather than converted. */
    static final int MAX_HTML_CHARS = 2_000_000;

    private static final FlexmarkHtmlConverter CONVERTER;
    static {
        MutableDataSet options = new MutableDataSet();
        options.set(FlexmarkHtmlConverter.SETEXT_HEADINGS, false);
        options.set(FlexmarkHtmlConverter.OUTPUT_ATTRIBUTES_ID, false);
        options.set(FlexmarkHtmlConverter.SKIP_ATTRIBUTES, true);
        options.set(FlexmarkHtmlConverter.UNORDERED_LIST_DELIMITER, '-');
        CONVERTER = FlexmarkHtmlConverter.builder(options).build();
    }

    /**
     * The Markdown to paste for the clipboard, or null if the clipboard has no HTML or the HTML
     * has no formatting worth converting (the caller then pastes normally).
     */
    static String convert(Transferable clip) {
        if (clip == null) return null;
        String html = htmlOf(clip);
        if (html == null || html.isBlank() || html.length() > MAX_HTML_CHARS) return null;
        String plain = null;
        try {
            if (clip.isDataFlavorSupported(DataFlavor.stringFlavor)) {
                plain = (String) clip.getTransferData(DataFlavor.stringFlavor);
            }
        } catch (Exception ex) {
            // compare against nothing
        }
        try {
            return toMarkdown(html, plain);
        } catch (RuntimeException ex) {
            return null; // never lose a paste because of an odd document
        }
    }

    /** The clipboard's {@code text/html}, or null. Works with the String, Reader and stream flavors. */
    static String htmlOf(Transferable clip) {
        DataFlavor[] flavors = clip.getTransferDataFlavors();
        for (Class<?> wanted : new Class<?>[] {String.class, Reader.class, InputStream.class}) {
            for (DataFlavor f : flavors) {
                if (!f.isMimeTypeEqual("text/html") || !wanted.isAssignableFrom(f.getRepresentationClass())) continue;
                try {
                    Object data = clip.getTransferData(f);
                    if (data instanceof String s) return s;
                    if (data instanceof Reader r) return new String(readAll(r));
                    if (data instanceof InputStream in) {
                        String cs = f.getParameter("charset");
                        Charset charset = cs != null && Charset.isSupported(cs) ? Charset.forName(cs) : StandardCharsets.UTF_8;
                        return new String(in.readAllBytes(), charset);
                    }
                } catch (Exception ex) {
                    // try the next flavor
                }
            }
        }
        return null;
    }

    private static char[] readAll(Reader r) throws IOException {
        StringBuilder sb = new StringBuilder();
        char[] buf = new char[8192];
        for (int n; (n = r.read(buf)) > 0; ) sb.append(buf, 0, n);
        return sb.toString().toCharArray();
    }

    /**
     * Converts clipboard HTML to Markdown.
     *
     * @param plain the clipboard's plain-text version, used to tell whether the HTML added any
     *              formatting (may be null)
     * @return the Markdown, or null if there is no formatting or nothing to paste
     */
    static String toMarkdown(String html, String plain) {
        Document doc = clean(html);
        // HTML that is just one <pre> is text copied from a code editor, including this one
        // (the editor's Copy puts its syntax-colored text on the clipboard as <pre>): paste it as is
        if (isSinglePre(doc.body())) return null;
        String md = CONVERTER.convert(doc.body().html());
        md = md.replace('\u00a0', ' ').replace("\r", "");
        md = md.replaceAll("[ \\t]+\\n", "\n").replaceAll("\\n{3,}", "\n\n").strip();
        md = unescapeAngleBrackets(md);
        if (md.isEmpty()) return null;
        // One fenced block is just copied code (IDEs put the text in <pre>): paste it as it is
        if (md.startsWith("```") && md.endsWith("```") && md.indexOf("```", 3) == md.length() - 3) return null;
        if (plain != null && squash(md).equals(squash(plain))) return null;
        return md;
    }

    /** True if the only content of {@code body} is one {@code <pre>} element (whitespace aside). */
    static boolean isSinglePre(Element body) {
        Element only = null;
        for (Node n : body.childNodes()) {
            if (n instanceof TextNode t) {
                if (!t.isBlank()) return false;
            } else if (n instanceof Element e) {
                if (only != null) return false;
                only = e;
            }
        }
        // Unwrap plain containers such as <div><pre>..</pre></div>
        while (only != null && (only.tagName().equals("div") || only.tagName().equals("span"))) {
            Element inner = null;
            for (Node n : only.childNodes()) {
                if (n instanceof TextNode t) {
                    if (!t.isBlank()) return false;
                } else if (n instanceof Element e) {
                    if (inner != null) return false;
                    inner = e;
                }
            }
            only = inner;
        }
        return only != null && only.tagName().equals("pre");
    }

    /**
     * The converter puts a backslash before every {@code <} and {@code >} in the text. Markdown
     * only needs one before a {@code <} that could start an HTML tag or autolink (followed by a
     * letter, {@code /}, {@code !} or {@code ?}), and before a {@code >} that starts a line,
     * where it would begin a quote. The other backslashes are removed, outside code.
     */
    static String unescapeAngleBrackets(String md) {
        if (!md.contains("\\<") && !md.contains("\\>")) return md;
        StringBuilder out = new StringBuilder(md.length());
        boolean inFence = false;
        String fence = null;
        String[] lines = md.split("\n", -1);
        for (int li = 0; li < lines.length; li++) {
            String line = lines[li];
            if (li > 0) out.append('\n');
            java.util.regex.Matcher f = FENCE_LINE.matcher(line);
            if (f.find()) {
                String marker = f.group(1);
                if (!inFence) {
                    inFence = true;
                    fence = marker;
                } else if (marker.charAt(0) == fence.charAt(0) && marker.length() >= fence.length()) {
                    inFence = false;
                }
                out.append(line);
                continue;
            }
            if (inFence) {
                out.append(line);
                continue;
            }
            out.append(unescapeLine(line));
        }
        return out.toString();
    }

    private static final Pattern FENCE_LINE = Pattern.compile("^ {0,3}(`{3,}|~{3,})");

    private static String unescapeLine(String line) {
        StringBuilder sb = new StringBuilder(line.length());
        int n = line.length();
        // Where the line's content starts, after indentation and quote/list markers
        int contentStart = 0;
        java.util.regex.Matcher lead = LEADING_MARKERS.matcher(line);
        if (lead.lookingAt()) contentStart = lead.end();
        int i = 0;
        while (i < n) {
            char c = line.charAt(i);
            if (c == '`') {
                // Copy a code span through its closing run of the same length
                int j = i;
                while (j < n && line.charAt(j) == '`') j++;
                String run = line.substring(i, j);
                int close = line.indexOf(run, j);
                while (close >= 0 && close + run.length() < n && line.charAt(close + run.length()) == '`') {
                    close = line.indexOf(run, close + run.length() + 1);
                }
                if (close < 0) {
                    sb.append(run);
                    i = j;
                } else {
                    sb.append(line, i, close + run.length());
                    i = close + run.length();
                }
                continue;
            }
            if (c == '\\' && i + 1 < n) {
                char next = line.charAt(i + 1);
                if (next == '<') {
                    char after = i + 2 < n ? line.charAt(i + 2) : ' ';
                    boolean couldBeTag = Character.isLetter(after) || after == '/' || after == '!' || after == '?';
                    if (!couldBeTag) {
                        sb.append('<');
                        i += 2;
                        continue;
                    }
                } else if (next == '>') {
                    if (i > contentStart || !line.substring(0, i).isBlank()) {
                        sb.append('>');
                        i += 2;
                        continue;
                    }
                }
                sb.append(c).append(next);
                i += 2;
                continue;
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    /** Indentation, quote markers and a list marker at the start of a line. */
    private static final Pattern LEADING_MARKERS =
            Pattern.compile("^[ \\t]*(?:>[ \\t]?)*(?:(?:[-*+]|\\d{1,9}[.)])[ \\t]+)?");

    /** Text with whitespace and backslash escapes removed, for "did conversion add anything". */
    private static String squash(String s) {
        return s.replaceAll("[\\s\\\\\u00a0]+", "");
    }

    // ---- HTML cleanup ----

    private static final Pattern FRAGMENT = Pattern.compile("(?s)<!--\\s*StartFragment\\s*-->(.*?)<!--\\s*EndFragment\\s*-->");
    private static final Pattern WEIGHT = Pattern.compile("font-weight\\s*:\\s*(bold|bolder|[6-9]00)", Pattern.CASE_INSENSITIVE);
    private static final Pattern ITALIC = Pattern.compile("font-style\\s*:\\s*italic", Pattern.CASE_INSENSITIVE);
    private static final Pattern STRIKE = Pattern.compile("text-decoration[^;]*line-through", Pattern.CASE_INSENSITIVE);
    private static final Pattern SUPER = Pattern.compile("vertical-align\\s*:\\s*super", Pattern.CASE_INSENSITIVE);
    private static final Pattern SUBSCRIPT = Pattern.compile("vertical-align\\s*:\\s*sub\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern NORMAL_WEIGHT = Pattern.compile("font-weight\\s*:\\s*(normal|400)", Pattern.CASE_INSENSITIVE);

    static Document clean(String html) {
        Matcher frag = FRAGMENT.matcher(html);
        if (frag.find()) html = frag.group(1);
        Document doc = Jsoup.parseBodyFragment(html);
        doc.outputSettings().prettyPrint(false);
        Element body = doc.body();

        body.select("script, style, meta, link, title, noscript, template, iframe, object, head").remove();
        removeComments(body);
        for (Element e : body.getElementsByTag("o:p")) e.unwrap();

        // Google Docs wraps everything in <b style="font-weight:normal" id="docs-internal-guid-...">
        for (Element b : body.select("b, strong")) {
            if (b.id().startsWith("docs-internal-guid") || NORMAL_WEIGHT.matcher(b.attr("style")).find()) b.unwrap();
        }
        styledSpansToTags(body);
        // Headings are bold already, and list items don't need a paragraph inside
        for (Element e : body.select("h1 strong, h1 b, h2 strong, h2 b, h3 strong, h3 b, h4 strong, h4 b, h5 strong, h5 b, h6 strong, h6 b")) {
            e.unwrap();
        }
        for (Element p : body.select("li > p")) {
            if (p.siblingElements().stream().noneMatch(sib -> sib.tagName().equals("p"))) p.unwrap();
        }
        wordListsToLists(body);
        tidyTables(body);
        dropLocalImages(body);
        collapseWhitespace(body);
        return doc;
    }

    private static void removeComments(Node node) {
        for (Node child : new ArrayList<>(node.childNodes())) {
            if (child instanceof Comment) child.remove();
            else removeComments(child);
        }
    }

    /** {@code <span style="font-weight:700">} to {@code <strong>} and so on (Google Docs, Word online). */
    private static void styledSpansToTags(Element body) {
        for (Element span : body.select("span[style]")) {
            String style = span.attr("style");
            List<String> tags = new ArrayList<>();
            if (WEIGHT.matcher(style).find() && span.closest("b, strong") == null) tags.add("strong");
            if (ITALIC.matcher(style).find() && span.closest("i, em") == null) tags.add("em");
            if (STRIKE.matcher(style).find() && span.closest("s, del, strike") == null) tags.add("del");
            if (SUPER.matcher(style).find()) tags.add("sup");
            else if (SUBSCRIPT.matcher(style).find()) tags.add("sub");
            if (tags.isEmpty()) continue;
            StringBuilder open = new StringBuilder(), close = new StringBuilder();
            for (int i = 1; i < tags.size(); i++) {
                open.append('<').append(tags.get(i)).append('>');
                close.insert(0, "</" + tags.get(i) + ">");
            }
            if (open.length() > 0) span.html(open + span.html() + close);
            span.tagName(tags.get(0));
            span.removeAttr("style");
        }
    }

    // ---- Word lists: <p class=MsoListParagraph style="mso-list:l0 level2 lfo1"><span style="mso-list:Ignore">1.</span>Text</p>

    private static final Pattern MSO_LEVEL = Pattern.compile("mso-list\\s*:[^;]*?level(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern ORDERED_MARKER = Pattern.compile("^(\\d+|[a-zA-Z]|[ivxIVX]+)[.)]$");

    private static boolean isWordListItem(Element p) {
        if (!p.tagName().equals("p")) return false;
        String style = p.attr("style").toLowerCase();
        return style.contains("mso-list:") && !style.contains("mso-list:none")
                && !p.select("span[style*=mso-list:Ignore]").isEmpty();
    }

    private static void wordListsToLists(Element body) {
        for (Element p : new ArrayList<>(body.select("p"))) {
            if (p.parent() == null || !isWordListItem(p)) continue;
            // Collect this run of list paragraphs
            List<Element> run = new ArrayList<>();
            Element cur = p;
            while (cur != null && isWordListItem(cur)) {
                run.add(cur);
                cur = cur.nextElementSibling();
            }
            Element root = new Element("div");
            List<Element> lists = new ArrayList<>(); // open list per level
            for (Element item : run) {
                Matcher lm = MSO_LEVEL.matcher(item.attr("style"));
                int level = lm.find() ? Math.max(1, Math.min(Integer.parseInt(lm.group(1)), 9)) : 1;
                Element marker = item.selectFirst("span[style*=mso-list:Ignore]");
                String markerText = marker.text().replace('\u00a0', ' ').trim();
                boolean ordered = ORDERED_MARKER.matcher(markerText).matches();
                marker.remove();
                while (lists.size() > level) lists.remove(lists.size() - 1);
                // A bulleted list followed by a numbered one (or the reverse) is a new list
                if (level == 1 && !lists.isEmpty() && !lists.get(0).tagName().equals(ordered ? "ol" : "ul")) {
                    lists.clear();
                }
                while (lists.size() < level) {
                    Element list = new Element(ordered ? "ol" : "ul");
                    if (lists.isEmpty()) {
                        root.appendChild(list);
                    } else {
                        Element parentList = lists.get(lists.size() - 1);
                        Element lastLi = parentList.children().isEmpty() ? null : parentList.children().last();
                        if (lastLi == null) {
                            lastLi = new Element("li");
                            parentList.appendChild(lastLi);
                        }
                        lastLi.appendChild(list);
                    }
                    lists.add(list);
                }
                Element li = new Element("li");
                li.html(item.html());
                lists.get(level - 1).appendChild(li);
            }
            p.before(root);
            for (Element item : run) item.remove();
            root.unwrap();
        }
    }

    /** Cells hold paragraphs in Word and Google Docs, which a Markdown table cell can't. */
    private static void tidyTables(Element body) {
        for (Element table : body.select("table")) {
            for (Element cell : table.select("td, th")) {
                List<Element> paras = cell.select("p, div");
                for (int i = 0; i < paras.size(); i++) {
                    Element para = paras.get(i);
                    if (i < paras.size() - 1) para.after(new Element("br"));
                    para.unwrap();
                }
            }
            // A table without a header row: make its first row the header
            if (table.select("th").isEmpty()) {
                Element firstRow = table.selectFirst("tr");
                if (firstRow != null) {
                    for (Element td : firstRow.children()) {
                        if (td.tagName().equals("td")) td.tagName("th");
                    }
                }
            }
        }
    }

    private static void dropLocalImages(Element body) {
        for (Element img : body.select("img")) {
            String src = img.attr("src").toLowerCase();
            if (src.isEmpty() || src.startsWith("file:") || src.startsWith("cid:") || src.startsWith("data:")
                    || src.startsWith("blob:") || src.startsWith("webkit-fake-url:")) {
                String alt = img.attr("alt").trim();
                if (alt.isEmpty()) img.remove();
                else img.replaceWith(new TextNode(alt));
            }
        }
    }

    /** HTML source line breaks and indentation are not content (outside {@code <pre>}). */
    private static void collapseWhitespace(Node node) {
        for (Node child : new ArrayList<>(node.childNodes())) {
            if (child instanceof TextNode t) {
                if (!insidePre(t)) t.text(t.getWholeText().replaceAll("[ \\t\\r\\n\\f]+", " "));
            } else {
                collapseWhitespace(child);
            }
        }
    }

    private static boolean insidePre(Node n) {
        for (Node p = n.parent(); p != null; p = p.parent()) {
            if (p instanceof Element e && (e.tagName().equals("pre") || e.tagName().equals("textarea"))) return true;
        }
        return false;
    }
}
