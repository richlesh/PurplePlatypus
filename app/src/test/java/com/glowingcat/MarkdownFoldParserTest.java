package com.glowingcat;

import static org.junit.Assert.*;

import java.util.List;
import javax.swing.SwingUtilities;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.SyntaxConstants;
import org.fife.ui.rsyntaxtextarea.folding.Fold;
import org.fife.ui.rsyntaxtextarea.folding.FoldManager;
import org.fife.ui.rsyntaxtextarea.folding.FoldParserManager;
import org.junit.Test;

public class MarkdownFoldParserTest {

    private static final String DOC = "# Title\n\nIntro\n\n## A\na text\n\n### A1\na1 text\n\n## B\nb text\n\n```\n# not a heading\n```\n";

    private static RSyntaxTextArea area(String text) {
        FoldParserManager.get().addFoldParserMapping(SyntaxConstants.SYNTAX_STYLE_MARKDOWN, new MarkdownFoldParser());
        RSyntaxTextArea a = new RSyntaxTextArea();
        a.setSyntaxEditingStyle(SyntaxConstants.SYNTAX_STYLE_MARKDOWN);
        a.setCodeFoldingEnabled(true);
        a.setText(text);
        return a;
    }

    private static String describe(List<Fold> folds, String indent) {
        StringBuilder sb = new StringBuilder();
        for (Fold f : folds) {
            sb.append(indent).append(f.getStartLine()).append('-').append(f.getEndLine()).append('\n');
            List<Fold> kids = new java.util.ArrayList<>();
            for (int i = 0; i < f.getChildCount(); i++) kids.add(f.getChild(i));
            sb.append(describe(kids, indent + "  "));
        }
        return sb.toString();
    }

    @Test
    public void headingsFoldTheirSectionsAsNestedFolds() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            RSyntaxTextArea a = area(DOC);
            // Title: lines 0-15; A: 4-8 (the blank line before B stays visible); A1: 7-8; B: 10-15
            assertEquals("0-15\n  4-8\n    7-8\n  10-15\n", describe(new MarkdownFoldParser().getFolds(a), ""));
        });
    }

    @Test
    public void headingWithNothingBelowItHasNoFold() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            RSyntaxTextArea a = area("# A\n## B\n## C\ntext\n");
            assertEquals("0-3\n  2-3\n", describe(new MarkdownFoldParser().getFolds(a), ""));
        });
    }

    @Test
    public void foldingAHeadingHidesItsSectionButNotTheNextOne() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            RSyntaxTextArea a = area(DOC);
            FoldManager fm = a.getFoldManager();
            fm.reparse();
            Fold sectionA = fm.getFold(0).getChild(0);
            sectionA.setCollapsed(true);
            assertFalse(fm.isLineHidden(4));  // the heading itself
            assertTrue(fm.isLineHidden(5));
            assertTrue(fm.isLineHidden(8));   // through its subsection
            assertFalse(fm.isLineHidden(9));  // blank line before the next heading
            assertFalse(fm.isLineHidden(10)); // "## B"
        });
    }

    @Test
    public void emptyAndHeadinglessDocumentsHaveNoFolds() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            assertTrue(new MarkdownFoldParser().getFolds(area("")).isEmpty());
            assertTrue(new MarkdownFoldParser().getFolds(area("just text\nmore\n")).isEmpty());
            assertTrue(new MarkdownFoldParser().getFolds(area("# Only a heading")).isEmpty());
        });
    }

    @Test
    public void documentWithoutTrailingNewlineFoldsToTheEnd() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            RSyntaxTextArea a = area("# A\nx\ny");
            assertEquals("0-2\n", describe(new MarkdownFoldParser().getFolds(a), ""));
        });
    }
}
