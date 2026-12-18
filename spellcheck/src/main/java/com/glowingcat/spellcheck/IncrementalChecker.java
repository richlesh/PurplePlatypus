/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.spellcheck;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/**
 * Checks a document paragraph by paragraph and remembers the result for each paragraph's text,
 * so after an edit only the changed paragraphs go to LanguageTool. Paragraphs are separated by
 * blank lines; a paragraph that lies entirely in a skip region (a code block, front matter) is
 * not checked at all. Not thread-safe: use it from one thread.
 */
final class IncrementalChecker {

    /** A paragraph: [start, end) in the document. */
    record Paragraph(int start, int end) {}

    /** Paragraphs remembered; enough for a long book, small enough to bound memory. */
    static final int CACHE_SIZE = 20_000;

    private final Function<String, List<SpellCheckService.SpellError>> checker;
    private final Map<String, List<SpellCheckService.SpellError>> cache =
            new LinkedHashMap<>(256, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, List<SpellCheckService.SpellError>> e) {
                    return size() > CACHE_SIZE;
                }
            };

    /** @param checker checks one paragraph's text; offsets in its result are relative to that text */
    IncrementalChecker(Function<String, List<SpellCheckService.SpellError>> checker) {
        this.checker = checker;
    }

    /** Forgets all results, for example after a language, rule, or dictionary change. */
    void clear() {
        cache.clear();
    }

    int cachedParagraphs() {
        return cache.size();
    }

    /** Splits text into paragraphs at blank lines (lines that are empty or only whitespace). */
    static List<Paragraph> paragraphs(String text) {
        List<Paragraph> out = new ArrayList<>();
        int n = text.length();
        int start = -1, lineStart = 0;
        while (lineStart <= n) {
            int lineEnd = text.indexOf('\n', lineStart);
            if (lineEnd < 0) lineEnd = n;
            boolean blank = text.substring(lineStart, lineEnd).isBlank();
            if (blank) {
                if (start >= 0) {
                    out.add(new Paragraph(start, lastNonNewline(text, start, lineStart)));
                    start = -1;
                }
            } else if (start < 0) {
                start = lineStart;
            }
            if (lineEnd == n) break;
            lineStart = lineEnd + 1;
        }
        if (start >= 0) out.add(new Paragraph(start, lastNonNewline(text, start, n)));
        return out;
    }

    private static int lastNonNewline(String text, int start, int end) {
        while (end > start && (text.charAt(end - 1) == '\n' || text.charAt(end - 1) == '\r')) end--;
        return end;
    }

    /** True if [start, end) lies entirely inside one of the (sorted, merged) skip regions. */
    static boolean fullySkipped(int start, int end, List<int[]> skipRegions) {
        for (int[] r : skipRegions) {
            if (r[0] <= start && end <= r[1]) return true;
            if (r[0] > start) break;
        }
        return false;
    }

    /** Errors found so far, with document offsets, and the ranges they cover. */
    record Partial(List<SpellCheckService.SpellError> errors, List<int[]> ranges) {}

    /**
     * Checks {@code text}, paragraphs touching [visibleStart, visibleEnd) first.
     *
     * @param onVisible called once with the results for the visible paragraphs, before the rest
     *                  are checked (only when some paragraphs were still unchecked)
     * @param cancelled polled between paragraphs; returning true stops the check
     * @return the errors of the whole document, or null if cancelled
     */
    List<SpellCheckService.SpellError> check(String text, List<int[]> skipRegions,
                                             int visibleStart, int visibleEnd,
                                             java.util.function.Consumer<Partial> onVisible,
                                             BooleanSupplier cancelled) {
        List<Paragraph> all = paragraphs(text);
        List<Paragraph> visible = new ArrayList<>(), rest = new ArrayList<>();
        for (Paragraph p : all) {
            if (fullySkipped(p.start(), p.end(), skipRegions)) continue;
            if (p.end() >= visibleStart && p.start() <= visibleEnd) visible.add(p);
            else rest.add(p);
        }
        Map<Paragraph, List<SpellCheckService.SpellError>> found = new LinkedHashMap<>();
        for (Paragraph p : visible) {
            if (cancelled.getAsBoolean()) return null;
            checkOne(text, p, found);
        }
        boolean restUnchecked = false;
        for (Paragraph p : rest) {
            if (!cache.containsKey(text.substring(p.start(), p.end()))) {
                restUnchecked = true;
                break;
            }
        }
        if (restUnchecked && onVisible != null && !visible.isEmpty()) {
            List<int[]> ranges = new ArrayList<>();
            for (Paragraph p : visible) ranges.add(new int[] {p.start(), p.end()});
            onVisible.accept(new Partial(absolute(found), ranges));
        }
        for (Paragraph p : rest) {
            if (cancelled.getAsBoolean()) return null;
            checkOne(text, p, found);
        }
        return absolute(found);
    }

    /** Looks the paragraph up, or checks it and remembers the result. */
    private void checkOne(String text, Paragraph p, Map<Paragraph, List<SpellCheckService.SpellError>> found) {
        String key = text.substring(p.start(), p.end());
        List<SpellCheckService.SpellError> errors = cache.get(key);
        if (errors == null) {
            errors = checker.apply(key);
            errors = errors == null ? Collections.emptyList() : List.copyOf(errors);
            cache.put(key, errors);
        }
        found.put(p, errors);
    }

    private static List<SpellCheckService.SpellError> absolute(Map<Paragraph, List<SpellCheckService.SpellError>> found) {
        List<SpellCheckService.SpellError> out = new ArrayList<>();
        for (Map.Entry<Paragraph, List<SpellCheckService.SpellError>> e : found.entrySet()) {
            int base = e.getKey().start();
            for (SpellCheckService.SpellError err : e.getValue()) {
                out.add(new SpellCheckService.SpellError(base + err.startOffset(), base + err.endOffset(),
                        err.message(), err.suggestions(), err.type()));
            }
        }
        out.sort((a, b) -> Integer.compare(a.startOffset(), b.startOffset()));
        return out;
    }
}
