/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.time.LocalDate;

/**
 * Pasting a screenshot (or any image on the clipboard) into the editor: the image is saved as a
 * PNG in an {@code images/} folder next to the document ({@code assets/} inside a
 * {@code .textbundle}) and a Markdown image link to it is inserted.
 */
final class ImagePaste {

    private ImagePaste() {}

    /**
     * True if the clipboard holds an image and nothing the editor would rather paste. Text,
     * or a list of files copied in a file manager (which also carries a preview image), win
     * over the image, so copying from Word or Finder keeps pasting text or file links.
     */
    static boolean isImageOnly(Transferable t) {
        if (t == null) return false;
        return t.isDataFlavorSupported(DataFlavor.imageFlavor)
                && !t.isDataFlavorSupported(DataFlavor.stringFlavor)
                && !t.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
    }

    /** Folder name for pasted images next to a document in {@code docDir}. */
    static String folderName(File docDir) {
        return docDir != null && docDir.getName().toLowerCase().endsWith(".textbundle") ? "assets" : "images";
    }

    /** Converts any AWT image (the clipboard may give a non-buffered or multi-resolution one). */
    static BufferedImage toBufferedImage(Image image) {
        if (image instanceof BufferedImage b) return b;
        // Make sure the pixels are loaded before reading the size
        new javax.swing.ImageIcon(image);
        int w = image.getWidth(null), h = image.getHeight(null);
        if (w <= 0 || h <= 0) throw new IllegalArgumentException("image has no size");
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        try {
            g.drawImage(image, 0, 0, null);
        } finally {
            g.dispose();
        }
        return out;
    }

    /** The first free {@code paste-yyyy-MM-dd.png}, {@code paste-yyyy-MM-dd-2.png}, ... in {@code dir}. */
    static File uniqueFile(File dir, LocalDate date) {
        String base = "paste-" + date;
        File f = new File(dir, base + ".png");
        for (int n = 2; f.exists(); n++) {
            f = new File(dir, base + "-" + n + ".png");
        }
        return f;
    }

    /**
     * Writes the image as a PNG into {@code <docDir>/images/} (creating the folder) under a
     * date-based name that doesn't overwrite an existing file.
     *
     * @return the file written
     */
    static File save(Image image, File docDir, LocalDate date) throws IOException {
        File dir = new File(docDir, folderName(docDir));
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("Cannot create " + dir);
        }
        BufferedImage png = toBufferedImage(image);
        // PNG has no alpha problem, but some clipboard images use a type ImageIO can't write
        if (png.getType() == BufferedImage.TYPE_CUSTOM) {
            BufferedImage copy = new BufferedImage(png.getWidth(), png.getHeight(), BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = copy.createGraphics();
            g.drawImage(png, 0, 0, null);
            g.dispose();
            png = copy;
        }
        File target = uniqueFile(dir, date);
        if (!javax.imageio.ImageIO.write(png, "png", target)) {
            throw new IOException("No PNG writer available");
        }
        return target;
    }

    /** {@code ![](images/paste-2026-12-16.png)} for a file saved by {@link #save}. */
    static String markdownFor(File saved) {
        String path = saved.getParentFile().getName() + "/" + saved.getName();
        return "![](" + path.replace(" ", "%20") + ")";
    }

    /** Offset from the start of {@link #markdownFor}'s result to between the brackets. */
    static final int ALT_TEXT_OFFSET = 2;
}
