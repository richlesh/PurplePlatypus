package com.glowingcat;

import static org.junit.Assert.*;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.Test;

public class AutosaveStoreTest {

    private static AutosaveStore store() throws Exception {
        return new AutosaveStore(Files.createTempDirectory("pp-autosave"));
    }

    private static AutosaveStore.RecoveryMeta meta(String path, long savedAt) {
        AutosaveStore.RecoveryMeta m = new AutosaveStore.RecoveryMeta();
        m.path = path;
        m.name = path == null ? null : new File(path).getName();
        m.savedAt = savedAt;
        return m;
    }

    @Test
    public void recoveryCopiesAreListedAfterACrashAndGoneWhenDiscarded() throws Exception {
        AutosaveStore s = store();
        s.submit(() -> s.writeRecovery("a", meta("/docs/notes.md", 2000), "# Notes\nunsaved"));
        s.submit(() -> s.writeRecovery("b", meta(null, 1000), "untitled text"));

        s.flush();
        // A new process after a crash sees the same folder
        AutosaveStore next = new AutosaveStore(s.root());
        List<AutosaveStore.RecoveryEntry> found = next.listRecovery();
        assertEquals(2, found.size());
        assertEquals("b", found.get(0).id());                       // oldest first
        assertNull(found.get(0).meta().path);
        assertEquals("/docs/notes.md", found.get(1).meta().path);
        assertEquals("# Notes\nunsaved", next.readRecovery(found.get(1)));

        next.deleteRecovery("a");
        assertEquals(1, next.listRecovery().size());
    }

    @Test
    public void aRecoveryCopyIsOverwrittenNotDuplicated() throws Exception {
        AutosaveStore s = store();
        s.submit(() -> s.writeRecovery("a", meta(null, 1), "one"));
        s.submit(() -> s.writeRecovery("a", meta(null, 2), "two"));
        List<AutosaveStore.RecoveryEntry> found = s.listRecovery();
        assertEquals(1, found.size());
        assertEquals("two", s.readRecovery(found.get(0)));
        assertEquals(2, found.get(0).meta().savedAt);
    }

    @Test
    public void incompleteOrBrokenRecoveryFilesAreIgnored() throws Exception {
        AutosaveStore s = store();
        Path dir = s.root().resolve("recovery");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("orphan.json"), "{\"savedAt\":1}");          // no text file
        Files.writeString(dir.resolve("broken.md"), "text");
        Files.writeString(dir.resolve("broken.json"), "not json");
        Files.writeString(dir.resolve("stale.md.tmp"), "half written");
        assertTrue(s.listRecovery().isEmpty());
    }

    @Test
    public void deleteQueuedAfterAWriteWins() throws Exception {
        AutosaveStore s = store();
        for (int i = 0; i < 20; i++) {
            int n = i;
            s.submit(() -> s.writeRecovery("a", meta(null, n), "text " + n));
        }
        s.submit(() -> s.deleteRecovery("a"));
        assertTrue(s.listRecovery().isEmpty());
    }

    // ---- version history ----

    @Test
    public void snapshotsAreKeptNewestFirstAndIdenticalOnesSkipped() throws Exception {
        AutosaveStore s = store();
        File f = new File("/docs/notes.md");
        s.recordSnapshot(f, "v1");
        s.recordSnapshot(f, "v2");
        s.recordSnapshot(f, "v2");
        s.recordSnapshot(f, "v3");
        List<AutosaveStore.Snapshot> list = s.listSnapshots(f);
        assertEquals(3, list.size());
        assertEquals("v3", s.readSnapshot(list.get(0)));
        assertEquals("v2", s.readSnapshot(list.get(1)));
        assertEquals("v1", s.readSnapshot(list.get(2)));
        assertTrue(list.get(0).time() > list.get(1).time());
        assertEquals(2, list.get(0).size());
    }

    @Test
    public void onlyTheNewestFiftyAreKept() throws Exception {
        AutosaveStore s = store();
        File f = new File("/docs/notes.md");
        for (int i = 1; i <= AutosaveStore.MAX_SNAPSHOTS + 5; i++) s.recordSnapshot(f, "version " + i);
        List<AutosaveStore.Snapshot> list = s.listSnapshots(f);
        assertEquals(AutosaveStore.MAX_SNAPSHOTS, list.size());
        assertEquals("version " + (AutosaveStore.MAX_SNAPSHOTS + 5), s.readSnapshot(list.get(0)));
        assertEquals("version 6", s.readSnapshot(list.get(list.size() - 1)));
    }

    @Test
    public void eachFileHasItsOwnHistory() throws Exception {
        AutosaveStore s = store();
        File a = new File("/one/notes.md"), b = new File("/two/notes.md");
        s.recordSnapshot(a, "from one");
        s.recordSnapshot(b, "from two");
        assertEquals(1, s.listSnapshots(a).size());
        assertEquals("from one", s.readSnapshot(s.listSnapshots(a).get(0)));
        assertEquals("from two", s.readSnapshot(s.listSnapshots(b).get(0)));
        assertNotEquals(s.historyDir(a), s.historyDir(b));
        assertEquals(s.historyDir(a), s.historyDir(new File("/one/./notes.md")));
        assertTrue(s.hasNoSnapshots(new File("/three/other.md")));
    }

    @Test
    public void oddFileNamesMakeSafeFolderNames() throws Exception {
        AutosaveStore s = store();
        File f = new File("/docs/My Notes: 2026/a b*c?.md");
        s.recordSnapshot(f, "text");
        String dir = s.historyDir(f).getFileName().toString();
        assertTrue(dir, dir.matches("[A-Za-z0-9._-]+"));
        assertEquals(1, s.listSnapshots(f).size());
    }

    @Test
    public void oldHistoriesArePrunedAtStartup() throws Exception {
        AutosaveStore s = store();
        File old = new File("/docs/old.md"), fresh = new File("/docs/fresh.md");
        s.recordSnapshot(old, "old");
        s.recordSnapshot(fresh, "fresh");
        long later = System.currentTimeMillis() + AutosaveStore.MAX_HISTORY_AGE_MS + 1000;
        // Pretend it is long after "old" was last saved, but "fresh" was saved just now
        Path freshSnap = s.listSnapshots(fresh).get(0).file();
        Files.move(freshSnap, freshSnap.resolveSibling((later - 1000) + ".md"));
        s.pruneOldHistories(later);
        assertTrue(s.listSnapshots(old).isEmpty());
        assertFalse(Files.exists(s.historyDir(old)));
        assertEquals(1, s.listSnapshots(fresh).size());
    }

    @Test
    public void descriptionsShowNameTimeAndWhetherTheFileChanged() throws Exception {
        File real = File.createTempFile("pp-doc", ".md");
        AutosaveStore.RecoveryMeta m = meta(real.getAbsolutePath(), System.currentTimeMillis() - 60_000);
        String d = AutosaveDialogs.describe(new AutosaveStore.RecoveryEntry("x", m, real.toPath()));
        assertTrue(d, d.startsWith(real.getName() + " \u2014 "));
        assertTrue(d, d.contains(Messages.get("recovery.changedOnDisk")));   // file is newer than the copy

        m.savedAt = System.currentTimeMillis() + 60_000;
        assertFalse(AutosaveDialogs.describe(new AutosaveStore.RecoveryEntry("x", m, real.toPath()))
                .contains(Messages.get("recovery.changedOnDisk")));

        AutosaveStore.RecoveryMeta untitled = meta(null, 1000);
        assertTrue(AutosaveDialogs.describe(new AutosaveStore.RecoveryEntry("y", untitled, real.toPath()))
                .startsWith(Messages.get("msg.untitled")));
    }
}
