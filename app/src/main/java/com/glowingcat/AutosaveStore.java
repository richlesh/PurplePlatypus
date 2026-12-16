/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import com.google.gson.Gson;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Where PurplePlatypus keeps autosaved work, under {@code ~/.config/glowingcat/purpleplatypus/autosave}:
 * <ul>
 *   <li>{@code recovery/<id>.md} and {@code <id>.json}: the current text of each window with unsaved
 *       changes, written every few seconds and deleted when the window is saved or closed. Files
 *       still there at the next launch are from a crash.</li>
 *   <li>{@code history/<name>-<hash>/<millis>.md}: a snapshot of each file as it was saved, newest
 *       {@value #MAX_SNAPSHOTS} kept.</li>
 * </ul>
 * Writing happens on one background thread, in the order requested.
 */
final class AutosaveStore {

    /** Snapshots kept per file. */
    static final int MAX_SNAPSHOTS = 50;
    /** Histories whose newest snapshot is older than this are deleted at startup. */
    static final long MAX_HISTORY_AGE_MS = 90L * 24 * 60 * 60 * 1000;

    /** Describes a recovery file. */
    static final class RecoveryMeta {
        /** Absolute path of the document, or null if it had never been saved. */
        String path;
        /** Display name, for documents without a path. */
        String name;
        long savedAt;
        boolean windowsLineEndings;
    }

    /** A document found in the recovery folder. */
    record RecoveryEntry(String id, RecoveryMeta meta, Path textFile) {}

    /** One saved version of a file. */
    record Snapshot(Path file, long time, long size) {}

    private static final Gson GSON = new Gson();

    private final Path root;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "autosave");
        t.setDaemon(true);
        return t;
    });

    AutosaveStore(Path root) {
        this.root = root;
    }

    /** The store in the user's settings folder. */
    static AutosaveStore forUser() {
        return new AutosaveStore(com.glowingcat.aichat.ConfigPaths
                .dir("purpleplatypus", ".purpleplatypus").resolve("autosave"));
    }

    Path root() { return root; }

    private Path recoveryDir() { return root.resolve("recovery"); }
    private Path historyRoot() { return root.resolve("history"); }

    /** Runs {@code task} after everything queued before it. */
    void submit(Runnable task) {
        worker.execute(() -> {
            try {
                task.run();
            } catch (RuntimeException ex) {
                // Autosave must never disturb the user
            }
        });
    }

    /** Waits for the queued work to finish. */
    void flush() {
        try {
            worker.submit(() -> {}).get(10, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception ex) {
            // give up waiting
        }
    }

    // ---- recovery ----

    /** Writes the recovery copy of a window's text. Call on the autosave thread (see {@link #submit}). */
    void writeRecovery(String id, RecoveryMeta meta, String text) {
        try {
            Path dir = recoveryDir();
            Files.createDirectories(dir);
            Path md = dir.resolve(id + ".md");
            writeAtomically(md, text);
            writeAtomically(dir.resolve(id + ".json"), GSON.toJson(meta));
        } catch (IOException ex) {
            // best effort
        }
    }

    /** Deletes a window's recovery copy. */
    void deleteRecovery(String id) {
        try {
            Files.deleteIfExists(recoveryDir().resolve(id + ".md"));
            Files.deleteIfExists(recoveryDir().resolve(id + ".json"));
        } catch (IOException ex) {
            // best effort
        }
    }

    /** The documents left in the recovery folder, oldest first. */
    List<RecoveryEntry> listRecovery() {
        flush();
        List<RecoveryEntry> out = new ArrayList<>();
        Path dir = recoveryDir();
        if (!Files.isDirectory(dir)) return out;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*.json")) {
            for (Path json : files) {
                String id = json.getFileName().toString().replaceFirst("\\.json$", "");
                Path md = dir.resolve(id + ".md");
                if (!Files.isRegularFile(md)) continue;
                try (Reader r = Files.newBufferedReader(json, StandardCharsets.UTF_8)) {
                    RecoveryMeta meta = GSON.fromJson(r, RecoveryMeta.class);
                    if (meta != null) out.add(new RecoveryEntry(id, meta, md));
                } catch (IOException | RuntimeException ex) {
                    // unreadable: skip
                }
            }
        } catch (IOException ex) {
            // none
        }
        out.sort(Comparator.comparingLong(e -> e.meta().savedAt));
        return out;
    }

    /** The text of a recovery file. */
    String readRecovery(RecoveryEntry entry) throws IOException {
        return Files.readString(entry.textFile(), StandardCharsets.UTF_8);
    }

    // ---- version history ----

    /** The folder holding a file's snapshots. */
    Path historyDir(java.io.File file) {
        String path = file.getAbsoluteFile().toPath().normalize().toString();
        String name = file.getName().replaceAll("[^A-Za-z0-9._-]", "_");
        if (name.length() > 60) name = name.substring(0, 60);
        return historyRoot().resolve(name + "-" + sha256(path).substring(0, 12));
    }

    /**
     * Saves {@code content} as the newest snapshot of {@code file}, unless it is the same as the
     * newest one, then keeps only the newest {@value #MAX_SNAPSHOTS}. Call on the autosave thread.
     */
    void recordSnapshot(java.io.File file, String content) {
        try {
            Path dir = historyDir(file);
            Files.createDirectories(dir);
            List<Snapshot> existing = snapshotsIn(dir);
            if (!existing.isEmpty()
                    && Files.readString(existing.get(0).file(), StandardCharsets.UTF_8).equals(content)) {
                return;
            }
            long time = System.currentTimeMillis();
            if (!existing.isEmpty() && time <= existing.get(0).time()) time = existing.get(0).time() + 1;
            Path target = dir.resolve(time + ".md");
            writeAtomically(target, content);
            // The source path, to recognise the folder when browsing it
            Path source = dir.resolve("source.txt");
            if (!Files.exists(source)) writeAtomically(source, file.getAbsolutePath());
            List<Snapshot> all = snapshotsIn(dir);
            for (int i = MAX_SNAPSHOTS; i < all.size(); i++) Files.deleteIfExists(all.get(i).file());
        } catch (IOException ex) {
            // best effort
        }
    }

    /** True if {@code file} has no snapshots yet. Call on the autosave thread. */
    boolean hasNoSnapshots(java.io.File file) {
        return snapshotsIn(historyDir(file)).isEmpty();
    }

    /** The snapshots of {@code file}, newest first. */
    List<Snapshot> listSnapshots(java.io.File file) {
        flush();
        return snapshotsIn(historyDir(file));
    }

    String readSnapshot(Snapshot s) throws IOException {
        return Files.readString(s.file(), StandardCharsets.UTF_8);
    }

    private static List<Snapshot> snapshotsIn(Path dir) {
        List<Snapshot> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) return out;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir, "*.md")) {
            for (Path p : files) {
                String n = p.getFileName().toString().replaceFirst("\\.md$", "");
                try {
                    out.add(new Snapshot(p, Long.parseLong(n), Files.size(p)));
                } catch (NumberFormatException ex) {
                    // not ours
                }
            }
        } catch (IOException ex) {
            // none
        }
        out.sort(Comparator.comparingLong(Snapshot::time).reversed());
        return out;
    }

    /** Deletes the histories of files that haven't been saved for {@link #MAX_HISTORY_AGE_MS}. */
    void pruneOldHistories(long now) {
        Path hist = historyRoot();
        if (!Files.isDirectory(hist)) return;
        try (DirectoryStream<Path> dirs = Files.newDirectoryStream(hist)) {
            for (Path d : dirs) {
                if (!Files.isDirectory(d)) continue;
                List<Snapshot> s = snapshotsIn(d);
                if (s.isEmpty() || now - s.get(0).time() > MAX_HISTORY_AGE_MS) deleteTree(d);
            }
        } catch (IOException ex) {
            // best effort
        }
    }

    private static void deleteTree(Path dir) {
        try (DirectoryStream<Path> files = Files.newDirectoryStream(dir)) {
            for (Path f : files) {
                if (Files.isDirectory(f)) deleteTree(f);
                else Files.deleteIfExists(f);
            }
            Files.deleteIfExists(dir);
        } catch (IOException ex) {
            // best effort
        }
    }

    // ---- helpers ----

    private static void writeAtomically(Path target, String text) throws IOException {
        Path tmp = target.resolveSibling(target.getFileName() + ".tmp");
        // Owner-only, like the other files in the settings folder
        com.glowingcat.aichat.ConfigPaths.writeString(tmp, text);
        try {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException ex) {
            Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static String sha256(String s) {
        try {
            byte[] h = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : h) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}
