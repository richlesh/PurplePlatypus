package com.glowingcat;

import static org.junit.Assert.*;

import java.util.List;
import java.util.stream.Collectors;
import org.junit.Test;

/** Check Strict: what GitHub and plain CommonMark don't render the way PurplePlatypus does. */
public class StrictCheckerTest {

    /** "key@text" for each issue, so tests show both what was found and where. */
    private static List<String> check(String md, StrictChecker.Profile p) {
        return StrictChecker.check(md, p).stream()
                .map(i -> i.key().replace("strict.", "") + "@" + md.substring(i.offset(), i.offset() + i.length()))
                .collect(Collectors.toList());
    }

    private static List<String> gh(String md) {
        return check(md, StrictChecker.Profile.GITHUB);
    }

    private static List<String> cm(String md) {
        return check(md, StrictChecker.Profile.MARKDOWN);
    }

    @Test
    public void purplePlatypusExtrasFailBoth() {
        String md = "H~2~O and x^2^ and ++ins++ ![a](a.png){width=50%}";
        List<String> g = gh(md);
        assertTrue(g.toString(), g.contains("subscript.github@~2~"));
        assertTrue(g.toString(), g.contains("superscript@^2^"));
        assertTrue(g.toString(), g.contains("insert@++ins++"));
        assertTrue(g.toString(), g.contains("imageAttributes@![a](a.png){width=50%}"));
        List<String> c = cm(md);
        assertTrue(c.toString(), c.contains("subscript.markdown@~2~"));
        assertTrue(c.toString(), c.contains("superscript@^2^"));
    }

    @Test
    public void gfmExtensionsFailOnlyMarkdown() {
        String md = "---\ntitle: x\n---\n\n| a | b |\n|---|---|\n| 1 | 2 |\n\n- [ ] task\n\n"
                + "~~gone~~ see https://example.com/ and[^1].\n\n[^1]: note\n";
        assertEquals(List.of(), gh(md));
        List<String> c = cm(md);
        String s = c.toString();
        assertTrue(s, c.stream().anyMatch(x -> x.startsWith("frontMatter@---")));
        assertTrue(s, c.stream().anyMatch(x -> x.startsWith("pipeTable@| a | b |")));
        assertTrue(s, c.contains("taskList@[ ]"));
        assertTrue(s, c.contains("strikethrough@~~gone~~"));
        assertTrue(s, c.contains("bareUrl@https://example.com/"));
        assertTrue(s, c.contains("footnote@[^1]"));
    }

    @Test
    public void diagramsMathAndAlertsDontRenderInMarkdown() {
        String md = "```mermaid\ngraph TD; A-->B;\n```\n\n```math\nx\n```\n\nArea $\\pi r^2$ and\n\n$$x=1$$\n\n"
                + "> [!NOTE]\n> Hi\n\nParty :tada:\n";
        assertEquals(List.of(), gh(md));
        List<String> c = cm(md);
        String s = c.toString();
        assertTrue(s, c.contains("mermaid@```mermaid"));
        assertTrue(s, c.contains("mathBlock@```math"));
        assertTrue(s, c.contains("math@$\\pi r^2$"));
        assertTrue(s, c.contains("math@$$x=1$$"));
        assertTrue(s, c.contains("alert@> [!NOTE]"));
        assertTrue(s, c.contains("emoji@:tada:"));
    }

    @Test
    public void pricesAreNotMath() {
        assertEquals(List.of(), cm("It costs $5 and $10."));
        assertEquals(List.of(), gh("It costs $5 and $10."));
    }

    @Test
    public void githubDollarNextToMathIsFlagged() {
        List<String> g = gh("Pay $5 for $x^2$ today");
        assertEquals(List.of("dollar@$"), g);
        assertEquals(List.of(), gh("Pay \\$5 for $x^2$ today"));
    }

    @Test
    public void latexDelimitersAndGridTablesFailBoth() {
        String md = "Inline \\(a+b\\) here.\n\n+---+---+\n| a | b |\n+---+---+\n";
        for (List<String> r : List.of(gh(md), cm(md))) {
            assertTrue(r.toString(), r.contains("latexDelims@\\(a+b\\)"));
            assertTrue(r.toString(), r.contains("gridTable@+---+---+"));
        }
    }

    @Test
    public void githubStripsSomeHtml() {
        String md = "<div style=\"text-align: center;\">\n\nHi\n\n</div>\n\n<script>x()</script>\n\n"
                + "A <a href=\"javascript:x()\" onclick=\"y()\">link</a>\n";
        List<String> g = gh(md);
        String s = g.toString();
        assertTrue(s, g.contains("htmlStyle@style="));
        assertTrue(s, g.contains("htmlTag@<script"));
        assertTrue(s, g.contains("htmlJs@javascript:"));
        assertTrue(s, g.contains("htmlEvent@onclick="));
        // Raw HTML is allowed by the CommonMark spec
        assertEquals(List.of(), cm(md));
    }

    @Test
    public void unknownShortcodesFailGitHub() {
        assertEquals(List.of("emojiUnknown@:notanemoji:"), gh("Hi :notanemoji: and :tada: at 10:30:45"));
    }

    @Test
    public void codeIsNeverChecked() {
        String md = "Use `~x~ ^y^ $a$ :tada: \\(z\\)` inline.\n\n```\n~x~ $a$ <script>\n```\n\n    $a$ ^y^\n";
        assertEquals(List.of(), gh(md));
        assertEquals(List.of(), cm(md));
    }

    @Test
    public void linkUrlsAreNotChecked() {
        assertEquals(List.of(), gh("[time](https://example.com/a:b:c^d^)"));
    }
}
