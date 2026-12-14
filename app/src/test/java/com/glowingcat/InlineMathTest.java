package com.glowingcat;

import static org.junit.Assert.*;

import com.glowingcat.aichat.MarkdownExtras;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.junit.Test;

/** Inline math follows the Pandoc rule for $ delimiters (MarkdownExtras.markInlineMath). */
public class InlineMathTest {

    /** Markdown -> HTML the way the preview and export do it. */
    private static String render(String md) {
        md = MarkdownExtras.protectEscapedDollars(MarkdownExtras.preprocessMarkdown(md));
        String html = HtmlRenderer.builder().build().render(Parser.builder().build().parse(md));
        return MarkdownExtras.markInlineMath(html).trim();
    }

    @Test
    public void pricesAreNotMath() {
        assertEquals("<p>memory and cost $2,495 (or $8,100 in 2026 dollars)</p>",
                render("memory and cost $2,495 (or $8,100 in 2026 dollars)"));
        assertEquals("<p>between $5 and $10</p>", render("between $5 and $10"));
        assertEquals("<p>it costs $5</p>", render("it costs $5"));
    }

    @Test
    public void inlineMathBecomesParenDelimiters() {
        assertEquals("<p>area \\(\\pi r^2\\) here</p>", render("area $\\pi r^2$ here"));
        assertEquals("<p>\\(x\\) and \\(y\\)</p>", render("$x$ and $y$"));
    }

    @Test
    public void closingDollarFollowedByDigitIsNotMath() {
        assertEquals("<p>$x$2</p>", render("$x$2"));
    }

    @Test
    public void spaceInsideDelimitersIsNotMath() {
        assertEquals("<p>$ x $</p>", render("$ x $"));
        assertEquals("<p>$x $</p>", render("$x $"));
    }

    @Test
    public void priceThenMathOnSameLine() {
        assertEquals("<p>$5 buys \\(x\\)</p>", render("$5 buys $x$"));
    }

    @Test
    public void escapedDollarIsLiteral() {
        assertEquals("<p>$x$ costs</p>", render("\\$x\\$ costs"));
        assertEquals("<p>\\(a\\) and $b$</p>", render("$a$ and \\$b\\$"));
    }

    @Test
    public void displayMathIsUntouched() {
        assertEquals("<p>$$x^2 + $y$$</p>", render("$$x^2 + $y$$"));
    }

    @Test
    public void codeIsUntouched() {
        assertEquals("<p><code>$x$</code></p>", render("`$x$`"));
        assertEquals("<pre><code>echo $HOME $x$\n</code></pre>", render("```\necho $HOME $x$\n```"));
        assertEquals("<p><code>\\$</code></p>", render("`\\$`"));
    }

    @Test
    public void attributesAreUntouched() {
        assertEquals("<p><a href=\"/a$b$c\">\\(t\\)</a></p>", render("[$t$](/a$b$c)"));
    }
}
