package com.glowingcat;

import static org.junit.Assert.*;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import javax.swing.*;
import org.junit.Test;

/** EditorWindow.hasAccelerator finds menu shortcuts, including those in submenus. */
public class AcceleratorCharFilterTest {

    @Test
    public void findsAcceleratorsInMenusAndSubmenus() {
        JMenuBar bar = new JMenuBar();
        JMenu markdown = new JMenu("Markdown");
        JMenuItem code = new JMenuItem("Inline Code");
        KeyStroke codeKs = KeyStroke.getKeyStroke(KeyEvent.VK_BACK_QUOTE,
                InputEvent.CTRL_DOWN_MASK | InputEvent.ALT_DOWN_MASK);
        code.setAccelerator(codeKs);
        markdown.add(code);
        JMenu sub = new JMenu("Headings");
        JMenuItem h1 = new JMenuItem("Heading 1");
        KeyStroke h1Ks = KeyStroke.getKeyStroke(KeyEvent.VK_1, InputEvent.CTRL_DOWN_MASK);
        h1.setAccelerator(h1Ks);
        sub.add(h1);
        markdown.add(sub);
        markdown.addSeparator();
        bar.add(markdown);

        assertTrue(EditorWindow.hasAccelerator(bar, codeKs));
        assertTrue(EditorWindow.hasAccelerator(bar, h1Ks));
        // Same key with different modifiers, e.g. an AltGr character, is not a shortcut
        assertFalse(EditorWindow.hasAccelerator(bar,
                KeyStroke.getKeyStroke(KeyEvent.VK_BACK_QUOTE, InputEvent.ALT_DOWN_MASK)));
    }
}
