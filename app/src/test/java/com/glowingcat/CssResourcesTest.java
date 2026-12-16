package com.glowingcat;

import static org.junit.Assert.*;

import com.glowingcat.aichat.EmojiReplacer;
import com.glowingcat.aichat.SymbolReplacer;
import org.junit.Test;

/** The emoji, keyboard-symbol, and base styles live in .css resource files. */
public class CssResourcesTest {

    /** CSS with comments removed and whitespace collapsed, so formatting differences don't matter. */
    private static String compact(String css) {
        return css.replaceAll("(?s)/\\*.*?\\*/", "")
                .replaceAll("\\s+", " ")
                .replaceAll("\\s*([{}:;,])\\s*", "$1")
                .replace(";}", "}")
                .trim();
    }

    @Test
    public void emojiCssComesFromTheResourceFile() {
        String css = EmojiReplacer.emojiCss();
        assertTrue(css, css.contains("img.emoji"));
        assertEquals(compact("img.emoji { height: 1.2em; width: 1.2em; vertical-align: -0.2em; "
                + "margin: 0 0.05em; display: inline-block; }"), compact(css));
        assertNotNull(getClass().getResource("/emoji.css"));
    }

    @Test
    public void symbolCssComesFromTheResourceFile() {
        assertEquals(compact("img.kbd-symbol{margin:0;max-width:none;display:inline-block;"
                + "vertical-align:baseline;background:transparent;}"
                + "body.dark-mode img.kbd-symbol{filter:invert(1);}"), compact(SymbolReplacer.symbolCss()));
        assertNotNull(getClass().getResource("/symbols.css"));
    }

    @Test
    public void baseCssFillsInTheSettings() {
        String css = PreviewPanel.baseCss("Calibri", 16, "JetBrains Mono", 12, "#112233");
        assertEquals(compact("body { font-family: 'Calibri', sans-serif; font-size: 16pt; }"
                + "code, pre { font-family: 'JetBrains Mono', monospace; font-size: 12pt; }"
                + "::selection { background: #112233; }"), compact(css));
        assertFalse(css.contains("${"));
    }

    @Test
    public void baseCssCannotBeBrokenByTheSettings() {
        String css = PreviewPanel.baseCss("Evil'}</style><script>x", 14, "A;B\nC", 13, "red;} body{display:none");
        assertFalse(css, css.contains("</style>"));
        assertFalse(css, css.contains("<script"));
        assertTrue(css, css.contains("'Evil/stylescriptx'") || css.contains("'Evilstylescriptx'"));
        assertTrue(css, css.contains("'ABC'"));
        // An invalid color falls back to the default
        assertTrue(css, css.contains("background: #B482FF"));
    }

    @Test
    public void pageUsesTheBaseCss() {
        Preferences p = new Preferences();
        p.setPreviewFontFamily("Georgia");
        String html = PreviewPanel.getStyledHtml("<p>x</p>", null, p, true, "x");
        assertTrue(html.contains("font-family: 'Georgia', sans-serif"));
    }
}
