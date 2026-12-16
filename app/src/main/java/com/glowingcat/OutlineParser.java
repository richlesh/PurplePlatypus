/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the headings (ATX {@code #} to {@code ######}) of a Markdown document into a tree for the
 * outline sidebar. Headings inside fenced code blocks and YAML front matter are ignored.
 * <p>
 * Each heading's section runs from its line to the line before the next heading of the same or a
 * higher level (so it includes its subsections). Lines are numbered from 0.
 */
final class OutlineParser {

    private OutlineParser() {}

    /** A heading, or the document itself (level 0, line -1) at the root of the tree. */
    static final class Heading {
        final int level;
        /** Heading text as shown in the outline. */
        final String title;
        /** Line of the heading (0-based); -1 for the root. */
        final int line;
        /** First line after this heading's section (it includes its subsections). */
        int endLine;
        Heading parent;
        final List<Heading> children = new ArrayList<>();

        Heading(int level, String title, int line) {
            this.level = level;
            this.title = title;
            this.line = line;
        }

        boolean isRoot() { return level == 0; }

        /** True if {@code other} is this heading or one of its descendants. */
        boolean contains(Heading other) {
            for (Heading h = other; h != null; h = h.parent) {
                if (h == this) return true;
            }
            return false;
        }

        @Override
        public String toString() {
            return title.isEmpty() ? "\u2014" : title;
        }
    }

    private static final Pattern ATX = Pattern.compile("^ {0,3}(#{1,6})(?:[ \\t]+(.*?))?[ \\t]*$");
    private static final Pattern FENCE = Pattern.compile("^ {0,3}(`{3,}|~{3,})(.*)$");
    private static final Pattern CLOSING_HASHES = Pattern.compile("[ \\t]+#+$");
    private static final Pattern IMAGE = Pattern.compile("!\\[[^\\]]*\\]\\([^)]*\\)");
    private static final Pattern LINK = Pattern.compile("\\[([^\\]]*)\\]\\([^)]*\\)");

    /** The lines of {@code text}, without the empty "line" after a final newline. */
    static List<String> lines(String text) {
        List<String> out = new ArrayList<>();
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                out.add(text.substring(start, i));
                start = i + 1;
            }
        }
        if (start < text.length()) out.add(text.substring(start));
        return out;
    }

    /** Parses the heading tree of {@code text}; the returned root has the top-level headings as children. */
    static Heading parse(String text) {
        List<String> lines = lines(text);
        Heading root = new Heading(0, "", -1);
        root.endLine = lines.size();
        List<Heading> stack = new ArrayList<>();
        stack.add(root);

        int i = 0;
        // YAML front matter
        if (!lines.isEmpty() && lines.get(0).stripTrailing().equals("---")) {
            for (int j = 1; j < lines.size(); j++) {
                String l = lines.get(j).stripTrailing();
                if (l.equals("---") || l.equals("...")) {
                    i = j + 1;
                    break;
                }
            }
        }
        char fenceChar = 0;
        int fenceLen = 0;
        for (; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line.endsWith("\r")) line = line.substring(0, line.length() - 1);
            Matcher f = FENCE.matcher(line);
            if (f.matches()) {
                String marker = f.group(1);
                if (fenceChar == 0) {
                    fenceChar = marker.charAt(0);
                    fenceLen = marker.length();
                } else if (marker.charAt(0) == fenceChar && marker.length() >= fenceLen && f.group(2).isBlank()) {
                    fenceChar = 0;
                }
                continue;
            }
            if (fenceChar != 0) continue;
            Matcher m = ATX.matcher(line);
            if (!m.matches()) continue;
            int level = m.group(1).length();
            String title = clean(m.group(2) == null ? "" : m.group(2));
            while (stack.get(stack.size() - 1).level >= level) {
                stack.remove(stack.size() - 1).endLine = i;
            }
            Heading h = new Heading(level, title, i);
            h.endLine = lines.size();
            Heading parent = stack.get(stack.size() - 1);
            h.parent = parent;
            parent.children.add(h);
            stack.add(h);
        }
        return root;
    }

    /** Heading text without closing hashes, links, or images. */
    private static String clean(String raw) {
        String t = CLOSING_HASHES.matcher(raw).replaceAll("");
        if (t.matches("#+")) t = "";
        t = IMAGE.matcher(t).replaceAll("");
        t = LINK.matcher(t).replaceAll("$1");
        return t.strip();
    }

    /** All headings of the tree in document order (not including the root). */
    static List<Heading> flatten(Heading root) {
        List<Heading> out = new ArrayList<>();
        collect(root, out);
        return out;
    }

    private static void collect(Heading h, List<Heading> out) {
        for (Heading c : h.children) {
            out.add(c);
            collect(c, out);
        }
    }
}
