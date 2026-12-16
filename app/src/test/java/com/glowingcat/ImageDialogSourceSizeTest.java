package com.glowingcat;

import static org.junit.Assert.*;

import java.io.File;
import java.nio.file.Files;
import javax.swing.JLabel;
import org.junit.Assume;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** The Image dialog's "Source: w x h" label and the file-size reader behind it. */
public class ImageDialogSourceSizeTest {

    @Rule public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void fileSizeReadsSvgInAnyUnit() throws Exception {
        File svg = tmp.newFile("a.svg");
        Files.writeString(svg.toPath(), "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"48pt\" height=\"1in\"></svg>");
        double[] size = ImageCaptions.fileSize(svg);
        assertNotNull(size);
        assertEquals(64, size[0], 0.01);
        assertEquals(96, size[1], 0.01);
    }

    @Test
    public void fileSizeIsNullForMissingOrUnknownFiles() throws Exception {
        assertNull(ImageCaptions.fileSize(new File(tmp.getRoot(), "none.png")));
        assertNull(ImageCaptions.fileSize(null));
        File junk = tmp.newFile("junk.png");
        Files.writeString(junk.toPath(), "not an image");
        assertNull(ImageCaptions.fileSize(junk));
    }

    @Test
    public void pixelsAreShownWithoutTrailingZero() {
        assertEquals("400", ImageDialog.formatPixels(400.0));
        assertEquals("12.5", ImageDialog.formatPixels(12.5));
    }

    @Test
    public void dialogShowsTheSourceSize() throws Exception {
        Assume.assumeFalse(java.awt.GraphicsEnvironment.isHeadless());
        File svg = tmp.newFile("b.svg");
        Files.writeString(svg.toPath(), "<svg width=\"40\" height=\"20\"></svg>");
        File doc = new File(tmp.getRoot(), "doc.md");
        String[] shown = new String[3];
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            try {
                java.lang.reflect.Field f = ImageDialog.class.getDeclaredField("sourceSizeLabel");
                f.setAccessible(true);
                String[] paths = {"b.svg", "missing.png", "https://example.com/x.png"};
                for (int i = 0; i < paths.length; i++) {
                    ImageDialog d = new ImageDialog(null, "", paths[i], "", "", false, doc);
                    shown[i] = ((JLabel) f.get(d)).getText();
                }
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        assertEquals("Source: 40 x 20", shown[0]);
        assertEquals("Source: \u2014", shown[1]);
        assertEquals("Source: \u2014", shown[2]);
    }
}
