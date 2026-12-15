/*
 * (c) 2026 Glowing Cat Software
 */

/**
 * MarkdownToggle.java
 *
 * Text transformations behind the Markdown menu's toggle commands (Bold, Italic,
 * Inline Code, Block Quote, and the other inline wrappers).
 */
package com.glowingcat;

/**
 * Computes toggle edits for Markdown formatting commands. Each method takes the
 * full document text and the selection and returns an {@link Edit} describing
 * the replacement, or {@code null} if there is nothing to do.
 */
final class MarkdownToggle {

    private MarkdownToggle() {}

    /**
     * A replacement of {@code text[start, end)} with {@code replacement},
     * followed by selecting {@code [selStart, selEnd)} in the new text.
     */
    record Edit(int start, int end, String replacement, int selStart, int selEnd) {}

    /** Emphasis bit for italic ({@code *text*}). */
    static final int ITALIC = 1;
    /** Emphasis bit for bold ({@code **text**}). */
    static final int BOLD = 2;

    /**
     * Toggles italic or bold on the selection. Asterisk (or underscore) runs on
     * both sides of the selection, inside or just outside it, are read as a
     * level: 1 = italic, 2 = bold, 3 = bold italic. The requested bit is flipped,
     * so Bold on {@code *x*} gives {@code ***x***} and Italic on
     * {@code ***x***} gives {@code **x**}.
     *
     * @param bit {@link #ITALIC} or {@link #BOLD}
     */
    static Edit toggleEmphasis(String text, int start, int end, int bit) {
        if (start >= end) return null;
        String inner = text.substring(start, end);
        char c = emphasisChar(text, start, end);

        int inLead = run(inner, 0, 1, c);
        int inTrail = inLead == inner.length() ? 0 : run(inner, inner.length() - 1, -1, c);
        int outLead = run(text, start - 1, -1, c);
        int outTrail = run(text, end, 1, c);

        int level = Math.min(3, Math.min(inLead + outLead, inTrail + outTrail));
        int newLevel = level ^ bit;

        int inUsedL = Math.min(inLead, level);
        int inUsedR = Math.min(inTrail, level);
        int regionStart = start - (level - inUsedL);
        int regionEnd = end + (level - inUsedR);
        String core = inner.substring(inUsedL, inner.length() - inUsedR);

        String marks = String.valueOf(c).repeat(newLevel);
        String replacement = marks + core + marks;
        return new Edit(regionStart, regionEnd, replacement, regionStart, regionStart + replacement.length());
    }

    /**
     * Toggles a fixed prefix/suffix pair such as {@code `}, {@code ~~},
     * {@code ++}, {@code $}, or {@code <sup>}/{@code </sup>}. If the selection
     * starts and ends with the markers, or the markers sit just outside it,
     * they are removed; otherwise the selection is wrapped.
     */
    static Edit toggleWrap(String text, int start, int end, String prefix, String suffix) {
        if (start >= end) return null;
        String inner = text.substring(start, end);
        if (inner.length() >= prefix.length() + suffix.length()
                && inner.startsWith(prefix) && inner.endsWith(suffix)) {
            String core = inner.substring(prefix.length(), inner.length() - suffix.length());
            return new Edit(start, end, core, start, start + core.length());
        }
        if (start >= prefix.length() && text.startsWith(prefix, start - prefix.length())
                && text.startsWith(suffix, end)) {
            int s = start - prefix.length();
            return new Edit(s, end + suffix.length(), inner, s, s + inner.length());
        }
        String wrapped = prefix + inner + suffix;
        return new Edit(start, end, wrapped, start, start + wrapped.length());
    }

    /**
     * Toggles a block quote on the lines touched by the selection. If every
     * non-blank line is already quoted, one level of {@code >} is removed from
     * each line; otherwise {@code "> "} is added to every line.
     */
    static Edit toggleBlockQuote(String text, int start, int end) {
        int lineStart = text.lastIndexOf('\n', start - 1) + 1;
        // A selection ending right after a newline doesn't include the next line.
        int effEnd = (end > start && text.charAt(end - 1) == '\n') ? end - 1 : end;
        int lineEnd = text.indexOf('\n', effEnd);
        if (lineEnd < 0) lineEnd = text.length();

        String[] lines = text.substring(lineStart, lineEnd).split("\n", -1);
        boolean allQuoted = false;
        for (String line : lines) {
            if (line.isBlank()) continue;
            if (!line.matches("^ {0,3}>.*")) { allQuoted = false; break; }
            allQuoted = true;
        }

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.length; i++) {
            if (i > 0) sb.append('\n');
            String line = lines[i];
            sb.append(allQuoted ? line.replaceFirst("^ {0,3}> ?", "") : "> " + line);
        }
        String replacement = sb.toString();
        return new Edit(lineStart, lineEnd, replacement, lineStart, lineStart + replacement.length());
    }

    /** Uses underscore emphasis if the selection is already marked with {@code _}, else {@code *}. */
    private static char emphasisChar(String text, int start, int end) {
        String inner = text.substring(start, end);
        boolean underscore = (!inner.isEmpty() && inner.charAt(0) == '_' && inner.charAt(inner.length() - 1) == '_')
                || (start > 0 && end < text.length() && text.charAt(start - 1) == '_' && text.charAt(end) == '_');
        return underscore ? '_' : '*';
    }

    /** Counts consecutive {@code c} characters from {@code i} stepping by {@code step}. */
    private static int run(String s, int i, int step, char c) {
        int n = 0;
        while (i >= 0 && i < s.length() && s.charAt(i) == c) { n++; i += step; }
        return n;
    }
}
