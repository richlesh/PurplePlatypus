/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Numbered headings for the Table of Contents command.
 * <p>
 * An H2 is numbered when its text starts with {@code N.} ({@code ## 1. Introduction}). An H3
 * to H6 is numbered when it starts with a legal number of two or more parts, with or without
 * a trailing dot ({@code ### 1.2 Usage}, {@code #### 1.2.1. Options}). A number with no dot
 * ({@code ## 2026 Plans}) is part of the title, not a heading number.
 * <p>
 * {@link #renumber} rewrites the numbers of numbered headings to match their order in the
 * document: H2s count 1, 2, 3...; an H3 under H2 number 2 is 2.1, 2.2...; and so on. Headings
 * without a number are left alone. Links to a renumbered heading's anchor ({@code (#slug)})
 * are updated to its new anchor. Headings and links inside fenced code blocks are skipped.
 */
final class HeadingNumbering {

    private HeadingNumbering() {}

    private static final Pattern TOP = Pattern.compile("^(\\d+)(\\.)\\s+(\\S.*)$");
    private static final Pattern LEGAL = Pattern.compile("^(\\d+(?:\\.\\d+)+)(\\.?)\\s+(\\S.*)$");
    private static final Pattern HEADING_LINE = Pattern.compile("^(#{1,6})(\\s+)(.+)$");
    private static final Pattern FENCE = Pattern.compile("^\\s{0,3}(```|~~~)");
    private static final Pattern INLINE_ANCHOR = Pattern.compile("(\\]\\(#)([^)\\s]+)(\\))");
    private static final Pattern REF_ANCHOR = Pattern.compile("^(\\s{0,3}\\[[^\\]]+\\]:\\s*#)(\\S+)(.*)$");

    /** A heading's number ("2" or "2.1"), the dot after it ("." or ""), and the title after it. */
    record Number(String number, String dot, String title) {}

    /** Parses the number of a heading at the given level, or returns null if it has none. */
    static Number parse(int level, String text) {
        if (level < 2) return null;
        Matcher m = (level == 2 ? TOP : LEGAL).matcher(text.trim());
        return m.matches() ? new Number(m.group(1), m.group(2), m.group(3)) : null;
    }

    /** The renumbered lines, and the anchors that changed (old slug to new slug). */
    record Result(String[] lines, Map<String, String> renamedAnchors) {
        boolean changed() { return !renamedAnchors.isEmpty(); }
    }

    /**
     * Renumbers numbered H2–H6 headings in document order and updates links to their anchors.
     *
     * @param lines      the document's lines (not modified)
     * @param tocHeading the localized TOC heading, which is never numbered
     */
    static Result renumber(String[] lines, String tocHeading) {
        String[] out = lines.clone();
        Map<String, String> renamed = new HashMap<>();
        int[] counters = new int[7];
        boolean inFence = false;
        for (int i = 0; i < out.length; i++) {
            if (FENCE.matcher(out[i]).find()) {
                inFence = !inFence;
                continue;
            }
            if (inFence) continue;
            Matcher h = HEADING_LINE.matcher(out[i]);
            if (!h.matches()) continue;
            int level = h.group(1).length();
            String text = h.group(3).trim();
            if (level < 2 || (level == 2 && text.equalsIgnoreCase(tocHeading))) continue;
            for (int k = level + 1; k < counters.length; k++) counters[k] = 0;
            Number num = parse(level, text);
            if (num == null) continue;
            counters[level]++;
            StringBuilder sb = new StringBuilder();
            for (int k = 2; k <= level; k++) {
                if (k > 2) sb.append('.');
                sb.append(counters[k]);
            }
            String newNumber = sb.toString();
            if (newNumber.equals(num.number())) continue;
            String newText = newNumber + num.dot() + " " + num.title();
            out[i] = h.group(1) + " " + newText;
            String oldSlug = LinkValidator.slug(text);
            String newSlug = LinkValidator.slug(newText);
            if (!oldSlug.equals(newSlug)) renamed.put(oldSlug, newSlug);
        }
        if (!renamed.isEmpty()) rewriteAnchorLinks(out, renamed);
        return new Result(out, renamed);
    }

    /** Points {@code (#old)} links and {@code [ref]: #old} definitions at the new anchors. */
    private static void rewriteAnchorLinks(String[] lines, Map<String, String> renamed) {
        boolean inFence = false;
        for (int i = 0; i < lines.length; i++) {
            if (FENCE.matcher(lines[i]).find()) {
                inFence = !inFence;
                continue;
            }
            if (inFence) continue;
            Matcher ref = REF_ANCHOR.matcher(lines[i]);
            if (ref.matches() && renamed.containsKey(ref.group(2))) {
                lines[i] = ref.group(1) + renamed.get(ref.group(2)) + ref.group(3);
                continue;
            }
            Matcher m = INLINE_ANCHOR.matcher(lines[i]);
            StringBuilder sb = new StringBuilder();
            while (m.find()) {
                String target = renamed.getOrDefault(m.group(2), m.group(2));
                m.appendReplacement(sb, Matcher.quoteReplacement(m.group(1) + target + m.group(3)));
            }
            m.appendTail(sb);
            lines[i] = sb.toString();
        }
    }

    /**
     * Formats one TOC list item (without indentation): a numbered H2 becomes an ordered item
     * {@code 1. [Title](#anchor)}, a numbered H3–H6 a bullet with its legal number
     * {@code - 1.2 [Title](#anchor)}, and any other heading {@code - [Heading](#anchor)}.
     */
    static String tocItem(int level, String headingText) {
        String anchor = LinkValidator.slug(headingText);
        Number num = parse(level, headingText);
        if (num == null) return "- [" + headingText + "](#" + anchor + ")";
        if (level == 2) return num.number() + ". [" + num.title() + "](#" + anchor + ")";
        return "- " + num.number() + num.dot() + " [" + num.title() + "](#" + anchor + ")";
    }
}
