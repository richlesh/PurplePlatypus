package com.glowingcat.spellcheck;

import static org.junit.Assert.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class IncrementalCheckerTest {

    /** Flags every "teh" in the text, and records which texts were checked. */
    private static final class FakeChecker implements java.util.function.Function<String, List<SpellCheckService.SpellError>> {
        final List<String> checked = new ArrayList<>();

        @Override
        public List<SpellCheckService.SpellError> apply(String text) {
            checked.add(text);
            List<SpellCheckService.SpellError> out = new ArrayList<>();
            for (int i = text.indexOf("teh"); i >= 0; i = text.indexOf("teh", i + 1)) {
                out.add(new SpellCheckService.SpellError(i, i + 3, "typo", List.of("the")));
            }
            return out;
        }
    }

    private static List<int[]> spans(List<IncrementalChecker.Paragraph> ps) {
        List<int[]> out = new ArrayList<>();
        for (IncrementalChecker.Paragraph p : ps) out.add(new int[] {p.start(), p.end()});
        return out;
    }

    @Test
    public void paragraphsAreSplitAtBlankLines() {
        String text = "one\ntwo\n\n  \nthree\n\n\nfour";
        List<IncrementalChecker.Paragraph> ps = IncrementalChecker.paragraphs(text);
        assertEquals(3, ps.size());
        assertEquals("one\ntwo", text.substring(ps.get(0).start(), ps.get(0).end()));
        assertEquals("three", text.substring(ps.get(1).start(), ps.get(1).end()));
        assertEquals("four", text.substring(ps.get(2).start(), ps.get(2).end()));
        assertTrue(IncrementalChecker.paragraphs("").isEmpty());
        assertTrue(IncrementalChecker.paragraphs("\n\n  \n").isEmpty());
        assertEquals(1, IncrementalChecker.paragraphs("only\n").size());
    }

    @Test
    public void errorsGetDocumentOffsets() {
        FakeChecker fake = new FakeChecker();
        IncrementalChecker c = new IncrementalChecker(fake);
        String text = "fine\n\nsee teh cat\n\nand teh dog";
        List<SpellCheckService.SpellError> errors = c.check(text, List.of(), 0, text.length(), null, () -> false);
        assertEquals(2, errors.size());
        assertEquals("teh", text.substring(errors.get(0).startOffset(), errors.get(0).endOffset()));
        assertEquals("teh", text.substring(errors.get(1).startOffset(), errors.get(1).endOffset()));
        assertTrue(errors.get(0).startOffset() < errors.get(1).startOffset());
    }

    @Test
    public void onlyChangedParagraphsAreCheckedAgain() {
        FakeChecker fake = new FakeChecker();
        IncrementalChecker c = new IncrementalChecker(fake);
        String before = "alpha teh\n\nbeta\n\ngamma teh";
        c.check(before, List.of(), 0, before.length(), null, () -> false);
        assertEquals(3, fake.checked.size());

        fake.checked.clear();
        String after = "new line\nalpha teh\n\nbeta edited\n\ngamma teh";
        List<SpellCheckService.SpellError> errors = c.check(after, List.of(), 0, after.length(), null, () -> false);
        // The edited paragraphs are new text; "gamma teh" moved but is unchanged
        assertEquals(List.of("new line\nalpha teh", "beta edited"), fake.checked);
        assertEquals(2, errors.size());
        assertEquals(after.indexOf("gamma teh") + 6, errors.get(1).startOffset());
    }

    @Test
    public void clearForgetsResults() {
        FakeChecker fake = new FakeChecker();
        IncrementalChecker c = new IncrementalChecker(fake);
        c.check("a\n\nb", List.of(), 0, 4, null, () -> false);
        c.clear();
        assertEquals(0, c.cachedParagraphs());
        fake.checked.clear();
        c.check("a\n\nb", List.of(), 0, 4, null, () -> false);
        assertEquals(2, fake.checked.size());
    }

    @Test
    public void paragraphsInsideSkipRegionsAreNotChecked() {
        FakeChecker fake = new FakeChecker();
        IncrementalChecker c = new IncrementalChecker(fake);
        String text = "intro teh\n\n```\nteh code\n\nmore code\n```\n\nafter";
        List<int[]> skip = MarkdownSpellFilter.computeSkipRegions(text);
        List<SpellCheckService.SpellError> errors = c.check(text, skip, 0, text.length(), null, () -> false);
        assertFalse(fake.checked.toString(), fake.checked.stream().anyMatch(s -> s.contains("more code")));
        assertEquals(1, errors.size() - (int) errors.stream()
                .filter(e -> e.startOffset() > text.indexOf("```")).count());
    }

    @Test
    public void visibleParagraphsAreCheckedAndReportedFirst() {
        FakeChecker fake = new FakeChecker();
        IncrementalChecker c = new IncrementalChecker(fake);
        String text = "p1 teh\n\np2\n\np3 teh\n\np4";
        int visStart = text.indexOf("p3"), visEnd = visStart + 2;
        List<IncrementalChecker.Partial> partials = new ArrayList<>();
        List<SpellCheckService.SpellError> all = c.check(text, List.of(), visStart, visEnd, partials::add, () -> false);
        assertEquals("p3 teh", fake.checked.get(0));
        assertEquals(1, partials.size());
        assertEquals(1, partials.get(0).errors().size());
        assertEquals(text.indexOf("p3 teh") + 3, partials.get(0).errors().get(0).startOffset());
        assertEquals(1, partials.get(0).ranges().size());
        assertEquals(2, all.size());

        // Everything is known now: no partial report the second time
        partials.clear();
        c.check(text, List.of(), visStart, visEnd, partials::add, () -> false);
        assertTrue(partials.isEmpty());
    }

    @Test
    public void cancellingStopsTheCheck() {
        FakeChecker fake = new FakeChecker();
        IncrementalChecker c = new IncrementalChecker(fake);
        int[] polls = {0};
        assertNull(c.check("a\n\nb\n\nc", List.of(), 0, 0, null, () -> ++polls[0] > 1));
        assertEquals(1, fake.checked.size());
    }

    @Test
    public void fullySkipped() {
        List<int[]> skip = List.of(new int[] {5, 20}, new int[] {30, 40});
        assertTrue(IncrementalChecker.fullySkipped(6, 19, skip));
        assertTrue(IncrementalChecker.fullySkipped(30, 40, skip));
        assertFalse(IncrementalChecker.fullySkipped(4, 10, skip));
        assertFalse(IncrementalChecker.fullySkipped(18, 32, skip));
    }
}
