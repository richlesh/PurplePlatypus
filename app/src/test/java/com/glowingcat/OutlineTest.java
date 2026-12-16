package com.glowingcat;

import static org.junit.Assert.*;

import java.util.List;
import javax.swing.SwingUtilities;
import javax.swing.undo.UndoManager;
import org.junit.Test;

public class OutlineTest {

    private static String tree(OutlineParser.Heading h, String indent) {
        StringBuilder sb = new StringBuilder();
        for (OutlineParser.Heading c : h.children) {
            sb.append(indent).append(c.level).append(' ').append(c.title)
              .append(" [").append(c.line).append('-').append(c.endLine).append(")\n");
            sb.append(tree(c, indent + "  "));
        }
        return sb.toString();
    }

    @Test
    public void buildsTheHeadingTreeWithSectionRanges() {
        String md = "# Title\n\nIntro\n\n## A\ntext\n### A1\n## B\n# Second\n";
        assertEquals("1 Title [0-8)\n  2 A [4-7)\n    3 A1 [6-7)\n  2 B [7-8)\n1 Second [8-9)\n",
                tree(OutlineParser.parse(md), ""));
    }

    @Test
    public void skippedLevelsNestUnderTheNearestLowerHeading() {
        assertEquals("1 A [0-3)\n  3 C [1-2)\n  2 B [2-3)\n", tree(OutlineParser.parse("# A\n### C\n## B\n"), ""));
    }

    @Test
    public void ignoresFencedCodeFrontMatterAndNonHeadings() {
        String md = "---\ntitle: x\n# not a heading\n---\n# Real\n```\n# code\n```\n~~~~\n## also code\n~~~~\n#hashtag\n####### seven\n## Next ##\n";
        assertEquals("1 Real [4-14)\n  2 Next [13-14)\n", tree(OutlineParser.parse(md), ""));
    }

    @Test
    public void titlesAreCleaned() {
        OutlineParser.Heading root = OutlineParser.parse("## [Docs](http://x.org) and ![i](a.png)  ##\n#\n");
        assertEquals("Docs and", root.children.get(0).title);
        assertEquals("", root.children.get(1).title);
    }

    // ---- moving sections ----

    private static String move(String md, int src, int parent, int index) {
        OutlineSections.Move m = OutlineSections.move(md, src, parent, index);
        return m == null ? null : m.text();
    }

    private static final String DOC = "# Title\n\n## A\na text\n\n### A1\na1 text\n\n## B\nb text\n\n## C\nc text\n";

    @Test
    public void movesASectionBeforeASibling() {
        // C goes before A (index 0 under Title)
        assertEquals("# Title\n\n## C\nc text\n\n## A\na text\n\n### A1\na1 text\n\n## B\nb text\n",
                move(DOC, 11, 0, 0));
    }

    @Test
    public void movesASectionAfterItsSiblings() {
        // A (with its subsection) goes to the end of Title
        assertEquals("# Title\n\n## B\nb text\n\n## C\nc text\n\n## A\na text\n\n### A1\na1 text\n",
                move(DOC, 2, 0, 3));
    }

    @Test
    public void droppingBesideItselfChangesNothing() {
        assertNull(move(DOC, 8, 0, 1)); // before itself
        assertNull(move(DOC, 8, 0, 2)); // after itself
    }

    @Test
    public void cannotDropInsideItself() {
        assertNull(move(DOC, 2, 2, 0));
        assertNull(move(DOC, 2, 5, 0));
    }

    @Test
    public void movingIntoAnotherSectionChangesLevels() {
        // B becomes a child of A, after A1: H2 -> H3
        String out = move(DOC, 8, 2, 1);
        assertEquals("# Title\n\n## A\na text\n\n### A1\na1 text\n\n### B\nb text\n\n## C\nc text\n", out);
        // A with A1 into C: H2 -> H3 and H3 -> H4
        assertEquals("# Title\n\n## B\nb text\n\n## C\nc text\n\n### A\na text\n\n#### A1\na1 text\n",
                move(DOC, 2, 11, 0));
    }

    @Test
    public void promotingASubsectionToTheSiblingLevel() {
        // A1 becomes a sibling of A and B (before B): H3 -> H2
        assertEquals("# Title\n\n## A\na text\n\n## A1\na1 text\n\n## B\nb text\n\n## C\nc text\n",
                move(DOC, 5, 0, 1));
    }

    @Test
    public void demotingInPlaceMakesItAChildOfThePreviousSection() {
        // B dropped as the last child of A: stays where it is, H2 -> H3
        assertEquals("# Title\n\n## A\na text\n\n### A1\na1 text\n\n### B\nb text\n\n## C\nc text\n",
                move(DOC, 8, 2, 1));
    }

    @Test
    public void refusesToGoPastLevelSix() {
        String md = "# A\n###### Deep\n# B\n";
        // B as a child of Deep would be level 7
        assertNull(move(md, 2, 1, 0));
    }

    @Test
    public void codeFencesInsideAMovedSectionKeepTheirHashes() {
        String md = "# X\n# A\n```\n# comment\n```\n## Sub\n";
        // A becomes a child of X: its heading and Sub go down a level, the code line does not
        assertEquals("# X\n## A\n```\n# comment\n```\n### Sub\n", move(md, 1, 0, 0));
    }

    @Test
    public void lastSectionWithoutTrailingNewlineMovesCleanly() {
        assertEquals("# B\ny\n\n# A\nx", move("# A\nx\n# B\ny", 0, -1, 2));
    }

    @Test
    public void movedHeadingLineIsReported() {
        OutlineSections.Move m = OutlineSections.move(DOC, 11, 0, 0);
        assertEquals(2, m.headingLine());
    }

    @Test
    public void replaceTextIsOneUndoStep() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            javax.swing.JTextArea area = new javax.swing.JTextArea(DOC);
            UndoManager undo = new UndoManager();
            area.getDocument().addUndoableEditListener(undo);
            String moved = move(DOC, 11, 0, 0);
            OutlineSections.replaceText(area, undo, DOC, moved);
            assertEquals(moved, area.getText());
            undo.undo();
            assertEquals(DOC, area.getText());
            assertFalse(undo.canUndo());
        });
    }

    @Test
    public void panelShowsHeadingsAndFollowsTheCaret() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            OutlinePanel panel = new OutlinePanel(new OutlinePanel.Listener() {
                public void goTo(int line, boolean focusEditor) {}
                public boolean move(int srcLine, int parentLine, int childIndex) { return false; }
            });
            panel.setText(DOC);
            List<OutlineParser.Heading> hs = panel.headings();
            assertEquals(5, hs.size());
            assertEquals(DOC, panel.snapshot());
            panel.selectHeadingAt(6); // inside A1
            // no exception and the tree keeps working after a rebuild
            panel.setText(DOC + "## D\n");
            assertEquals(6, panel.headings().size());
        });
    }
}
