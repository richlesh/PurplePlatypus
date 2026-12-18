/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat.spellcheck;

import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Coordinates live spell checking for an RSyntaxTextArea editor.
 * <p>
 * When enabled, listens for document changes, debounces them, then performs
 * spell checking on a background thread and applies highlights on the EDT.
 * <p>
 * Checking is incremental (see {@link IncrementalChecker}): each paragraph's result is
 * remembered, so after an edit only the changed paragraphs are checked, and the paragraphs on
 * screen are checked first. Checks run one at a time on a single thread (LanguageTool is not
 * thread-safe); a new edit cancels the check in progress.
 */
public class SpellCheckController {

    private static final int DEBOUNCE_MS = 500;

    private final RSyntaxTextArea textArea;
    private final Path configDir;
    private SpellCheckService service;
    private final SpellCheckHighlighter highlighter;
    private final SpellCheckContextMenu contextMenu;
    private final Timer debounceTimer;
    private final DocumentListener docListener;
    private boolean enabled = false;
    private boolean contextMenuConfigured = false;
    private Runnable onLanguageReady;

    /** Runs the checks, one at a time. */
    private final ExecutorService checkThread = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "spell-check");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });
    /** Bumped for each new check; a check that sees a newer number stops. */
    private final AtomicInteger generation = new AtomicInteger();
    /** Used only on {@link #checkThread}. */
    private final IncrementalChecker incremental;

    /**
     * Creates a spell-check controller for the given text area.
     *
     * @param textArea  the editor component
     * @param configDir directory for user dictionary storage (e.g., ~/.config/glowingcat/purpleplatypus/)
     */
    public SpellCheckController(RSyntaxTextArea textArea, Path configDir) {
        this(textArea, configDir, "en");
    }

    /**
     * Creates a spell-check controller for the given text area with a specific language.
     *
     * @param textArea  the editor component
     * @param configDir directory for user dictionary storage (e.g., ~/.config/glowingcat/purpleplatypus/)
     * @param langCode  the language code (e.g., "en", "fr", "de")
     */
    public SpellCheckController(RSyntaxTextArea textArea, Path configDir, String langCode) {
        this.textArea = textArea;
        this.configDir = configDir;
        this.service = new SpellCheckService(configDir, langCode);
        this.highlighter = new SpellCheckHighlighter(textArea);
        this.contextMenu = new SpellCheckContextMenu();
        this.incremental = new IncrementalChecker(paragraph -> service.check(paragraph));

        // Debounce timer — fires once after user stops typing
        debounceTimer = new Timer(DEBOUNCE_MS, e -> runSpellCheck());
        debounceTimer.setRepeats(false);

        docListener = new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) { scheduleCheck(); }
            @Override
            public void removeUpdate(DocumentEvent e) { scheduleCheck(); }
            @Override
            public void changedUpdate(DocumentEvent e) { /* attribute change — ignore */ }
        };
    }

    /**
     * Enables or disables live spell checking.
     *
     * @param enabled true to start checking, false to stop and clear highlights
     */
    public void setEnabled(boolean enabled) {
        if (this.enabled == enabled) return;
        this.enabled = enabled;

        if (enabled) {
            textArea.getDocument().addDocumentListener(docListener);
            configurePopupMenu();
            // Trigger an initial check
            scheduleCheck();
        } else {
            textArea.getDocument().removeDocumentListener(docListener);
            debounceTimer.stop();
            generation.incrementAndGet(); // stop a check in progress
            highlighter.clearHighlights();
        }
    }

    /** Returns whether spell checking is currently enabled. */
    public boolean isEnabled() {
        return enabled;
    }

    /**
     * Changes the spell-check language. Clears current highlights and
     * reinitializes the service with the new language.
     *
     * @param langCode the new language code (e.g., "en", "fr", "de")
     */
    public void setLanguage(String langCode) {
        highlighter.clearHighlights();
        forgetResults();
        service.setLanguage(langCode);
        if (enabled) {
            // Poll until the service is ready, then check and notify
            Timer pollTimer = new Timer(500, null);
            pollTimer.addActionListener(e -> {
                if (service.isReady()) {
                    pollTimer.stop();
                    scheduleCheck();
                    if (onLanguageReady != null) {
                        onLanguageReady.run();
                    }
                }
            });
            pollTimer.setRepeats(true);
            pollTimer.start();
        }
    }

    /**
     * Sets a callback to invoke (on the EDT) when a new language has finished
     * downloading and initializing.
     */
    public void setOnLanguageReady(Runnable callback) {
        this.onLanguageReady = callback;
    }

    /**
     * Enables or disables extended style checks (LanguageTool PICKY level) and
     * re-runs the check if spell checking is currently active.
     *
     * @param enabled true to enable extended style/picky checks
     */
    public void setStyleChecksEnabled(boolean enabled) {
        service.setStyleChecksEnabled(enabled);
        forgetResults();
        if (enabled) {
            recheck();
        } else {
            // Clear any style-only highlights, then re-check with the reduced rule set
            highlighter.clearHighlights();
            recheck();
        }
    }

    /** Returns whether extended style checks (PICKY level) are enabled. */
    public boolean isStyleChecksEnabled() {
        return service.isStyleChecksEnabled();
    }

    /** Returns the current language code. */
    public String getLanguage() {
        return service.getCurrentLanguage();
    }

    /**
     * Triggers an immediate re-check (e.g., after adding a word to the dictionary).
     */
    public void recheck() {
        // A word may have been added to the dictionary: remembered results are out of date
        forgetResults();
        if (enabled) {
            runSpellCheck();
        }
    }

    /** Drops the remembered paragraph results (on the check thread, after any check in progress). */
    private void forgetResults() {
        generation.incrementAndGet();
        checkThread.execute(incremental::clear);
    }

    /** Stops all timers and removes listeners. Call when the editor window is disposed. */
    public void dispose() {
        setEnabled(false);
        debounceTimer.stop();
        checkThread.shutdownNow();
    }

    private void scheduleCheck() {
        debounceTimer.restart();
    }

    private void runSpellCheck() {
        if (!service.isReady()) {
            // LanguageTool still loading — try again shortly
            Timer retryTimer = new Timer(200, e -> runSpellCheck());
            retryTimer.setRepeats(false);
            retryTimer.start();
            return;
        }

        final String text = textArea.getText();
        final int gen = generation.incrementAndGet();
        // The part of the document on screen is checked first
        java.awt.Rectangle visible = textArea.getVisibleRect();
        int from = Math.max(0, textArea.viewToModel2D(new java.awt.Point(0, visible.y)));
        int to = textArea.viewToModel2D(new java.awt.Point(visible.width, visible.y + visible.height));
        final int visibleStart = from;
        final int visibleEnd = to < 0 ? text.length() : to;

        checkThread.execute(() -> {
            if (gen != generation.get()) return;
            try {
                List<int[]> skipRegions = MarkdownSpellFilter.computeSkipRegions(text);
                List<SpellCheckService.SpellError> errors = incremental.check(text, skipRegions,
                        visibleStart, visibleEnd,
                        partial -> SwingUtilities.invokeLater(
                                () -> apply(gen, text, partial.errors(), skipRegions, partial.ranges())),
                        () -> gen != generation.get());
                if (errors != null) {
                    SwingUtilities.invokeLater(() -> apply(gen, text, errors, skipRegions, null));
                }
            } catch (RuntimeException e) {
                // A failed check leaves the current underlines in place
            }
        });
    }

    /** Shows results on the EDT, unless the text changed or a newer check started meanwhile. */
    private void apply(int gen, String text, List<SpellCheckService.SpellError> errors,
                       List<int[]> skipRegions, List<int[]> ranges) {
        if (!enabled || gen != generation.get()) return;
        if (!text.equals(textArea.getText())) return;
        highlighter.applyHighlights(errors, skipRegions, ranges);
    }

    private void configurePopupMenu() {
        if (contextMenuConfigured) return;
        JPopupMenu popup = textArea.getPopupMenu();
        if (popup != null) {
            contextMenu.configureContextMenu(popup, textArea, highlighter, service, this::recheck);
            contextMenuConfigured = true;
        }
    }
}
