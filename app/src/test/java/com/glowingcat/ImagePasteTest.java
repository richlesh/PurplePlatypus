package com.glowingcat;

import static org.junit.Assert.*;

import java.awt.Color;
import java.awt.Image;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.StringSelection;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.time.LocalDate;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.Test;

public class ImagePasteTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 16);

    /** A clipboard holding the given flavors. */
    private static Transferable clip(DataFlavor... flavors) {
        return new Transferable() {
            public DataFlavor[] getTransferDataFlavors() { return flavors; }
            public boolean isDataFlavorSupported(DataFlavor f) { return List.of(flavors).contains(f); }
            public Object getTransferData(DataFlavor f) throws UnsupportedFlavorException {
                throw new UnsupportedFlavorException(f);
            }
        };
    }

    private static BufferedImage red(int w, int h) {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < w; x++) for (int y = 0; y < h; y++) img.setRGB(x, y, Color.RED.getRGB());
        return img;
    }

    @Test
    public void imageOnlyClipboardIsHandled() {
        assertTrue(ImagePaste.isImageOnly(clip(DataFlavor.imageFlavor)));
    }

    @Test
    public void textOrFilesOnClipboardArePastedNormally() {
        assertFalse(ImagePaste.isImageOnly(clip(DataFlavor.stringFlavor)));
        assertFalse(ImagePaste.isImageOnly(clip(DataFlavor.imageFlavor, DataFlavor.stringFlavor)));
        assertFalse(ImagePaste.isImageOnly(clip(DataFlavor.imageFlavor, DataFlavor.javaFileListFlavor)));
        assertFalse(ImagePaste.isImageOnly(new StringSelection("text")));
        assertFalse(ImagePaste.isImageOnly(null));
    }

    @Test
    public void savesPngInImagesFolderAndLinksIt() throws Exception {
        File dir = Files.createTempDirectory("imgpaste").toFile();
        File saved = ImagePaste.save(red(40, 20), dir, DAY);
        assertEquals(new File(new File(dir, "images"), "paste-2026-12-16.png"), saved);
        BufferedImage back = ImageIO.read(saved);
        assertEquals(40, back.getWidth());
        assertEquals(20, back.getHeight());
        assertEquals(Color.RED.getRGB(), back.getRGB(5, 5));
        assertEquals("![](images/paste-2026-12-16.png)", ImagePaste.markdownFor(saved));
    }

    @Test
    public void neverOverwritesAnEarlierPaste() throws Exception {
        File dir = Files.createTempDirectory("imgpaste").toFile();
        File first = ImagePaste.save(red(8, 8), dir, DAY);
        File second = ImagePaste.save(red(9, 9), dir, DAY);
        File third = ImagePaste.save(red(10, 10), dir, DAY);
        assertEquals("paste-2026-12-16.png", first.getName());
        assertEquals("paste-2026-12-16-2.png", second.getName());
        assertEquals("paste-2026-12-16-3.png", third.getName());
        assertEquals(8, ImageIO.read(first).getWidth());
        assertEquals("![](images/paste-2026-12-16-2.png)", ImagePaste.markdownFor(second));
    }

    @Test
    public void textBundleUsesAssetsFolder() throws Exception {
        File bundle = new File(Files.createTempDirectory("imgpaste").toFile(), "Notes.textbundle");
        assertTrue(bundle.mkdirs());
        File saved = ImagePaste.save(red(8, 8), bundle, DAY);
        assertEquals(new File(bundle, "assets"), saved.getParentFile());
        assertEquals("![](assets/paste-2026-12-16.png)", ImagePaste.markdownFor(saved));
    }

    @Test
    public void nonBufferedImagesAreConverted() throws Exception {
        // Toolkit images (and some clipboard images) aren't BufferedImages
        Image plain = java.awt.Toolkit.getDefaultToolkit().createImage(
                new java.awt.image.MemoryImageSource(6, 4, new int[24], 0, 6));
        File dir = Files.createTempDirectory("imgpaste").toFile();
        File saved = ImagePaste.save(plain, dir, DAY);
        BufferedImage back = ImageIO.read(saved);
        assertEquals(6, back.getWidth());
        assertEquals(4, back.getHeight());
    }
}
