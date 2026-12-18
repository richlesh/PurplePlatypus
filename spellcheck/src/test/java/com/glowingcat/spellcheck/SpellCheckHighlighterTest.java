package com.glowingcat.spellcheck;

import static org.junit.Assert.*;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.junit.Test;

public class SpellCheckHighlighterTest {

    private static SpellCheckService.SpellError err(int s, int e, boolean grammar) {
        return new SpellCheckService.SpellError(s, e, "m", List.of("x"),
                grammar ? SpellCheckService.ErrorType.GRAMMAR : SpellCheckService.ErrorType.SPELLING);
    }

    @Test
    public void usesOneHighlightAndTracksEdits() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            RSyntaxTextArea area = new RSyntaxTextArea("see teh cat and teh dog");
            SpellCheckHighlighter h = new SpellCheckHighlighter(area);
            h.applyHighlights(List.of(err(4, 7, false), err(16, 19, false)), List.of());
            assertEquals(1, area.getHighlighter().getHighlights().length);

            // Typing before the errors moves them
            area.insert("Please ", 0);
            SpellCheckService.SpellError e = h.getErrorAtOffset(12);
            assertNotNull(e);
            assertEquals(11, e.startOffset());
            assertEquals("teh", area.getText().substring(e.startOffset(), e.endOffset()));
            assertNull(h.getErrorAtOffset(0));
            assertEquals(2, h.getCurrentErrors().size());

            h.clearHighlights();
            assertEquals(0, area.getHighlighter().getHighlights().length);
            assertNull(h.getErrorAtOffset(12));
        });
    }

    @Test
    public void skipRegionsAndOutOfRangeErrorsAreDropped() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            RSyntaxTextArea area = new RSyntaxTextArea("abc `teh` def");
            SpellCheckHighlighter h = new SpellCheckHighlighter(area);
            h.applyHighlights(List.of(err(5, 8, false), err(10, 13, false), err(50, 60, false)),
                    List.<int[]>of(new int[] {4, 9}));
            assertEquals(1, h.getCurrentErrors().size());
            assertEquals(10, h.getCurrentErrors().get(0).startOffset());
        });
    }

    @Test
    public void partialUpdateReplacesOnlyTheGivenRanges() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            RSyntaxTextArea area = new RSyntaxTextArea("aaa bbb\n\nccc ddd");
            SpellCheckHighlighter h = new SpellCheckHighlighter(area);
            h.applyHighlights(List.of(err(0, 3, false), err(9, 12, false)), List.of());
            // Recheck of the second paragraph only: its error moves to "ddd", the first stays
            h.applyHighlights(List.of(err(13, 16, true)), List.of(), List.<int[]>of(new int[] {9, 16}));
            List<SpellCheckService.SpellError> now = h.getCurrentErrors();
            assertEquals(2, now.size());
            assertEquals(0, now.get(0).startOffset());
            assertEquals(13, now.get(1).startOffset());
            assertTrue(now.get(1).isGrammar());
        });
    }

    @Test
    public void longErrorsAreFoundFromAnyOffsetInside() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String text = "x".repeat(2000);
            RSyntaxTextArea area = new RSyntaxTextArea(text);
            SpellCheckHighlighter h = new SpellCheckHighlighter(area);
            h.applyHighlights(List.of(err(10, 1500, true)), List.of());
            assertNotNull(h.getErrorAtOffset(1400));
        });
    }

    /** Average ms to paint a frame while scrolling through the document. */
    private static double scrollFrameMs(javax.swing.JFrame f, JScrollPane sp) {
        BufferedImage img = new BufferedImage(600, 400, BufferedImage.TYPE_INT_ARGB);
        long t0 = System.nanoTime();
        int frames = 60;
        for (int frame = 0; frame < frames; frame++) {
            sp.getViewport().setViewPosition(new java.awt.Point(0, frame * 700));
            Graphics2D g = img.createGraphics();
            sp.paint(g);
            g.dispose();
        }
        return (System.nanoTime() - t0) / 1e6 / frames;
    }

    @Test
    public void paintingCostDoesNotGrowWithTheNumberOfErrors() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            StringBuilder sb = new StringBuilder();
            List<SpellCheckService.SpellError> errors = new ArrayList<>();
            for (int i = 0; i < 5000; i++) {
                int s = sb.length();
                sb.append("teh word here and some more words\n");
                errors.add(err(s, s + 3, false));
            }
            RSyntaxTextArea area = new RSyntaxTextArea(sb.toString());
            area.setLineWrap(true);
            JScrollPane sp = new JScrollPane(area);
            javax.swing.JFrame f = new javax.swing.JFrame();
            f.add(sp);
            f.setSize(600, 400);
            f.pack();
            f.setSize(600, 400);
            f.validate();
            try {
                scrollFrameMs(f, sp); // warm up
                double without = scrollFrameMs(f, sp);
                SpellCheckHighlighter h = new SpellCheckHighlighter(area);
                h.applyHighlights(errors, List.of());
                scrollFrameMs(f, sp);
                double with = scrollFrameMs(f, sp);
                // Drawing all 5,000 underlines on every frame cost several times the frame itself
                assertTrue("without " + without + " ms, with " + with + " ms", with < without * 2 + 3);
            } finally {
                f.dispose();
            }
        });
    }
}
