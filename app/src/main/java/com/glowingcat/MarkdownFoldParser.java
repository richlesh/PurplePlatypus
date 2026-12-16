/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;
import org.fife.ui.rsyntaxtextarea.folding.Fold;
import org.fife.ui.rsyntaxtextarea.folding.FoldParser;
import org.fife.ui.rsyntaxtextarea.folding.FoldType;

import javax.swing.text.BadLocationException;
import java.util.ArrayList;
import java.util.List;

/**
 * Folds Markdown sections: each heading folds the lines below it, down to the last non-blank
 * line before the next heading of the same or a higher level. Subsections are nested folds, so
 * folding a section hides its subsections too. Blank lines before the next heading stay visible,
 * and headings in fenced code blocks or front matter are not folded (see {@link OutlineParser}).
 */
final class MarkdownFoldParser implements FoldParser {

    @Override
    public List<Fold> getFolds(RSyntaxTextArea textArea) {
        List<Fold> folds = new ArrayList<>();
        try {
            String text = textArea.getText();
            addFolds(textArea, OutlineParser.lines(text), OutlineParser.parse(text).children, null, folds);
        } catch (BadLocationException ex) {
            // The document changed while parsing; the next change reparses
        }
        return folds;
    }

    private void addFolds(RSyntaxTextArea area, List<String> lines, List<OutlineParser.Heading> headings,
                          Fold parent, List<Fold> out) throws BadLocationException {
        int lineCount = area.getLineCount();
        for (OutlineParser.Heading h : headings) {
            if (h.line >= lineCount) break;
            int last = Math.min(h.endLine, lines.size()) - 1;
            while (last > h.line && lines.get(last).isBlank()) last--;
            last = Math.min(last, lineCount - 1);
            Fold fold = null;
            if (last > h.line) {
                int start = area.getLineStartOffset(h.line);
                fold = parent == null ? new Fold(FoldType.CODE, area, start) : parent.createChild(FoldType.CODE, start);
                // End of the last line that is hidden: its line break, or the end of the document
                fold.setEndOffset(Math.min(area.getLineEndOffset(last) - 1, area.getDocument().getLength()));
                if (parent == null) out.add(fold);
            }
            // A heading with nothing of its own below it can still have folded children
            addFolds(area, lines, h.children, fold != null ? fold : parent, out);
        }
    }
}
