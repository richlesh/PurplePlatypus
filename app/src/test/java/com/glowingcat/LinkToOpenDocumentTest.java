package com.glowingcat;

import static org.junit.Assert.*;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.Test;

public class LinkToOpenDocumentTest {

    @Test
    public void theSameFileReachedDifferentWaysMatches() throws Exception {
        Path dir = Files.createTempDirectory("pp-links");
        Path docs = Files.createDirectories(dir.resolve("docs"));
        File notes = Files.writeString(docs.resolve("notes.md"), "# Notes").toFile();
        File other = Files.writeString(docs.resolve("other.md"), "# Other").toFile();

        assertTrue(EditorWindow.sameDocument(notes, notes));
        // A relative link resolved against another folder: docs/../docs/notes.md
        assertTrue(EditorWindow.sameDocument(notes, new File(dir.toFile(), "docs/../docs/./notes.md")));
        assertFalse(EditorWindow.sameDocument(notes, other));
        assertFalse(EditorWindow.sameDocument(notes, new File(docs.toFile(), "missing.md")));

        // Through a symbolic link to the folder
        Path alias = dir.resolve("alias");
        try {
            Files.createSymbolicLink(alias, docs);
            assertTrue(EditorWindow.sameDocument(notes, alias.resolve("notes.md").toFile()));
        } catch (UnsupportedOperationException | java.io.IOException ex) {
            // symbolic links not allowed here
        }
    }

    @Test
    public void aTextBundleMatchesTheWindowShowingItsText() throws Exception {
        Path bundle = Files.createDirectories(Files.createTempDirectory("pp-links").resolve("Book.textbundle"));
        File text = Files.writeString(bundle.resolve("text.md"), "# Book").toFile();
        assertTrue(EditorWindow.sameDocument(text, bundle.toFile()));
    }

    @Test
    public void caseInsensitiveFileSystemsMatchDifferentCase() throws Exception {
        Path dir = Files.createTempDirectory("pp-links");
        File notes = Files.writeString(dir.resolve("Notes.md"), "x").toFile();
        File upper = dir.resolve("NOTES.md").toFile();
        // Only where the file system itself treats them as the same file
        assertEquals(upper.exists() && Files.isSameFile(notes.toPath(), upper.toPath()),
                EditorWindow.sameDocument(notes, upper));
    }
}
