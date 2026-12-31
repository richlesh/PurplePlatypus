/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import com.glowingcat.aichat.AIChatPanel;
import com.glowingcat.aichat.AIChatPreferences;
import com.glowingcat.aichat.AIChatPreferencesDialog;
import com.glowingcat.aichat.LLMClientFactory;
import com.glowingcat.aichat.DocumentEditor;
import com.glowingcat.spellcheck.SpellCheckController;
import com.glowingcat.spellcheck.LanguageDownloader;
import org.fife.ui.rsyntaxtextarea.RSyntaxTextArea;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.plaf.basic.BasicToggleButtonUI;
import javax.swing.undo.UndoManager;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.dnd.*;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Represents a single editor window with a split pane containing
 * an EditorPanel and a PreviewPanel.
 */
public class EditorWindow {

    /** Tracks the number of open windows so the app exits when the last one closes. */
    static final AtomicInteger windowCount = new AtomicInteger(0);

    /** Tracks all open EditorWindow instances. */
    static final List<EditorWindow> openInstances = new ArrayList<>();

    /** The editor window that was activated most recently (still set while a menu is open). */
    private static EditorWindow lastActivated;

    /** Window that activateWindow() is still trying to bring forward, or null. */
    private static EditorWindow pendingActivation;

    /**
     * Timestamp (ms) at which the last accelerator-driven menu action finished,
     * used to suppress the duplicate ActionEvent that the macOS screen menu bar
     * delivers for menu-item accelerators that include the Option/Alt modifier
     * (e.g. the Export items). Without this guard such actions fire twice,
     * presenting file dialogs twice.
     * <p>
     * The timestamp is recorded on <em>completion</em> (not start) of the action
     * because dialog-opening actions block the EDT via a modal/nested event loop;
     * the duplicate event is only processed after the first dialog closes, so a
     * start-time window would already have expired by then.
     */
    private long lastAcceleratorActionTime = 0L;

    /**
     * True while a debounced action is running. Because macOS can deliver the
     * duplicate accelerator event through the nested event loop that a modal
     * {@link FileDialog} pumps, the second event may be dispatched <em>during</em>
     * the first action; this flag suppresses such re-entrant invocations.
     */
    private boolean acceleratorActionInProgress = false;

    /**
     * Wraps a menu action so that the duplicate event burst macOS delivers for
     * Option/Alt accelerators is ignored, while leaving normal menu clicks
     * unaffected (real repeat clicks are never this close together).
     * <p>
     * Two guards are combined so this works for both instant actions and actions
     * that open a modal dialog (which blocks the EDT until dismissed):
     * <ul>
     *   <li>a re-entrancy flag suppresses a duplicate dispatched while the action
     *       is still running inside a modal dialog's nested event loop, and</li>
     *   <li>a short window measured from the action's completion suppresses a
     *       duplicate that arrives immediately after it returns.</li>
     * </ul>
     */
    /** Suppression window (ms) for the macOS Option/Alt accelerator double-fire. */
    static final long ACCELERATOR_DEBOUNCE_MS = 300;

    /**
     * Decides whether an incoming debounced action event is a macOS duplicate
     * that should be suppressed. Extracted as a pure function so the policy can
     * be unit-tested without constructing a window.
     *
     * @param inProgress         whether a debounced action is currently running
     * @param lastCompletionTime completion timestamp (ms) of the previous action
     * @param now                current timestamp (ms)
     * @return true if the event should be ignored
     */
    static boolean shouldSuppressDuplicate(boolean inProgress, long lastCompletionTime, long now) {
        return inProgress || now - lastCompletionTime < ACCELERATOR_DEBOUNCE_MS;
    }

    private java.awt.event.ActionListener debounced(Runnable action) {
        return e -> {
            if (shouldSuppressDuplicate(acceleratorActionInProgress, lastAcceleratorActionTime,
                    System.currentTimeMillis())) {
                return;
            }
            acceleratorActionInProgress = true;
            try {
                action.run();
            } finally {
                acceleratorActionInProgress = false;
                lastAcceleratorActionTime = System.currentTimeMillis();
            }
        };
    }

    private final JFrame frame;
    private final EditorPanel editorPanel;
    private final PreviewPanel previewPanel;
    private final RSyntaxTextArea editorPane;
    private final UndoManager undoManager = new UndoManager();
    private AIChatPanel aiChatPanel;
    private AIChatPreferences aiPreferences;
    private JSplitPane editorPreviewSplit;
    private JSplitPane mainSplit;
    private JSplitPane outlineSplit;

    // Autosave: a recovery copy of unsaved work, and a snapshot of each save (see AutosaveStore)
    private static AutosaveStore autosaveStore;
    private final String autosaveId = java.util.UUID.randomUUID().toString();
    private int editCount = 0;
    private int autosavedEdit = -1;
    private javax.swing.Timer autosaveTimer;
    private static final int AUTOSAVE_INTERVAL_MS = 15_000;
    private OutlinePanel outlinePanel;
    private JToggleButton outlineToggle;
    private boolean outlineVisible = false;
    private int lastOutlineDivider = -1;
    private javax.swing.Timer outlineTimer;
    private javax.swing.Timer outlineCaretTimer;
    private JLabel filePathLabel;
    private JToggleButton previewToggle;
    private JToggleButton aiToggle;
    private JToggleButton syncScrollToggle;
    private JToggleButton hiddenCharsToggle;
    private JToggleButton wordWrapToggle;
    private JToggleButton darkModeToggle;
    private JToggleButton spellCheckToggle;
    private JPanel toolbar;
    private SpellCheckController spellCheckController;
    private EmojiShortcodeChecker emojiShortcodeChecker;
    private boolean previewVisible = true;
    private boolean aiVisible = true;
    private boolean syncScrollEnabled = false;
    private boolean syncScrolling = false;
    private boolean hiddenCharsVisible = false;
    private int lastPreviewDivider = -1;
    private int lastAiDivider = -1;
    private Preferences preferences;
    private File currentFile;
    private boolean dirty = false;
    private boolean windowsLineEndings = false;
    private boolean textPackSource = false;
    private long lastModifiedOnDisk = 0;
    private long lastOpenTime = 0;

    // Debounce timer for preview updates (avoids re-rendering on every keystroke for large files)
    private javax.swing.Timer previewDebounceTimer;
    private static final int PREVIEW_DEBOUNCE_MS = 500;
    // Threshold above which syntax highlighting is disabled (bytes)
    private static final long LARGE_FILE_THRESHOLD = 1_000_000; // 1 MB

    private FindDialog findDialog;
    private ReplaceDialog replaceDialog;
    private JMenu recentsMenu;
    private JMenuItem convertLineEndingsItem;
    private JMenuItem saveItem;
    private JMenuItem saveAsItem;
    /**
     * Stack of preview scroll ratios (0..1) to return to via "Go Back" after
     * following an internal link in the preview.
     */
    private final java.util.Deque<Double> navigationBackStack = new java.util.ArrayDeque<>();
    /** Most recent preview scroll ratio reported by the preview pane. */
    private double lastPreviewScrollRatio = 0.0;
    private JMenuItem goBackItem;
    /** This window's menu bar, kept so it can be re-attached after another window closes. */
    private JMenuBar frameMenuBar;
    private JLabel statsLabel;

    /** Shared preferences instance across all windows. */
    private static Preferences sharedPreferences;

    public EditorWindow() {
        if (sharedPreferences == null) {
            sharedPreferences = Preferences.load();
        }
        preferences = sharedPreferences;
        editorPanel = new EditorPanel(preferences);
        previewPanel = new PreviewPanel();
        editorPane = editorPanel.getTextArea();

        frame = new JFrame("PurplePlatypus");
        frame.setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        frame.addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent e) {
                windowCount.incrementAndGet();
                openInstances.add(EditorWindow.this);
            }

            @Override
            public void windowActivated(WindowEvent e) {
                lastActivated = EditorWindow.this;
                // The user picked a different window; stop retrying the earlier request
                if (pendingActivation != null && pendingActivation != EditorWindow.this) {
                    pendingActivation = null;
                }
                // On macOS the native menu bar can stay bound to another window
                // (or to a dialog that just closed), so accelerators such as Cmd+B
                // flash a menu but do nothing. Re-bind it on every activation.
                SwingUtilities.invokeLater(() -> {
                    if (!frame.isActive()) return;
                    refreshMenuBar();
                    ensureFocusInThisWindow();
                });
                checkFileChangedOnDisk();
            }

            @Override
            public void windowClosing(WindowEvent e) {
                if (confirmClose()) {
                    saveWindowState();
                    if (spellCheckController != null) {
                        spellCheckController.dispose();
                    }
                    if (emojiShortcodeChecker != null) {
                        emojiShortcodeChecker.dispose();
                    }
                    frame.dispose();
                }
            }

            @Override
            public void windowClosed(WindowEvent e) {
                openInstances.remove(EditorWindow.this);
                if (autosaveTimer != null) autosaveTimer.stop();
                discardRecoveryNow();
                if (lastActivated == EditorWindow.this) lastActivated = null;
                if (pendingActivation == EditorWindow.this) pendingActivation = null;
                if (windowCount.decrementAndGet() == 0) {
                    System.exit(0);
                } else {
                    // On macOS the screen menu bar can lose everything but the
                    // application menu when the active window closes. Re-attach the
                    // next window's menu bar after the close has fully settled.
                    // Don't override the window macOS already brought forward;
                    // only pick one when no editor window is active.
                    SwingUtilities.invokeLater(() -> {
                        EditorWindow active = activeInstance();
                        if (active != null) {
                            active.refreshMenuBar();
                            return;
                        }
                        for (EditorWindow instance : openInstances) {
                            if (instance.frame.isDisplayable()) {
                                activateWindow(instance);
                                break;
                            }
                        }
                    });
                }
            }
        });
        frame.setSize(preferences.getWindowWidth(), preferences.getWindowHeight());

        // Application icon
        java.net.URL iconUrl = getClass().getClassLoader().getResource("app_icon_256.png");
        if (iconUrl != null) {
            frame.setIconImage(new ImageIcon(iconUrl).getImage());
        }

        buildMenuBar();
        buildLayout();
        wireListeners();
        startAutosave();
        restoreWindowState();

        // Set initial content
        editorPane.setText("# Welcome to PurplePlatypus\n\nStart typing your markdown here.\n\n"
                + "## Features\n\n"
                + "- **Live preview** as you type\n"
                + "- Open and save `.md` files\n"
                + "- Split pane editor\n");
        dirty = false;

        frame.setLocationRelativeTo(null);

        // Apply editor/preview/AI dark theme if saved in preferences
        if (preferences.isDarkMode()) {
            applyTheme(Theme.DARK);
        }

        frame.setVisible(true);
        frame.toFront();
        editorPane.requestFocusInWindow();
    }

    public JFrame getFrame() { return frame; }
    public boolean isDirty() { return dirty; }
    public File getCurrentFile() { return currentFile; }

    /**
     * Returns the text component that Cut/Paste should act on: the focused text component
     * (such as the AI chat input box), otherwise the editor. If focus is in a read-only
     * WebView (preview or chat conversation) a throwaway component is returned so that
     * Cut/Paste do nothing instead of altering the editor.
     */
    private javax.swing.text.JTextComponent focusedTextComponent() {
        Component focused = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        if (focused instanceof javax.swing.text.JTextComponent tc && SwingUtilities.getWindowAncestor(tc) == frame) {
            return tc;
        }
        if (previewPanel.isPreviewFocusOwner() || aiChatPanel.isChatFocusOwner()) {
            return new JTextArea();
        }
        return editorPane;
    }

    /** After a helper dialog closes: re-bind the menu bar, raise the window, focus the editor. */
    private void restoreMainWindow() {
        SwingUtilities.invokeLater(() -> {
            EditorWindow active = activeInstance();
            if (active != null && active != this) return; // user switched windows
            activateWindow(this);
        });
    }

    /** Returns the editor window whose frame is currently active, or null. */
    private static EditorWindow activeInstance() {
        Window active = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow();
        for (EditorWindow w : openInstances) {
            if (w.frame == active) return w;
        }
        return null;
    }

    /**
     * Brings a window to the front and puts keyboard focus in it. Uses
     * toFront() plus requestFocusInWindow() only: calling requestFocus() on a
     * component of a window that isn't front can leave Java's focus in that
     * window while macOS shows another one in front, which sends keystrokes
     * and menu commands to the wrong window.
     */
    private static void activateWindow(EditorWindow w) {
        w.frame.setState(java.awt.Frame.NORMAL);
        w.frame.toFront();
        w.refreshMenuBar();
        w.ensureFocusInThisWindow();
        // toFront() takes effect later, and macOS can ignore it while the menu that ran
        // this command is still closing. Retry until the window is really active, then
        // move focus into it (requestFocusInWindow only works in the focused window).
        pendingActivation = w;
        retryActivation(w, ACTIVATION_RETRIES);
    }

    /**
     * Switches to another window from a Window menu command and puts keyboard focus in its
     * editor. On macOS, a window brought forward while the menu that ran the command is still
     * closing can end up in front without becoming the key window: clicks and typing go nowhere
     * until another window (Finder, a dialog) takes the key status and gives it back. So this
     * waits for the menu to close, brings the app and the window forward, opens and closes an
     * invisible dialog on it (which hands the key status back, as closing About does), focuses
     * the editor, and then checks that it worked, trying the whole sequence again if not.
     */
    private static void switchToWindow(EditorWindow w) {
        pendingActivation = w;
        javax.swing.Timer t = new javax.swing.Timer(MENU_CLOSE_DELAY_MS, e -> switchAttempt(w, SWITCH_ATTEMPTS));
        t.setRepeats(false);
        t.start();
    }

    /** Time for a screen-menu-bar menu to finish closing before another window is raised. */
    private static final int MENU_CLOSE_DELAY_MS = 120;
    /** Times the whole raise / reclaim / focus sequence is tried. */
    private static final int SWITCH_ATTEMPTS = 4;
    /** Wait after focusing before checking that the editor really has keyboard focus. */
    private static final int FOCUS_CHECK_MS = 150;

    private static void switchAttempt(EditorWindow w, int attemptsLeft) {
        if (pendingActivation != w || !w.frame.isDisplayable()) return;
        try {
            if (Desktop.isDesktopSupported()
                    && Desktop.getDesktop().isSupported(Desktop.Action.APP_REQUEST_FOREGROUND)) {
                Desktop.getDesktop().requestForeground(false);
            }
        } catch (Exception ex) {
            // not supported here; toFront() is enough elsewhere
        }
        w.frame.setState(java.awt.Frame.NORMAL);
        w.frame.toFront();
        waitForActive(w, ACTIVATION_RETRIES, () -> w.reclaimKeyWindow(() -> {
            w.frame.toFront();
            w.refreshMenuBar();
            w.editorPane.requestFocusInWindow();
            javax.swing.Timer check = new javax.swing.Timer(FOCUS_CHECK_MS, e -> {
                if (pendingActivation != w || !w.frame.isDisplayable()) return;
                if (w.editorHasKeyboardFocus() || attemptsLeft <= 1) {
                    pendingActivation = null;
                    if (!w.editorHasKeyboardFocus()) w.editorPane.requestFocus();
                } else {
                    switchAttempt(w, attemptsLeft - 1);
                }
            });
            check.setRepeats(false);
            check.start();
        }));
    }

    /** True if this window is the focused window and its editor owns keyboard focus. */
    boolean editorHasKeyboardFocus() {
        KeyboardFocusManager kfm = KeyboardFocusManager.getCurrentKeyboardFocusManager();
        return frame.isFocused() && kfm.getFocusedWindow() == frame && kfm.getFocusOwner() == editorPane;
    }

    /** Runs {@code then} once the window is active, or after the retries run out. */
    private static void waitForActive(EditorWindow w, int triesLeft, Runnable then) {
        javax.swing.Timer t = new javax.swing.Timer(ACTIVATION_RETRY_MS, e -> {
            if (pendingActivation != w || !w.frame.isDisplayable()) return;
            if (!w.frame.isActive() && triesLeft > 1) {
                w.frame.toFront();
                waitForActive(w, triesLeft - 1, then);
                return;
            }
            then.run();
        });
        t.setRepeats(false);
        t.start();
    }

    /**
     * Opens and closes a tiny transparent dialog owned by this window. When it closes, the
     * window becomes the key window again; then {@code after} runs.
     */
    private void reclaimKeyWindow(Runnable after) {
        JDialog kick = new JDialog(frame, false);
        kick.setUndecorated(true);
        kick.setFocusableWindowState(true);
        try {
            kick.setBackground(new Color(0, 0, 0, 0));
        } catch (UnsupportedOperationException ex) {
            // translucency not supported; the dialog is 1x1 and closes at once anyway
        }
        kick.setSize(1, 1);
        kick.setLocation(frame.getX() + frame.getWidth() / 2, frame.getY() + frame.getHeight() / 2);
        boolean[] done = {false};
        kick.addWindowListener(new WindowAdapter() {
            @Override
            public void windowActivated(WindowEvent e) {
                SwingUtilities.invokeLater(kick::dispose);
            }

            @Override
            public void windowClosed(WindowEvent e) {
                if (done[0]) return;
                done[0] = true;
                SwingUtilities.invokeLater(after);
            }
        });
        // If the dialog never becomes active, close it anyway
        javax.swing.Timer giveUp = new javax.swing.Timer(400, e -> {
            if (kick.isDisplayable()) kick.dispose();
        });
        giveUp.setRepeats(false);
        giveUp.start();
        kick.setVisible(true);
    }

    private static final int ACTIVATION_RETRIES = 10;
    private static final int ACTIVATION_RETRY_MS = 40;

    private static void retryActivation(EditorWindow w, int triesLeft) {
        javax.swing.Timer t = new javax.swing.Timer(ACTIVATION_RETRY_MS, e -> {
            if (pendingActivation != w || !w.frame.isDisplayable()) return;
            if (w.frame.isActive()) {
                pendingActivation = null;
                w.refreshMenuBar();
                w.ensureFocusInThisWindow();
                return;
            }
            w.frame.toFront();
            if (triesLeft > 1) {
                retryActivation(w, triesLeft - 1);
            } else {
                pendingActivation = null;
            }
        });
        t.setRepeats(false);
        t.start();
    }

    /**
     * The editor window the user is working in: the active one, or, while a menu is open
     * and no window reports itself active, the one activated last.
     */
    static EditorWindow currentInstance() {
        EditorWindow active = activeInstance();
        return active != null ? active : lastActivated;
    }

    /**
     * Makes this window active with keyboard focus in the editor after a file
     * drop. A drag from Finder (or another app) leaves that app active on macOS,
     * so the window shows the inserted link but doesn't receive keystrokes, and
     * Swing may still report the editor as focused, so clicking doesn't help.
     * Asking macOS to bring the app forward and then moving focus explicitly
     * fixes that.
     */
    private void activateAfterDrop() {
        try {
            if (Desktop.isDesktopSupported()
                    && Desktop.getDesktop().isSupported(Desktop.Action.APP_REQUEST_FOREGROUND)) {
                Desktop.getDesktop().requestForeground(true);
            }
        } catch (Exception ex) {
            // Not supported on this platform; toFront() below is the fallback
        }
        frame.toFront();
        refreshMenuBar();
        editorPane.requestFocusInWindow();
    }

    /** If keyboard focus is not inside this frame, move it to the last focused component (or the editor). */
    private void ensureFocusInThisWindow() {
        Component owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        if (owner != null && SwingUtilities.getWindowAncestor(owner) == frame) return;
        Component recent = frame.getMostRecentFocusOwner();
        if (recent != null && recent.isShowing()) {
            recent.requestFocusInWindow();
        } else {
            editorPane.requestFocusInWindow();
        }
    }

    /** Re-installs this window's menu bar so the native (macOS) menu bar is rebuilt. */
    private void refreshMenuBar() {
        if (frameMenuBar == null) return;
        frame.setJMenuBar(null);
        frame.setJMenuBar(frameMenuBar);
        frame.revalidate();
    }

    private void buildMenuBar() {
        JMenuBar menuBar = new JMenuBar();
        this.frameMenuBar = menuBar;
        int shortcutMask = Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();

        // On non-macOS, add a "PurplePlatypus" application menu with About, Preferences, License Key, Quit
        boolean isMac = System.getProperty("os.name", "").toLowerCase().contains("mac");
        if (!isMac) {
            JMenu appMenu = new JMenu(Messages.get("app.name"));
            JMenuItem aboutItem = new JMenuItem(Messages.get("menu.app.about"));
            aboutItem.addActionListener(e -> showAboutDialog());
            JMenuItem prefsItem = new JMenuItem(Messages.get("menu.app.settings"));
            prefsItem.addActionListener(e -> showPreferencesDialog());
            JMenuItem aiSettingsItem = new JMenuItem(Messages.get("menu.app.aiSettings"));
            aiSettingsItem.addActionListener(e -> showAiSettingsDialog());
            JMenuItem licenseItem = new JMenuItem(Messages.get("menu.file.licenseKey"));
            licenseItem.addActionListener(e -> showLicenseDialog());
            JMenuItem quitItem = new JMenuItem(Messages.get("menu.app.quit"));
            quitItem.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_Q,
                    Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx()));
            quitItem.addActionListener(e -> exitApplication());
            appMenu.add(aboutItem);
            appMenu.addSeparator();
            appMenu.add(prefsItem);
            appMenu.add(aiSettingsItem);
            appMenu.add(licenseItem);
            appMenu.addSeparator();
            appMenu.add(quitItem);
            menuBar.add(appMenu);
        }

        // File menu
        JMenu fileMenu = new JMenu(Messages.get("menu.file"));
        JMenuItem newItem = new JMenuItem(Messages.get("menu.file.new"));
        newItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_N, shortcutMask));
        newItem.addActionListener(e -> newFile());

        JMenuItem openItem = new JMenuItem(Messages.get("menu.file.open"));
        openItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_O, shortcutMask));
        openItem.addActionListener(e -> openFile());

        JMenuItem closeItem = new JMenuItem(Messages.get("menu.file.close"));
        closeItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_W, shortcutMask));
        closeItem.addActionListener(e -> { if (confirmClose()) frame.dispose(); });

        JMenuItem saveItem = new JMenuItem(Messages.get("menu.file.save"));
        saveItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_S, shortcutMask));
        saveItem.addActionListener(e -> saveFile());
        this.saveItem = saveItem;

        saveAsItem = new JMenuItem(Messages.get("menu.file.saveAs"));
        saveAsItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_S, shortcutMask | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
        saveAsItem.addActionListener(e -> saveFileAs());

        fileMenu.add(newItem);
        fileMenu.add(openItem);
        recentsMenu = new JMenu(Messages.get("menu.file.recents"));
        rebuildRecentsMenu();
        fileMenu.add(recentsMenu);
        fileMenu.addSeparator();
        fileMenu.add(closeItem);
        fileMenu.addSeparator();
        fileMenu.add(saveItem);
        fileMenu.add(saveAsItem);
        JMenuItem versionHistoryItem = new JMenuItem(Messages.get("menu.file.versionHistory"));
        versionHistoryItem.addActionListener(e -> showVersionHistory());
        fileMenu.add(versionHistoryItem);
        fileMenu.addSeparator();

        JMenuItem pageSetupItem = new JMenuItem(Messages.get("menu.file.pageSetup"));
        pageSetupItem.addActionListener(e -> showPageSetup());

        JMenuItem printItem = new JMenuItem(Messages.get("menu.file.print"));
        printItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_P, shortcutMask));
        printItem.addActionListener(e -> printPreview());

        fileMenu.add(pageSetupItem);
        fileMenu.add(printItem);
        fileMenu.addSeparator();

        JMenu importMenu = new JMenu(Messages.get("menu.file.import"));
        JMenuItem importHtmlItem = new JMenuItem(Messages.get("menu.file.import.html"));
        importHtmlItem.addActionListener(e -> importHtml());
        JMenuItem importPlainTextItem = new JMenuItem(Messages.get("menu.file.import.plainText"));
        importPlainTextItem.addActionListener(e -> importPlainText());
        JMenuItem importRtfItem = new JMenuItem(Messages.get("menu.file.import.rtf"));
        importRtfItem.addActionListener(e -> importRtf());
        JMenuItem importDocxItem = new JMenuItem(Messages.get("menu.file.import.word"));
        importDocxItem.addActionListener(e -> importDocx());
        importMenu.add(importHtmlItem);
        importMenu.add(importPlainTextItem);
        importMenu.add(importRtfItem);
        importMenu.add(importDocxItem);
        fileMenu.add(importMenu);

        JMenu exportMenu = new JMenu(Messages.get("menu.file.export"));
        JMenuItem exportHtmlItem = new JMenuItem(Messages.get("menu.file.export.html"));
        exportHtmlItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_L, shortcutMask | java.awt.event.InputEvent.ALT_DOWN_MASK | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
        exportHtmlItem.addActionListener(debounced(this::exportHtml));
        JMenuItem exportPdfItem = new JMenuItem(Messages.get("menu.file.export.pdf"));
        exportPdfItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_P, shortcutMask | java.awt.event.InputEvent.ALT_DOWN_MASK | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
        exportPdfItem.addActionListener(debounced(this::exportPdf));
        JMenuItem exportTextItem = new JMenuItem(Messages.get("menu.file.export.plainText"));
        exportTextItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_T, shortcutMask | java.awt.event.InputEvent.ALT_DOWN_MASK | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
        exportTextItem.addActionListener(debounced(this::exportPlainText));
        JMenuItem exportRtfItem = new JMenuItem(Messages.get("menu.file.export.rtf"));
        exportRtfItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_R, shortcutMask | java.awt.event.InputEvent.ALT_DOWN_MASK | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
        exportRtfItem.addActionListener(debounced(this::exportRtf));
        JMenuItem exportTextBundleItem = new JMenuItem(Messages.get("menu.file.export.textBundle"));
        exportTextBundleItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_B, shortcutMask | java.awt.event.InputEvent.ALT_DOWN_MASK | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
        exportTextBundleItem.addActionListener(debounced(this::exportTextBundle));
        JMenuItem exportTextPackItem = new JMenuItem(Messages.get("menu.file.export.textPack"));
        exportTextPackItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_Z, shortcutMask | java.awt.event.InputEvent.ALT_DOWN_MASK | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
        exportTextPackItem.addActionListener(debounced(this::exportTextPack));
        JMenuItem exportDocxItem = new JMenuItem(Messages.get("menu.file.export.word"));
        exportDocxItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_W, shortcutMask | java.awt.event.InputEvent.ALT_DOWN_MASK | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
        exportDocxItem.addActionListener(debounced(this::exportDocx));
        exportMenu.add(exportHtmlItem);
        exportMenu.add(exportPdfItem);
        exportMenu.add(exportTextBundleItem);
        exportMenu.add(exportTextPackItem);
        exportMenu.add(exportRtfItem);
        exportMenu.add(exportDocxItem);
        exportMenu.add(exportTextItem);
        fileMenu.add(exportMenu);
        menuBar.add(fileMenu);

        // Edit menu
        JMenu editMenu = new JMenu(Messages.get("menu.edit"));
        JMenuItem undoItem = new JMenuItem(Messages.get("menu.edit.undo"));
        undoItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_Z, shortcutMask));
        undoItem.addActionListener(e -> { if (undoManager.canUndo()) undoManager.undo(); });

        JMenuItem redoItem = new JMenuItem(Messages.get("menu.edit.redo"));
        redoItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_Y, shortcutMask));
        redoItem.addActionListener(e -> { if (undoManager.canRedo()) undoManager.redo(); });

        JMenuItem cutItem = new JMenuItem(Messages.get("menu.edit.cut"));
        cutItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_X, shortcutMask));
        cutItem.addActionListener(e -> focusedTextComponent().cut());

        JMenuItem copyItem = new JMenuItem(Messages.get("menu.edit.copy"));
        copyItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_C, shortcutMask));
        copyItem.addActionListener(e -> {
            // The menu accelerator fires regardless of focus, so copy from whichever pane has focus.
            Component focused = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
            if (focused != null && focused != editorPane) {
                if (previewPanel.isPreviewFocusOwner()) {
                    if (previewPanel.copySelectionToClipboard()) return;
                } else if (aiChatPanel.isChatFocusOwner()) {
                    if (aiChatPanel.copySelection()) return;
                } else if (focused instanceof javax.swing.text.JTextComponent tc && tc.getSelectedText() != null) {
                    tc.copy();
                    return;
                }
            }
            editorPane.copy();
        });

        JMenuItem pasteItem = new JMenuItem(Messages.get("menu.edit.paste"));
        pasteItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_V, shortcutMask));
        pasteItem.addActionListener(e -> focusedTextComponent().paste());

        JMenuItem pastePlainItem = new JMenuItem(Messages.get("menu.edit.pastePlain"));
        pastePlainItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_V,
                shortcutMask | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
        pastePlainItem.addActionListener(e -> pastePlainText());

        JMenuItem wrapLinesItem = new JMenuItem(Messages.get("menu.edit.wrapLines"));
        wrapLinesItem.addActionListener(e -> wrapLines());

        JMenuItem unwrapLinesItem = new JMenuItem(Messages.get("menu.edit.unwrapLines"));
        unwrapLinesItem.addActionListener(e -> unwrapLines());
        JMenuItem sortLinesItem = new JMenuItem(Messages.get("menu.edit.sortLines"));
        sortLinesItem.addActionListener(e -> sortLines());
        wrapLinesItem.setEnabled(false);
        unwrapLinesItem.setEnabled(false);
        sortLinesItem.setEnabled(false);

        editMenu.add(undoItem);
        editMenu.add(redoItem);
        editMenu.addSeparator();
        editMenu.add(cutItem);
        editMenu.add(copyItem);
        editMenu.add(pasteItem);
        editMenu.add(pastePlainItem);
        editMenu.addSeparator();
        editMenu.add(wrapLinesItem);
        editMenu.add(unwrapLinesItem);
        editMenu.add(sortLinesItem);

        JMenuItem htmlEncodeItem = new JMenuItem(Messages.get("menu.edit.htmlEncode"));
        htmlEncodeItem.addActionListener(e -> htmlEncodeNonAscii());
        editMenu.add(htmlEncodeItem);

        JMenuItem zapGremlinsItem = new JMenuItem(Messages.get("menu.edit.zapGremlins"));
        zapGremlinsItem.addActionListener(e -> zapGremlins());
        editMenu.add(zapGremlinsItem);
        editMenu.addSeparator();
        convertLineEndingsItem = new JMenuItem(Messages.get("menu.edit.convertLineEndings"));
        convertLineEndingsItem.addActionListener(e -> convertLineEndings());
        editMenu.add(convertLineEndingsItem);

        JMenuItem cleanupTablesItem = new JMenuItem(Messages.get("menu.edit.convertPandocTable"));
        cleanupTablesItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_P,
                shortcutMask | java.awt.event.InputEvent.ALT_DOWN_MASK));
        cleanupTablesItem.addActionListener(e -> cleanupPandocTables());
        editMenu.add(cleanupTablesItem);

        JMenuItem wikiLinkItem = new JMenuItem(Messages.get("menu.edit.convertWikipediaLink"));
        wikiLinkItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_W,
                shortcutMask | java.awt.event.InputEvent.ALT_DOWN_MASK));
        wikiLinkItem.addActionListener(e -> {
            if (!WikiLinkExpander.convertSelection(editorPane, undoManager)) {
                Toolkit.getDefaultToolkit().beep();
            }
        });
        editMenu.add(wikiLinkItem);

        editMenu.addSeparator();

        JMenuItem tocItem = new JMenuItem(Messages.get("menu.edit.createToc"));
        tocItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_C,
                shortcutMask | java.awt.event.InputEvent.ALT_DOWN_MASK));
        tocItem.addActionListener(e -> createOrUpdateToc());
        editMenu.add(tocItem);

        JMenuItem formatTableItem = new JMenuItem(Messages.get("menu.edit.formatTable"));
        formatTableItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_T,
                shortcutMask | java.awt.event.InputEvent.ALT_DOWN_MASK));
        formatTableItem.addActionListener(e -> formatTable());
        editMenu.add(formatTableItem);

        JMenuItem validateLinksItem = new JMenuItem(Messages.get("menu.edit.validateLinks"));
        validateLinksItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_L,
                shortcutMask | java.awt.event.InputEvent.ALT_DOWN_MASK));
        validateLinksItem.addActionListener(e -> validateLinks());
        editMenu.add(validateLinksItem);

        editMenu.addSeparator();
        JMenuItem foldAllItem = new JMenuItem(Messages.get("menu.edit.foldAll"));
        foldAllItem.addActionListener(e -> editorPanel.setAllFolded(true));
        editMenu.add(foldAllItem);
        JMenuItem unfoldAllItem = new JMenuItem(Messages.get("menu.edit.unfoldAll"));
        unfoldAllItem.addActionListener(e -> editorPanel.setAllFolded(false));
        editMenu.add(unfoldAllItem);
        JMenuItem toggleFoldItem = new JMenuItem(Messages.get("menu.edit.toggleFold"));
        toggleFoldItem.addActionListener(e -> editorPanel.toggleFoldAtCaret());
        editMenu.add(toggleFoldItem);

        editMenu.addSeparator();
        JMenuItem countItem = new JMenuItem(Messages.get("menu.edit.count"));
        countItem.addActionListener(e -> showCountDialog());
        editMenu.add(countItem);

        JMenuItem improveWritingItem = new JMenuItem(Messages.get("menu.edit.improveWriting"));
        improveWritingItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_I,
                shortcutMask | java.awt.event.InputEvent.ALT_DOWN_MASK));
        improveWritingItem.addActionListener(e -> improveWriting());
        editMenu.add(improveWritingItem);

        // Update menu item text based on selection when Edit menu opens
        editMenu.addMenuListener(new javax.swing.event.MenuListener() {
            @Override public void menuSelected(javax.swing.event.MenuEvent e) {
                boolean hasSel = editorPane.getSelectionStart() != editorPane.getSelectionEnd();
                wrapLinesItem.setEnabled(hasSel);
                unwrapLinesItem.setEnabled(hasSel);
                sortLinesItem.setEnabled(hasSel);
                String tableKey = tablesInScope(BoxTableConverter::findTables).isEmpty()
                        ? "menu.edit.convertPandocTable" : "menu.edit.convertBoxTable";
                cleanupTablesItem.setText(Messages.get(hasSel ? tableKey + ".selection" : tableKey));
                wikiLinkItem.setEnabled(hasSel
                        && WikiLinkExpander.linkForSelection(editorPane.getSelectedText()) != null);
                zapGremlinsItem.setText(hasSel ? Messages.get("menu.edit.zapGremlins.selection") : Messages.get("menu.edit.zapGremlins"));
                htmlEncodeItem.setText(hasSel ? Messages.get("menu.edit.htmlEncode.selection") : Messages.get("menu.edit.htmlEncode"));
                // Update TOC item text based on whether a TOC already exists
                tocItem.setText(hasTocSection() ? Messages.get("menu.edit.updateToc") : Messages.get("menu.edit.createToc"));
            }
            @Override public void menuDeselected(javax.swing.event.MenuEvent e) {}
            @Override public void menuCanceled(javax.swing.event.MenuEvent e) {}
        });

        menuBar.add(editMenu);

        // Search menu
        JMenu searchMenu = new JMenu(Messages.get("menu.search"));
        JMenuItem findItem = new JMenuItem(Messages.get("menu.search.find"));
        findItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_F, shortcutMask));
        findItem.addActionListener(e -> showFindDialog());

        JMenuItem replaceItem = new JMenuItem(Messages.get("menu.search.replace"));
        replaceItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_R, shortcutMask));
        replaceItem.addActionListener(e -> showReplaceDialog());

        searchMenu.add(findItem);
        searchMenu.add(replaceItem);
        searchMenu.addSeparator();
        JMenuItem findInPreviewItem = new JMenuItem(Messages.get("menu.search.findInPreview"));
        findInPreviewItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_F, shortcutMask | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
        findInPreviewItem.addActionListener(e -> findInPreview());
        searchMenu.add(findInPreviewItem);
        searchMenu.addSeparator();
        JMenuItem gotoLineItem = new JMenuItem(Messages.get("menu.search.goToLine"));
        gotoLineItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_J, shortcutMask | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
        gotoLineItem.addActionListener(e -> gotoLine());
        searchMenu.add(gotoLineItem);
        goBackItem = new JMenuItem(Messages.get("menu.search.goBack"));
        goBackItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_K, shortcutMask));
        goBackItem.addActionListener(e -> goBack());
        goBackItem.setEnabled(false);
        searchMenu.add(goBackItem);
        menuBar.add(searchMenu);

        // Markdown menu
        JMenu markdownMenu = new JMenu(Messages.get("menu.markdown"));

        JMenuItem boldItem = new JMenuItem(Messages.get("menu.markdown.bold"));
        boldItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_B, shortcutMask));
        boldItem.setEnabled(false);
        boldItem.addActionListener(e -> wrapSelection("**", "**"));

        JMenuItem italicItem = new JMenuItem(Messages.get("menu.markdown.italic"));
        italicItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_I, shortcutMask));
        italicItem.setEnabled(false);
        italicItem.addActionListener(e -> wrapSelection("*", "*"));

        JMenuItem strikethroughItem = new JMenuItem(Messages.get("menu.markdown.strikethrough"));
        strikethroughItem.setEnabled(false);
        strikethroughItem.addActionListener(e -> wrapSelection("~~", "~~"));

        JMenuItem superscriptItem = new JMenuItem(Messages.get("menu.markdown.superscript"));
        superscriptItem.setEnabled(false);
        superscriptItem.addActionListener(e -> wrapSelection("<sup>", "</sup>"));

        JMenuItem subscriptItem = new JMenuItem(Messages.get("menu.markdown.subscript"));
        subscriptItem.setEnabled(false);
        subscriptItem.addActionListener(e -> wrapSelection("<sub>", "</sub>"));

        JMenuItem insItem = new JMenuItem(Messages.get("menu.markdown.underline"));
        insItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_U, shortcutMask));
        insItem.setEnabled(false);
        insItem.addActionListener(e -> wrapSelection("++", "++"));

        markdownMenu.add(boldItem);

        JMenuItem centerItem = new JMenuItem(Messages.get("menu.markdown.center"));
        centerItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_C, shortcutMask | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
        centerItem.addActionListener(e -> wrapBlock("<div style=\"text-align: center;\">\n\n", "\n\n</div>"));
        markdownMenu.add(centerItem);

        markdownMenu.add(italicItem);
        markdownMenu.add(strikethroughItem);
        markdownMenu.add(subscriptItem);
        markdownMenu.add(superscriptItem);
        markdownMenu.add(insItem);
        markdownMenu.addSeparator();

        JMenuItem linkItem = new JMenuItem(Messages.get("menu.markdown.link"));
        linkItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_L, shortcutMask));
        linkItem.addActionListener(e -> showLinkDialog());

        JMenuItem imageItem = new JMenuItem(Messages.get("menu.markdown.image"));
        imageItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_G, shortcutMask));
        imageItem.addActionListener(e -> showImageDialog());

        JMenuItem tableItem = new JMenuItem(Messages.get("menu.markdown.table"));
        tableItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_T, shortcutMask));
        tableItem.addActionListener(e -> showTableDialog());

        markdownMenu.add(linkItem);
        markdownMenu.add(imageItem);
        markdownMenu.add(tableItem);

        JMenuItem footnoteItem = new JMenuItem(Messages.get("menu.markdown.footnote"));
        footnoteItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_F, shortcutMask | java.awt.event.InputEvent.ALT_DOWN_MASK | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
        footnoteItem.addActionListener(debounced(this::insertFootnote));
        markdownMenu.add(footnoteItem);
        markdownMenu.addSeparator();

        JMenuItem orderedListItem = new JMenuItem(Messages.get("menu.markdown.orderedList"));
        orderedListItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_O, shortcutMask | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
        orderedListItem.addActionListener(e -> convertToList("ordered"));
        JMenuItem unorderedListItem = new JMenuItem(Messages.get("menu.markdown.unorderedList"));
        unorderedListItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_U, shortcutMask | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
        unorderedListItem.addActionListener(e -> convertToList("unordered"));
        JMenuItem taskListItem = new JMenuItem(Messages.get("menu.markdown.taskList"));
        taskListItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_T, shortcutMask | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
        taskListItem.addActionListener(e -> convertToList("task"));

        markdownMenu.add(orderedListItem);
        markdownMenu.add(unorderedListItem);
        markdownMenu.add(taskListItem);
        markdownMenu.addSeparator();

        JMenuItem blockQuoteItem = new JMenuItem(Messages.get("menu.markdown.blockQuote"));
        blockQuoteItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_B, shortcutMask | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
        blockQuoteItem.addActionListener(e -> applyEdit(MarkdownToggle.toggleBlockQuote(
                editorPane.getText(), editorPane.getSelectionStart(), editorPane.getSelectionEnd())));

        JMenuItem inlineCodeItem = new JMenuItem(Messages.get("menu.markdown.inlineCode"));
        inlineCodeItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_BACK_QUOTE, shortcutMask | java.awt.event.InputEvent.ALT_DOWN_MASK));
        inlineCodeItem.addActionListener(debounced(() -> wrapSelection("`", "`")));

        JMenuItem blockCodeItem = new JMenuItem(Messages.get("menu.markdown.blockCode"));
        blockCodeItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_BACK_QUOTE, shortcutMask | java.awt.event.InputEvent.ALT_DOWN_MASK | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
        blockCodeItem.addActionListener(debounced(() -> wrapBlock("```\n", "\n```")));

        JMenuItem inlineMathItem = new JMenuItem(Messages.get("menu.markdown.inlineMath"));
        inlineMathItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_M, shortcutMask | java.awt.event.InputEvent.ALT_DOWN_MASK));
        inlineMathItem.addActionListener(debounced(() -> wrapSelection("$", "$")));

        JMenuItem blockMathItem = new JMenuItem(Messages.get("menu.markdown.blockMath"));
        blockMathItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_M, shortcutMask | java.awt.event.InputEvent.ALT_DOWN_MASK | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
        blockMathItem.addActionListener(debounced(() -> wrapBlock("$$\n", "\n$$")));

        markdownMenu.add(blockQuoteItem);

        // Callouts submenu (GitHub-style alert blockquotes)
        JMenu calloutsMenu = new JMenu(Messages.get("menu.markdown.callouts"));
        JMenuItem calloutNoteItem = new JMenuItem(Messages.get("menu.markdown.callouts.note"));
        calloutNoteItem.addActionListener(e -> insertCallout("NOTE"));
        JMenuItem calloutTipItem = new JMenuItem(Messages.get("menu.markdown.callouts.tip"));
        calloutTipItem.addActionListener(e -> insertCallout("TIP"));
        JMenuItem calloutImportantItem = new JMenuItem(Messages.get("menu.markdown.callouts.important"));
        calloutImportantItem.addActionListener(e -> insertCallout("IMPORTANT"));
        JMenuItem calloutWarningItem = new JMenuItem(Messages.get("menu.markdown.callouts.warning"));
        calloutWarningItem.addActionListener(e -> insertCallout("WARNING"));
        JMenuItem calloutCautionItem = new JMenuItem(Messages.get("menu.markdown.callouts.caution"));
        calloutCautionItem.addActionListener(e -> insertCallout("CAUTION"));
        calloutsMenu.add(calloutNoteItem);
        calloutsMenu.add(calloutTipItem);
        calloutsMenu.add(calloutImportantItem);
        calloutsMenu.add(calloutWarningItem);
        calloutsMenu.add(calloutCautionItem);
        markdownMenu.add(calloutsMenu);

        markdownMenu.add(inlineCodeItem);
        markdownMenu.add(blockCodeItem);
        markdownMenu.add(inlineMathItem);
        markdownMenu.add(blockMathItem);

        JMenuItem mermaidItem = new JMenuItem(Messages.get("menu.markdown.mermaid"));
        mermaidItem.addActionListener(e -> wrapBlock("```mermaid\n", "\n```"));
        markdownMenu.add(mermaidItem);
        markdownMenu.addSeparator();

        JMenuItem h1Item = new JMenuItem(Messages.get("menu.markdown.heading1"));
        h1Item.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_1, shortcutMask));
        h1Item.addActionListener(e -> prefixCurrentLine("# "));
        JMenuItem h2Item = new JMenuItem(Messages.get("menu.markdown.heading2"));
        h2Item.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_2, shortcutMask));
        h2Item.addActionListener(e -> prefixCurrentLine("## "));
        JMenuItem h3Item = new JMenuItem(Messages.get("menu.markdown.heading3"));
        h3Item.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_3, shortcutMask));
        h3Item.addActionListener(e -> prefixCurrentLine("### "));
        JMenuItem h4Item = new JMenuItem(Messages.get("menu.markdown.heading4"));
        h4Item.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_4, shortcutMask));
        h4Item.addActionListener(e -> prefixCurrentLine("#### "));
        JMenuItem h5Item = new JMenuItem(Messages.get("menu.markdown.heading5"));
        h5Item.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_5, shortcutMask));
        h5Item.addActionListener(e -> prefixCurrentLine("##### "));
        JMenuItem h6Item = new JMenuItem(Messages.get("menu.markdown.heading6"));
        h6Item.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_6, shortcutMask));
        h6Item.addActionListener(e -> prefixCurrentLine("###### "));
        JMenuItem hrItem = new JMenuItem(Messages.get("menu.markdown.horizontalRule"));
        hrItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_MINUS, shortcutMask));
        hrItem.addActionListener(e -> insertHorizontalRule());

        markdownMenu.add(h1Item);
        markdownMenu.add(h2Item);
        markdownMenu.add(h3Item);
        markdownMenu.add(h4Item);
        markdownMenu.add(h5Item);
        markdownMenu.add(h6Item);

        // Option+Command+. / Option+Command+, (the keys that type >= and <=): one # more or fewer
        JMenuItem increaseHeadingItem = new JMenuItem(Messages.get("menu.markdown.increaseHeading"));
        increaseHeadingItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_PERIOD,
                shortcutMask | java.awt.event.InputEvent.ALT_DOWN_MASK));
        increaseHeadingItem.addActionListener(debounced(() -> changeHeadingLevel(1)));
        JMenuItem decreaseHeadingItem = new JMenuItem(Messages.get("menu.markdown.decreaseHeading"));
        decreaseHeadingItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_COMMA,
                shortcutMask | java.awt.event.InputEvent.ALT_DOWN_MASK));
        decreaseHeadingItem.addActionListener(debounced(() -> changeHeadingLevel(-1)));
        markdownMenu.add(increaseHeadingItem);
        markdownMenu.add(decreaseHeadingItem);
        markdownMenu.addSeparator();
        markdownMenu.add(hrItem);
        markdownMenu.addSeparator();
        JMenu checkStrictMenu = new JMenu(Messages.get("strict.menu"));
        JMenuItem strictGitHubItem = new JMenuItem(Messages.get("strict.github"));
        strictGitHubItem.addActionListener(e -> checkStrict(StrictChecker.Profile.GITHUB));
        JMenuItem strictMarkdownItem = new JMenuItem(Messages.get("strict.markdown"));
        strictMarkdownItem.addActionListener(e -> checkStrict(StrictChecker.Profile.MARKDOWN));
        checkStrictMenu.add(strictGitHubItem);
        checkStrictMenu.add(strictMarkdownItem);
        markdownMenu.add(checkStrictMenu);

        menuBar.add(markdownMenu);

        // Window menu
        JMenu windowMenu = new JMenu(Messages.get("menu.window"));
        windowMenu.addMenuListener(new javax.swing.event.MenuListener() {
            @Override
            public void menuSelected(javax.swing.event.MenuEvent e) {
                windowMenu.removeAll();

                JMenuItem minimizeItem = new JMenuItem(Messages.get("menu.window.minimize"));
                minimizeItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_M, shortcutMask));
                minimizeItem.addActionListener(ev -> frame.setState(Frame.ICONIFIED));
                windowMenu.add(minimizeItem);

                JMenuItem zoomItem = new JMenuItem(Messages.get("menu.window.zoom"));
                zoomItem.addActionListener(ev -> {
                    if ((frame.getExtendedState() & Frame.MAXIMIZED_BOTH) != 0) {
                        frame.setExtendedState(Frame.NORMAL);
                    } else {
                        frame.setExtendedState(Frame.MAXIMIZED_BOTH);
                    }
                });
                windowMenu.add(zoomItem);

                windowMenu.addSeparator();

                JMenuItem previousItem = new JMenuItem(Messages.get("menu.window.previous"));
                previousItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_COMMA, shortcutMask | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
                previousItem.addActionListener(ev -> {
                    EditorWindow current = currentInstance();
                    int idx = openInstances.indexOf(current != null ? current : EditorWindow.this);
                    if (idx >= 0 && openInstances.size() > 1) {
                        int prev = (idx - 1 + openInstances.size()) % openInstances.size();
                        EditorWindow target = openInstances.get(prev);
                        switchToWindow(target);
                    }
                });
                previousItem.setEnabled(openInstances.size() > 1);
                windowMenu.add(previousItem);

                JMenuItem nextItem = new JMenuItem(Messages.get("menu.window.next"));
                nextItem.setAccelerator(KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_PERIOD, shortcutMask | java.awt.event.InputEvent.SHIFT_DOWN_MASK));
                nextItem.addActionListener(ev -> {
                    EditorWindow current = currentInstance();
                    int idx = openInstances.indexOf(current != null ? current : EditorWindow.this);
                    if (idx >= 0 && openInstances.size() > 1) {
                        int next = (idx + 1) % openInstances.size();
                        EditorWindow target = openInstances.get(next);
                        switchToWindow(target);
                    }
                });
                nextItem.setEnabled(openInstances.size() > 1);
                windowMenu.add(nextItem);

                windowMenu.addSeparator();

                JMenuItem cascadeItem = new JMenuItem(Messages.get("menu.window.cascadeAll"));
                cascadeItem.addActionListener(ev -> {
                    int x = 20, y = 20;
                    for (EditorWindow instance : openInstances) {
                        instance.frame.setExtendedState(Frame.NORMAL);
                        instance.frame.setLocation(x, y);
                        instance.frame.toFront();
                        x += 30;
                        y += 30;
                    }
                    switchToWindow(EditorWindow.this);
                });
                cascadeItem.setEnabled(openInstances.size() > 1);
                windowMenu.add(cascadeItem);

                JMenuItem tileItem = new JMenuItem(Messages.get("menu.window.tileAll"));
                tileItem.addActionListener(ev -> {
                    GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
                    Rectangle screenBounds = ge.getMaximumWindowBounds();
                    int count = openInstances.size();
                    if (count == 0) return;
                    int cols = (int) Math.ceil(Math.sqrt(count));
                    int rows = (int) Math.ceil((double) count / cols);
                    int tileWidth = screenBounds.width / cols;
                    int tileHeight = screenBounds.height / rows;
                    for (int i = 0; i < count; i++) {
                        EditorWindow instance = openInstances.get(i);
                        instance.frame.setExtendedState(Frame.NORMAL);
                        int col = i % cols;
                        int row = i / cols;
                        instance.frame.setBounds(
                            screenBounds.x + col * tileWidth,
                            screenBounds.y + row * tileHeight,
                            tileWidth, tileHeight
                        );
                    }
                });
                tileItem.setEnabled(openInstances.size() > 1);
                windowMenu.add(tileItem);

                windowMenu.addSeparator();

                // Window list. Check the window that is really active: on macOS this menu
                // bar can still belong to the previous window right after a switch.
                EditorWindow current = currentInstance();
                for (EditorWindow instance : openInstances) {
                    String title = instance.frame.getTitle();
                    JCheckBoxMenuItem windowItem = new JCheckBoxMenuItem(title);
                    windowItem.setSelected(instance == current);
                    windowItem.addActionListener(ev -> switchToWindow(instance));
                    windowMenu.add(windowItem);
                }
            }

            @Override
            public void menuDeselected(javax.swing.event.MenuEvent e) {}
            @Override
            public void menuCanceled(javax.swing.event.MenuEvent e) {}
        });
        menuBar.add(windowMenu);

        // Help menu
        JMenu helpMenu = new JMenu(Messages.get("menu.help"));

        JMenuItem helpItem = new JMenuItem(Messages.get("menu.help.help"));
        helpItem.addActionListener(ev -> {
            try { java.awt.Desktop.getDesktop().browse(java.net.URI.create("https://glowingcat.com/UserGuides/PurplePlatypus/")); }
            catch (Exception ex) { /* ignore */ }
        });
        helpMenu.add(helpItem);

        helpMenu.addSeparator();

        JMenuItem contactSupportItem = new JMenuItem(Messages.get("menu.help.contactSupport"));
        contactSupportItem.addActionListener(ev -> {
            try { java.awt.Desktop.getDesktop().browse(java.net.URI.create("https://form.jotform.com/261267663007053")); }
            catch (Exception ex) { /* ignore */ }
        });
        helpMenu.add(contactSupportItem);

        JMenuItem submitBugItem = new JMenuItem(Messages.get("menu.help.submitBug"));
        submitBugItem.addActionListener(ev -> {
            try { java.awt.Desktop.getDesktop().browse(java.net.URI.create("https://github.com/richlesh/PurplePlatypus/issues")); }
            catch (Exception ex) { /* ignore */ }
        });
        helpMenu.add(submitBugItem);

        JMenuItem submitFeatureItem = new JMenuItem(Messages.get("menu.help.submitFeature"));
        submitFeatureItem.addActionListener(ev -> {
            try { java.awt.Desktop.getDesktop().browse(java.net.URI.create("https://github.com/richlesh/PurplePlatypus/issues")); }
            catch (Exception ex) { /* ignore */ }
        });
        helpMenu.add(submitFeatureItem);

        helpMenu.addSeparator();

        JMenuItem purchaseLicenseItem = new JMenuItem(Messages.get("menu.help.purchaseLicense"));
        purchaseLicenseItem.addActionListener(ev -> {
            try { java.awt.Desktop.getDesktop().browse(java.net.URI.create("https://glowingcatsoftware.onfastspring.com/")); }
            catch (Exception ex) { /* ignore */ }
        });
        helpMenu.add(purchaseLicenseItem);
        JMenuItem licenseKeyItem = new JMenuItem(Messages.get("menu.file.licenseKey"));
        licenseKeyItem.addActionListener(e -> showLicenseDialog());
        helpMenu.add(licenseKeyItem);
        JMenuItem checkForUpdatesItem = new JMenuItem(Messages.get("menu.help.checkForUpdates"));
        checkForUpdatesItem.addActionListener(ev -> checkForUpdates());
        helpMenu.add(checkForUpdatesItem);

        helpMenu.addSeparator();
        JMenuItem aiSettingsMenuItem = new JMenuItem(Messages.get("menu.app.aiSettings"));
        aiSettingsMenuItem.addActionListener(e -> showAiSettingsDialog());
        helpMenu.add(aiSettingsMenuItem);
        JMenuItem aiAssistantItem = new JMenuItem(Messages.get("menu.help.aiAssistant"));
        aiAssistantItem.addActionListener(e -> {
            aiToggle.setSelected(!aiToggle.isSelected());
            toggleAI();
        });
        helpMenu.add(aiAssistantItem);

        menuBar.add(helpMenu);

        frame.setJMenuBar(menuBar);

        // Also handle the Markdown menu accelerators from Swing. The native macOS
        // menu bar sometimes stops delivering them (menu flashes, nothing happens)
        // after a helper dialog closes; a Swing binding on this window always
        // reaches this window's editor.
        for (int i = 0; i < markdownMenu.getItemCount(); i++) {
            JMenuItem item = markdownMenu.getItem(i);
            if (item == null || item.getAccelerator() == null) continue;
            // Swing and the native menu may both deliver one key press; run the
            // item's action only once per press.
            final java.awt.event.ActionListener[] originals = item.getActionListeners();
            for (java.awt.event.ActionListener l : originals) item.removeActionListener(l);
            final long[] lastRun = {0L};
            item.addActionListener(ev -> {
                long now = System.nanoTime();
                if (now - lastRun[0] < 250_000_000L) return;
                lastRun[0] = now;
                for (java.awt.event.ActionListener l : originals) l.actionPerformed(ev);
            });
            String actionKey = "markdownAccel" + i;
            frame.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                    .put(item.getAccelerator(), actionKey);
            frame.getRootPane().getActionMap().put(actionKey, new AbstractAction() {
                @Override public void actionPerformed(java.awt.event.ActionEvent e) {
                    if (item.isEnabled()) item.doClick(0);
                }
            });
        }

        // On Linux, a Ctrl+Alt shortcut can also type a character, because many
        // keyboard layouts treat Ctrl+Alt as AltGr. For Ctrl+Alt+` (Inline Code)
        // that typed backtick reaches RSyntaxTextArea, which wraps the selection
        // in backticks a second time. Swallow the character typed by any key
        // press that matched a menu accelerator.
        installAcceleratorCharFilter(menuBar);

        // Enable/disable formatting items based on selection
        editorPane.addCaretListener(e -> {
            boolean hasSelection = e.getDot() != e.getMark();
            boldItem.setEnabled(hasSelection);
            italicItem.setEnabled(hasSelection);
            strikethroughItem.setEnabled(hasSelection);
            superscriptItem.setEnabled(hasSelection);
            subscriptItem.setEnabled(hasSelection);
            insItem.setEnabled(hasSelection);
        });
    }

    /**
     * Stops a menu shortcut from also typing a character into the editor. When a
     * key press with Ctrl, Alt, or Meta matches a menu item's accelerator, the
     * KEY_TYPED event that follows it is consumed before RSyntaxTextArea sees it.
     * Key presses that match no accelerator (e.g. AltGr characters) are untouched.
     */
    private void installAcceleratorCharFilter(JMenuBar menuBar) {
        final boolean[] swallowNextTyped = {false};
        editorPane.addKeyListener(new java.awt.event.KeyAdapter() {
            @Override
            public void keyPressed(java.awt.event.KeyEvent e) {
                int mods = e.getModifiersEx() & (java.awt.event.InputEvent.CTRL_DOWN_MASK
                        | java.awt.event.InputEvent.ALT_DOWN_MASK | java.awt.event.InputEvent.META_DOWN_MASK);
                swallowNextTyped[0] = mods != 0
                        && hasAccelerator(menuBar, KeyStroke.getKeyStrokeForEvent(e));
            }

            @Override
            public void keyTyped(java.awt.event.KeyEvent e) {
                if (swallowNextTyped[0]) {
                    swallowNextTyped[0] = false;
                    e.consume();
                }
            }

            @Override
            public void keyReleased(java.awt.event.KeyEvent e) {
                swallowNextTyped[0] = false;
            }
        });
    }

    /** Returns true if any menu item in {@code menuBar} (including submenus) uses {@code ks}. */
    static boolean hasAccelerator(JMenuBar menuBar, KeyStroke ks) {
        for (int i = 0; i < menuBar.getMenuCount(); i++) {
            JMenu menu = menuBar.getMenu(i);
            if (menu != null && hasAccelerator(menu, ks)) return true;
        }
        return false;
    }

    private static boolean hasAccelerator(JMenu menu, KeyStroke ks) {
        for (int i = 0; i < menu.getItemCount(); i++) {
            JMenuItem item = menu.getItem(i);
            if (item == null) continue;
            if (item instanceof JMenu sub) {
                if (hasAccelerator(sub, ks)) return true;
            } else if (ks.equals(item.getAccelerator())) {
                return true;
            }
        }
        return false;
    }

    private void buildLayout() {
        // --- Toolbar / status bar at top ---
        toolbar = new JPanel(new BorderLayout());
        toolbar.setBorder(BorderFactory.createCompoundBorder(
            BorderFactory.createMatteBorder(0, 0, 1, 0, Color.LIGHT_GRAY),
            BorderFactory.createEmptyBorder(4, 8, 4, 8)
        ));

        filePathLabel = new JLabel(" ");
        filePathLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 12));
        toolbar.add(filePathLabel, BorderLayout.CENTER);

        // Outline sidebar toggle at the top left
        outlineToggle = new JToggleButton();
        outlineToggle.setUI(new BasicToggleButtonUI());
        outlineToggle.setToolTipText(Messages.get("toolbar.outline"));
        outlineToggle.setIcon(new Icon() {
            @Override public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(c.getForeground());
                g2.setStroke(new BasicStroke(1.5f));
                // Two vertical rectangles: a narrow sidebar beside the page
                g2.drawRoundRect(x + 2, y + 4, 16, 12, 3, 3);
                g2.drawLine(x + 8, y + 4, x + 8, y + 16);
                g2.fillRect(x + 3, y + 6, 4, 8);
                g2.dispose();
            }
            @Override public int getIconWidth() { return 20; }
            @Override public int getIconHeight() { return 20; }
        });
        outlineToggle.setFocusPainted(false);
        outlineToggle.setBorderPainted(false);
        outlineToggle.setContentAreaFilled(false);
        outlineToggle.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        outlineToggle.setPreferredSize(new Dimension(28, 28));
        outlineToggle.addActionListener(e -> setOutlineVisible(outlineToggle.isSelected()));
        JPanel outlinePanelHolder = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 0));
        outlinePanelHolder.setOpaque(false);
        outlinePanelHolder.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 8));
        outlinePanelHolder.add(outlineToggle);
        toolbar.add(outlinePanelHolder, BorderLayout.WEST);

        JPanel togglePanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
        togglePanel.setOpaque(false);

        // Document statistics label
        statsLabel = new JLabel("L: 0  W: 0  C: 0");
        statsLabel.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
        statsLabel.setForeground(Color.GRAY);
        statsLabel.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 8));
        togglePanel.add(statsLabel);

        // Word wrap toggle button
        wordWrapToggle = new JToggleButton();
        wordWrapToggle.setUI(new BasicToggleButtonUI());
        wordWrapToggle.setToolTipText(Messages.get("toolbar.wordWrap"));
        wordWrapToggle.setIcon(new Icon() {
            @Override public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(c.getForeground());
                g2.setStroke(new BasicStroke(1.5f));
                // Three horizontal lines with a wrap arrow on the last
                g2.drawLine(x + 3, y + 5, x + 17, y + 5);
                g2.drawLine(x + 3, y + 10, x + 17, y + 10);
                g2.drawLine(x + 3, y + 15, x + 17, y + 15);
                // Wrap arrow curving back
                g2.drawArc(x + 13, y + 10, 8, 10, 270, 180);
                // Arrow head
                g2.drawLine(x + 13, y + 20, x + 15, y + 18);
                g2.drawLine(x + 13, y + 20, x + 15, y + 22);
                g2.dispose();
            }
            @Override public int getIconWidth() { return 20; }
            @Override public int getIconHeight() { return 20; }
        });
        wordWrapToggle.setSelected(true);
        wordWrapToggle.setFocusPainted(false);
        wordWrapToggle.setBorderPainted(false);
        wordWrapToggle.setContentAreaFilled(true);
        wordWrapToggle.setOpaque(true);
        wordWrapToggle.setBackground(preferences.getButtonHighlightColorObj());
        wordWrapToggle.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        wordWrapToggle.setPreferredSize(new Dimension(28, 28));
        wordWrapToggle.addActionListener(e -> {
            boolean wrap = wordWrapToggle.isSelected();
            wordWrapToggle.setBackground(wrap ? preferences.getButtonHighlightColorObj() : null);
            wordWrapToggle.setContentAreaFilled(wrap);
            wordWrapToggle.setOpaque(wrap);
            editorPane.setLineWrap(wrap);
            editorPane.setWrapStyleWord(wrap);
        });
        togglePanel.add(wordWrapToggle);

        // Hidden characters toggle button
        ImageIcon hiddenCharsIconFull = null;
        var hiddenCharsUrl = getClass().getClassLoader().getResource("hidden_chars.png");
        if (hiddenCharsUrl != null) {
            hiddenCharsIconFull = new ImageIcon(new ImageIcon(hiddenCharsUrl).getImage().getScaledInstance(20, 20, Image.SCALE_SMOOTH));
        }
        hiddenCharsToggle = new JToggleButton(hiddenCharsIconFull, false);
        hiddenCharsToggle.setUI(new BasicToggleButtonUI());
        hiddenCharsToggle.setToolTipText(Messages.get("toolbar.hiddenChars"));
        hiddenCharsToggle.setFocusPainted(false);
        hiddenCharsToggle.setBorderPainted(false);
        hiddenCharsToggle.setContentAreaFilled(false);
        hiddenCharsToggle.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        hiddenCharsToggle.setPreferredSize(new Dimension(28, 28));
        hiddenCharsToggle.addActionListener(e -> {
            hiddenCharsVisible = hiddenCharsToggle.isSelected();
            hiddenCharsToggle.setBackground(hiddenCharsVisible ? preferences.getButtonHighlightColorObj() : null);
            hiddenCharsToggle.setContentAreaFilled(hiddenCharsVisible);
            hiddenCharsToggle.setOpaque(hiddenCharsVisible);
            editorPane.setWhitespaceVisible(hiddenCharsVisible);
            editorPane.setEOLMarkersVisible(hiddenCharsVisible);
        });
        togglePanel.add(hiddenCharsToggle);

        // Spell check toggle button
        spellCheckToggle = new JToggleButton();
        spellCheckToggle.setUI(new BasicToggleButtonUI());
        spellCheckToggle.setToolTipText(Messages.get("toolbar.spellCheck"));
        spellCheckToggle.setIcon(new Icon() {
            @Override public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(c.getForeground());
                // Draw "ABC" with a checkmark
                g2.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 9));
                g2.drawString("AB", x + 2, y + 12);
                // Red squiggly under it
                g2.setColor(new Color(255, 0, 0, 200));
                g2.setStroke(new BasicStroke(1.0f));
                int baseY = y + 15;
                for (int wx = x + 2; wx < x + 16; wx += 4) {
                    int nx = Math.min(wx + 2, x + 16);
                    g2.drawLine(wx, baseY, nx, baseY - 2);
                    int nx2 = Math.min(nx + 2, x + 16);
                    g2.drawLine(nx, baseY - 2, nx2, baseY);
                }
                // Checkmark in green
                g2.setColor(new Color(0, 160, 0));
                g2.setStroke(new BasicStroke(1.8f));
                g2.drawLine(x + 13, y + 6, x + 15, y + 9);
                g2.drawLine(x + 15, y + 9, x + 19, y + 3);
                g2.dispose();
            }
            @Override public int getIconWidth() { return 20; }
            @Override public int getIconHeight() { return 20; }
        });
        spellCheckToggle.setSelected(true);
        spellCheckToggle.setFocusPainted(false);
        spellCheckToggle.setBorderPainted(false);
        spellCheckToggle.setContentAreaFilled(true);
        spellCheckToggle.setOpaque(true);
        spellCheckToggle.setBackground(preferences.getButtonHighlightColorObj());
        spellCheckToggle.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        spellCheckToggle.setPreferredSize(new Dimension(28, 28));
        spellCheckToggle.addActionListener(e -> {
            boolean active = spellCheckToggle.isSelected();
            spellCheckToggle.setBackground(active ? preferences.getButtonHighlightColorObj() : null);
            spellCheckToggle.setContentAreaFilled(active);
            spellCheckToggle.setOpaque(active);
            if (spellCheckController != null) {
                spellCheckController.setEnabled(active);
            }
        });
        togglePanel.add(spellCheckToggle);

        // Synchronized scrolling toggle button
        ImageIcon syncIconFull = null;
        var syncUrl = getClass().getClassLoader().getResource("sync_scrolling.png");
        if (syncUrl != null) {
            syncIconFull = new ImageIcon(new ImageIcon(syncUrl).getImage().getScaledInstance(20, 20, Image.SCALE_SMOOTH));
        }
        syncScrollToggle = new JToggleButton(syncIconFull, false);
        syncScrollToggle.setUI(new BasicToggleButtonUI());
        syncScrollToggle.setToolTipText(Messages.get("toolbar.syncScroll"));
        syncScrollToggle.setFocusPainted(false);
        syncScrollToggle.setBorderPainted(false);
        syncScrollToggle.setContentAreaFilled(false);
        syncScrollToggle.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        syncScrollToggle.setPreferredSize(new Dimension(28, 28));
        syncScrollToggle.addActionListener(e -> {
            syncScrollEnabled = syncScrollToggle.isSelected();
            syncScrollToggle.setBackground(syncScrollEnabled ? preferences.getButtonHighlightColorObj() : null);
            syncScrollToggle.setContentAreaFilled(syncScrollEnabled);
            syncScrollToggle.setOpaque(syncScrollEnabled);
        });
        togglePanel.add(syncScrollToggle);

        // Preview toggle button using eye.png
        ImageIcon eyeIconFull = null;
        var eyeUrl = getClass().getClassLoader().getResource("eye.png");
        if (eyeUrl != null) {
            eyeIconFull = new ImageIcon(new ImageIcon(eyeUrl).getImage().getScaledInstance(20, 20, Image.SCALE_SMOOTH));
        }
        previewToggle = new JToggleButton(eyeIconFull, true);
        previewToggle.setUI(new BasicToggleButtonUI());
        previewToggle.setToolTipText(Messages.get("toolbar.preview"));
        previewToggle.setFocusPainted(false);
        previewToggle.setBorderPainted(false);
        previewToggle.setContentAreaFilled(true);
        previewToggle.setOpaque(true);
        previewToggle.setBackground(preferences.getButtonHighlightColorObj());
        previewToggle.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        previewToggle.setPreferredSize(new Dimension(28, 28));
        previewToggle.addActionListener(e -> togglePreview());
        togglePanel.add(previewToggle);

        // Reload preview button (circular arrow icon drawn programmatically)
        JButton reloadButton = new JButton();
        reloadButton.setUI(new javax.swing.plaf.basic.BasicButtonUI());
        reloadButton.setToolTipText(Messages.get("toolbar.reload"));
        reloadButton.setFocusPainted(false);
        reloadButton.setBorderPainted(false);
        reloadButton.setContentAreaFilled(false);
        reloadButton.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        reloadButton.setPreferredSize(new Dimension(28, 28));
        reloadButton.setIcon(new Icon() {
            @Override public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(c.getForeground());
                g2.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                // Draw circular arc (270 degrees)
                int cx = x + 10, cy = y + 10, r = 6;
                g2.drawArc(cx - r, cy - r, r * 2, r * 2, 60, 270);
                // Draw arrowhead at the end of the arc (top-right area)
                int ax = cx + (int)(r * Math.cos(Math.toRadians(60)));
                int ay = cy - (int)(r * Math.sin(Math.toRadians(60)));
                g2.drawLine(ax + 2, ay + 1, ax - 3, ay + 2);
                g2.drawLine(ax + 2, ay + 1, ax + 0, ay - 3);
                g2.dispose();
            }
            @Override public int getIconWidth() { return 20; }
            @Override public int getIconHeight() { return 20; }
        });
        reloadButton.addActionListener(e -> {
            // Briefly highlight while reloading
            reloadButton.setContentAreaFilled(true);
            reloadButton.setOpaque(true);
            reloadButton.setBackground(preferences.getButtonHighlightColorObj());
            // Shift-click also re-reads linked .css, .js and image files from disk
            if ((e.getModifiers() & java.awt.event.ActionEvent.SHIFT_MASK) != 0) {
                previewPanel.reloadLinkedResources();
            } else {
                previewPanel.forceFullReload();
            }
            previewPanel.updatePreview(editorPane.getText(), currentFile, preferences);
            // Unhighlight after a short delay
            javax.swing.Timer unhighlight = new javax.swing.Timer(300, ev -> {
                reloadButton.setContentAreaFilled(false);
                reloadButton.setOpaque(false);
            });
            unhighlight.setRepeats(false);
            unhighlight.start();
        });
        togglePanel.add(reloadButton);

        // AI toggle button using AI.png
        ImageIcon aiIconFull = null;
        var aiUrl = getClass().getClassLoader().getResource("AI.png");
        if (aiUrl != null) {
            aiIconFull = new ImageIcon(new ImageIcon(aiUrl).getImage().getScaledInstance(20, 20, Image.SCALE_SMOOTH));
        }
        aiToggle = new JToggleButton(aiIconFull, true);
        aiToggle.setUI(new BasicToggleButtonUI());
        aiToggle.setToolTipText(Messages.get("toolbar.ai"));
        aiToggle.setFocusPainted(false);
        aiToggle.setBorderPainted(false);
        aiToggle.setContentAreaFilled(true);
        aiToggle.setOpaque(true);
        aiToggle.setBackground(preferences.getButtonHighlightColorObj());
        aiToggle.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        aiToggle.setPreferredSize(new Dimension(28, 28));
        aiToggle.addActionListener(e -> toggleAI());
        togglePanel.add(aiToggle);

        // Dark mode toggle button (moon/sun)
        darkModeToggle = new JToggleButton();
        darkModeToggle.setUI(new BasicToggleButtonUI());
        darkModeToggle.setToolTipText(Messages.get("toolbar.darkMode"));
        darkModeToggle.setSelected(preferences.isDarkMode());
        darkModeToggle.setIcon(new Icon() {
            @Override public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(c.getForeground());
                if (darkModeToggle.isSelected()) {
                    // Sun icon (light mode switch) — yellow
                    g2.setColor(new Color(255, 200, 0));
                    int cx = x + 10, cy = y + 10;
                    g2.fillOval(cx - 4, cy - 4, 8, 8);
                    g2.setStroke(new BasicStroke(1.5f));
                    for (int i = 0; i < 8; i++) {
                        double angle = Math.toRadians(i * 45);
                        int x1 = cx + (int)(6 * Math.cos(angle));
                        int y1 = cy + (int)(6 * Math.sin(angle));
                        int x2 = cx + (int)(8 * Math.cos(angle));
                        int y2 = cy + (int)(8 * Math.sin(angle));
                        g2.drawLine(x1, y1, x2, y2);
                    }
                } else {
                    // Crescent moon icon (dark mode switch)
                    g2.fillOval(x + 5, y + 3, 12, 12);
                    g2.setColor(darkModeToggle.getBackground() != null ? darkModeToggle.getBackground() : c.getBackground());
                    g2.fillOval(x + 9, y + 2, 10, 10);
                }
                g2.dispose();
            }
            @Override public int getIconWidth() { return 20; }
            @Override public int getIconHeight() { return 20; }
        });
        darkModeToggle.setFocusPainted(false);
        darkModeToggle.setBorderPainted(false);
        darkModeToggle.setContentAreaFilled(false);
        darkModeToggle.setOpaque(false);
        darkModeToggle.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        darkModeToggle.setPreferredSize(new Dimension(28, 28));
        darkModeToggle.addActionListener(e -> toggleDarkMode());
        togglePanel.add(darkModeToggle);

        toolbar.add(togglePanel, BorderLayout.EAST);
        frame.add(toolbar, BorderLayout.NORTH);

        // --- Main content area ---
        editorPreviewSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, editorPanel, previewPanel);
        editorPreviewSplit.setDividerLocation(600);
        editorPreviewSplit.setResizeWeight(0.5);

        aiPreferences = AIChatPreferences.load();
        aiChatPanel = AIChatPanel.builder()
            .editor(new DocumentEditor() {
                @Override public String getText() { return editorPane.getText(); }
                // The open file; the AI chat's working folder follows its folder
                @Override public String getFilepath() { return currentFile != null ? currentFile.getAbsolutePath() : null; }
                private boolean truncationWarningShown = false;
                @Override public String getContextText() {
                    String fullText = editorPane.getText();
                    if (fullText.length() <= 20_000) {
                        truncationWarningShown = false;
                        return fullText;
                    }
                    // For large documents, return 10K chars before and after the visible area
                    int caretPos = editorPane.getCaretPosition();
                    int start = Math.max(0, caretPos - 10_000);
                    int end = Math.min(fullText.length(), caretPos + 10_000);
                    if (!truncationWarningShown) {
                        truncationWarningShown = true;
                        JOptionPane.showMessageDialog(frame,
                                Messages.get("msg.documentTruncated"),
                                Messages.get("msg.documentTruncatedTitle"), JOptionPane.INFORMATION_MESSAGE);
                    }
                    StringBuilder sb = new StringBuilder();
                    if (start > 0) {
                        // Count lines and characters omitted from the beginning
                        String omittedPrefix = fullText.substring(0, start);
                        long omittedLines = omittedPrefix.chars().filter(c -> c == '\n').count();
                        sb.append("[... ").append(omittedLines).append(" lines, ")
                          .append(start).append(" characters omitted from beginning ...]\n");
                    }
                    sb.append(fullText, start, end);
                    if (end < fullText.length()) {
                        String omittedSuffix = fullText.substring(end);
                        long omittedLines = omittedSuffix.chars().filter(c -> c == '\n').count();
                        sb.append("\n[... ").append(omittedLines).append(" lines, ")
                          .append(fullText.length() - end).append(" characters omitted from end ...]");
                    }
                    return sb.toString();
                }
                @Override public void setText(String text) {
                    editorPane.setText(text);
                    editorPane.setCaretPosition(0);
                }
            })
            .preferences(aiPreferences)
            .onPromptNag(() -> {
                if (!LicenseDialog.isLicensed(preferences)) SplashScreen.show();
            })
            .build();
        mainSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, editorPreviewSplit, aiChatPanel);
        mainSplit.setResizeWeight(1.0);
        mainSplit.setDividerLocation(frame.getWidth() - 400);

        // Outline sidebar to the left of everything else; hidden until the toggle is pressed
        outlinePanel = new OutlinePanel(new OutlinePanel.Listener() {
            @Override public void goTo(int line, boolean focusEditor) { outlineGoTo(line, focusEditor); }
            @Override public boolean move(int srcLine, int parentLine, int childIndex) {
                return outlineMove(srcLine, parentLine, childIndex);
            }
        });
        outlineSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, outlinePanel, mainSplit);
        outlineSplit.setResizeWeight(0.0);
        outlineSplit.setLeftComponent(null);
        outlineSplit.setDividerSize(0);
        outlineTimer = new javax.swing.Timer(250, e -> {
            outlinePanel.setText(editorPane.getText());
            updateOutlineCaret();
        });
        outlineTimer.setRepeats(false);
        outlineCaretTimer = new javax.swing.Timer(120, e -> updateOutlineCaret());
        outlineCaretTimer.setRepeats(false);
        editorPane.addCaretListener(e -> {
            if (outlineVisible) outlineCaretTimer.restart();
        });

        frame.add(outlineSplit, BorderLayout.CENTER);
    }

    // --- Outline sidebar ---

    private void setOutlineVisible(boolean visible) {
        outlineVisible = visible;
        if (visible) {
            outlineSplit.setLeftComponent(outlinePanel);
            outlineSplit.setDividerSize(UIManager.getInt("SplitPane.dividerSize"));
            outlineSplit.setDividerLocation(lastOutlineDivider > 0 ? lastOutlineDivider : 220);
            outlinePanel.setText(editorPane.getText());
            updateOutlineCaret();
        } else {
            if (outlineSplit.getLeftComponent() != null && outlineSplit.getDividerLocation() > 0) {
                lastOutlineDivider = outlineSplit.getDividerLocation();
            }
            outlineSplit.setLeftComponent(null);
            outlineSplit.setDividerSize(0);
        }
        outlineSplit.revalidate();
        outlineSplit.repaint();
        outlineToggle.setSelected(visible);
        outlineToggle.setBackground(visible ? preferences.getButtonHighlightColorObj() : null);
        outlineToggle.setContentAreaFilled(visible);
        outlineToggle.setOpaque(visible);
    }

    /** Selects, in the outline, the heading that contains the caret. */
    private void updateOutlineCaret() {
        if (!outlineVisible) return;
        try {
            outlinePanel.selectHeadingAt(editorPane.getLineOfOffset(editorPane.getCaretPosition()));
        } catch (javax.swing.text.BadLocationException ex) {
            // ignore
        }
    }

    private void outlineGoTo(int line, boolean focusEditor) {
        try {
            int target = Math.max(0, Math.min(line, editorPane.getLineCount() - 1));
            editorPane.setCaretPosition(editorPane.getLineStartOffset(target));
            scrollEditorToCaret();
            if (focusEditor) editorPane.requestFocusInWindow();
        } catch (javax.swing.text.BadLocationException ex) {
            // ignore
        }
    }

    /** A heading was dragged in the outline: moves its section in the document. */
    private boolean outlineMove(int srcLine, int parentLine, int childIndex) {
        String text = editorPane.getText();
        if (!text.equals(outlinePanel.snapshot())) {
            outlineTimer.restart(); // the outline is behind the editor; refresh and let the user retry
            return false;
        }
        OutlineSections.Move moved = OutlineSections.move(text, srcLine, parentLine, childIndex);
        if (moved == null) return false;
        OutlineSections.replaceText(editorPane, undoManager, text, moved.text());
        outlineGoTo(moved.headingLine(), false);
        outlineTimer.restart();
        return true;
    }

    private void toggleDarkMode() {
        boolean dark = darkModeToggle.isSelected();
        preferences.setDarkMode(dark);
        preferences.save();

        // Switch FlatLaf theme
        try {
            if (dark) {
                UIManager.setLookAndFeel(new com.formdev.flatlaf.FlatDarkLaf());
            } else {
                UIManager.setLookAndFeel(new com.formdev.flatlaf.FlatLightLaf());
            }
            // Update all open windows and their dialogs
            for (EditorWindow w : openInstances) {
                SwingUtilities.updateComponentTreeUI(w.frame);
                if (w.findDialog != null) SwingUtilities.updateComponentTreeUI(w.findDialog);
                if (w.replaceDialog != null) SwingUtilities.updateComponentTreeUI(w.replaceDialog);
                w.frame.repaint();
            }
        } catch (Exception e) {
            // Fall back to manual theme
        }

        applyTheme(dark ? Theme.DARK : Theme.LIGHT);
    }

    private void applyTheme(Theme theme) {
        // Editor — apply RSyntaxTextArea theme
        try {
            String themePath = "dark".equals(theme.rsyntaxTheme)
                ? "/org/fife/ui/rsyntaxtextarea/themes/dark.xml"
                : "/org/fife/ui/rsyntaxtextarea/themes/default.xml";
            var is = getClass().getResourceAsStream(themePath);
            if (is != null) {
                org.fife.ui.rsyntaxtextarea.Theme rstaTheme =
                    org.fife.ui.rsyntaxtextarea.Theme.load(is);
                rstaTheme.apply(editorPane);
            }
        } catch (Exception e) {
            // Fall back to manual colors
        }
        // Re-apply user's font preferences (RSTA theme overrides font)
        editorPanel.applyPreferences(preferences);
        // Override editor background to match theme
        editorPane.setBackground(theme.editorBackground);

        // Line numbers
        var scrollPane = editorPanel.getScrollPane();
        scrollPane.getGutter().setBackground(theme.lineNumberBackground);
        scrollPane.getGutter().setLineNumberColor(theme.lineNumberForeground);

        // Dark mode toggle icon needs repaint
        darkModeToggle.repaint();

        // Preview panel — force full reload to apply CSS
        previewPanel.forceFullReload();
        updatePreview();

        // AI chat panel
        if (aiChatPanel != null) {
            aiChatPanel.setDarkMode(preferences.isDarkMode());
        }
    }

    private void togglePreview() {
        previewVisible = previewToggle.isSelected();
        if (previewVisible) {
            editorPreviewSplit.setRightComponent(previewPanel);
            editorPreviewSplit.setDividerSize(UIManager.getInt("SplitPane.dividerSize"));
            if (lastPreviewDivider > 0) {
                editorPreviewSplit.setDividerLocation(lastPreviewDivider);
            } else {
                editorPreviewSplit.setDividerLocation(editorPreviewSplit.getWidth() / 2);
            }
        } else {
            lastPreviewDivider = editorPreviewSplit.getDividerLocation();
            editorPreviewSplit.setRightComponent(null);
            editorPreviewSplit.setDividerSize(0);
        }
        editorPreviewSplit.revalidate();
        editorPreviewSplit.repaint();
        previewToggle.setBackground(previewVisible ? preferences.getButtonHighlightColorObj() : null);
        previewToggle.setContentAreaFilled(previewVisible);
        previewToggle.setOpaque(previewVisible);
    }

    private void toggleAI() {
        aiVisible = aiToggle.isSelected();
        if (aiVisible) {
            mainSplit.setRightComponent(aiChatPanel);
            mainSplit.setDividerSize(UIManager.getInt("SplitPane.dividerSize"));
            if (lastAiDivider > 0) {
                mainSplit.setDividerLocation(lastAiDivider);
            } else {
                mainSplit.setDividerLocation(mainSplit.getWidth() - 380);
            }
        } else {
            lastAiDivider = mainSplit.getDividerLocation();
            mainSplit.setRightComponent(null);
            mainSplit.setDividerSize(0);
        }
        mainSplit.revalidate();
        mainSplit.repaint();
        aiToggle.setBackground(aiVisible ? preferences.getButtonHighlightColorObj() : null);
        aiToggle.setContentAreaFilled(aiVisible);
        aiToggle.setOpaque(aiVisible);
    }

    private void saveWindowState() {
        preferences.setWindowWidth(frame.getWidth());
        preferences.setWindowHeight(frame.getHeight());
        if (previewVisible) {
            preferences.setEditorPreviewDivider(editorPreviewSplit.getDividerLocation());
        } else if (lastPreviewDivider > 0) {
            preferences.setEditorPreviewDivider(lastPreviewDivider);
        }
        if (aiVisible) {
            preferences.setMainDivider(mainSplit.getDividerLocation());
        } else if (lastAiDivider > 0) {
            preferences.setMainDivider(lastAiDivider);
        }
        preferences.setPreviewVisible(previewVisible);
        preferences.setAiVisible(aiVisible);
        // Divider positions are measured inside the content pane, so add back the sidebar's width
        if (outlineVisible) {
            int shift = outlineSplit.getDividerLocation() + outlineSplit.getDividerSize();
            preferences.setMainDivider(preferences.getMainDivider() + shift);
            preferences.setOutlineDivider(outlineSplit.getDividerLocation());
        } else if (lastOutlineDivider > 0) {
            preferences.setOutlineDivider(lastOutlineDivider);
        }
        preferences.setOutlineVisible(outlineVisible);
        preferences.save();
    }

    private void restoreWindowState() {
        // Restore divider positions after the frame is visible and laid out
        SwingUtilities.invokeLater(() -> {
            editorPreviewSplit.setDividerLocation(preferences.getEditorPreviewDivider());
            lastOutlineDivider = preferences.getOutlineDivider();
            int outlineShift = 0;
            if (preferences.isOutlineVisible()) {
                setOutlineVisible(true);
                outlineShift = lastOutlineDivider + outlineSplit.getDividerSize();
            }
            mainSplit.setDividerLocation(Math.max(100, preferences.getMainDivider() - outlineShift));

            // Restore pane visibility
            if (!preferences.isPreviewVisible()) {
                previewToggle.setSelected(false);
                previewToggle.setBackground(null);
                previewToggle.setContentAreaFilled(false);
                previewToggle.setOpaque(false);
                previewVisible = false;
                lastPreviewDivider = preferences.getEditorPreviewDivider();
                editorPreviewSplit.setRightComponent(null);
                editorPreviewSplit.setDividerSize(0);
            }
            if (!preferences.isAiVisible()) {
                aiToggle.setSelected(false);
                aiToggle.setBackground(null);
                aiToggle.setContentAreaFilled(false);
                aiToggle.setOpaque(false);
                aiVisible = false;
                lastAiDivider = preferences.getMainDivider();
                mainSplit.setRightComponent(null);
                mainSplit.setDividerSize(0);
            }
        });
    }

    private void scheduleOutlineUpdate() {
        if (outlineVisible && outlineTimer != null) outlineTimer.restart();
    }

    private void wireListeners() {
        editorPane.getDocument().addUndoableEditListener(undoManager);
        // Pasting an image (a screenshot) saves it next to the document and inserts a link
        editorPanel.setPasteInterceptor(() -> pasteImageFromClipboard() || pasteRichTextFromClipboard());
        // Return in a list item starts the next item; Return on an empty item ends the list
        ListContinuation.install(editorPane, undoManager);
        // <<Title>> becomes a Wikipedia link as soon as the closing >> is typed
        WikiLinkExpander.install(editorPane, undoManager);
        editorPane.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) { updatePreview(); markDirty(); updateStats(); scheduleOutlineUpdate(); }
            @Override
            public void removeUpdate(DocumentEvent e) { updatePreview(); markDirty(); updateStats(); scheduleOutlineUpdate(); }
            @Override
            public void changedUpdate(DocumentEvent e) { updatePreview(); markDirty(); updateStats(); scheduleOutlineUpdate(); }
        });

        // Synchronized scrolling: editor scroll drives preview scroll
        JScrollBar editorVScroll = editorPanel.getScrollPane().getVerticalScrollBar();
        editorVScroll.addAdjustmentListener(e -> {
            if (!syncScrollEnabled || !previewVisible || syncScrolling) return;
            if (editorVScroll.getMaximum() <= editorVScroll.getVisibleAmount()) return;
            double ratio = (double) e.getValue() / (editorVScroll.getMaximum() - editorVScroll.getVisibleAmount());
            syncScrolling = true;
            previewPanel.scrollToRatio(ratio);
            SwingUtilities.invokeLater(() -> syncScrolling = false);
        });

        // Provide the editor's scroll ratio to the preview panel so it can restore
        // position after content reloads during synchronized scrolling
        previewPanel.setScrollRatioSupplier(() -> {
            if (!syncScrollEnabled) return -1;
            int max = editorVScroll.getMaximum() - editorVScroll.getVisibleAmount();
            if (max <= 0) return 0;
            return (double) editorVScroll.getValue() / max;
        });

        // Synchronized scrolling: preview scroll drives editor scroll
        previewPanel.setScrollListener(ratio -> {
            // Always track the preview's position so "Go Back" can return here
            // even when synchronized scrolling is disabled.
            lastPreviewScrollRatio = ratio;
            if (!syncScrollEnabled || syncScrolling) return;
            syncScrolling = true;
            int max = editorVScroll.getMaximum() - editorVScroll.getVisibleAmount();
            if (max > 0) {
                editorVScroll.setValue((int) (max * ratio));
            }
            SwingUtilities.invokeLater(() -> syncScrolling = false);
        });

        // "Find in Source" callback from preview right-click
        previewPanel.setFindInSourceCallback(text -> findInSource(text));

        // Internal anchor link navigation callback from preview
        previewPanel.setAnchorNavigationCallback(anchor -> navigateToAnchor(anchor));

        // GitHub-style relative .md file link navigation callback from preview
        previewPanel.setMdLinkNavigationCallback(href -> openMarkdownLink(href));

        // Editor right-click context menu
        JPopupMenu editorContextMenu = new JPopupMenu();
        JMenuItem ctxCut = new JMenuItem(Messages.get("context.cut"));
        ctxCut.addActionListener(e -> editorPane.cut());
        JMenuItem ctxCopy = new JMenuItem(Messages.get("context.copy"));
        ctxCopy.addActionListener(e -> editorPane.copy());
        JMenuItem ctxCopyAsHtml = new JMenuItem(Messages.get("context.copyAsHtml"));
        ctxCopyAsHtml.addActionListener(e -> copySelectionAsHtml());
        JMenuItem ctxCopyTextOnly = new JMenuItem(Messages.get("context.copyTextOnly"));
        ctxCopyTextOnly.addActionListener(e -> copySelectionTextOnly());
        JMenuItem ctxPaste = new JMenuItem(Messages.get("context.paste"));
        ctxPaste.addActionListener(e -> editorPane.paste());
        JMenuItem ctxPastePlain = new JMenuItem(Messages.get("context.pastePlain"));
        ctxPastePlain.addActionListener(e -> editorPanel.pastePlain());
        JMenuItem ctxFindInPreview = new JMenuItem(Messages.get("context.findInPreview"));
        ctxFindInPreview.addActionListener(e -> findInPreview());
        editorContextMenu.add(ctxCut);
        editorContextMenu.add(ctxCopy);
        editorContextMenu.add(ctxCopyAsHtml);
        editorContextMenu.add(ctxCopyTextOnly);
        editorContextMenu.add(ctxPaste);
        editorContextMenu.add(ctxPastePlain);
        editorContextMenu.addSeparator();
        editorContextMenu.add(ctxFindInPreview);
        editorPane.setPopupMenu(editorContextMenu);

        // Spell checking — initialize controller and enable by default
        // User dictionary and downloaded language packs; moves a legacy ~/.purpleplatypus/ here.
        Path spellCheckConfigDir = com.glowingcat.aichat.ConfigPaths.dir("purpleplatypus", ".purpleplatypus");
        spellCheckController = new SpellCheckController(editorPane, spellCheckConfigDir, preferences.getSpellCheckLanguage());
        spellCheckController.setStyleChecksEnabled(preferences.isStyleChecks());
        spellCheckController.setOnLanguageReady(() -> {
            String langName = LanguageDownloader.getDisplayName(spellCheckController.getLanguage());
            JOptionPane.showMessageDialog(frame,
                    Messages.get("msg.spellCheckReady", langName),
                    Messages.get("msg.spellCheckReadyTitle"), JOptionPane.INFORMATION_MESSAGE);
        });
        spellCheckController.setEnabled(true);

        // Emoji shortcode validation — underline unknown :shortcodes: in orange and offer
        // similar valid ones on right-click. Enabled by default, like spell checking.
        emojiShortcodeChecker = new EmojiShortcodeChecker(editorPane);
        emojiShortcodeChecker.setEnabled(true);
        // The app-wide GitHub emoji refresh (started in Main) populates the shared shortcode
        // map asynchronously. Re-scan once a few seconds after the window opens so any
        // GitHub-only shortcodes learned by then lose their "unknown" underline. One-shot,
        // on the EDT, no extra network call.
        Timer emojiRescan = new Timer(4000, ev -> {
            if (emojiShortcodeChecker != null && emojiShortcodeChecker.isEnabled()) {
                emojiShortcodeChecker.setEnabled(false);
                emojiShortcodeChecker.setEnabled(true);
            }
        });
        emojiRescan.setRepeats(false);
        emojiRescan.start();

        // Drag-and-drop: insert markdown image link when an image file is dropped onto the editor
        new DropTarget(editorPane, DnDConstants.ACTION_COPY, new DropTargetAdapter() {
            @Override
            public void dragEnter(DropTargetDragEvent dtde) {
                if (dtde.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                    dtde.acceptDrag(DnDConstants.ACTION_COPY);
                } else {
                    dtde.rejectDrag();
                }
            }

            @Override
            public void dragOver(DropTargetDragEvent dtde) {
                if (dtde.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                    dtde.acceptDrag(DnDConstants.ACTION_COPY);
                    // Move caret to follow the pointer for precise placement
                    Point pt = dtde.getLocation();
                    int offset = editorPane.viewToModel2D(pt);
                    if (offset >= 0) {
                        editorPane.setCaretPosition(offset);
                    }
                } else {
                    dtde.rejectDrag();
                }
            }

            @Override
            @SuppressWarnings("unchecked")
            public void drop(DropTargetDropEvent dtde) {
                if (!dtde.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                    dtde.rejectDrop();
                    return;
                }
                dtde.acceptDrop(DnDConstants.ACTION_COPY);
                try {
                    List<File> files = (List<File>) dtde.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                    StringBuilder markdown = new StringBuilder();
                    for (File file : files) {
                        String name = file.getName().toLowerCase();
                        if (name.endsWith(".gif") || name.endsWith(".jpg")
                                || name.endsWith(".jpeg") || name.endsWith(".png")
                                || name.endsWith(".svg") || name.endsWith(".bmp")
                                || name.endsWith(".webp")) {
                            String imgPath = computeImageRelativePath(file);
                            String altText = file.getName().replaceFirst("\\.[^.]+$", "");
                            markdown.append("![").append(altText).append("](").append(imgPath).append(")\n");
                        } else if (file.isFile()) {
                            // Any other file (txt, md, html, cpp, hpp, ...): insert a relative hyperlink
                            String linkPath = computeImageRelativePath(file)
                                    .replace(" ", "%20").replace("(", "%28").replace(")", "%29");
                            String label = file.getName().replace("[", "\\[").replace("]", "\\]");
                            markdown.append("[").append(label).append("](").append(linkPath).append(")\n");
                        }
                    }
                    if (markdown.length() > 0) {
                        // Position caret at drop location
                        Point dropPoint = dtde.getLocation();
                        int offset = editorPane.viewToModel2D(dropPoint);
                        if (offset >= 0) {
                            editorPane.setCaretPosition(offset);
                        }
                        editorPane.replaceSelection(markdown.toString());
                    }
                    dtde.dropComplete(true);
                    if (markdown.length() > 0) {
                        SwingUtilities.invokeLater(() -> activateAfterDrop());
                    }
                } catch (UnsupportedFlavorException | IOException ex) {
                    dtde.dropComplete(false);
                }
            }
        }, true);
    }

    /** Edit > Paste as Plain Text: in the editor, skips the HTML-to-Markdown and image conversions. */
    private void pastePlainText() {
        javax.swing.text.JTextComponent target = focusedTextComponent();
        if (target == editorPane) {
            editorPanel.pastePlain();
        } else {
            target.paste();
        }
    }

    /**
     * Paste handler: if the clipboard holds formatted text (HTML from a web page, Word, or
     * Google Docs), pastes it converted to Markdown. Returns false to let a normal paste happen.
     */
    private boolean pasteRichTextFromClipboard() {
        String markdown;
        try {
            markdown = RichPaste.convert(Toolkit.getDefaultToolkit().getSystemClipboard().getContents(null));
        } catch (IllegalStateException ex) {
            return false; // clipboard busy; fall back to the normal paste
        }
        if (markdown == null) return false;
        editorPane.replaceSelection(markdown);
        return true;
    }

    /**
     * Paste handler: if the clipboard holds just an image (a screenshot), saves it as a PNG in
     * {@code images/} next to the document and inserts {@code ![](images/paste-<date>.png)} with
     * the caret between the brackets. Returns false to let a normal paste happen.
     */
    private boolean pasteImageFromClipboard() {
        java.awt.datatransfer.Transferable clip;
        try {
            clip = Toolkit.getDefaultToolkit().getSystemClipboard().getContents(null);
        } catch (IllegalStateException ex) {
            return false; // clipboard busy; fall back to the normal paste
        }
        if (!ImagePaste.isImageOnly(clip)) return false;

        if (currentFile == null || currentFile.getParentFile() == null) {
            JOptionPane.showMessageDialog(frame, Messages.get("msg.pasteImage.saveFirst"),
                    Messages.get("msg.pasteImage.title"), JOptionPane.INFORMATION_MESSAGE);
            return true;
        }
        final File docDir = currentFile.getParentFile();
        final javax.swing.text.Position insertAt;
        try {
            insertAt = editorPane.getDocument().createPosition(editorPane.getSelectionStart());
        } catch (javax.swing.text.BadLocationException ex) {
            return false;
        }
        final int selStart = editorPane.getSelectionStart(), selEnd = editorPane.getSelectionEnd();
        final Image image;
        try {
            image = (Image) clip.getTransferData(DataFlavor.imageFlavor);
        } catch (UnsupportedFlavorException | IOException ex) {
            return false;
        }

        // Encoding a large screenshot can take a moment; keep the editor responsive
        new SwingWorker<File, Void>() {
            @Override
            protected File doInBackground() throws Exception {
                return ImagePaste.save(image, docDir, java.time.LocalDate.now());
            }

            @Override
            protected void done() {
                try {
                    File saved = get();
                    String md = ImagePaste.markdownFor(saved);
                    javax.swing.text.Document doc = editorPane.getDocument();
                    int at = Math.min(insertAt.getOffset(), doc.getLength());
                    // Replace the selection that was there when pasting, like a normal paste
                    if (selEnd > selStart && at == selStart && selEnd <= doc.getLength()) {
                        editorPane.replaceRange(md, selStart, selEnd);
                    } else {
                        doc.insertString(at, md, null);
                    }
                    editorPane.setCaretPosition(at + ImagePaste.ALT_TEXT_OFFSET);
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    JOptionPane.showMessageDialog(frame,
                            Messages.get("msg.pasteImage.failed", cause.getMessage()),
                            Messages.get("msg.pasteImage.title"), JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
        return true;
    }

    /**
     * Computes the relative path from the current document's directory to the given image file.
     * Falls back to the absolute path if no document has been saved yet or paths are on different roots.
     */
    private String computeImageRelativePath(File imageFile) {
        if (currentFile != null && currentFile.getParentFile() != null) {
            Path docDir = currentFile.getParentFile().toPath();
            Path imgPath = imageFile.toPath();
            try {
                return docDir.relativize(imgPath).toString().replace('\\', '/');
            } catch (IllegalArgumentException e) {
                // Different roots (e.g., different drives on Windows)
                return imageFile.getAbsolutePath().replace('\\', '/');
            }
        }
        return imageFile.getAbsolutePath().replace('\\', '/');
    }

    private void updatePreview() {
        if (previewDebounceTimer != null) {
            previewDebounceTimer.restart();
        } else {
            previewDebounceTimer = new javax.swing.Timer(PREVIEW_DEBOUNCE_MS, e -> {
                previewPanel.updatePreview(editorPane.getText(), currentFile, preferences);
            });
            previewDebounceTimer.setRepeats(false);
            previewDebounceTimer.start();
        }
    }

    // --- File operations ---

    private void rebuildRecentsMenu() {
        recentsMenu.removeAll();
        java.util.List<String> recentFiles = preferences.getRecentFiles();
        if (recentFiles.isEmpty()) {
            JMenuItem emptyItem = new JMenuItem(Messages.get("menu.file.recents.none"));
            emptyItem.setEnabled(false);
            recentsMenu.add(emptyItem);
        } else {
            for (String path : recentFiles) {
                File file = new File(path);
                JMenuItem item = new JMenuItem(file.getName());
                item.setToolTipText(path);
                item.addActionListener(e -> openRecentFile(file));
                recentsMenu.add(item);
            }
            recentsMenu.addSeparator();
            JMenuItem clearItem = new JMenuItem(Messages.get("menu.file.recents.clearAll"));
            clearItem.addActionListener(e -> {
                preferences.clearRecentFiles();
                preferences.save();
                rebuildRecentsMenuAllWindows();
            });
            recentsMenu.add(clearItem);
        }
    }

    private void addToRecents(File file) {
        if (file == null) return;
        preferences.addRecentFile(file.getAbsolutePath());
        preferences.save();
        rebuildRecentsMenuAllWindows();
    }

    private static void rebuildRecentsMenuAllWindows() {
        for (EditorWindow w : openInstances) {
            w.rebuildRecentsMenu();
        }
    }

    private void openRecentFile(File file) {
        if (!file.exists()) {
            JOptionPane.showMessageDialog(frame,
                Messages.get("msg.error.fileNotFound"),
                Messages.get("msg.error.fileNotFoundTitle"), JOptionPane.WARNING_MESSAGE);
            // Remove from recents
            java.util.List<String> recents = new java.util.ArrayList<>(preferences.getRecentFiles());
            recents.remove(file.getAbsolutePath());
            preferences.clearRecentFiles();
            for (int i = recents.size() - 1; i >= 0; i--) {
                preferences.addRecentFile(recents.get(i));
            }
            preferences.save();
            rebuildRecentsMenuAllWindows();
            return;
        }
        // Check if file is already open in another window — bring it to front
        for (EditorWindow w : openInstances) {
            if (w.currentFile != null && w.currentFile.getAbsolutePath().equals(file.getAbsolutePath())) {
                activateWindow(w);
                return;
            }
        }
        try {
            String content = java.nio.file.Files.readString(file.toPath(), java.nio.charset.StandardCharsets.UTF_8);
            openFileInTarget(file, content);
        } catch (Exception ex) {
            JOptionPane.showMessageDialog(frame,
                Messages.get("msg.error.readFile", ex.getMessage()),
                Messages.get("msg.error"), JOptionPane.ERROR_MESSAGE);
        }
    }

    private void newFile() {
        SwingUtilities.invokeLater(EditorWindow::new);
    }

    private void openFile() {
        long now = System.currentTimeMillis();
        if (now - lastOpenTime < 1000) return;
        lastOpenTime = now;

        FileDialog dialog = new FileDialog(frame, Messages.get("menu.file.open"), FileDialog.LOAD);
        dialog.setMultipleMode(true);
        dialog.setFilenameFilter((dir, name) -> {
            String lower = name.toLowerCase();
            return lower.endsWith(".md") || lower.endsWith(".markdown")
                    || lower.endsWith(".txt") || lower.endsWith(".textbundle")
                    || lower.endsWith(".textpack");
        });
        dialog.setVisible(true);
        File[] files = dialog.getFiles();
        if (files != null && files.length > 0) {
            boolean first = true;
            for (File file : files) {
                // Handle .textbundle directories
                if (file.isDirectory() && file.getName().toLowerCase().endsWith(".textbundle")) {
                    File textMd = new File(file, "text.md");
                    if (!textMd.exists()) textMd = new File(file, "text.markdown");
                    if (textMd.exists()) {
                        try {
                            String content = new String(Files.readAllBytes(textMd.toPath()), StandardCharsets.UTF_8);
                            if (first) {
                                openFileInTarget(textMd, content);
                                first = false;
                            } else {
                                EditorWindow newWindow = new EditorWindow();
                                newWindow.loadFileContent(textMd, content);
                            }
                        } catch (IOException ex) {
                            JOptionPane.showMessageDialog(frame, Messages.get("msg.error.readTextBundle", ex.getMessage()),
                                    Messages.get("msg.error"), JOptionPane.ERROR_MESSAGE);
                        }
                    }
                } else if (file.isFile() && file.getName().toLowerCase().endsWith(".textpack")) {
                    // Handle .textpack (zipped TextBundle)
                    try {
                        java.nio.file.Path tempDir = Files.createTempDirectory("textpack_");
                        unzipTextPack(file.toPath(), tempDir);
                        File textMd = tempDir.resolve("text.md").toFile();
                        if (!textMd.exists()) textMd = tempDir.resolve("text.markdown").toFile();
                        if (textMd.exists()) {
                            String content = new String(Files.readAllBytes(textMd.toPath()), StandardCharsets.UTF_8);
                            if (first) {
                                openFileInTarget(textMd, content);
                                textPackSource = true;
                                saveItem.setEnabled(false);
                                first = false;
                            } else {
                                EditorWindow newWindow = new EditorWindow();
                                newWindow.loadFileContent(textMd, content);
                                newWindow.textPackSource = true;
                                newWindow.saveItem.setEnabled(false);
                            }
                        } else {
                            JOptionPane.showMessageDialog(frame, Messages.get("msg.error.textPackNoFile"),
                                    Messages.get("msg.error"), JOptionPane.ERROR_MESSAGE);
                        }
                    } catch (IOException ex) {
                        JOptionPane.showMessageDialog(frame, Messages.get("msg.error.readTextPack", ex.getMessage()),
                                Messages.get("msg.error"), JOptionPane.ERROR_MESSAGE);
                    }
                } else if (file.isFile()) {
                    // Warn if file is larger than 2MB
                    if (file.length() > 2_000_000) {
                        int choice = JOptionPane.showOptionDialog(frame,
                                Messages.get("msg.largeFile", file.length() / 1_000_000),
                                Messages.get("msg.largeFileTitle"), JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE,
                                null, new String[]{Messages.get("menu.file.open"), Messages.get("msg.cancel")}, Messages.get("msg.cancel"));
                        if (choice != 0) continue;
                    }
                    try {
                        String content = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
                        if (first) {
                            openFileInTarget(file, content);
                            first = false;
                        } else {
                            EditorWindow newWindow = new EditorWindow();
                            newWindow.loadFileContent(file, content);
                        }
                    } catch (IOException ex) {
                        JOptionPane.showMessageDialog(frame, Messages.get("msg.error.readFile", ex.getMessage()),
                                Messages.get("msg.error"), JOptionPane.ERROR_MESSAGE);
                    }
                }
            }
        }
        lastOpenTime = System.currentTimeMillis();
    }

    /**
     * Opens the file in this window if it has no document, otherwise in a new window.
     */
    private void openFileInTarget(File file, String content) {
        if (currentFile == null && !dirty) {
            loadFileContent(file, content);
        } else {
            EditorWindow newWindow = new EditorWindow();
            newWindow.loadFileContent(file, content);
        }
    }

    public void loadFileContent(File file, String content) {
        currentFile = file;
        windowsLineEndings = content.contains("\r\n");
        // Normalize to Unix line endings for the editor; restore on save if needed
        content = content.replace("\r\n", "\n").replace("\r", "\n");
        lastModifiedOnDisk = file.lastModified();
        // Disable syntax highlighting for large files to improve performance
        if (file.length() > LARGE_FILE_THRESHOLD) {
            editorPane.setSyntaxEditingStyle(org.fife.ui.rsyntaxtextarea.SyntaxConstants.SYNTAX_STYLE_NONE);
            JOptionPane.showMessageDialog(frame,
                    Messages.get("msg.syntaxDisabled"),
                    Messages.get("msg.syntaxDisabledTitle"), JOptionPane.INFORMATION_MESSAGE);
        } else {
            editorPane.setSyntaxEditingStyle(org.fife.ui.rsyntaxtextarea.SyntaxConstants.SYNTAX_STYLE_MARKDOWN);
        }
        previewPanel.forceFullReload();
        editorPane.setText(content);
        editorPane.setCaretPosition(0);
        undoManager.discardAllEdits();
        dirty = false;
        discardRecovery();
        updateTitle();
        updateLineEndingsMenuItem();
        updateStats();
        addToRecents(file);
    }

    // --- Autosave and version history ---

    /** The shared autosave folder. */
    static synchronized AutosaveStore autosaveStore() {
        if (autosaveStore == null) autosaveStore = AutosaveStore.forUser();
        return autosaveStore;
    }

    private void startAutosave() {
        autosaveTimer = new javax.swing.Timer(AUTOSAVE_INTERVAL_MS, e -> autosaveTick());
        autosaveTimer.setInitialDelay(AUTOSAVE_INTERVAL_MS);
        autosaveTimer.start();
    }

    /** Writes the recovery copy if there are unsaved changes that aren't in it yet. */
    private void autosaveTick() {
        if (!preferences.isAutosaveEnabled()) {
            if (autosavedEdit != -1) discardRecovery();
            return;
        }
        if (!dirty || editCount == autosavedEdit) return;
        final String text = editorPane.getText();
        autosavedEdit = editCount;
        AutosaveStore store = autosaveStore();
        if (text.isBlank()) {
            store.submit(() -> store.deleteRecovery(autosaveId));
            return;
        }
        AutosaveStore.RecoveryMeta meta = new AutosaveStore.RecoveryMeta();
        meta.path = currentFile != null ? currentFile.getAbsolutePath() : null;
        meta.name = currentFile != null ? currentFile.getName() : null;
        meta.savedAt = System.currentTimeMillis();
        meta.windowsLineEndings = windowsLineEndings;
        store.submit(() -> store.writeRecovery(autosaveId, meta, text));
    }

    /** The document is saved, reloaded, or deliberately discarded: its recovery copy isn't needed. */
    private void discardRecovery() {
        autosavedEdit = -1;
        AutosaveStore store = autosaveStore();
        store.submit(() -> store.deleteRecovery(autosaveId));
    }

    /** As {@link #discardRecovery()}, but finished before returning, for closing and quitting. */
    private void discardRecoveryNow() {
        autosavedEdit = -1;
        AutosaveStore store = autosaveStore();
        store.flush();
        store.deleteRecovery(autosaveId);
    }

    /** Keeps a snapshot of the saved text, first one of what was on disk if there is no history yet. */
    private void snapshotOnSave(File file, String savedText, String previousOnDisk) {
        if (!preferences.isAutosaveEnabled()) return;
        AutosaveStore store = autosaveStore();
        store.submit(() -> {
            if (previousOnDisk != null && store.hasNoSnapshots(file)) store.recordSnapshot(file, previousOnDisk);
            store.recordSnapshot(file, savedText);
        });
    }

    private void showVersionHistory() {
        if (currentFile == null) {
            JOptionPane.showMessageDialog(frame, Messages.get("history.saveFirst"),
                    Messages.get("history.title"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        AutosaveDialogs.showHistory(frame, autosaveStore(), currentFile, editorPane.getText(), this::applyHistoryVersion);
    }

    /** Puts an earlier version in the editor as one undoable change. */
    private void applyHistoryVersion(String text) {
        OutlineSections.replaceText(editorPane, undoManager, editorPane.getText(), text);
        markDirty();
    }

    /** Opens work recovered after a crash in a window, with its unsaved changes, ready to save. */
    static EditorWindow openRecovered(AutosaveStore.RecoveryMeta meta, String text) {
        EditorWindow target = null;
        for (EditorWindow instance : openInstances) {
            if (!instance.dirty && instance.currentFile == null) {
                target = instance;
                break;
            }
        }
        if (target == null) target = new EditorWindow();
        target.restoreRecovered(meta.path != null ? new File(meta.path) : null, text, meta.windowsLineEndings);
        return target;
    }

    private void restoreRecovered(File file, String text, boolean crlf) {
        currentFile = file;
        windowsLineEndings = crlf;
        if (file != null && file.isFile()) lastModifiedOnDisk = file.lastModified();
        previewPanel.forceFullReload();
        editorPane.setText(text);
        editorPane.setCaretPosition(0);
        undoManager.discardAllEdits();
        dirty = true;
        editCount++;
        updateTitle();
        updateLineEndingsMenuItem();
        updateStats();
        autosaveTick(); // write a recovery copy now, before the old one is deleted
    }

    private void saveFile() {
        if (textPackSource) {
            JOptionPane.showMessageDialog(frame,
                    Messages.get("msg.saveDisabled"),
                    Messages.get("msg.saveDisabledTitle"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (currentFile == null) saveFileAs();
        else writeFile(currentFile);
    }

    private void saveFileAs() {
        FileDialog dialog = new FileDialog(frame, Messages.get("menu.file.saveAs"), FileDialog.SAVE);
        if (currentFile != null) {
            dialog.setDirectory(currentFile.getParent());
            dialog.setFile(currentFile.getName());
        } else {
            dialog.setFile("untitled.md");
        }
        dialog.setVisible(true);
        if (dialog.getFile() != null) {
            currentFile = new File(dialog.getDirectory(), dialog.getFile());
            if (!currentFile.getName().contains(".")) {
                currentFile = new File(currentFile.getAbsolutePath() + ".md");
            }
            writeFile(currentFile);
            // Clear textpack restriction since we now have a real file
            if (textPackSource) {
                textPackSource = false;
                saveItem.setEnabled(true);
            }
            updateTitle();
        }
    }

    private void writeFile(File file) {
        try {
            String content = editorPane.getText();
            String savedText = content;
            // What is on disk now, for the version history if this is the first time it is saved here
            String previousOnDisk = null;
            if (preferences.isAutosaveEnabled() && file.isFile() && file.length() < 20_000_000L) {
                try {
                    previousOnDisk = Files.readString(file.toPath(), StandardCharsets.UTF_8)
                            .replace("\r\n", "\n").replace("\r", "\n");
                } catch (IOException | RuntimeException ex) {
                    previousOnDisk = null;
                }
            }
            if (windowsLineEndings) {
                // JTextArea normalizes to \n; convert back to \r\n for Windows format
                content = content.replace("\n", "\r\n");
            }
            Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
            lastModifiedOnDisk = file.lastModified();
            dirty = false;
            snapshotOnSave(file, savedText, previousOnDisk);
            discardRecovery();
            updateTitle();
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(frame, Messages.get("msg.error.saveFile", ex.getMessage()),
                    Messages.get("msg.error"), JOptionPane.ERROR_MESSAGE);
        }
    }

    /**
     * Converts the document's line endings between Windows (\r\n) and Unix (\n) format.
     * Toggles the internal flag and marks the document as dirty since the on-disk
     * representation will change on next save.
     */
    private void convertLineEndings() {
        windowsLineEndings = !windowsLineEndings;
        // Ensure editor text is clean (no stray \r characters)
        String text = editorPane.getText();
        if (text.contains("\r")) {
            int caretPos = editorPane.getCaretPosition();
            text = text.replace("\r\n", "\n").replace("\r", "\n");
            editorPane.setText(text);
            editorPane.setCaretPosition(Math.min(caretPos, text.length()));
        }
        dirty = true;
        updateTitle();
        updateLineEndingsMenuItem();
    }

    /**
     * Converts grid/Pandoc-style tables in the document to standard GFM pipe tables.
     * Removes +---+ row separators and converts +:===+: header separators to |:---|.
     * If the selection (or, with no selection, the document) contains a table drawn with
     * Unicode box-drawing characters, that table is converted instead.
     */
    private void cleanupPandocTables() {
        java.util.List<TableRange> boxTables = tablesInScope(BoxTableConverter::findTables);
        if (!boxTables.isEmpty()) {
            convertTables(boxTables, BoxTableConverter::convertTable);
            return;
        }
        java.util.List<TableRange> gridTables = tablesInScope(GridTableConverter::findTables);
        if (!gridTables.isEmpty()) {
            convertTables(gridTables, GridTableConverter::convertTable);
            return;
        }
        JOptionPane.showMessageDialog(frame, Messages.get("msg.noPandocTables"),
            Messages.get("msg.noPandocTablesTitle"), JOptionPane.INFORMATION_MESSAGE);
    }

    /**
     * Returns the tables found by {@code finder} that the table-conversion command applies
     * to: every table that overlaps the selection (even partly, so the whole table is
     * converted), or every table in the document when nothing is selected.
     */
    private java.util.List<TableRange> tablesInScope(
            java.util.function.Function<String[], java.util.List<TableRange>> finder) {
        String[] lines = editorPane.getText().split("\n", -1);
        java.util.List<TableRange> all = finder.apply(lines);
        int selStart = editorPane.getSelectionStart();
        int selEnd = editorPane.getSelectionEnd();
        if (all.isEmpty() || selStart == selEnd) return all;
        try {
            int firstLine = editorPane.getLineOfOffset(selStart);
            // A selection ending at the very start of a line does not include that line.
            int lastLine = editorPane.getLineOfOffset(selEnd);
            if (lastLine > firstLine && editorPane.getLineStartOffset(lastLine) == selEnd) lastLine--;
            java.util.List<TableRange> hit = new java.util.ArrayList<>();
            for (TableRange b : all) {
                if (b.endLine() >= firstLine && b.startLine() <= lastLine) hit.add(b);
            }
            return hit;
        } catch (javax.swing.text.BadLocationException ex) {
            return java.util.List.of();
        }
    }

    /** Replaces each given table with {@code converter}'s GFM output as a single undoable edit. */
    private void convertTables(java.util.List<TableRange> blocks,
            java.util.function.Function<java.util.List<String>, String> converter) {
        String[] lines = editorPane.getText().split("\n", -1);
        int caret = editorPane.getCaretPosition();
        editorPane.beginAtomicEdit();
        try {
            // Work bottom-up so earlier offsets stay valid.
            for (int i = blocks.size() - 1; i >= 0; i--) {
                TableRange b = blocks.get(i);
                int start = editorPane.getLineStartOffset(b.startLine());
                int end = editorPane.getLineStartOffset(b.endLine()) + lines[b.endLine()].length();
                String gfm = converter.apply(
                        java.util.Arrays.asList(lines).subList(b.startLine(), b.endLine() + 1));
                editorPane.replaceRange(gfm, start, end);
            }
        } catch (javax.swing.text.BadLocationException ex) {
            // Document changed underneath us — leave whatever was converted
        } finally {
            editorPane.endAtomicEdit();
        }
        editorPane.setCaretPosition(Math.min(caret, editorPane.getDocument().getLength()));
        dirty = true;
        updateTitle();
        updatePreview();
    }

    /**
     * Represents a link that failed validation, for display in the results dialog.
     */
    private static final class BrokenLink {
        final int line;
        final int offset;
        final String kind;    // localized type label
        final String text;    // visible link text
        final String target;  // raw href
        final String reason;  // localized reason
        BrokenLink(int line, int offset, String kind, String text, String target, String reason) {
            this.line = line; this.offset = offset; this.kind = kind;
            this.text = text; this.target = target; this.reason = reason;
        }
    }

    /**
     * Validates every link in the document and shows a dialog listing the ones
     * that do not resolve. Internal anchors and local files are checked
     * immediately; web URLs are checked on a background thread (with a
     * cancellable progress dialog) so the UI stays responsive.
     */
    private void validateLinks() {
        final String content = editorPane.getText();
        final java.util.List<LinkValidator.MarkdownLink> links = LinkValidator.extractLinks(content);
        if (links.isEmpty()) {
            showValidateLinksMessage(Messages.get("msg.validateLinks.none"));
            return;
        }

        final java.util.Set<String> headingSlugs = LinkValidator.collectHeadingSlugs(content);
        final File baseDir = (currentFile != null) ? currentFile.getParentFile() : null;

        // First pass: synchronous checks (anchors + local files), and collect web links.
        final java.util.List<BrokenLink> broken = new java.util.ArrayList<>();
        final java.util.List<LinkValidator.MarkdownLink> webLinks = new java.util.ArrayList<>();

        for (LinkValidator.MarkdownLink link : links) {
            switch (link.type) {
                case ANCHOR -> {
                    if (!LinkValidator.anchorResolves(link.fragment, headingSlugs)) {
                        broken.add(new BrokenLink(link.line, link.offset,
                                Messages.get("validateLinks.kind.anchor"), link.text, link.target,
                                Messages.get("validateLinks.reason.anchorMissing")));
                    }
                }
                case LOCAL_FILE -> {
                    File f = LinkValidator.resolveLocalFileWithHtmlFallback(baseDir, link.path);
                    if (f == null || !f.exists()) {
                        broken.add(new BrokenLink(link.line, link.offset,
                                Messages.get("validateLinks.kind.file"), link.text, link.target,
                                Messages.get("validateLinks.reason.fileMissing")));
                    } else if (LinkValidator.hasCaseMismatch(f)) {
                        broken.add(new BrokenLink(link.line, link.offset,
                                Messages.get("validateLinks.kind.file"), link.text, link.target,
                                Messages.get("validateLinks.reason.caseMismatch")));
                    } else if (link.fragment != null && !link.fragment.isEmpty()
                            && LinkValidator.isMarkdownFile(f.getName())) {
                        // Cross-file #ref against a Markdown target (direct .md link
                        // or an .html link resolved to a sibling .md): verify the
                        // heading exists in that file.
                        java.util.Set<String> targetSlugs = LinkValidator.headingSlugsOf(f);
                        if (!LinkValidator.anchorResolves(link.fragment, targetSlugs)) {
                            broken.add(new BrokenLink(link.line, link.offset,
                                    Messages.get("validateLinks.kind.file"), link.text, link.target,
                                    Messages.get("validateLinks.reason.anchorMissing")));
                        }
                    }
                }
                case WEB -> webLinks.add(link);
                case OTHER -> { /* schemes we don't validate */ }
            }
        }

        if (webLinks.isEmpty()) {
            showValidateLinksResults(broken, links.size());
            return;
        }

        // Second pass: validate web links off the EDT with a progress dialog.
        final JDialog progress = new JDialog(frame,
                Messages.get("validateLinks.checkingTitle"), false);
        final JProgressBar bar = new JProgressBar(0, webLinks.size());
        bar.setStringPainted(true);
        final JLabel status = new JLabel(" ");
        final JButton cancelBtn = new JButton(Messages.get("dialog.table.cancel"));
        JPanel panel = new JPanel(new BorderLayout(8, 8));
        panel.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        panel.add(status, BorderLayout.NORTH);
        panel.add(bar, BorderLayout.CENTER);
        JPanel btnRow = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        btnRow.add(cancelBtn);
        panel.add(btnRow, BorderLayout.SOUTH);
        progress.setContentPane(panel);
        progress.setSize(420, 140);
        progress.setLocationRelativeTo(frame);

        final SwingWorker<java.util.List<BrokenLink>, Integer> worker =
                new SwingWorker<>() {
            @Override
            protected java.util.List<BrokenLink> doInBackground() {
                int done = 0;
                for (LinkValidator.MarkdownLink link : webLinks) {
                    if (isCancelled()) break;
                    publish(done);
                    LinkValidator.WebStatus ws = LinkValidator.checkWebLink(link.target, 8000);
                    if (ws != LinkValidator.WebStatus.OK && !isCancelled()) {
                        String reasonKey = switch (ws) {
                            case BLOCKED_CLOUDFLARE -> "validateLinks.reason.cloudflare";
                            case BLOCKED_AKAMAI -> "validateLinks.reason.akamai";
                            default -> "validateLinks.reason.unreachable";
                        };
                        broken.add(new BrokenLink(link.line, link.offset,
                                Messages.get("validateLinks.kind.web"), link.text, link.target,
                                Messages.get(reasonKey)));
                    }
                    done++;
                    publish(done);
                }
                return broken;
            }

            @Override
            protected void process(java.util.List<Integer> chunks) {
                int latest = chunks.get(chunks.size() - 1);
                bar.setValue(latest);
                status.setText(Messages.get("validateLinks.checkingProgress", latest, webLinks.size()));
            }

            @Override
            protected void done() {
                progress.dispose();
                if (!isCancelled()) {
                    // Sort broken links by document position for stable display.
                    broken.sort(java.util.Comparator.comparingInt(b -> b.offset));
                    showValidateLinksResults(broken, links.size());
                } else {
                    restoreMainWindow();
                }
            }
        };

        cancelBtn.addActionListener(e -> worker.cancel(true));
        progress.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        progress.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosing(java.awt.event.WindowEvent e) { worker.cancel(true); }
        });
        worker.execute();
        // Non-modal on purpose: a modal dialog's nested event loop left the main
        // window unable to take focus after it closed.
        progress.setVisible(true);
    }

    /**
     * Shows a simple non-modal message for Validate Links. A modal JOptionPane
     * opened right after the (just disposed) progress dialog left the macOS
     * menu bar disabled once it was dismissed.
     */
    private void showValidateLinksMessage(String message) {
        JDialog d = new JDialog(frame, Messages.get("menu.edit.validateLinks"), false);
        JButton ok = new JButton(UIManager.getString("OptionPane.okButtonText"));
        ok.addActionListener(e -> d.dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(ok);
        JPanel main = new JPanel(new BorderLayout(8, 12));
        main.setBorder(BorderFactory.createEmptyBorder(16, 16, 10, 16));
        main.add(new JLabel(message), BorderLayout.CENTER);
        main.add(buttons, BorderLayout.SOUTH);
        d.setContentPane(main);
        d.getRootPane().setDefaultButton(ok);
        d.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosed(java.awt.event.WindowEvent e) {
                restoreMainWindow();
            }
        });
        d.pack();
        d.setLocationRelativeTo(frame);
        d.setVisible(true);
    }

    /**
     * Shows the Validate Links results dialog listing the broken links, or a
     * success message when there are none.
     *
     * @param broken     the unresolved links
     * @param totalLinks total number of links scanned
     */
    private void showValidateLinksResults(java.util.List<BrokenLink> broken, int totalLinks) {
        if (broken.isEmpty()) {
            showValidateLinksMessage(Messages.get("msg.validateLinks.allOk", totalLinks));
            return;
        }

        JDialog dialog = new JDialog(frame,
                Messages.get("validateLinks.resultsTitle", broken.size(), totalLinks), false);

        String[] columns = {
                Messages.get("validateLinks.col.line"),
                Messages.get("validateLinks.col.type"),
                Messages.get("validateLinks.col.text"),
                Messages.get("validateLinks.col.target"),
                Messages.get("validateLinks.col.problem")
        };
        Object[][] rows = new Object[broken.size()][5];
        for (int i = 0; i < broken.size(); i++) {
            BrokenLink b = broken.get(i);
            rows[i][0] = b.line;
            rows[i][1] = b.kind;
            rows[i][2] = b.text;
            rows[i][3] = b.target;
            rows[i][4] = b.reason;
        }
        javax.swing.table.DefaultTableModel model =
                new javax.swing.table.DefaultTableModel(rows, columns) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
            @Override public Class<?> getColumnClass(int c) {
                return c == 0 ? Integer.class : String.class;
            }
        };
        JTable table = new JTable(model);
        table.setAutoCreateRowSorter(true);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getColumnModel().getColumn(0).setPreferredWidth(50);
        table.getColumnModel().getColumn(1).setPreferredWidth(90);
        table.getColumnModel().getColumn(2).setPreferredWidth(160);
        table.getColumnModel().getColumn(3).setPreferredWidth(240);
        table.getColumnModel().getColumn(4).setPreferredWidth(180);

        // Double-click a row to jump to the link in the editor.
        table.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2) jumpToSelectedBrokenLink(table, broken);
            }
        });

        JButton goToBtn = new JButton(Messages.get("validateLinks.goTo"));
        goToBtn.addActionListener(e -> jumpToSelectedBrokenLink(table, broken));
        JButton closeBtn = new JButton(Messages.get("dialog.table.cancel"));
        closeBtn.addActionListener(e -> dialog.dispose());
        dialog.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosed(java.awt.event.WindowEvent e) {
                restoreMainWindow();
            }
        });

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(goToBtn);
        buttons.add(closeBtn);

        JPanel main = new JPanel(new BorderLayout(8, 8));
        main.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        main.add(new JScrollPane(table), BorderLayout.CENTER);
        main.add(buttons, BorderLayout.SOUTH);
        dialog.setContentPane(main);
        dialog.setSize(760, 360);
        dialog.setLocationRelativeTo(frame);
        // Floating, non-modal tool window: stays above the editor but never blocks it.
        dialog.setModalityType(java.awt.Dialog.ModalityType.MODELESS);
        dialog.setVisible(true);
    }

    // --- Check Strict ---

    /**
     * Markdown > Check Strict: lists the parts of the selection (or the whole document, if
     * nothing is selected) that GitHub, or the plain CommonMark spec, doesn't render the way
     * PurplePlatypus does. A selection is widened to whole lines. Clicking a problem selects
     * it in the editor.
     */
    private void checkStrict(StrictChecker.Profile profile) {
        String all = editorPane.getText();
        int from = 0, to = all.length();
        int selStart = editorPane.getSelectionStart(), selEnd = editorPane.getSelectionEnd();
        if (selEnd > selStart) {
            from = all.lastIndexOf('\n', selStart - 1) + 1;
            int effEnd = all.charAt(selEnd - 1) == '\n' ? selEnd - 1 : selEnd;
            int nl = all.indexOf('\n', effEnd);
            to = nl < 0 ? all.length() : nl;
        }
        final int base = from;
        java.util.List<StrictChecker.Issue> issues = StrictChecker.check(all.substring(from, to), profile);
        String profileName = Messages.get(profile == StrictChecker.Profile.GITHUB ? "strict.github" : "strict.markdown");
        String title = Messages.get("strict.menu") + ": " + profileName;

        if (issues.isEmpty()) {
            JOptionPane.showMessageDialog(frame, Messages.get("strict.none", profileName), title,
                    JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        Object[][] rows = new Object[issues.size()][3];
        for (int i = 0; i < issues.size(); i++) {
            StrictChecker.Issue is = issues.get(i);
            int at = base + is.offset();
            rows[i][0] = lineNumberAt(all, at);
            rows[i][1] = is.args().length == 0 ? Messages.get(is.key()) : Messages.get(is.key(), is.args());
            String excerpt = all.substring(at, Math.min(all.length(), at + is.length()));
            int nl = excerpt.indexOf('\n');
            if (nl >= 0) excerpt = excerpt.substring(0, nl) + " \u2026";
            if (excerpt.length() > 80) excerpt = excerpt.substring(0, 80) + "\u2026";
            rows[i][2] = excerpt;
        }
        String[] columns = {Messages.get("strict.col.line"), Messages.get("strict.col.problem"),
                Messages.get("strict.col.text")};
        javax.swing.table.DefaultTableModel model = new javax.swing.table.DefaultTableModel(rows, columns) {
            @Override public boolean isCellEditable(int r, int c) { return false; }
            @Override public Class<?> getColumnClass(int c) { return c == 0 ? Integer.class : String.class; }
        };
        JTable table = new JTable(model);
        table.setAutoCreateRowSorter(true);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.getColumnModel().getColumn(0).setPreferredWidth(50);
        table.getColumnModel().getColumn(1).setPreferredWidth(420);
        table.getColumnModel().getColumn(2).setPreferredWidth(260);

        Runnable jump = () -> {
            int viewRow = table.getSelectedRow();
            if (viewRow < 0) return;
            StrictChecker.Issue is = issues.get(table.convertRowIndexToModel(viewRow));
            int len = editorPane.getDocument().getLength();
            int start = Math.max(0, Math.min(base + is.offset(), len));
            int end = Math.max(start, Math.min(start + is.length(), len));
            editorPane.setCaretPosition(start);
            editorPane.moveCaretPosition(end);
            frame.toFront();
            editorPane.requestFocusInWindow();
            scrollEditorToCaret();
        };
        // A single click jumps, so the list can be stepped through with the mouse
        table.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                if (table.rowAtPoint(e.getPoint()) >= 0) jump.run();
            }
        });

        JDialog dialog = new JDialog(frame, Messages.get("strict.title", title, issues.size()), false);
        JButton goToBtn = new JButton(Messages.get("strict.goTo"));
        goToBtn.addActionListener(e -> jump.run());
        JButton closeBtn = new JButton(Messages.get("strict.close"));
        closeBtn.addActionListener(e -> dialog.dispose());
        dialog.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosed(java.awt.event.WindowEvent e) {
                restoreMainWindow();
            }
        });
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(goToBtn);
        buttons.add(closeBtn);
        JPanel main = new JPanel(new BorderLayout(8, 8));
        main.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        main.add(new JScrollPane(table), BorderLayout.CENTER);
        main.add(buttons, BorderLayout.SOUTH);
        dialog.setContentPane(main);
        dialog.setSize(800, 360);
        dialog.setLocationRelativeTo(frame);
        dialog.setModalityType(java.awt.Dialog.ModalityType.MODELESS);
        dialog.setVisible(true);
    }

    /** 1-based line number of a text offset. */
    private static int lineNumberAt(String text, int offset) {
        int line = 1;
        for (int i = 0; i < offset && i < text.length(); i++) if (text.charAt(i) == '\n') line++;
        return line;
    }

    /** Moves the editor caret to the link under the selected results row. */
    private void jumpToSelectedBrokenLink(JTable table, java.util.List<BrokenLink> broken) {
        int viewRow = table.getSelectedRow();
        if (viewRow < 0) return;
        int modelRow = table.convertRowIndexToModel(viewRow);
        if (modelRow < 0 || modelRow >= broken.size()) return;
        int offset = broken.get(modelRow).offset;
        offset = Math.max(0, Math.min(offset, editorPane.getDocument().getLength()));
        editorPane.setCaretPosition(offset);
        frame.toFront();
        editorPane.requestFocusInWindow();
        scrollEditorToCaret();
    }

    /**
     * Formats the GFM table at the current caret position by padding columns to
     * uniform width, respecting the alignment indicated by the separator row.
     */
    private void formatTable() {
        String fullText = editorPane.getText();
        int caretPos = editorPane.getCaretPosition();

        // Find the table surrounding the caret position
        String[] allLines = fullText.split("\n", -1);
        int caretLine = 0;
        int charCount = 0;
        for (int i = 0; i < allLines.length; i++) {
            charCount += allLines[i].length() + 1; // +1 for \n
            if (charCount > caretPos) {
                caretLine = i;
                break;
            }
        }

        // Check if the current line is part of a table (contains |)
        if (caretLine >= allLines.length || !allLines[caretLine].contains("|")) {
            JOptionPane.showMessageDialog(frame, Messages.get("msg.noTableFound"),
                    Messages.get("msg.noTableFoundTitle"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        // Expand to find full table (consecutive lines containing |)
        int tableStart = caretLine;
        while (tableStart > 0 && allLines[tableStart - 1].contains("|")) {
            tableStart--;
        }
        int tableEnd = caretLine;
        while (tableEnd < allLines.length - 1 && allLines[tableEnd + 1].contains("|")) {
            tableEnd++;
        }

        // Need at least 2 rows (header + separator)
        if (tableEnd - tableStart < 1) {
            JOptionPane.showMessageDialog(frame, Messages.get("msg.noValidTable"),
                    Messages.get("msg.noTableFoundTitle"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }

        // Parse table cells
        List<String[]> rows = new ArrayList<>();
        for (int i = tableStart; i <= tableEnd; i++) {
            rows.add(parseTableRow(allLines[i]));
        }

        // Determine column count (max across all rows)
        int colCount = 0;
        for (String[] row : rows) {
            colCount = Math.max(colCount, row.length);
        }
        if (colCount == 0) return;

        // Detect alignment from separator row (row index 1 if it matches ---/:::/etc.)
        int sepRowIdx = -1;
        for (int i = 0; i < rows.size(); i++) {
            if (isSeparatorRow(rows.get(i))) {
                sepRowIdx = i;
                break;
            }
        }

        // Determine alignment per column: 0=left, 1=center, 2=right
        int[] alignments = new int[colCount];
        if (sepRowIdx >= 0) {
            String[] sepCells = rows.get(sepRowIdx);
            for (int c = 0; c < colCount; c++) {
                if (c < sepCells.length) {
                    alignments[c] = parseAlignment(sepCells[c].trim());
                }
            }
        }

        // Calculate max width per column (excluding separator row)
        int[] colWidths = new int[colCount];
        for (int i = 0; i < rows.size(); i++) {
            if (i == sepRowIdx) continue;
            String[] cells = rows.get(i);
            for (int c = 0; c < cells.length; c++) {
                colWidths[c] = Math.max(colWidths[c], cells[c].trim().length());
            }
        }
        // Ensure minimum width of 3 (for separator dashes)
        for (int c = 0; c < colCount; c++) {
            colWidths[c] = Math.max(colWidths[c], 3);
        }

        // Rebuild the table with padding
        StringBuilder formatted = new StringBuilder();
        for (int i = 0; i < rows.size(); i++) {
            String[] cells = rows.get(i);
            formatted.append("|");
            for (int c = 0; c < colCount; c++) {
                String cell = c < cells.length ? cells[c].trim() : "";
                if (i == sepRowIdx) {
                    // Rebuild separator with alignment markers
                    formatted.append(" ").append(buildSeparatorCell(alignments[c], colWidths[c])).append(" |");
                } else {
                    // Pad cell according to alignment
                    formatted.append(" ").append(padCell(cell, colWidths[c], alignments[c])).append(" |");
                }
            }
            if (i < rows.size() - 1) formatted.append("\n");
        }

        // Calculate the text range to replace
        int startOffset = 0;
        for (int i = 0; i < tableStart; i++) {
            startOffset += allLines[i].length() + 1;
        }
        int endOffset = startOffset;
        for (int i = tableStart; i <= tableEnd; i++) {
            endOffset += allLines[i].length() + (i < tableEnd ? 1 : 0);
        }

        // Replace the table text
        String formattedText = formatted.toString();
        try {
            editorPane.getDocument().remove(startOffset, endOffset - startOffset);
            editorPane.getDocument().insertString(startOffset, formattedText, null);
            editorPane.setCaretPosition(Math.min(caretPos, editorPane.getDocument().getLength()));
        } catch (javax.swing.text.BadLocationException e) {
            // Fallback: just set full text
            editorPane.select(startOffset, endOffset);
            editorPane.replaceSelection(formattedText);
        }
        dirty = true;
        updateTitle();
        updatePreview();
    }

    /** Splits a table row by | delimiters, ignoring leading/trailing pipes. */
    private String[] parseTableRow(String line) {
        String trimmed = line.trim();
        if (trimmed.startsWith("|")) trimmed = trimmed.substring(1);
        if (trimmed.endsWith("|")) trimmed = trimmed.substring(0, trimmed.length() - 1);
        return trimmed.split("\\|", -1);
    }

    /** Returns true if all cells in the row match a separator pattern (dashes with optional colons). */
    private boolean isSeparatorRow(String[] cells) {
        if (cells.length == 0) return false;
        for (String cell : cells) {
            if (!cell.trim().matches(":?-{1,}:?")) return false;
        }
        return true;
    }

    /** Parses alignment from a separator cell: :--- = left, :---: = center, ---: = right. */
    private int parseAlignment(String sep) {
        boolean left = sep.startsWith(":");
        boolean right = sep.endsWith(":");
        if (left && right) return 1; // center
        if (right) return 2;         // right
        return 0;                    // left (default)
    }

    /** Pads a cell value to the given width according to alignment. */
    private String padCell(String value, int width, int alignment) {
        int padding = width - value.length();
        if (padding <= 0) return value;
        return switch (alignment) {
            case 1 -> { // center
                int left = padding / 2;
                int right = padding - left;
                yield " ".repeat(left) + value + " ".repeat(right);
            }
            case 2 -> // right
                " ".repeat(padding) + value;
            default -> // left
                value + " ".repeat(padding);
        };
    }

    /** Builds a separator cell (e.g., :---:, ---:, ---) of the given width. */
    private String buildSeparatorCell(int alignment, int width) {
        return switch (alignment) {
            case 1 -> ":" + "-".repeat(width - 2) + ":"; // center
            case 2 -> "-".repeat(width - 1) + ":";       // right
            default -> "-".repeat(width);                 // left
        };
    }

    /**
     * Shows the Zap Gremlins dialog and applies checked substitutions if the user clicks Zap.
     */
    private void zapGremlins() {
        ZapGremlinsDialog dialog = new ZapGremlinsDialog(frame, preferences);
        dialog.setVisible(true);
        if (dialog.isZapped()) {
            int selStart = editorPane.getSelectionStart();
            int selEnd = editorPane.getSelectionEnd();
            boolean hasSel = selStart != selEnd;

            String text = hasSel ? editorPane.getSelectedText() : editorPane.getText();
            int count = 0;
            for (String[] rule : preferences.getGremlins()) {
                if ("true".equals(rule[0]) && !rule[1].isEmpty()) {
                    String before = text;
                    text = text.replace(rule[1], rule[2]);
                    if (!text.equals(before)) {
                        count += countOccurrences(before, rule[1]);
                    }
                }
            }
            if (count > 0) {
                if (hasSel) {
                    editorPane.replaceSelection(text);
                } else {
                    int caretPos = editorPane.getCaretPosition();
                    editorPane.setText(text);
                    editorPane.setCaretPosition(Math.min(caretPos, text.length()));
                }
                dirty = true;
                updateTitle();
                updatePreview();
                JOptionPane.showMessageDialog(frame,
                    count + " substitution" + (count != 1 ? "s" : "") + " made.",
                    Messages.get("msg.zapGremlinsTitle"), JOptionPane.INFORMATION_MESSAGE);
            } else {
                JOptionPane.showMessageDialog(frame, Messages.get("msg.noGremlinsFound"),
                    Messages.get("msg.zapGremlinsTitle"), JOptionPane.INFORMATION_MESSAGE);
            }
        }
    }

    /**
     * Returns true if the document contains an H2 heading matching the localized TOC heading.
     */
    private boolean hasTocSection() {
        String content = editorPane.getText();
        String tocHeading = Messages.get("toc.heading");
        return java.util.regex.Pattern.compile("^## " + java.util.regex.Pattern.quote(tocHeading) + "\\s*$", java.util.regex.Pattern.MULTILINE | java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(content).find();
    }

    /**
     * Creates or updates a Table of Contents in the document.
     * Asks the user for the maximum heading level (2-6) to include.
     */
    private void createOrUpdateToc() {
        boolean updating = hasTocSection();

        // Ask user for maximum heading level
        String[] options = {"2", "3", "4", "5", "6"};
        String result = (String) JOptionPane.showInputDialog(frame,
                Messages.get("dialog.toc.prompt"),
                updating ? Messages.get("menu.edit.updateToc") : Messages.get("menu.edit.createToc"),
                JOptionPane.QUESTION_MESSAGE, null, options, "3");
        if (result == null) return; // User cancelled

        int maxLevel = Integer.parseInt(result);
        String tocHeading = Messages.get("toc.heading");
        String content = editorPane.getText();
        String lineEnding = content.contains("\r\n") ? "\r\n" : "\n";
        String[] lines = content.split("\r?\n", -1);

        // Renumber numbered headings (## 1. …, ### 1.1 …) to match their order, updating
        // links to their anchors; the TOC below is then built from the new numbers.
        HeadingNumbering.Result renumbered = HeadingNumbering.renumber(lines, tocHeading);
        if (renumbered.changed()) {
            lines = renumbered.lines();
            content = String.join(lineEnding, lines);
        }
        // Collect headings (level 2 through maxLevel), skipping the TOC section itself
        java.util.List<int[]> headings = new java.util.ArrayList<>(); // [level, lineIndex]
        java.util.List<String> headingTexts = new java.util.ArrayList<>();
        boolean inTocSection = false;
        for (int i = 0; i < lines.length; i++) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(#{1,6})\\s+(.+)").matcher(lines[i]);
            if (m.matches()) {
                int level = m.group(1).length();
                String text = m.group(2).trim();
                // Detect start/end of existing TOC section
                if (level == 2 && text.equalsIgnoreCase(tocHeading)) {
                    inTocSection = true;
                    continue;
                }
                if (inTocSection && level <= 2) {
                    inTocSection = false;
                }
                if (inTocSection) continue;
                if (level >= 2 && level <= maxLevel) {
                    headings.add(new int[]{level, i});
                    headingTexts.add(text);
                }
            } else if (inTocSection) {
                // Still in TOC section (non-heading lines like the list items)
                continue;
            }
        }

        // Build the TOC content
        StringBuilder toc = new StringBuilder();
        toc.append("## ").append(tocHeading).append(lineEnding).append(lineEnding);
        for (int i = 0; i < headings.size(); i++) {
            int level = headings.get(i)[0];
            String text = headingTexts.get(i);
            // Indentation: level 2 = no indent, level 3 = 1 indent, etc.
            int indent = level - 2;
            for (int j = 0; j < indent; j++) {
                toc.append("    ");
            }
            // Numbered H2s become an ordered list; numbered H3+ show their legal number
            toc.append(HeadingNumbering.tocItem(level, text)).append(lineEnding);
        }
        toc.append(lineEnding).append("---").append(lineEnding).append(lineEnding); // Blank line, horizontal rule, blank line after TOC

        if (updating) {
            // Find and replace the existing TOC section
            int tocStart = -1;
            int tocEnd = -1;
            boolean foundTocHeading = false;
            for (int i = 0; i < lines.length; i++) {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(#{1,6})\\s+(.+)").matcher(lines[i]);
                if (m.matches()) {
                    int level = m.group(1).length();
                    String text = m.group(2).trim();
                    if (!foundTocHeading && level == 2 && text.equalsIgnoreCase(tocHeading)) {
                        foundTocHeading = true;
                        tocStart = i;
                        continue;
                    }
                    if (foundTocHeading && level <= 2) {
                        tocEnd = i;
                        break;
                    }
                }
            }
            if (tocStart >= 0) {
                if (tocEnd < 0) tocEnd = lines.length;
                // Calculate character offsets
                int startOffset = 0;
                for (int i = 0; i < tocStart; i++) {
                    startOffset += lines[i].length() + lineEnding.length();
                }
                int endOffset = 0;
                for (int i = 0; i < tocEnd; i++) {
                    endOffset += lines[i].length() + lineEnding.length();
                }
                // Replace the TOC section
                String before = content.substring(0, startOffset);
                String after = content.substring(endOffset);
                String newContent = before + toc.toString() + after;
                editorPane.setText(newContent);
                editorPane.setCaretPosition(startOffset);
            }
        } else {
            // Insert after the first H1 heading
            int insertAfterLine = -1;
            for (int i = 0; i < lines.length; i++) {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("^#\\s+(.+)").matcher(lines[i]);
                if (m.matches()) {
                    insertAfterLine = i;
                    break;
                }
            }
            if (insertAfterLine >= 0) {
                int insertOffset = 0;
                for (int i = 0; i <= insertAfterLine; i++) {
                    insertOffset += lines[i].length() + lineEnding.length();
                }
                String before = content.substring(0, insertOffset);
                String after = content.substring(insertOffset);
                String newContent = before + lineEnding + toc.toString() + after;
                editorPane.setText(newContent);
                editorPane.setCaretPosition(insertOffset);
            } else {
                // No H1 found — insert at the top
                String newContent = toc.toString() + lineEnding + content;
                editorPane.setText(newContent);
                editorPane.setCaretPosition(0);
            }
        }
    }

    private static int countOccurrences(String text, String search) {
        int count = 0;
        int idx = 0;
        while ((idx = text.indexOf(search, idx)) >= 0) {
            count++;
            idx += search.length();
        }
        return count;
    }

    /** Named HTML5 entities for common non-ASCII characters. */
    private static final java.util.Map<Character, String> HTML_ENTITIES = new java.util.LinkedHashMap<>();
    static {
        HTML_ENTITIES.put('\u00A0', "&nbsp;");
        HTML_ENTITIES.put('\u00A1', "&iexcl;");
        HTML_ENTITIES.put('\u00A2', "&cent;");
        HTML_ENTITIES.put('\u00A3', "&pound;");
        HTML_ENTITIES.put('\u00A4', "&curren;");
        HTML_ENTITIES.put('\u00A5', "&yen;");
        HTML_ENTITIES.put('\u00A6', "&brvbar;");
        HTML_ENTITIES.put('\u00A7', "&sect;");
        HTML_ENTITIES.put('\u00A8', "&uml;");
        HTML_ENTITIES.put('\u00A9', "&copy;");
        HTML_ENTITIES.put('\u00AA', "&ordf;");
        HTML_ENTITIES.put('\u00AB', "&laquo;");
        HTML_ENTITIES.put('\u00AC', "&not;");
        HTML_ENTITIES.put('\u00AD', "&shy;");
        HTML_ENTITIES.put('\u00AE', "&reg;");
        HTML_ENTITIES.put('\u00AF', "&macr;");
        HTML_ENTITIES.put('\u00B0', "&deg;");
        HTML_ENTITIES.put('\u00B1', "&plusmn;");
        HTML_ENTITIES.put('\u00B2', "&sup2;");
        HTML_ENTITIES.put('\u00B3', "&sup3;");
        HTML_ENTITIES.put('\u00B4', "&acute;");
        HTML_ENTITIES.put('\u00B5', "&micro;");
        HTML_ENTITIES.put('\u00B6', "&para;");
        HTML_ENTITIES.put('\u00B7', "&middot;");
        HTML_ENTITIES.put('\u00B8', "&cedil;");
        HTML_ENTITIES.put('\u00B9', "&sup1;");
        HTML_ENTITIES.put('\u00BA', "&ordm;");
        HTML_ENTITIES.put('\u00BB', "&raquo;");
        HTML_ENTITIES.put('\u00BC', "&frac14;");
        HTML_ENTITIES.put('\u00BD', "&frac12;");
        HTML_ENTITIES.put('\u00BE', "&frac34;");
        HTML_ENTITIES.put('\u00BF', "&iquest;");
        HTML_ENTITIES.put('\u00D7', "&times;");
        HTML_ENTITIES.put('\u00F7', "&divide;");
        HTML_ENTITIES.put('\u0192', "&fnof;");
        HTML_ENTITIES.put('\u2013', "&ndash;");
        HTML_ENTITIES.put('\u2014', "&mdash;");
        HTML_ENTITIES.put('\u2018', "&lsquo;");
        HTML_ENTITIES.put('\u2019', "&rsquo;");
        HTML_ENTITIES.put('\u201A', "&sbquo;");
        HTML_ENTITIES.put('\u201C', "&ldquo;");
        HTML_ENTITIES.put('\u201D', "&rdquo;");
        HTML_ENTITIES.put('\u201E', "&bdquo;");
        HTML_ENTITIES.put('\u2020', "&dagger;");
        HTML_ENTITIES.put('\u2021', "&Dagger;");
        HTML_ENTITIES.put('\u2022', "&bull;");
        HTML_ENTITIES.put('\u2026', "&hellip;");
        HTML_ENTITIES.put('\u2030', "&permil;");
        HTML_ENTITIES.put('\u2032', "&prime;");
        HTML_ENTITIES.put('\u2033', "&Prime;");
        HTML_ENTITIES.put('\u2039', "&lsaquo;");
        HTML_ENTITIES.put('\u203A', "&rsaquo;");
        HTML_ENTITIES.put('\u2044', "&frasl;");
        HTML_ENTITIES.put('\u20AC', "&euro;");
        HTML_ENTITIES.put('\u2122', "&trade;");
        HTML_ENTITIES.put('\u2190', "&larr;");
        HTML_ENTITIES.put('\u2191', "&uarr;");
        HTML_ENTITIES.put('\u2192', "&rarr;");
        HTML_ENTITIES.put('\u2193', "&darr;");
        HTML_ENTITIES.put('\u2194', "&harr;");
        HTML_ENTITIES.put('\u21B5', "&crarr;");
        HTML_ENTITIES.put('\u2200', "&forall;");
        HTML_ENTITIES.put('\u2202', "&part;");
        HTML_ENTITIES.put('\u2203', "&exist;");
        HTML_ENTITIES.put('\u2205', "&empty;");
        HTML_ENTITIES.put('\u2207', "&nabla;");
        HTML_ENTITIES.put('\u2208', "&isin;");
        HTML_ENTITIES.put('\u2209', "&notin;");
        HTML_ENTITIES.put('\u220B', "&ni;");
        HTML_ENTITIES.put('\u220F', "&prod;");
        HTML_ENTITIES.put('\u2211', "&sum;");
        HTML_ENTITIES.put('\u2212', "&minus;");
        HTML_ENTITIES.put('\u221A', "&radic;");
        HTML_ENTITIES.put('\u221E', "&infin;");
        HTML_ENTITIES.put('\u2220', "&ang;");
        HTML_ENTITIES.put('\u2227', "&and;");
        HTML_ENTITIES.put('\u2228', "&or;");
        HTML_ENTITIES.put('\u2229', "&cap;");
        HTML_ENTITIES.put('\u222A', "&cup;");
        HTML_ENTITIES.put('\u222B', "&int;");
        HTML_ENTITIES.put('\u2248', "&asymp;");
        HTML_ENTITIES.put('\u2260', "&ne;");
        HTML_ENTITIES.put('\u2261', "&equiv;");
        HTML_ENTITIES.put('\u2264', "&le;");
        HTML_ENTITIES.put('\u2265', "&ge;");
        HTML_ENTITIES.put('\u25CA', "&loz;");
        HTML_ENTITIES.put('\u2660', "&spades;");
        HTML_ENTITIES.put('\u2663', "&clubs;");
        HTML_ENTITIES.put('\u2665', "&hearts;");
        HTML_ENTITIES.put('\u2666', "&diams;");
    }

    /**
     * Encodes HTML-special ASCII characters ({@code & < > "}) and non-ASCII
     * characters as HTML entities. Uses named entities where available
     * (HTML5 standard), otherwise numeric code points.
     */
    private void htmlEncodeNonAscii() {
        int selStart = editorPane.getSelectionStart();
        int selEnd = editorPane.getSelectionEnd();
        boolean hasSel = selStart != selEnd;

        String text = hasSel ? editorPane.getSelectedText() : editorPane.getText();
        StringBuilder result = new StringBuilder(text.length());
        int count = 0;

        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '&') {
                result.append("&amp;");
                count++;
            } else if (c == '<') {
                result.append("&lt;");
                count++;
            } else if (c == '>') {
                result.append("&gt;");
                count++;
            } else if (c == '"') {
                result.append("&quot;");
                count++;
            } else if (c > 127) {
                String entity = HTML_ENTITIES.get(c);
                if (entity != null) {
                    result.append(entity);
                } else {
                    result.append("&#x").append(String.format("%04X", (int) c)).append(";");
                }
                count++;
            } else {
                result.append(c);
            }
        }

        if (count > 0) {
            String newText = result.toString();
            if (hasSel) {
                editorPane.replaceSelection(newText);
            } else {
                int caretPos = editorPane.getCaretPosition();
                editorPane.setText(newText);
                editorPane.setCaretPosition(Math.min(caretPos, newText.length()));
            }
            dirty = true;
            updateTitle();
            updatePreview();
            JOptionPane.showMessageDialog(frame,
                count + " character" + (count != 1 ? "s" : "") + " encoded.",
                "HTML Encode", JOptionPane.INFORMATION_MESSAGE);
        } else {
            JOptionPane.showMessageDialog(frame, Messages.get("msg.noHtmlEntitiesEncoded"),
                "HTML Encode", JOptionPane.INFORMATION_MESSAGE);
        }
    }

    /**
     * Updates the Convert Line Endings menu item text to reflect the current format.
     * Shows Messages.get("menu.edit.convertLineEndings") when the document uses Unix format,
     * and Messages.get("menu.edit.convertLineEndings.unix") when it uses Windows format.
     */
    private void updateLineEndingsMenuItem() {
        if (windowsLineEndings) {
            convertLineEndingsItem.setText(Messages.get("menu.edit.convertLineEndings.unix"));
        } else {
            convertLineEndingsItem.setText(Messages.get("menu.edit.convertLineEndings"));
        }
    }

    /**
     * Checks whether the current file has been modified on disk by another program
     * since the last load or save. If a change is detected, prompts the user to
     * either reload the file (losing in-memory changes) or keep the current content.
     */
    private void checkFileChangedOnDisk() {
        if (currentFile == null || !currentFile.exists()) return;

        long diskModified = currentFile.lastModified();
        if (diskModified == 0 || diskModified == lastModifiedOnDisk) return;

        Object[] options = {Messages.get("msg.reload"), Messages.get("msg.keep")};
        int choice = JOptionPane.showOptionDialog(frame,
                Messages.get("msg.fileModified", currentFile.getName()),
                Messages.get("msg.fileModifiedTitle"),
                JOptionPane.YES_NO_OPTION,
                JOptionPane.WARNING_MESSAGE,
                null,
                options,
                options[1]);

        if (choice == 0) { // Reload
            try {
                String content = new String(Files.readAllBytes(currentFile.toPath()), StandardCharsets.UTF_8);
                windowsLineEndings = content.contains("\r\n");
                content = content.replace("\r\n", "\n").replace("\r", "\n");
                lastModifiedOnDisk = currentFile.lastModified();
                previewPanel.forceFullReload();
                editorPane.setText(content);
                editorPane.setCaretPosition(0);
                undoManager.discardAllEdits();
                dirty = false;
                updateTitle();
                updateLineEndingsMenuItem();
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(frame, Messages.get("msg.error.readFile", ex.getMessage()),
                        Messages.get("msg.error"), JOptionPane.ERROR_MESSAGE);
            }
        } else {
            // User chose to keep current changes; update timestamp to avoid repeated prompts
            lastModifiedOnDisk = diskModified;
        }
    }

    // --- Printing ---

    /** Shared PageFormat for page setup persistence within the session. */
    private static java.awt.print.PageFormat pageFormat;

    private void showPageSetup() {
        java.awt.print.PrinterJob job = java.awt.print.PrinterJob.getPrinterJob();
        if (pageFormat == null) {
            pageFormat = job.defaultPage();
        }
        pageFormat = job.pageDialog(pageFormat);
    }

    private void printPreview() {
        javafx.application.Platform.runLater(() -> {
            javafx.scene.web.WebEngine engine = previewPanel.getWebEngine();
            if (engine == null) return;
            javafx.print.PrinterJob fxJob = javafx.print.PrinterJob.createPrinterJob();
            if (fxJob != null && fxJob.showPrintDialog(null)) {
                engine.print(fxJob);
                fxJob.endJob();
            }
        });
    }

    private void exportHtml() {
        // Ask for the export options first, then for the file name.
        JCheckBox selfContainedBox = new JCheckBox(Messages.get("export.html.selfContained"));
        JCheckBox embedBox = new JCheckBox(Messages.get("export.html.embedImages"));
        JCheckBox embedSvgBox = new JCheckBox(Messages.get("export.html.embedSvg"));
        JCheckBox embedStylesBox = new JCheckBox(Messages.get("export.html.embedStyles"));
        JCheckBox mathMlBox = new JCheckBox(Messages.get("export.html.mathMl"));
        JCheckBox mermaidSvgBox = new JCheckBox(Messages.get("export.html.mermaidSvg"));
        JCheckBox convertLinksBox = new JCheckBox(Messages.get("export.html.convertMdLinks"));
        JCheckBox[] parts = {embedBox, embedSvgBox, embedStylesBox, mathMlBox, mermaidSvgBox};

        // "Self-Contained" turns all the embedding options on or off, and shows as
        // checked only while all of them are on.
        final boolean[] syncing = {false};
        selfContainedBox.addActionListener(e -> {
            syncing[0] = true;
            for (JCheckBox b : parts) b.setSelected(selfContainedBox.isSelected());
            syncing[0] = false;
        });
        for (JCheckBox b : parts) {
            b.addItemListener(e -> {
                if (syncing[0]) return;
                boolean all = true;
                for (JCheckBox p : parts) all &= p.isSelected();
                selfContainedBox.setSelected(all);
            });
        }

        JPanel optionsPanel = new JPanel();
        optionsPanel.setLayout(new BoxLayout(optionsPanel, BoxLayout.Y_AXIS));
        selfContainedBox.setAlignmentX(Component.LEFT_ALIGNMENT);
        optionsPanel.add(selfContainedBox);
        for (JCheckBox b : parts) {
            b.setAlignmentX(Component.LEFT_ALIGNMENT);
            b.setBorder(BorderFactory.createEmptyBorder(0, 20, 0, 0));
            optionsPanel.add(b);
        }
        optionsPanel.add(Box.createVerticalStrut(6));
        convertLinksBox.setAlignmentX(Component.LEFT_ALIGNMENT);
        optionsPanel.add(convertLinksBox);
        optionsPanel.add(Box.createVerticalStrut(10));
        JCheckBox builtinStyleBox = new JCheckBox(Messages.get("stylesheet.embedBuiltin"), true);
        builtinStyleBox.setToolTipText(Messages.get("stylesheet.embedBuiltin.tooltip"));
        builtinStyleBox.setAlignmentX(Component.LEFT_ALIGNMENT);
        optionsPanel.add(builtinStyleBox);
        optionsPanel.add(Box.createVerticalStrut(6));
        StylesheetChooser stylesheetChooser = new StylesheetChooser(preferences.getPreviewStylesheet());
        optionsPanel.add(stylesheetPanel(stylesheetChooser));

        JOptionPane optionPane = new JOptionPane(optionsPanel, JOptionPane.PLAIN_MESSAGE,
                JOptionPane.OK_CANCEL_OPTION);
        JDialog optionsDialog = optionPane.createDialog(frame, Messages.get("menu.file.export") + " HTML");
        optionsDialog.setVisible(true);
        optionsDialog.dispose();
        if (!Integer.valueOf(JOptionPane.OK_OPTION).equals(optionPane.getValue())) return;
        if (!stylesheetChooser.validatePath()) return;
        final Preferences exportPrefs = withStyle(stylesheetChooser.getPath(), builtinStyleBox.isSelected());
        HtmlExportProcessor.Options options = new HtmlExportProcessor.Options(
                embedBox.isSelected(), embedSvgBox.isSelected(), embedStylesBox.isSelected(),
                mathMlBox.isSelected(), mermaidSvgBox.isSelected(), convertLinksBox.isSelected());
        // On macOS a native save panel opened while the options dialog's window is still
        // closing can dismiss itself at once (returning null). Give the window time to close.
        javax.swing.Timer openSave = new javax.swing.Timer(250, ev -> exportHtmlToFile(options, exportPrefs));
        openSave.setRepeats(false);
        openSave.start();
    }

    private void exportHtmlToFile(HtmlExportProcessor.Options options, Preferences exportPrefs) {
        // Keep the accelerator de-duplication active while the Save dialog is up.
        acceleratorActionInProgress = true;
        try {
            frame.toFront();
            exportHtmlSave(options, exportPrefs);
        } finally {
            acceleratorActionInProgress = false;
            lastAcceleratorActionTime = System.currentTimeMillis();
        }
    }

    private void exportHtmlSave(HtmlExportProcessor.Options options, Preferences exportPrefs) {
        FileDialog dialog = new FileDialog(frame, Messages.get("menu.file.export") + " HTML", FileDialog.SAVE);
        if (currentFile != null) {
            dialog.setDirectory(currentFile.getParent());
            String name = currentFile.getName();
            int dot = name.lastIndexOf('.');
            if (dot > 0) name = name.substring(0, dot);
            dialog.setFile(name + ".html");
        } else {
            dialog.setFile("untitled.html");
        }
        dialog.setVisible(true);
        String chosenDir = dialog.getDirectory();
        String chosenFile = dialog.getFile();
        dialog.dispose();
        if (chosenFile == null) return;
        File chosen = new File(chosenDir, chosenFile);
        final File outFile = chosen.getName().contains(".") ? chosen : new File(chosen.getAbsolutePath() + ".html");

        final String markdown = editorPane.getText();
        final File source = currentFile;

        // Downloads and the Math/Mermaid conversion take a while, and the conversion uses a
        // JavaFX window that calls back into the event thread on macOS, so work off the EDT.
        frame.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<DocumentExporter.HtmlResult, Void>() {
            @Override
            protected DocumentExporter.HtmlResult doInBackground() throws IOException {
                DocumentExporter.HtmlResult r = DocumentExporter.exportHtml(markdown, source, options,
                        exportPrefs, DocumentExporter.defaultFetcher());
                Files.writeString(outFile.toPath(), r.html(), StandardCharsets.UTF_8);
                return r;
            }

            @Override
            protected void done() {
                frame.setCursor(Cursor.getDefaultCursor());
                try {
                    if (!get().converted()) {
                        JOptionPane.showMessageDialog(frame, Messages.get("export.html.convertFailed"),
                                Messages.get("menu.file.export") + " HTML", JOptionPane.WARNING_MESSAGE);
                    }
                } catch (Exception ex) {
                    Throwable cause = ex instanceof java.util.concurrent.ExecutionException && ex.getCause() != null
                            ? ex.getCause() : ex;
                    JOptionPane.showMessageDialog(frame, Messages.get("msg.error", cause.getMessage()),
                            Messages.get("msg.error"), JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    /** A stylesheet row, with its label, for the export dialogs. */
    private JPanel stylesheetPanel(StylesheetChooser chooser) {
        JPanel panel = new JPanel(new BorderLayout(0, 4));
        JLabel label = new JLabel(Messages.get("stylesheet.label"));
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        panel.add(label, BorderLayout.NORTH);
        panel.add(chooser, BorderLayout.CENTER);
        panel.setAlignmentX(Component.LEFT_ALIGNMENT);
        return panel;
    }

    /**
     * The settings for one export: {@code stylesheet} (empty for none) as the user's stylesheet,
     * and PurplePlatypus's own stylesheet included or left out. Returns the shared settings
     * unchanged when nothing differs from what the preview shows.
     */
    private Preferences withStyle(String stylesheet, boolean embedBuiltin) {
        if (stylesheet.equals(preferences.getPreviewStylesheet()) && embedBuiltin) return preferences;
        Preferences copy = preferences.copy();
        copy.setPreviewStylesheet(stylesheet);
        copy.setBuiltinStyleOmitted(!embedBuiltin);
        return copy;
    }

    private void exportPdf() {
        // Ask for the stylesheet first, then for the file name.
        JCheckBox builtinStyleBox = new JCheckBox(Messages.get("stylesheet.embedBuiltin"), true);
        builtinStyleBox.setToolTipText(Messages.get("stylesheet.embedBuiltin.tooltip"));
        builtinStyleBox.setAlignmentX(Component.LEFT_ALIGNMENT);
        StylesheetChooser stylesheetChooser = new StylesheetChooser(preferences.getPreviewStylesheet());
        JPanel pdfOptions = new JPanel();
        pdfOptions.setLayout(new BoxLayout(pdfOptions, BoxLayout.Y_AXIS));
        pdfOptions.add(builtinStyleBox);
        pdfOptions.add(Box.createVerticalStrut(6));
        pdfOptions.add(stylesheetPanel(stylesheetChooser));
        JOptionPane optionPane = new JOptionPane(pdfOptions, JOptionPane.PLAIN_MESSAGE,
                JOptionPane.OK_CANCEL_OPTION);
        JDialog optionsDialog = optionPane.createDialog(frame, Messages.get("menu.file.export") + " PDF");
        optionsDialog.setVisible(true);
        optionsDialog.dispose();
        if (!Integer.valueOf(JOptionPane.OK_OPTION).equals(optionPane.getValue())) return;
        if (!stylesheetChooser.validatePath()) return;
        final Preferences exportPrefs = withStyle(stylesheetChooser.getPath(), builtinStyleBox.isSelected());
        // A native save panel opened while the options dialog is still closing can dismiss itself
        javax.swing.Timer openSave = new javax.swing.Timer(250, ev -> {
            acceleratorActionInProgress = true;
            try {
                frame.toFront();
                exportPdfSave(exportPrefs);
            } finally {
                acceleratorActionInProgress = false;
                lastAcceleratorActionTime = System.currentTimeMillis();
            }
        });
        openSave.setRepeats(false);
        openSave.start();
    }

    private void exportPdfSave(Preferences exportPrefs) {
        FileDialog dialog = new FileDialog(frame, Messages.get("menu.file.export") + " PDF", FileDialog.SAVE);
        if (currentFile != null) {
            dialog.setDirectory(currentFile.getParent());
            String name = currentFile.getName();
            int dot = name.lastIndexOf('.');
            if (dot > 0) name = name.substring(0, dot);
            dialog.setFile(name + ".pdf");
        } else {
            dialog.setFile("untitled.pdf");
        }
        dialog.setVisible(true);
        if (dialog.getFile() != null) {
            File outFile = new File(dialog.getDirectory(), dialog.getFile());
            if (!outFile.getName().contains(".")) {
                outFile = new File(outFile.getAbsolutePath() + ".pdf");
            }
            final File pdfFile = outFile;
            if (exportPrefs != preferences) {
                // The preview doesn't show the chosen styles, so render the page separately
                exportPdfWithStyle(pdfFile, exportPrefs);
                return;
            }
            javafx.application.Platform.runLater(() -> {
                javafx.scene.web.WebEngine engine = previewPanel.getWebEngine();
                if (engine == null) return;
                javafx.print.PrinterJob fxJob = javafx.print.PrinterJob.createPrinterJob();
                if (fxJob != null) {
                    // Configure to print to PDF via the job attributes
                    javafx.print.JobSettings settings = fxJob.getJobSettings();
                    settings.setJobName(pdfFile.getName());
                    // Use a virtual PDF printer if available, otherwise use native print-to-file
                    fxJob.getJobSettings().setOutputFile(pdfFile.getAbsolutePath());
                    engine.print(fxJob);
                    fxJob.endJob();
                    SwingUtilities.invokeLater(() -> {
                        if (pdfFile.exists()) {
                            // Success - no message needed
                        } else {
                            JOptionPane.showMessageDialog(frame,
                                    "PDF export may require a PDF printer to be installed on your system.",
                                    Messages.get("menu.file.export.pdf"), JOptionPane.INFORMATION_MESSAGE);
                        }
                    });
                }
            });
        }
    }

    private void exportPdfWithStyle(File pdfFile, Preferences exportPrefs) {
        final String markdown = editorPane.getText();
        final File source = currentFile;
        frame.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws IOException {
                DocumentExporter.exportPdf(markdown, source, exportPrefs, pdfFile);
                return null;
            }

            @Override
            protected void done() {
                frame.setCursor(Cursor.getDefaultCursor());
                try {
                    get();
                } catch (Exception ex) {
                    Throwable cause = ex instanceof java.util.concurrent.ExecutionException && ex.getCause() != null
                            ? ex.getCause() : ex;
                    JOptionPane.showMessageDialog(frame, Messages.get("msg.error", cause.getMessage()),
                            Messages.get("msg.error"), JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private void exportTextBundle() {
        FileDialog dialog = new FileDialog(frame, Messages.get("menu.file.export") + " TextBundle", FileDialog.SAVE);
        if (currentFile != null) {
            dialog.setDirectory(currentFile.getParent());
            String name = currentFile.getName();
            int dot = name.lastIndexOf('.');
            if (dot > 0) name = name.substring(0, dot);
            dialog.setFile(name + ".textbundle");
        } else {
            dialog.setFile("untitled.textbundle");
        }
        dialog.setVisible(true);
        if (dialog.getFile() != null) {
            File bundleDir = new File(dialog.getDirectory(), dialog.getFile());
            if (!bundleDir.getName().contains(".")) {
                bundleDir = new File(bundleDir.getAbsolutePath() + ".textbundle");
            }
            try {
                DocumentExporter.exportTextBundle(editorPane.getText(), currentFile, bundleDir.toPath());
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(frame, Messages.get("msg.error", ex.getMessage()),
                        Messages.get("msg.error"), JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    /**
     * Exports the current document as a TextPack (.textpack) file, which is a
     * zipped TextBundle containing text.md, info.json, and an assets/ folder.
     */
    private void exportTextPack() {
        FileDialog dialog = new FileDialog(frame, Messages.get("menu.file.export") + " TextPack", FileDialog.SAVE);
        if (currentFile != null) {
            dialog.setDirectory(currentFile.getParent());
            String name = currentFile.getName();
            int dot = name.lastIndexOf('.');
            if (dot > 0) name = name.substring(0, dot);
            dialog.setFile(name + ".textpack");
        } else {
            dialog.setFile("untitled.textpack");
        }
        dialog.setVisible(true);
        if (dialog.getFile() != null) {
            File packFile = new File(dialog.getDirectory(), dialog.getFile());
            if (!packFile.getName().contains(".")) {
                packFile = new File(packFile.getAbsolutePath() + ".textpack");
            }
            try {
                DocumentExporter.exportTextPack(editorPane.getText(), currentFile, packFile.toPath());
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(frame, Messages.get("msg.error", ex.getMessage()),
                        Messages.get("msg.error"), JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    /**
     * Unzips a TextPack (.textpack) file into the specified target directory.
     *
     * @param zipFile   the .textpack file to unzip
     * @param targetDir the directory to extract into
     * @throws IOException if an I/O error occurs
     */
    private void unzipTextPack(java.nio.file.Path zipFile, java.nio.file.Path targetDir) throws IOException {
        try (java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(
                Files.newInputStream(zipFile))) {
            java.util.zip.ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                java.nio.file.Path destPath = targetDir.resolve(entry.getName()).normalize();
                // Guard against zip slip
                if (!destPath.startsWith(targetDir)) {
                    throw new IOException("Zip entry outside target directory: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(destPath);
                } else {
                    Files.createDirectories(destPath.getParent());
                    Files.copy(zis, destPath, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
                zis.closeEntry();
            }
        }
    }

    private void exportRtf() {
        FileDialog dialog = new FileDialog(frame, Messages.get("menu.file.export") + " RTF", FileDialog.SAVE);
        if (currentFile != null) {
            dialog.setDirectory(currentFile.getParent());
            String name = currentFile.getName();
            int dot = name.lastIndexOf('.');
            if (dot > 0) name = name.substring(0, dot);
            dialog.setFile(name + ".rtf");
        } else {
            dialog.setFile("untitled.rtf");
        }
        dialog.setVisible(true);
        if (dialog.getFile() != null) {
            File outFile = new File(dialog.getDirectory(), dialog.getFile());
            if (!outFile.getName().contains(".")) {
                outFile = new File(outFile.getAbsolutePath() + ".rtf");
            }
            try {
                String rtf = DocumentExporter.toRtf(editorPane.getText());
                Files.writeString(outFile.toPath(), rtf, StandardCharsets.UTF_8);
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(frame, Messages.get("msg.error", ex.getMessage()),
                        Messages.get("msg.error"), JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void exportDocx() {
        FileDialog dialog = new FileDialog(frame, Messages.get("menu.file.export") + " Word", FileDialog.SAVE);
        if (currentFile != null) {
            dialog.setDirectory(currentFile.getParent());
            String name = currentFile.getName();
            int dot = name.lastIndexOf('.');
            if (dot > 0) name = name.substring(0, dot);
            dialog.setFile(name + ".docx");
        } else {
            dialog.setFile("untitled.docx");
        }
        dialog.setVisible(true);
        if (dialog.getFile() != null) {
            File outFile = new File(dialog.getDirectory(), dialog.getFile());
            if (!outFile.getName().contains(".")) {
                outFile = new File(outFile.getAbsolutePath() + ".docx");
            }
            final File target = outFile;
            final String markdown = editorPane.getText();
            final File source = currentFile;
            // Export off the EDT: rendering Mermaid/SVG uses a JavaFX window, and on macOS
            // showing it calls back into the EDT, so blocking the EDT would stall every render.
            frame.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            new SwingWorker<Void, Void>() {
                @Override
                protected Void doInBackground() throws Exception {
                    DocumentExporter.exportDocx(markdown, source, target);
                    return null;
                }

                @Override
                protected void done() {
                    frame.setCursor(Cursor.getDefaultCursor());
                    try {
                        get();
                    } catch (Exception ex) {
                        Throwable cause = ex instanceof java.util.concurrent.ExecutionException && ex.getCause() != null
                                ? ex.getCause() : ex;
                        JOptionPane.showMessageDialog(frame, Messages.get("msg.error", cause.getMessage()),
                                Messages.get("msg.error"), JOptionPane.ERROR_MESSAGE);
                    }
                }
            }.execute();
        }
    }

    private void exportPlainText() {
        FileDialog dialog = new FileDialog(frame, Messages.get("menu.file.export") + " Text", FileDialog.SAVE);
        if (currentFile != null) {
            dialog.setDirectory(currentFile.getParent());
            String name = currentFile.getName();
            int dot = name.lastIndexOf('.');
            if (dot > 0) name = name.substring(0, dot);
            dialog.setFile(name + ".txt");
        } else {
            dialog.setFile("untitled.txt");
        }
        dialog.setVisible(true);
        if (dialog.getFile() != null) {
            File outFile = new File(dialog.getDirectory(), dialog.getFile());
            if (!outFile.getName().contains(".")) {
                outFile = new File(outFile.getAbsolutePath() + ".txt");
            }
            try {
                // Strip markdown formatting to produce plain text
                String plainText = DocumentExporter.toPlainText(editorPane.getText());
                Files.writeString(outFile.toPath(), plainText, StandardCharsets.UTF_8);
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(frame, Messages.get("msg.error", ex.getMessage()),
                        Messages.get("msg.error"), JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    // --- Import methods ---

    private void importHtml() {
        FileDialog dialog = new FileDialog(frame, Messages.get("menu.file.import") + " HTML", FileDialog.LOAD);
        dialog.setFilenameFilter((dir, name) -> name.toLowerCase().endsWith(".html") || name.toLowerCase().endsWith(".htm"));
        dialog.setVisible(true);
        if (dialog.getFile() != null) {
            File inFile = new File(dialog.getDirectory(), dialog.getFile());
            try {
                String html = Files.readString(inFile.toPath(), StandardCharsets.UTF_8);
                String markdown = htmlToMarkdown(html);
                insertImportedText(markdown);
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(frame, "Error importing HTML: " + ex.getMessage(),
                        Messages.get("msg.error"), JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void importPlainText() {
        FileDialog dialog = new FileDialog(frame, Messages.get("menu.file.import") + " Text", FileDialog.LOAD);
        dialog.setFilenameFilter((dir, name) -> name.toLowerCase().endsWith(".txt"));
        dialog.setVisible(true);
        if (dialog.getFile() != null) {
            File inFile = new File(dialog.getDirectory(), dialog.getFile());
            try {
                String text = Files.readString(inFile.toPath(), StandardCharsets.UTF_8);
                insertImportedText(text);
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(frame, "Error importing plain text: " + ex.getMessage(),
                        Messages.get("msg.error"), JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void importRtf() {
        FileDialog dialog = new FileDialog(frame, Messages.get("menu.file.import") + " RTF", FileDialog.LOAD);
        dialog.setFilenameFilter((dir, name) -> name.toLowerCase().endsWith(".rtf"));
        dialog.setVisible(true);
        if (dialog.getFile() != null) {
            File inFile = new File(dialog.getDirectory(), dialog.getFile());
            try {
                String rtf = Files.readString(inFile.toPath(), StandardCharsets.UTF_8);
                String markdown = rtfToMarkdown(rtf);
                insertImportedText(markdown);
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(frame, "Error importing RTF: " + ex.getMessage(),
                        Messages.get("msg.error"), JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void importDocx() {
        FileDialog dialog = new FileDialog(frame, Messages.get("menu.file.import") + " Word", FileDialog.LOAD);
        dialog.setFilenameFilter((dir, name) -> name.toLowerCase().endsWith(".docx"));
        dialog.setVisible(true);
        if (dialog.getFile() != null) {
            File inFile = new File(dialog.getDirectory(), dialog.getFile());
            try {
                String markdown = docxToMarkdown(inFile);
                insertImportedText(markdown);
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(frame, "Error importing Word document: " + ex.getMessage(),
                        Messages.get("msg.error"), JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    /**
     * Inserts imported text at the current caret position, or replaces
     * the document content if the document is empty.
     */
    private void insertImportedText(String text) {
        if (text == null || text.isEmpty()) return;
        if (editorPane.getText().trim().isEmpty()) {
            editorPane.setText(text);
            editorPane.setCaretPosition(0);
        } else {
            editorPane.replaceSelection(text);
        }
        markDirty();
    }

    /**
     * Converts HTML to Markdown by extracting text content with basic formatting.
     */
    private String htmlToMarkdown(String html) {
        // Remove DOCTYPE and head section
        html = html.replaceAll("(?si)<!DOCTYPE[^>]*>", "");
        html = html.replaceAll("(?si)<head>.*?</head>", "");
        html = html.replaceAll("(?si)<style[^>]*>.*?</style>", "");
        html = html.replaceAll("(?si)<script[^>]*>.*?</script>", "");

        // Convert headings
        html = html.replaceAll("(?i)<h1[^>]*>(.*?)</h1>", "\n# $1\n");
        html = html.replaceAll("(?i)<h2[^>]*>(.*?)</h2>", "\n## $1\n");
        html = html.replaceAll("(?i)<h3[^>]*>(.*?)</h3>", "\n### $1\n");
        html = html.replaceAll("(?i)<h4[^>]*>(.*?)</h4>", "\n#### $1\n");
        html = html.replaceAll("(?i)<h5[^>]*>(.*?)</h5>", "\n##### $1\n");
        html = html.replaceAll("(?i)<h6[^>]*>(.*?)</h6>", "\n###### $1\n");

        // Convert emphasis
        html = html.replaceAll("(?i)<strong[^>]*>(.*?)</strong>", "**$1**");
        html = html.replaceAll("(?i)<b[^>]*>(.*?)</b>", "**$1**");
        html = html.replaceAll("(?i)<em[^>]*>(.*?)</em>", "*$1*");
        html = html.replaceAll("(?i)<i[^>]*>(.*?)</i>", "*$1*");
        html = html.replaceAll("(?i)<del[^>]*>(.*?)</del>", "~~$1~~");
        html = html.replaceAll("(?i)<s[^>]*>(.*?)</s>", "~~$1~~");
        html = html.replaceAll("(?i)<u[^>]*>(.*?)</u>", "++$1++");
        html = html.replaceAll("(?i)<ins[^>]*>(.*?)</ins>", "++$1++");

        // Convert code
        html = html.replaceAll("(?i)<code[^>]*>(.*?)</code>", "`$1`");
        html = html.replaceAll("(?si)<pre[^>]*>(.*?)</pre>", "\n```\n$1\n```\n");

        // Convert links
        html = html.replaceAll("(?i)<a[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>", "[$2]($1)");

        // Convert images
        html = html.replaceAll("(?i)<img[^>]*src=\"([^\"]+)\"[^>]*alt=\"([^\"]*?)\"[^>]*/?>", "![$2]($1)");
        html = html.replaceAll("(?i)<img[^>]*src=\"([^\"]+)\"[^>]*/?>", "![]($1)");

        // Convert line breaks and paragraphs
        html = html.replaceAll("(?i)<br\\s*/?>", "\n");
        html = html.replaceAll("(?i)<p[^>]*>", "\n");
        html = html.replaceAll("(?i)</p>", "\n");
        html = html.replaceAll("(?i)<hr[^>]*/?>", "\n---\n");

        // Convert lists
        html = html.replaceAll("(?i)<li[^>]*>", "- ");
        html = html.replaceAll("(?i)</li>", "\n");
        html = html.replaceAll("(?i)</?[ou]l[^>]*>", "\n");

        // Convert blockquotes
        html = html.replaceAll("(?i)<blockquote[^>]*>", "\n> ");
        html = html.replaceAll("(?i)</blockquote>", "\n");

        // Strip remaining HTML tags
        html = html.replaceAll("<[^>]+>", "");

        // Decode common HTML entities
        html = html.replace("&amp;", "&");
        html = html.replace("&lt;", "<");
        html = html.replace("&gt;", ">");
        html = html.replace("&quot;", "\"");
        html = html.replace("&apos;", "'");
        html = html.replace("&nbsp;", " ");
        html = html.replaceAll("&#(\\d+);", ""); // Strip numeric entities as fallback

        // Clean up excessive newlines
        html = html.replaceAll("\n{3,}", "\n\n");
        return html.trim();
    }

    /**
     * Converts RTF to Markdown by extracting text content with basic formatting.
     */
    private String rtfToMarkdown(String rtf) {
        StringBuilder sb = new StringBuilder();

        // Remove RTF header and font tables
        rtf = rtf.replaceAll("\\{\\\\fonttbl[^}]*\\}", "");
        rtf = rtf.replaceAll("\\{\\\\colortbl[^}]*\\}", "");
        rtf = rtf.replaceAll("\\{\\\\stylesheet[^}]*\\}", "");

        // Process the RTF content
        int i = 0;
        int len = rtf.length();
        boolean bold = false;
        boolean italic = false;

        while (i < len) {
            char c = rtf.charAt(i);

            if (c == '\\') {
                // RTF control word
                int start = i + 1;
                if (start >= len) { i++; continue; }

                // Check for escaped characters: \{, \}, \\
                char next = rtf.charAt(start);
                if (next == '{') { sb.append('{'); i = start + 1; continue; }
                if (next == '}') { sb.append('}'); i = start + 1; continue; }
                if (next == '\\') { sb.append('\\'); i = start + 1; continue; }

                while (start < len && Character.isLetter(rtf.charAt(start))) {
                    start++;
                }
                String word = rtf.substring(i + 1, start);

                // Skip optional numeric parameter
                int paramEnd = start;
                if (paramEnd < len && (rtf.charAt(paramEnd) == '-' || Character.isDigit(rtf.charAt(paramEnd)))) {
                    paramEnd++;
                    while (paramEnd < len && Character.isDigit(rtf.charAt(paramEnd))) {
                        paramEnd++;
                    }
                }
                // Skip optional space delimiter
                if (paramEnd < len && rtf.charAt(paramEnd) == ' ') {
                    paramEnd++;
                }

                switch (word) {
                    case "par" -> sb.append("\n");
                    case "tab" -> sb.append("\t");
                    case "b" -> {
                        if (!bold) { sb.append("**"); bold = true; }
                    }
                    case "b0" -> {
                        if (bold) { sb.append("**"); bold = false; }
                    }
                    case "i" -> {
                        if (!italic) { sb.append("*"); italic = true; }
                    }
                    case "i0" -> {
                        if (italic) { sb.append("*"); italic = false; }
                    }
                    case "line" -> sb.append("\n");
                    default -> {
                        // Skip unknown control words
                    }
                }
                i = paramEnd;
            } else if (c == '{' || c == '}') {
                i++;
            } else if (c == '\n' || c == '\r') {
                i++;
            } else {
                sb.append(c);
                i++;
            }
        }

        // Close unclosed formatting
        if (bold) sb.append("**");
        if (italic) sb.append("*");

        // Clean up excessive newlines
        String result = sb.toString().replaceAll("\n{3,}", "\n\n");
        return result.trim();
    }

    /**
     * Converts a DOCX file to Markdown using Apache POI.
     */
    private String docxToMarkdown(File docxFile) throws IOException {
        StringBuilder sb = new StringBuilder();

        try (org.apache.poi.xwpf.usermodel.XWPFDocument doc =
                     new org.apache.poi.xwpf.usermodel.XWPFDocument(
                             new java.io.FileInputStream(docxFile))) {

            for (org.apache.poi.xwpf.usermodel.IBodyElement element : doc.getBodyElements()) {
                if (element instanceof org.apache.poi.xwpf.usermodel.XWPFParagraph para) {
                    String style = para.getStyle();
                    String text = convertParagraphToMarkdown(para);

                    if (text.trim().isEmpty()) {
                        sb.append("\n");
                        continue;
                    }

                    // Apply heading style
                    if (style != null) {
                        switch (style) {
                            case "Heading1", "heading 1" -> text = "# " + text;
                            case "Heading2", "heading 2" -> text = "## " + text;
                            case "Heading3", "heading 3" -> text = "### " + text;
                            case "Heading4", "heading 4" -> text = "#### " + text;
                            case "Heading5", "heading 5" -> text = "##### " + text;
                            case "Heading6", "heading 6" -> text = "###### " + text;
                        }
                    }

                    sb.append(text).append("\n\n");
                } else if (element instanceof org.apache.poi.xwpf.usermodel.XWPFTable table) {
                    sb.append(convertTableToMarkdown(table));
                    sb.append("\n");
                }
            }
        }

        // Clean up excessive newlines
        String result = sb.toString().replaceAll("\n{3,}", "\n\n");
        return result.trim();
    }

    private String convertParagraphToMarkdown(org.apache.poi.xwpf.usermodel.XWPFParagraph para) {
        StringBuilder sb = new StringBuilder();
        for (org.apache.poi.xwpf.usermodel.XWPFRun run : para.getRuns()) {
            String text = run.getText(0);
            if (text == null) continue;

            boolean isBold = run.isBold();
            boolean isItalic = run.isItalic();
            boolean isStrike = run.isStrikeThrough();
            String fontFamily = run.getFontFamily();
            boolean isCode = fontFamily != null &&
                    (fontFamily.contains("Courier") || fontFamily.contains("Mono") || fontFamily.contains("Consolas"));

            if (isCode) {
                sb.append("`").append(text).append("`");
            } else {
                if (isBold && isItalic) sb.append("***");
                else if (isBold) sb.append("**");
                else if (isItalic) sb.append("*");
                if (isStrike) sb.append("~~");

                sb.append(text);

                if (isStrike) sb.append("~~");
                if (isBold && isItalic) sb.append("***");
                else if (isBold) sb.append("**");
                else if (isItalic) sb.append("*");
            }
        }
        return sb.toString();
    }

    private String convertTableToMarkdown(org.apache.poi.xwpf.usermodel.XWPFTable table) {
        StringBuilder sb = new StringBuilder();
        java.util.List<org.apache.poi.xwpf.usermodel.XWPFTableRow> rows = table.getRows();
        if (rows.isEmpty()) return "";

        // First row as header
        org.apache.poi.xwpf.usermodel.XWPFTableRow headerRow = rows.get(0);
        sb.append("|");
        for (org.apache.poi.xwpf.usermodel.XWPFTableCell cell : headerRow.getTableCells()) {
            sb.append(" ").append(cell.getText().trim()).append(" |");
        }
        sb.append("\n|");
        for (int i = 0; i < headerRow.getTableCells().size(); i++) {
            sb.append("------|");
        }
        sb.append("\n");

        // Remaining rows as body
        for (int r = 1; r < rows.size(); r++) {
            org.apache.poi.xwpf.usermodel.XWPFTableRow row = rows.get(r);
            sb.append("|");
            for (org.apache.poi.xwpf.usermodel.XWPFTableCell cell : row.getTableCells()) {
                sb.append(" ").append(cell.getText().trim()).append(" |");
            }
            sb.append("\n");
        }
        return sb.toString();
    }

    /**
     * Renders the current editor content to HTML body (without styling wrapper).
     * Pre-processes markdown to encode spaces in URLs, then resolves relative
     * image paths to absolute file paths for export.
     */
    private String getRenderedHtml() {
        return DocumentExporter.renderHtmlBody(editorPane.getText(), DocumentExporter.baseDir(currentFile));
    }

    /**
     * Converts the currently selected markdown text to HTML and places it on the
     * system clipboard. If no text is selected, this is a no-op.
     */
    private void copySelectionAsHtml() {
        String selected = editorPane.getSelectedText();
        if (selected == null || selected.isEmpty()) {
            return;
        }
        String html = DocumentExporter.renderHtmlBody(selected, DocumentExporter.baseDir(currentFile));
        java.awt.datatransfer.StringSelection sel = new java.awt.datatransfer.StringSelection(html);
        java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(sel, null);
    }

    /**
     * Converts the currently selected markdown text to plain text (stripping
     * markdown formatting) and places it on the system clipboard. If no text is
     * selected, this is a no-op.
     */
    private void copySelectionTextOnly() {
        String selected = editorPane.getSelectedText();
        if (selected == null || selected.isEmpty()) {
            return;
        }
        String plain = DocumentExporter.toPlainText(selected);
        java.awt.datatransfer.StringSelection sel = new java.awt.datatransfer.StringSelection(plain);
        java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(sel, null);
    }

    // --- Dirty tracking ---

    private void markDirty() {
        editCount++;
        if (!dirty) { dirty = true; updateTitle(); }
    }

    private void updateTitle() {
        String title = "PurplePlatypus";
        if (currentFile != null) title += " - " + currentFile.getName();
        if (dirty) title += " \u2022 Modified";
        frame.setTitle(title);
        // Update toolbar file path
        if (filePathLabel != null) {
            if (currentFile != null) {
                filePathLabel.setText(currentFile.getAbsolutePath());
            } else {
                filePathLabel.setText(Messages.get("msg.untitled"));
            }
        }
    }

    /**
     * Updates the stats label in the toolbar with the current document's
     * line count, word count, and character count.
     */
    // Debounce timer for stats updates
    private javax.swing.Timer statsDebounceTimer;
    private static final int STATS_DEBOUNCE_MS = 500;

    private void updateStats() {
        if (statsLabel == null) return;
        if (statsDebounceTimer != null) {
            statsDebounceTimer.restart();
        } else {
            statsDebounceTimer = new javax.swing.Timer(STATS_DEBOUNCE_MS, e -> {
                String text = editorPane.getText();
                int lines = editorPane.getLineCount();
                int chars = text.length();
                int words = 0;
                if (!text.isEmpty()) {
                    String trimmed = text.trim();
                    if (!trimmed.isEmpty()) {
                        words = trimmed.split("\\s+").length;
                    }
                }
                statsLabel.setText("L: " + lines + "  W: " + words + "  C: " + chars);
            });
            statsDebounceTimer.setRepeats(false);
            statsDebounceTimer.start();
        }
    }

    /** Shows the line, word and character counts of the selection, or of the whole document if nothing is selected. */
    private void showCountDialog() {
        boolean hasSel = editorPane.getSelectionStart() != editorPane.getSelectionEnd();
        String text = hasSel ? editorPane.getSelectedText() : editorPane.getText();
        int lines;
        if (hasSel) {
            lines = 1;
            for (int i = 0; i < text.length(); i++) {
                if (text.charAt(i) == '\n') lines++;
            }
        } else {
            lines = editorPane.getLineCount();
        }
        String trimmed = text.trim();
        int words = trimmed.isEmpty() ? 0 : trimmed.split("\\s+").length;
        JOptionPane.showMessageDialog(frame,
                Messages.get(hasSel ? "dialog.count.selection" : "dialog.count.document",
                        lines, words, text.codePointCount(0, text.length()),
                        text.getBytes(java.nio.charset.StandardCharsets.UTF_8).length),
                Messages.get("dialog.count.title"), JOptionPane.INFORMATION_MESSAGE);
    }

    public boolean confirmClose() {
        if (!dirty) return true;
        String filename = currentFile != null ? currentFile.getName() : Messages.get("msg.untitled");
        int choice = JOptionPane.showOptionDialog(frame,
                "\"" + filename + "\" has unsaved changes. Do you want to save before closing?",
                Messages.get("msg.unsavedTitle"), JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE,
                null, new String[]{Messages.get("msg.save"), Messages.get("msg.dontSave"), Messages.get("msg.cancel")}, "Save");
        if (choice == 0) {
            saveFile();
            if (dirty) return false;
            discardRecoveryNow();
            return true;
        } else if (choice == 1) {
            discardRecoveryNow(); // the user chose to throw these changes away
            return true;
        } else return false;
    }

    static void exitApplication() {
        for (EditorWindow instance : new ArrayList<>(openInstances)) {
            if (!instance.confirmClose()) return;
        }
        System.exit(0);
    }

    // --- Markdown operations ---

    private void wrapSelection(String prefix, String suffix) {
        int start = editorPane.getSelectionStart();
        int end = editorPane.getSelectionEnd();
        String text = editorPane.getText();
        if ("*".equals(prefix) && "*".equals(suffix)) {
            applyEdit(MarkdownToggle.toggleEmphasis(text, start, end, MarkdownToggle.ITALIC));
        } else if ("**".equals(prefix) && "**".equals(suffix)) {
            applyEdit(MarkdownToggle.toggleEmphasis(text, start, end, MarkdownToggle.BOLD));
        } else {
            applyEdit(MarkdownToggle.toggleWrap(text, start, end, prefix, suffix));
        }
    }

    /** Applies a toggle edit as a single replacement and selects the result. */
    private void applyEdit(MarkdownToggle.Edit edit) {
        if (edit == null) return;
        editorPane.setSelectionStart(edit.start());
        editorPane.setSelectionEnd(edit.end());
        editorPane.replaceSelection(edit.replacement());
        editorPane.setSelectionStart(edit.selStart());
        editorPane.setSelectionEnd(edit.selEnd());
    }

    /**
     * Replaces the current line's content with a heading prefix followed by the line text
     * (stripping any existing heading prefix first).
     */
    /** Adds ({@code delta} 1) or removes (-1) a {@code #} on the heading lines the selection touches. */
    private void changeHeadingLevel(int delta) {
        String text = editorPane.getText();
        HeadingLevel.Result r = HeadingLevel.change(text, editorPane.getSelectionStart(),
                editorPane.getSelectionEnd(), delta);
        if (r == null) return;
        OutlineSections.replaceText(editorPane, undoManager, text, r.text());
        if (r.selStart() == r.selEnd()) {
            editorPane.setCaretPosition(r.selStart());
        } else {
            editorPane.select(r.selStart(), r.selEnd());
        }
    }

    private void prefixCurrentLine(String prefix) {
        String fullText = editorPane.getText();
        int caret = editorPane.getCaretPosition();
        int lineStart = fullText.lastIndexOf('\n', caret - 1) + 1;
        int lineEnd = fullText.indexOf('\n', caret);
        if (lineEnd < 0) lineEnd = fullText.length();

        String line = fullText.substring(lineStart, lineEnd);
        // Strip existing heading prefix
        String stripped = line.replaceFirst("^#{1,6}\\s*", "");
        String result = prefix + stripped;

        editorPane.setSelectionStart(lineStart);
        editorPane.setSelectionEnd(lineEnd);
        editorPane.replaceSelection(result);
        editorPane.setCaretPosition(lineStart + result.length());
    }

    /**
     * Inserts a horizontal rule (---) on its own line below the current line.
     */
    private void insertHorizontalRule() {
        String fullText = editorPane.getText();
        int caret = editorPane.getCaretPosition();
        int lineEnd = fullText.indexOf('\n', caret);
        if (lineEnd < 0) lineEnd = fullText.length();

        editorPane.setCaretPosition(lineEnd);
        editorPane.replaceSelection("\n\n---\n");
    }

    /**
     * Inserts a footnote reference at the caret and appends the footnote definition
     * at the end of the document.
     */
    private void insertFootnote() {
        String fullText = editorPane.getText();
        // Find next available footnote number
        int num = 1;
        while (fullText.contains("[^" + num + "]")) num++;

        String ref = "[^" + num + "]";
        int caret = editorPane.getCaretPosition();
        editorPane.insert(ref, caret);

        // Append definition at end of document
        String def = "\n\n" + ref + ": ";
        editorPane.append(def);
        editorPane.setCaretPosition(editorPane.getText().length());
    }

    /**
     * Inserts a GitHub-style alert/callout blockquote for the given type
     * (e.g. NOTE, TIP, IMPORTANT, WARNING, CAUTION). If text is selected, the
     * selected line(s) become the callout body; otherwise an empty body line is
     * inserted and the caret is positioned ready for typing.
     *
     * @param type the uppercase callout type without brackets (e.g. "NOTE")
     */
    private void insertCallout(String type) {
        int selStart = editorPane.getSelectionStart();
        int selEnd = editorPane.getSelectionEnd();
        String fullText = editorPane.getText();

        int lineStart = fullText.lastIndexOf('\n', selStart - 1) + 1;
        int lineEnd = fullText.indexOf('\n', selEnd);
        if (lineEnd < 0) lineEnd = fullText.length();

        String selectedBlock = fullText.substring(lineStart, lineEnd);
        boolean hasContent = !selectedBlock.trim().isEmpty();

        StringBuilder sb = new StringBuilder();
        sb.append("> [!").append(type).append("]\n");

        int caretOffset;
        if (hasContent) {
            String[] lines = selectedBlock.split("\n", -1);
            for (String line : lines) {
                sb.append("> ").append(line).append("\n");
            }
            // Trim trailing newline if the original block had none
            if (!selectedBlock.endsWith("\n") && sb.charAt(sb.length() - 1) == '\n') {
                sb.setLength(sb.length() - 1);
            }
            caretOffset = sb.length();
        } else {
            sb.append("> ");
            caretOffset = sb.length();
        }

        String result = sb.toString();
        editorPane.setSelectionStart(lineStart);
        editorPane.setSelectionEnd(lineEnd);
        editorPane.replaceSelection(result);
        // Position the caret at the end of the body so the user can start typing.
        editorPane.setCaretPosition(lineStart + caretOffset);
    }

    /**
     * Wraps the selected text (or current line) in block delimiters on their own lines.
     * E.g., wrapping with "```\n" and "\n```" for fenced code blocks.
     */
    private void wrapBlock(String prefix, String suffix) {
        int start = editorPane.getSelectionStart();
        int end = editorPane.getSelectionEnd();
        String fullText = editorPane.getText();

        // If selection includes a trailing newline, back up so we don't
        // expand into the next line
        if (end > start && end <= fullText.length() && fullText.charAt(end - 1) == '\n') {
            end--;
        }

        // Expand to full lines
        int lineStart = fullText.lastIndexOf('\n', start - 1) + 1;
        int lineEnd = fullText.indexOf('\n', end);
        if (lineEnd < 0) lineEnd = fullText.length();

        String selected = fullText.substring(lineStart, lineEnd);
        String result = prefix + selected + suffix;

        editorPane.setSelectionStart(lineStart);
        editorPane.setSelectionEnd(lineEnd);
        editorPane.replaceSelection(result);
    }

    private void convertToList(String type) {
        int selStart = editorPane.getSelectionStart();
        int selEnd = editorPane.getSelectionEnd();
        String fullText = editorPane.getText();
        int lineStart = fullText.lastIndexOf('\n', selStart - 1) + 1;
        int lineEnd = fullText.indexOf('\n', selEnd);
        if (lineEnd < 0) lineEnd = fullText.length();

        String selectedBlock = fullText.substring(lineStart, lineEnd);
        String[] lines = selectedBlock.split("\n", -1);
        StringBuilder sb = new StringBuilder();
        int counter = 1;

        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) { sb.append("\n"); continue; }

            String content;
            String indent;
            java.util.regex.Matcher taskMatcher = java.util.regex.Pattern.compile("^(\\s*)[-*+]\\s+\\[[ xX]\\]\\s+(.*)$").matcher(line);
            java.util.regex.Matcher orderedMatcher = java.util.regex.Pattern.compile("^(\\s*)\\d+\\.\\s+(.*)$").matcher(line);
            java.util.regex.Matcher unorderedMatcher = java.util.regex.Pattern.compile("^(\\s*)[-*+]\\s+(.*)$").matcher(line);

            if (taskMatcher.matches()) { indent = taskMatcher.group(1); content = taskMatcher.group(2); }
            else if (orderedMatcher.matches()) { indent = orderedMatcher.group(1); content = orderedMatcher.group(2); }
            else if (unorderedMatcher.matches()) { indent = unorderedMatcher.group(1); content = unorderedMatcher.group(2); }
            else { content = trimmed; indent = " ".repeat(line.length() - line.stripLeading().length()); }

            switch (type) {
                case "ordered" -> sb.append(indent).append(counter++).append(". ").append(content).append("\n");
                case "unordered" -> sb.append(indent).append("- ").append(content).append("\n");
                case "task" -> sb.append(indent).append("- [ ] ").append(content).append("\n");
            }
        }

        String result = sb.toString();
        if (!selectedBlock.endsWith("\n") && result.endsWith("\n"))
            result = result.substring(0, result.length() - 1);
        editorPane.setSelectionStart(lineStart);
        editorPane.setSelectionEnd(lineEnd);
        editorPane.replaceSelection(result);
    }

    private static final java.util.regex.Pattern URL_LIKE = java.util.regex.Pattern.compile(
            "(?i)(?:[a-z][a-z0-9+.-]*://|mailto:|www\\.)\\S+");

    /**
     * Returns the selection as a URL if it looks like one (a scheme such as
     * {@code https://}, {@code mailto:}, or a {@code www.} host), otherwise null.
     * Surrounding whitespace and autolink angle brackets are removed, and
     * {@code www.} addresses get an {@code https://} prefix.
     */
    static String asUrl(String selection) {
        String s = selection.trim();
        if (s.length() > 2 && s.startsWith("<") && s.endsWith(">")) {
            s = s.substring(1, s.length() - 1).trim();
        }
        if (!URL_LIKE.matcher(s).matches()) return null;
        if (s.regionMatches(true, 0, "www.", 0, 4)) s = "https://" + s;
        return s;
    }

    private void showLinkDialog() {
        String selectedText = editorPane.getSelectedText();
        int selStart = editorPane.getSelectionStart();
        int selEnd = editorPane.getSelectionEnd();
        String fullText = editorPane.getText();

        String linkText = selectedText != null ? selectedText : "";
        String linkUri = "";
        String selectedUrl = selectedText != null ? asUrl(selectedText) : null;
        if (selectedUrl != null) {
            linkUri = selectedUrl;
            linkText = "";
        }
        int replaceStart = selStart, replaceEnd = selEnd;

        int searchFrom = Math.max(0, selStart - 200);
        int searchTo = Math.min(fullText.length(), selEnd + 200);
        String region = fullText.substring(searchFrom, searchTo);

        int idx = 0;
        while (idx < region.length()) {
            int bo = region.indexOf('[', idx);
            if (bo < 0) break;
            int bc = region.indexOf(']', bo + 1);
            if (bc < 0) break;
            if (bc + 1 < region.length() && region.charAt(bc + 1) == '(') {
                int pc = region.indexOf(')', bc + 2);
                if (pc >= 0) {
                    int absStart = searchFrom + bo, absEnd = searchFrom + pc + 1;
                    if (selStart < absEnd && selEnd > absStart) {
                        linkText = region.substring(bo + 1, bc);
                        linkUri = region.substring(bc + 2, pc);
                        replaceStart = absStart; replaceEnd = absEnd;
                        break;
                    }
                }
            }
            idx = bo + 1;
        }

        LinkDialog dialog = new LinkDialog(frame, linkText, linkUri);
        dialog.setVisible(true);
        if (dialog.isConfirmed()) {
            editorPane.setSelectionStart(replaceStart);
            editorPane.setSelectionEnd(replaceEnd);
            String text = dialog.getLinkText();
            String uri = dialog.getLinkUri().trim();
            editorPane.replaceSelection(text.isBlank()
                    ? "<" + uri + ">"
                    : "[" + text + "](" + uri + ")");
        }
    }

    private void showImageDialog() {
        String selectedText = editorPane.getSelectedText();
        int selStart = editorPane.getSelectionStart();
        int selEnd = editorPane.getSelectionEnd();
        String fullText = editorPane.getText();

        String altText = selectedText != null ? selectedText : "";
        String imgPath = "";
        String imgWidth = "";
        String imgHeight = "";
        boolean center = false;
        int replaceStart = selStart, replaceEnd = selEnd;

        int searchFrom = Math.max(0, selStart - 200);
        int searchTo = Math.min(fullText.length(), selEnd + 200);
        String region = fullText.substring(searchFrom, searchTo);

        int idx = 0;
        while (idx < region.length()) {
            int bb = region.indexOf("![", idx);
            if (bb < 0) break;
            int bc = region.indexOf(']', bb + 2);
            if (bc < 0) break;
            if (bc + 1 < region.length() && region.charAt(bc + 1) == '(') {
                int pc = region.indexOf(')', bc + 2);
                if (pc >= 0) {
                    int absStart = searchFrom + bb, absEnd = searchFrom + pc + 1;
                    // Check for {width=...} attribute after the closing paren
                    int attrEnd = absEnd;
                    int regionAttrStart = pc + 1;
                    if (regionAttrStart < region.length() && region.charAt(regionAttrStart) == '{') {
                        int braceClose = region.indexOf('}', regionAttrStart);
                        if (braceClose >= 0) {
                            String attrs = region.substring(regionAttrStart + 1, braceClose);
                            // Parse width=... from attributes
                            for (String attr : attrs.split("\\s+")) {
                                if (attr.startsWith("width=")) {
                                    imgWidth = attr.substring(6);
                                } else if (attr.startsWith("height=")) {
                                    imgHeight = attr.substring(7);
                                }
                            }
                            attrEnd = searchFrom + braceClose + 1;
                        }
                    }
                    // Check if wrapped in <div ...>...</div>
                    int divStart = absStart;
                    int divEnd = attrEnd;
                    // Look backwards for <div
                    String before = fullText.substring(Math.max(0, absStart - 100), absStart);
                    int divOpen = before.lastIndexOf("<div");
                    if (divOpen >= 0) {
                        int divOpenAbs = Math.max(0, absStart - 100) + divOpen;
                        int gtPos = fullText.indexOf('>', divOpenAbs);
                        if (gtPos >= 0 && gtPos < absStart) {
                            // Check for style="text-align: center;"
                            String divTag = fullText.substring(divOpenAbs, gtPos + 1);
                            if (divTag.contains("text-align: center") || divTag.contains("text-align:center")) {
                                center = true;
                            }
                            divStart = divOpenAbs;
                        }
                    }
                    // Look forwards for </div>
                    String after = fullText.substring(attrEnd, Math.min(fullText.length(), attrEnd + 50));
                    int divClose = after.indexOf("</div>");
                    if (divClose >= 0 && divStart < absStart) {
                        divEnd = attrEnd + divClose + 6;
                    }

                    if (selStart <= divEnd && selEnd >= divStart) {
                        altText = region.substring(bb + 2, bc);
                        imgPath = region.substring(bc + 2, pc);
                        replaceStart = divStart;
                        replaceEnd = divEnd;
                        break;
                    }
                }
            }
            idx = bb + 1;
        }

        ImageDialog dialog = new ImageDialog(frame, altText, imgPath, imgWidth, imgHeight, center, currentFile);
        dialog.setVisible(true);
        if (dialog.isConfirmed()) {
            String imgMarkdown = "![" + dialog.getAltText() + "](" + dialog.getImagePath() + ")";
            String width = dialog.getImageWidth();
            String height = dialog.getImageHeight();
            java.util.List<String> attrs = new java.util.ArrayList<>();
            if (!width.isEmpty()) {
                attrs.add("width=" + width);
            }
            if (!height.isEmpty()) {
                attrs.add("height=" + height);
            }
            if (!attrs.isEmpty()) {
                imgMarkdown += "{" + String.join(" ", attrs) + "}";
            }
            boolean dialogCenter = dialog.isCenter();

            String markdown;
            if (dialogCenter) {
                // Center: wrap in div
                markdown = "<div style=\"text-align: center;\">\n\n" + imgMarkdown + "\n\n</div>";
            } else {
                markdown = imgMarkdown;
            }
            editorPane.setSelectionStart(replaceStart);
            editorPane.setSelectionEnd(replaceEnd);
            editorPane.replaceSelection(markdown);
        }
    }

    private void showTableDialog() {
        String selectedText = editorPane.getSelectedText();
        String fullText = editorPane.getText();
        int replaceStart = editorPane.getSelectionStart();
        int replaceEnd = editorPane.getSelectionEnd();
        String tableText = selectedText;

        boolean inTable = false;
        if (selectedText != null && selectedText.contains("|")) {
            inTable = true;
        } else {
            int ls = fullText.lastIndexOf('\n', replaceStart - 1) + 1;
            int le = fullText.indexOf('\n', replaceStart);
            if (le < 0) le = fullText.length();
            if (fullText.substring(ls, le).contains("|")) inTable = true;
        }

        if (inTable) {
            int lineStart = fullText.lastIndexOf('\n', replaceStart - 1) + 1;
            int lineEnd = replaceEnd;
            int eol = fullText.indexOf('\n', lineEnd);
            if (eol >= 0) lineEnd = eol; else lineEnd = fullText.length();

            while (lineStart > 0) {
                int pls = fullText.lastIndexOf('\n', lineStart - 2) + 1;
                if (fullText.substring(pls, lineStart - 1).trim().contains("|")) lineStart = pls;
                else break;
            }
            while (lineEnd < fullText.length()) {
                int nle = fullText.indexOf('\n', lineEnd + 1);
                if (nle < 0) nle = fullText.length();
                if (fullText.substring(lineEnd, nle).trim().contains("|")) lineEnd = nle;
                else break;
            }
            tableText = fullText.substring(lineStart, lineEnd);
            replaceStart = lineStart; replaceEnd = lineEnd;
        }

        TableDialog dialog = new TableDialog(frame, tableText);
        dialog.setVisible(true);
        if (dialog.isConfirmed()) {
            String markdown = dialog.getMarkdownTable();
            if (replaceEnd < fullText.length()) {
                String after = fullText.substring(replaceEnd);
                if (after.startsWith("\n") || after.startsWith("\r\n")) {
                    if (markdown.endsWith("\n")) markdown = markdown.substring(0, markdown.length() - 1);
                }
            }
            editorPane.setSelectionStart(replaceStart);
            editorPane.setSelectionEnd(replaceEnd);
            editorPane.replaceSelection(markdown);
        }
    }

    // --- Line wrapping ---

    /**
     * Prompts for a maximum line length and wraps the selected text so that each
     * resulting line is shorter than that length. Words longer than the limit are
     * kept on their own line. Existing paragraph breaks (blank lines) are preserved.
     */
    private void wrapLines() {
        int selStart = editorPane.getSelectionStart();
        int selEnd = editorPane.getSelectionEnd();
        if (selStart == selEnd) return;

        String input = JOptionPane.showInputDialog(frame,
            Messages.get("msg.wrapLines.prompt"), Messages.get("msg.wrapLines.title"),
            JOptionPane.PLAIN_MESSAGE);
        if (input == null) return;
        input = input.trim();
        int maxLen;
        try {
            maxLen = Integer.parseInt(input);
        } catch (NumberFormatException ex) {
            maxLen = 80;
        }
        if (maxLen < 1) maxLen = 80;

        String selected = editorPane.getSelectedText();
        // Detect dominant line ending in the selection to preserve style.
        String nl = selected.contains("\r\n") ? "\r\n" : "\n";

        // Preserve paragraph structure: split on blank lines, wrap each paragraph.
        String normalized = selected.replace("\r\n", "\n").replace("\r", "\n");
        String[] paragraphs = normalized.split("\n\\s*\n", -1);
        StringBuilder out = new StringBuilder();
        for (int p = 0; p < paragraphs.length; p++) {
            if (p > 0) out.append(nl).append(nl);
            out.append(wrapParagraph(paragraphs[p], maxLen, nl));
        }

        editorPane.replaceSelection(out.toString());
    }

    private static String wrapParagraph(String paragraph, int maxLen, String nl) {
        String[] words = paragraph.trim().split("\\s+");
        StringBuilder result = new StringBuilder();
        StringBuilder line = new StringBuilder();
        for (String word : words) {
            if (word.isEmpty()) continue;
            if (line.length() == 0) {
                line.append(word);
            } else if (line.length() + 1 + word.length() < maxLen) {
                line.append(' ').append(word);
            } else {
                if (result.length() > 0) result.append(nl);
                result.append(line);
                line.setLength(0);
                line.append(word);
            }
        }
        if (line.length() > 0) {
            if (result.length() > 0) result.append(nl);
            result.append(line);
        }
        return result.toString();
    }

    /**
     * Removes CR and LF characters from the selected text, joining lines into a
     * single line. A space is inserted where lines are joined unless a space is
     * already adjacent on either side of the removed newline.
     * <p>
     * A dialog offers a "preserve paragraphs/headings" option. When enabled, any
     * run of two or more line breaks (a blank line) is treated as a paragraph
     * boundary and collapsed to a single blank line (double newline) instead of
     * being joined, so paragraphs and headings stay separated.
     */
    private void unwrapLines() {
        int selStart = editorPane.getSelectionStart();
        int selEnd = editorPane.getSelectionEnd();
        if (selStart == selEnd) return;

        javax.swing.JCheckBox preserveBox =
            new javax.swing.JCheckBox(Messages.get("dialog.unwrapLines.preserve"), true);
        int choice = JOptionPane.showConfirmDialog(frame, preserveBox,
            Messages.get("dialog.unwrapLines.title"),
            JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (choice != JOptionPane.OK_OPTION) return;
        boolean preserveParagraphs = preserveBox.isSelected();

        String selected = editorPane.getSelectedText();
        // Detect dominant line ending in the selection to preserve style for
        // paragraph separators.
        String nl = selected.contains("\r\n") ? "\r\n" : "\n";
        String paragraphBreak = nl + nl;

        StringBuilder out = new StringBuilder(selected.length());
        for (int i = 0; i < selected.length(); i++) {
            char c = selected.charAt(i);
            if (c == '\r' || c == '\n') {
                // Consume a run of consecutive CR/LF characters, counting how many
                // logical line breaks it represents (a "\r\n" pair counts as one).
                int breakCount = 0;
                while (i < selected.length()
                        && (selected.charAt(i) == '\r' || selected.charAt(i) == '\n')) {
                    if (selected.charAt(i) == '\r' && i + 1 < selected.length()
                            && selected.charAt(i + 1) == '\n') {
                        i++; // skip the paired LF so "\r\n" counts once
                    }
                    breakCount++;
                    i++;
                }
                i--; // compensate for the outer loop increment

                if (preserveParagraphs && breakCount >= 2) {
                    // Blank line(s) separate paragraphs/headings: keep them as a
                    // single paragraph break. Trim any trailing space we may have
                    // added from a previous join.
                    while (out.length() > 0 && out.charAt(out.length() - 1) == ' ') {
                        out.setLength(out.length() - 1);
                    }
                    out.append(paragraphBreak);
                } else {
                    // Join lines: insert a space unless one is already adjacent.
                    boolean spaceBefore = out.length() > 0 && out.charAt(out.length() - 1) == ' ';
                    boolean afterParagraphBreak = out.length() >= nl.length()
                        && out.substring(out.length() - nl.length()).equals(nl);
                    boolean spaceAfter = i + 1 < selected.length() && selected.charAt(i + 1) == ' ';
                    if (!spaceBefore && !spaceAfter && !afterParagraphBreak) {
                        out.append(' ');
                    }
                }
            } else {
                out.append(c);
            }
        }

        editorPane.replaceSelection(out.toString());
    }

    /** Enables or disables a component and all of its descendants. */
    private static void setEnabledDeep(Component c, boolean enabled) {
        c.setEnabled(enabled);
        if (c instanceof Container container) {
            for (Component child : container.getComponents()) setEnabledDeep(child, enabled);
        }
    }

    /** A line to be sorted together with its sort key parts. */
    private record SortRow(String line, java.util.List<String> key) {}

    /**
     * Sorts the selected lines. A dialog offers numeric sorting, ignoring whitespace,
     * case-insensitive comparison, and an optional regex ("Using pattern") that selects
     * the part of each line used as the sort key: either the entire match or specific
     * groups (\1 \2 ...) compared in the order given. Lines that don't match the pattern
     * are kept, in their original order, after the sorted lines.
     */
    private void sortLines() {
        if (editorPane.getSelectionStart() == editorPane.getSelectionEnd()) return;

        JCheckBox numericBox = new JCheckBox(Messages.get("dialog.sortLines.numeric"));
        JCheckBox whitespaceBox = new JCheckBox(Messages.get("dialog.sortLines.ignoreWhitespace"));
        JCheckBox caseBox = new JCheckBox(Messages.get("dialog.sortLines.ignoreCase"));
        JCheckBox patternBox = new JCheckBox(Messages.get("dialog.sortLines.usePattern"));
        JLabel patternLabel = new JLabel(Messages.get("dialog.sortLines.pattern"));
        JTextField patternField = new JTextField(24);
        JRadioButton entireRadio = new JRadioButton(Messages.get("dialog.sortLines.entireMatch"), true);
        JRadioButton groupsRadio = new JRadioButton(Messages.get("dialog.sortLines.matchedGroups"));
        ButtonGroup radioGroup = new ButtonGroup();
        radioGroup.add(entireRadio);
        radioGroup.add(groupsRadio);
        JLabel groupsLabel = new JLabel(Messages.get("dialog.sortLines.groups"));
        JTextField groupsField = new JTextField("\\1", 10);

        JPanel patternFieldPanel = FindDialog.buildRecentsField(patternField,
                preferences::getSortPatternRecents, preferences::addSortPatternRecent,
                preferences::removeSortPatternRecent, preferences);
        Runnable updateEnabled = () -> {
            boolean usePattern = patternBox.isSelected();
            patternLabel.setEnabled(usePattern);
            setEnabledDeep(patternFieldPanel, usePattern);
            entireRadio.setEnabled(usePattern);
            groupsRadio.setEnabled(usePattern);
            boolean groups = usePattern && groupsRadio.isSelected();
            groupsLabel.setEnabled(groups);
            groupsField.setEnabled(groups);
        };
        patternBox.addActionListener(e -> updateEnabled.run());
        entireRadio.addActionListener(e -> updateEnabled.run());
        groupsRadio.addActionListener(e -> updateEnabled.run());
        updateEnabled.run();

        JPanel panel = new JPanel();
        panel.setLayout(new BoxLayout(panel, BoxLayout.Y_AXIS));
        JPanel patternRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        patternRow.add(patternLabel);
        patternRow.add(patternFieldPanel);
        JPanel groupsRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        groupsRow.add(Box.createHorizontalStrut(20));
        groupsRow.add(groupsLabel);
        groupsRow.add(groupsField);
        JPanel entireRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        entireRow.add(Box.createHorizontalStrut(20));
        entireRow.add(entireRadio);
        JPanel groupsRadioRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        groupsRadioRow.add(Box.createHorizontalStrut(20));
        groupsRadioRow.add(groupsRadio);
        for (JComponent c : new JComponent[] {numericBox, whitespaceBox, caseBox, patternBox,
                patternRow, entireRow, groupsRadioRow, groupsRow}) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            panel.add(c);
        }

        java.util.regex.Pattern pattern = null;
        java.util.List<Integer> groupRefs = new ArrayList<>();
        while (true) {
            int choice = JOptionPane.showConfirmDialog(frame, panel,
                    Messages.get("dialog.sortLines.title"),
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (choice != JOptionPane.OK_OPTION) return;
            pattern = null;
            groupRefs.clear();
            if (!patternBox.isSelected()) break;
            try {
                pattern = java.util.regex.Pattern.compile(patternField.getText());
            } catch (java.util.regex.PatternSyntaxException ex) {
                JOptionPane.showMessageDialog(frame,
                        Messages.get("dialog.sortLines.invalidPattern", ex.getDescription()),
                        Messages.get("dialog.sortLines.title"), JOptionPane.WARNING_MESSAGE);
                continue;
            }
            if (!groupsRadio.isSelected()) break;
            java.util.regex.Matcher refs = java.util.regex.Pattern.compile("\\\\(\\d+)").matcher(groupsField.getText());
            int groupCount = pattern.matcher("").groupCount();
            boolean valid = true;
            while (refs.find()) {
                int n = Integer.parseInt(refs.group(1));
                if (n > groupCount) { valid = false; break; }
                groupRefs.add(n);
            }
            if (valid && !groupRefs.isEmpty()) break;
            JOptionPane.showMessageDialog(frame,
                    Messages.get("dialog.sortLines.invalidGroups", groupCount),
                    Messages.get("dialog.sortLines.title"), JOptionPane.WARNING_MESSAGE);
        }

        final boolean numeric = numericBox.isSelected();
        final boolean ignoreWs = whitespaceBox.isSelected();
        final boolean ignoreCase = caseBox.isSelected();

        String selected = editorPane.getSelectedText();
        String nl = selected.contains("\r\n") ? "\r\n" : (selected.contains("\r") && !selected.contains("\n") ? "\r" : "\n");
        String normalized = selected.replace("\r\n", "\n").replace("\r", "\n");
        boolean trailingBreak = normalized.endsWith("\n");
        if (trailingBreak) normalized = normalized.substring(0, normalized.length() - 1);
        String[] lines = normalized.split("\n", -1);

        java.util.List<SortRow> matched = new ArrayList<>();
        java.util.List<String> unmatched = new ArrayList<>();
        for (String line : lines) {
            java.util.List<String> key;
            if (pattern == null) {
                key = java.util.List.of(line);
            } else {
                java.util.regex.Matcher lm = pattern.matcher(line);
                if (!lm.find()) {
                    unmatched.add(line);
                    continue;
                }
                if (groupRefs.isEmpty()) {
                    key = java.util.List.of(lm.group());
                } else {
                    key = new ArrayList<>();
                    for (int g : groupRefs) {
                        String v = lm.group(g);
                        key.add(v == null ? "" : v);
                    }
                }
            }
            if (ignoreWs) {
                java.util.List<String> stripped = new ArrayList<>();
                for (String part : key) stripped.add(part.replaceAll("\\s+", ""));
                key = stripped;
            }
            matched.add(new SortRow(line, key));
        }

        java.util.regex.Pattern numberPattern = java.util.regex.Pattern.compile("[-+]?\\d+(?:\\.\\d+)?");
        matched.sort((a, b) -> {
            for (int i = 0; i < a.key().size(); i++) {
                String x = a.key().get(i);
                String y = b.key().get(i);
                int c = 0;
                if (numeric) {
                    java.util.regex.Matcher mx = numberPattern.matcher(x);
                    java.util.regex.Matcher my = numberPattern.matcher(y);
                    boolean hx = mx.find();
                    boolean hy = my.find();
                    if (hx && hy) {
                        c = new java.math.BigDecimal(mx.group()).compareTo(new java.math.BigDecimal(my.group()));
                    } else if (hx != hy) {
                        c = hx ? -1 : 1; // lines without a number sort last
                    } else {
                        c = ignoreCase ? x.compareToIgnoreCase(y) : x.compareTo(y);
                    }
                } else {
                    c = ignoreCase ? x.compareToIgnoreCase(y) : x.compareTo(y);
                }
                if (c != 0) return c;
            }
            return 0;
        });

        StringBuilder out = new StringBuilder(selected.length());
        boolean first = true;
        for (SortRow row : matched) {
            if (!first) out.append(nl);
            out.append(row.line());
            first = false;
        }
        for (String line : unmatched) {
            if (!first) out.append(nl);
            out.append(line);
            first = false;
        }
        if (trailingBreak) out.append(nl);
        editorPane.replaceSelection(out.toString());
    }

    // --- Dialogs ---

    private void gotoLine() {
        int totalLines = editorPane.getLineCount();
        String input = JOptionPane.showInputDialog(frame,
            Messages.get("msg.goToLine.prompt", totalLines), Messages.get("msg.goToLine.title"), JOptionPane.PLAIN_MESSAGE);
        if (input == null || input.trim().isEmpty()) return;
        try {
            int line = Integer.parseInt(input.trim());
            if (line < 1) line = 1;
            if (line > totalLines) line = totalLines;
            int offset = editorPane.getLineStartOffset(line - 1);
            editorPane.setCaretPosition(offset);
            editorPane.requestFocusInWindow();
        } catch (NumberFormatException ex) {
            JOptionPane.showMessageDialog(frame, Messages.get("msg.invalidLineNumber"), Messages.get("menu.search.goToLine"), JOptionPane.WARNING_MESSAGE);
        } catch (javax.swing.text.BadLocationException ex) {
            // Silently fail
        }
    }

    private void findInPreview() {
        String selected = editorPane.getSelectedText();
        if (selected == null || selected.trim().isEmpty()) return;
        // Strip markdown markup for plain text search
        String plainText = stripMarkup(selected.trim());
        previewPanel.findInPreview(plainText);
    }

    private void findInSource(String text) {
        if (text == null || text.trim().isEmpty()) return;
        String searchText = text.trim();
        String content = editorPane.getText();
        // Search for the plain text in the source
        int idx = content.indexOf(searchText);
        if (idx < 0) {
            // Try case-insensitive
            idx = content.toLowerCase().indexOf(searchText.toLowerCase());
        }
        if (idx >= 0) {
            editorPane.setCaretPosition(idx);
            editorPane.moveCaretPosition(idx + searchText.length());
            editorPane.requestFocusInWindow();
        }
    }

    /**
     * Opens a GitHub-style relative Markdown link, e.g. {@code other.md} or
     * {@code docs/other.md#section}. The path is resolved relative to the current
     * file's directory. If an optional {@code #ref} fragment is present, the
     * opened document is scrolled to the matching heading.
     *
     * @param linkTarget the raw href from the preview (path with optional #fragment)
     */
    private void openMarkdownLink(String linkTarget) {
        if (linkTarget == null || linkTarget.trim().isEmpty()) return;

        // Split off an optional #fragment reference.
        String path = linkTarget;
        String ref = null;
        int hash = linkTarget.indexOf('#');
        if (hash >= 0) {
            path = linkTarget.substring(0, hash);
            ref = linkTarget.substring(hash + 1);
        }
        path = path.trim();
        if (path.isEmpty()) {
            // Pure fragment (e.g. "#section") — treat as internal anchor.
            if (ref != null && !ref.isEmpty()) navigateToAnchor(ref);
            return;
        }

        // Decode percent-encoding (spaces etc.) that may appear in hrefs.
        try {
            path = java.net.URLDecoder.decode(path, StandardCharsets.UTF_8);
        } catch (Exception ignore) {
            // Use the raw path if decoding fails.
        }

        // Resolve relative to the current file's directory, applying an
        // .html -> .md fallback: a link to a missing .html opens the sibling .md
        // when one exists.
        File baseDir = (currentFile != null) ? currentFile.getParentFile() : null;
        final File resolved = LinkValidator.resolveLocalFileWithHtmlFallback(baseDir, path);
        if (resolved == null || !resolved.exists()) {
            String shown = (resolved != null) ? resolved.getPath() : path;
            JOptionPane.showMessageDialog(frame,
                Messages.get("msg.linkFileNotFound", shown),
                Messages.get("menu.file.open"), JOptionPane.WARNING_MESSAGE);
            return;
        }

        // If the resolved file is an .html/.htm that genuinely exists (no .md
        // fallback applied), open it in the system browser as before.
        if (LinkValidator.isHtmlFile(resolved.getName())) {
            try {
                java.awt.Desktop.getDesktop().browse(resolved.toURI());
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(frame,
                    Messages.get("msg.linkFileNotFound", resolved.getPath()),
                    Messages.get("menu.file.open"), JOptionPane.WARNING_MESSAGE);
            }
            return;
        }

        // Any other kind of file (.asc, .pdf, images, ...): open with the system's
        // default application instead of loading it into the editor.
        String lowerName = resolved.getName().toLowerCase();
        boolean editable = LinkValidator.isMarkdownFile(lowerName) || lowerName.endsWith(".txt")
                || lowerName.endsWith(".textbundle") || lowerName.endsWith(".textpack");
        if (!editable) {
            try {
                java.awt.Desktop.getDesktop().open(resolved);
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(frame,
                    Messages.get("msg.linkFileNotFound", resolved.getPath()),
                    Messages.get("menu.file.open"), JOptionPane.WARNING_MESSAGE);
            }
            return;
        }

        // Already open in a window (this one included): bring that window forward with the
        // editor focused, and go to the #reference heading if there is one
        EditorWindow existing = findOpenWindow(resolved);
        if (existing != null) {
            if (ref != null && !ref.isEmpty()) existing.navigateToAnchor(ref);
            if (existing != this) switchToWindow(existing);
            return;
        }

        // Markdown (either a direct .md link or the .html -> .md fallback): open
        // in the editor and optionally jump to the #reference heading.
        EditorWindow opened = openFileInWindow(resolved);
        if (opened != null && ref != null && !ref.isEmpty()) {
            final String anchor = ref;
            // Move the editor caret now; the preview scroll is deferred inside
            // navigateToAnchorAfterOpen until the preview finishes rendering.
            SwingUtilities.invokeLater(() -> opened.navigateToAnchorAfterOpen(anchor));
        }
    }

    /**
     * Navigates to a heading in the source that corresponds to the given anchor fragment.
     * The anchor is a slug (e.g., "file-menu-items") generated from the heading text.
     * This method searches for a markdown heading line whose slug matches the anchor,
     * performing a case-insensitive comparison.
     */
    private void navigateToAnchor(String anchor) {
        int[] match = findAnchorOffset(anchor);
        if (match == null) return;
        int offset = match[0];
        int lineLength = match[1];
        // Remember our current preview position so the user can "Go Back".
        pushNavigationLocation(lastPreviewScrollRatio);
        // Disconnect synchronized scrolling so the two panes can be
        // positioned independently at the jump target.
        disconnectSyncScroll();
        editorPane.setCaretPosition(offset);
        editorPane.moveCaretPosition(offset + lineLength);
        // Move both panes: scroll editor to the caret and the preview
        // to the corresponding anchor.
        scrollEditorToCaret();
        previewPanel.scrollToAnchor(anchor);
        // Keep focus on the preview (where the link was clicked) so menu
        // accelerators such as "Go Back" (Cmd/Ctrl+K) remain active.
        previewPanel.requestPreviewFocus();
    }

    /**
     * Navigates to an anchor in a document that was just opened (e.g. via a
     * GitHub-style {@code other.md#section} link). Moves the editor caret to the
     * heading immediately and defers the preview scroll until the preview has
     * finished rendering the newly loaded content.
     */
    private void navigateToAnchorAfterOpen(String anchor) {
        int[] match = findAnchorOffset(anchor);
        if (match == null) return;
        int offset = match[0];
        int lineLength = match[1];
        disconnectSyncScroll();
        editorPane.setCaretPosition(offset);
        editorPane.moveCaretPosition(offset + lineLength);
        scrollEditorToCaret();
        // The preview may still be loading the just-opened file; scroll when ready.
        previewPanel.scrollToAnchorWhenReady(anchor);
        // Keep focus on the preview so menu accelerators (e.g. Go Back) stay active.
        previewPanel.requestPreviewFocus();
    }

    /**
     * Finds the source heading matching the given anchor slug.
     *
     * @return a two-element array {@code [offset, lineLength]} for the heading
     *         line, or {@code null} if no heading matches.
     */
    private int[] findAnchorOffset(String anchor) {
        if (anchor == null || anchor.trim().isEmpty()) return null;
        String content = editorPane.getText();
        String[] lines = content.split("\n", -1);
        int offset = 0;
        for (String line : lines) {
            // Check if this line is a markdown heading (# ... through ###### ...)
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(#{1,6})\\s+(.+)").matcher(line);
            if (m.matches()) {
                String headingText = m.group(2).trim();
                // Generate slug the same way HeadingAnchorExtension does:
                // lowercase, replace spaces/special chars with hyphens, remove non-alphanumeric except hyphens
                String slug = headingText.toLowerCase()
                        .replaceAll("[^\\p{L}\\p{N}\\s-]", "")
                        .trim()
                        .replaceAll("\\s+", "-");
                if (slug.equalsIgnoreCase(anchor)) {
                    return new int[]{offset, line.length()};
                }
            }
            offset += line.length() + 1; // +1 for the newline
        }
        return null;
    }

    /** Pushes a preview scroll ratio onto the "Go Back" stack and updates menu state. */
    private void pushNavigationLocation(double previewRatio) {
        navigationBackStack.push(previewRatio);
        updateGoBackState();
    }

    /**
     * Returns both panes to the position saved before the last internal link
     * jump: scrolls the preview back to the stored ratio and syncs the editor
     * to the same relative position.
     */
    private void goBack() {
        if (navigationBackStack.isEmpty()) return;
        double ratio = navigationBackStack.pop();
        ratio = Math.max(0.0, Math.min(1.0, ratio));
        // Disconnect synchronized scrolling and move both panes to the saved spot.
        disconnectSyncScroll();
        previewPanel.scrollToRatio(ratio);
        JScrollBar editorVScroll = editorPanel.getScrollPane().getVerticalScrollBar();
        int max = editorVScroll.getMaximum() - editorVScroll.getVisibleAmount();
        if (max > 0) {
            editorVScroll.setValue((int) (max * ratio));
        }
        updateGoBackState();
    }

    /**
     * Turns off synchronized scrolling (if enabled) so link navigation and
     * Go Back can position the editor and preview independently. Mirrors the
     * toolbar toggle's "off" visual state.
     */
    private void disconnectSyncScroll() {
        if (!syncScrollEnabled) return;
        syncScrollEnabled = false;
        if (syncScrollToggle != null) {
            syncScrollToggle.setSelected(false);
            syncScrollToggle.setBackground(null);
            syncScrollToggle.setContentAreaFilled(false);
        }
    }

    /** Ensures the editor viewport scrolls to show the current caret position. */
    private void scrollEditorToCaret() {
        try {
            java.awt.geom.Rectangle2D r = editorPane.modelToView2D(editorPane.getCaretPosition());
            if (r != null) {
                // Place the target line near the top of the viewport.
                java.awt.Rectangle view = new java.awt.Rectangle(
                        (int) r.getX(), (int) r.getY(), (int) r.getWidth(),
                        editorPanel.getScrollPane().getViewport().getHeight());
                editorPane.scrollRectToVisible(view);
            }
        } catch (javax.swing.text.BadLocationException ex) {
            // Ignore — best-effort scroll.
        }
    }

    /** Enables/disables the Go Back menu item based on the back-stack. */
    private void updateGoBackState() {
        if (goBackItem != null) {
            goBackItem.setEnabled(!navigationBackStack.isEmpty());
        }
    }

    /** Strips common markdown markup from text for plain text matching. */
    private static String stripMarkup(String text) {
        // Remove bold/italic markers
        String result = text.replaceAll("\\*{1,3}([^*]+)\\*{1,3}", "$1");
        // Remove strikethrough
        result = result.replaceAll("~~([^~]+)~~", "$1");
        // Remove inline code
        result = result.replaceAll("`([^`]+)`", "$1");
        // Remove link syntax [text](url)
        result = result.replaceAll("\\[([^]]+)]\\([^)]+\\)", "$1");
        // Remove image syntax ![alt](url)
        result = result.replaceAll("!\\[([^]]*)]\\([^)]+\\)", "$1");
        // Remove heading markers
        result = result.replaceAll("^#{1,6}\\s+", "");
        return result.trim();
    }

    private void showFindDialog() {
        if (findDialog == null) findDialog = new FindDialog(frame, editorPane, preferences);
        findDialog.setVisible(true);
        findDialog.toFront();
        findDialog.focusSearchField();
    }

    private void showReplaceDialog() {
        if (replaceDialog == null) replaceDialog = new ReplaceDialog(frame, editorPane, preferences);
        replaceDialog.setVisible(true);
        replaceDialog.toFront();
        replaceDialog.focusSearchField();
    }

    public void showAboutDialog() {
        AboutDialog.show(frame, preferences);
    }

    /**
     * Sends the current selection, or the whole document if nothing is selected, to the AI
     * assistant with a request to improve the writing. Reveals the AI panel and reuses the
     * existing chat/diff-apply pipeline, so the suggested rewrite arrives with the normal
     * Allow/Reject change buttons.
     * <p>
     * With a selection, only the selected text is sent, never the rest of the document: the
     * AI is given the selection as "the document", and what it returns replaces the selection.
     */
    private void improveWriting() {
        if (aiChatPanel == null) return;

        // Reveal the AI panel if it is currently hidden.
        if (!aiVisible) {
            aiToggle.setSelected(true);
            toggleAI();
        }

        int selStart = editorPane.getSelectionStart();
        int selEnd = editorPane.getSelectionEnd();
        if (selStart == selEnd) {
            aiChatPanel.submitPrompt(Messages.get("ai.improveWriting.document"));
        } else {
            aiChatPanel.submitPrompt(Messages.get("ai.improveWriting.selection"),
                    new SelectionScope(editorPane, currentFile != null ? currentFile.getAbsolutePath() : null,
                            editorPane.getSelectedText(), selStart,
                            () -> JOptionPane.showMessageDialog(frame, Messages.get("ai.improveWriting.changed"),
                                    Messages.get("menu.edit.improveWriting"), JOptionPane.WARNING_MESSAGE)));
        }
    }

    public void showPreferencesDialog() {        PreferencesDialog dialog = new PreferencesDialog(frame, preferences);
        dialog.setVisible(true);
        if (dialog.isConfirmed()) {
            String oldUiLang = preferences.getUiLanguage();
            dialog.applyTo(preferences);
            preferences.save();
            editorPanel.applyPreferences(preferences);
            previewPanel.forceFullReload();
            updatePreview();
            // The settings are shared, so the other windows' previews pick up a new stylesheet too
            for (EditorWindow other : openInstances) {
                if (other != this) {
                    other.previewPanel.forceFullReload();
                    other.updatePreview();
                }
            }
            // Notify user if UI language changed (requires restart)
            String newUiLang = preferences.getUiLanguage();
            if (!oldUiLang.equals(newUiLang)) {
                JOptionPane.showMessageDialog(frame,
                        Messages.get("dialog.prefs.restartRequired"),
                        Messages.get("dialog.prefs.title"),
                        JOptionPane.INFORMATION_MESSAGE);
            }
            // Update spell check language if changed
            if (spellCheckController != null) {
                String newLang = preferences.getSpellCheckLanguage();
                if (!newLang.equals(spellCheckController.getLanguage())) {
                    spellCheckController.setLanguage(newLang);
                }
                // Update extended style checks (PICKY level) if changed
                if (spellCheckController.isStyleChecksEnabled() != preferences.isStyleChecks()) {
                    spellCheckController.setStyleChecksEnabled(preferences.isStyleChecks());
                }
            }
            // Update toolbar toggle button highlight colors
            Color hlColor = preferences.getButtonHighlightColorObj();
            if (wordWrapToggle.isSelected()) wordWrapToggle.setBackground(hlColor);
            if (hiddenCharsToggle.isSelected()) hiddenCharsToggle.setBackground(hlColor);
            if (spellCheckToggle.isSelected()) spellCheckToggle.setBackground(hlColor);
            if (syncScrollToggle.isSelected()) syncScrollToggle.setBackground(hlColor);
            if (previewToggle.isSelected()) previewToggle.setBackground(hlColor);
            if (aiToggle.isSelected()) aiToggle.setBackground(hlColor);
        }
    }

    public void showAiSettingsDialog() {
        AIChatPreferencesDialog dialog = new AIChatPreferencesDialog(frame, aiPreferences);
        dialog.setVisible(true);
        if (dialog.isConfirmed()) {
            dialog.applyTo(aiPreferences);
            aiPreferences.setUserPromptColor(dialog.getSelectedUserPromptColor());
            aiPreferences.setUserTextColor(dialog.getSelectedUserTextColor());
            aiPreferences.setAiResponseColor(dialog.getSelectedAiResponseColor());
            aiPreferences.setAiTextColor(dialog.getSelectedAiTextColor());
            aiPreferences.save();
            if (aiChatPanel != null) {
                aiChatPanel.setLlmClient(LLMClientFactory.create(aiPreferences));
                aiChatPanel.updateFont();
            }
        }
    }

    public void showLicenseDialog() {
        LicenseDialog.show(frame, preferences);
    }

    private void checkForUpdates() {
        new Thread(() -> {
            try {
                java.net.http.HttpClient client = java.net.http.HttpClient.newBuilder()
                        .followRedirects(java.net.http.HttpClient.Redirect.NORMAL)
                        .build();
                java.net.http.HttpRequest request = java.net.http.HttpRequest.newBuilder()
                        .uri(java.net.URI.create("https://api.github.com/repos/richlesh/PurplePlatypus/releases/latest"))
                        .header("Accept", "application/vnd.github+json")
                        .GET()
                        .build();
                java.net.http.HttpResponse<String> response = client.send(request,
                        java.net.http.HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() == 200) {
                    String body = response.body();
                    // Extract tag_name from JSON response
                    String tagName = extractJsonString(body, "tag_name");
                    if (tagName != null) {
                        String remoteVersion = tagName.startsWith("v") ? tagName.substring(1) : tagName;
                        String currentVersion = AppVersion.get();
                        if (isNewerVersion(remoteVersion, currentVersion)) {
                            javax.swing.SwingUtilities.invokeLater(() -> {
                                try { java.awt.Desktop.getDesktop().browse(
                                        java.net.URI.create("https://github.com/richlesh/PurplePlatypus/releases")); }
                                catch (Exception ex) { /* ignore */ }
                            });
                        } else {
                            javax.swing.SwingUtilities.invokeLater(() ->
                                JOptionPane.showMessageDialog(frame,
                                    Messages.get("msg.updateLatest"),
                                    Messages.get("msg.updateLatestTitle"),
                                    JOptionPane.INFORMATION_MESSAGE));
                        }
                    } else {
                        showUpdateError();
                    }
                } else {
                    showUpdateError();
                }
            } catch (Exception ex) {
                showUpdateError();
            }
        }).start();
    }

    private void showUpdateError() {
        javax.swing.SwingUtilities.invokeLater(() ->
            JOptionPane.showMessageDialog(frame,
                Messages.get("msg.updateError"),
                Messages.get("msg.updateErrorTitle"),
                JOptionPane.WARNING_MESSAGE));
    }

    /**
     * Compares two version strings (e.g. "1.8.0" vs "1.9.0").
     * Returns true if remote is newer than current.
     */
    private static boolean isNewerVersion(String remote, String current) {
        String[] remoteParts = remote.split("\\.");
        String[] currentParts = current.split("\\.");
        int length = Math.max(remoteParts.length, currentParts.length);
        for (int i = 0; i < length; i++) {
            int r = i < remoteParts.length ? parseVersionPart(remoteParts[i]) : 0;
            int c = i < currentParts.length ? parseVersionPart(currentParts[i]) : 0;
            if (r > c) return true;
            if (r < c) return false;
        }
        return false;
    }

    private static int parseVersionPart(String part) {
        try { return Integer.parseInt(part.replaceAll("[^0-9]", "")); }
        catch (NumberFormatException e) { return 0; }
    }

    /**
     * Simple JSON string extraction — finds "key":"value" and returns value.
     */
    private static String extractJsonString(String json, String key) {
        String search = "\"" + key + "\"";
        int idx = json.indexOf(search);
        if (idx < 0) return null;
        idx = json.indexOf(":", idx + search.length());
        if (idx < 0) return null;
        idx = json.indexOf("\"", idx + 1);
        if (idx < 0) return null;
        int end = json.indexOf("\"", idx + 1);
        if (end < 0) return null;
        return json.substring(idx + 1, end);
    }

    // --- Static helpers ---

    /**
     * The open window showing {@code file}, or null. Paths are compared after resolving
     * {@code ..}, symbolic links and letter case the way the file system does, and a
     * {@code .textbundle} folder matches the window showing its {@code text.md}.
     */
    static EditorWindow findOpenWindow(File file) {
        for (EditorWindow w : openInstances) {
            if (w.currentFile != null && w.frame.isDisplayable() && sameDocument(w.currentFile, file)) return w;
        }
        return null;
    }

    /** True if a link to {@code linked} opens the document saved as {@code open} (see {@link #findOpenWindow}). */
    static boolean sameDocument(File open, File linked) {
        File target = linked;
        if (target.isDirectory() && target.getName().toLowerCase().endsWith(".textbundle")) {
            File md = new File(target, "text.md");
            target = md.exists() ? md : new File(target, "text.markdown");
        }
        return canonical(open).equals(canonical(target));
    }

    private static File canonical(File f) {
        try {
            return f.getCanonicalFile();
        } catch (IOException ex) {
            return f.getAbsoluteFile().toPath().normalize().toFile();
        }
    }

    public static EditorWindow openFileInWindow(File file) {
        try {
            File actualFile = file;
            boolean isTextPack = false;
            // If it's a .textbundle directory, open text.md inside it
            if (file.isDirectory() && file.getName().toLowerCase().endsWith(".textbundle")) {
                actualFile = new File(file, "text.md");
                if (!actualFile.exists()) {
                    // Try text.markdown as fallback
                    actualFile = new File(file, "text.markdown");
                }
                if (!actualFile.exists()) return null;
            } else if (file.isFile() && file.getName().toLowerCase().endsWith(".textpack")) {
                // Unzip TextPack to temp directory
                java.nio.file.Path tempDir = Files.createTempDirectory("textpack_");
                try (java.util.zip.ZipInputStream zis = new java.util.zip.ZipInputStream(
                        Files.newInputStream(file.toPath()))) {
                    java.util.zip.ZipEntry entry;
                    while ((entry = zis.getNextEntry()) != null) {
                        java.nio.file.Path destPath = tempDir.resolve(entry.getName()).normalize();
                        if (!destPath.startsWith(tempDir)) continue; // zip slip guard
                        if (entry.isDirectory()) {
                            Files.createDirectories(destPath);
                        } else {
                            Files.createDirectories(destPath.getParent());
                            Files.copy(zis, destPath, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        }
                        zis.closeEntry();
                    }
                }
                actualFile = tempDir.resolve("text.md").toFile();
                if (!actualFile.exists()) actualFile = tempDir.resolve("text.markdown").toFile();
                if (!actualFile.exists()) return null;
                isTextPack = true;
            }
            String content = new String(Files.readAllBytes(actualFile.toPath()), StandardCharsets.UTF_8);
            final File fileToOpen = actualFile;
            final boolean textPack = isTextPack;
            // Always open in a new window unless an empty untitled window exists
            for (EditorWindow instance : openInstances) {
                if (!instance.dirty && instance.currentFile == null) {
                    instance.loadFileContent(fileToOpen, content);
                    if (textPack) {
                        instance.textPackSource = true;
                        instance.saveItem.setEnabled(false);
                    }
                    return instance;
                }
            }
            EditorWindow newWindow = new EditorWindow();
            newWindow.loadFileContent(fileToOpen, content);
            if (textPack) {
                newWindow.textPackSource = true;
                newWindow.saveItem.setEnabled(false);
            }
            return newWindow;
        } catch (IOException ex) {
            // Silently fail
        }
        return null;
    }

    public static EditorWindow getActiveInstance() {
        for (Window w : Window.getWindows()) {
            if (w instanceof JFrame && w.isDisplayable()) {
                for (EditorWindow instance : openInstances) {
                    if (instance.frame == w && w.isFocused()) return instance;
                }
            }
        }
        for (EditorWindow instance : openInstances) {
            if (instance.frame.isDisplayable()) return instance;
        }
        return null;
    }
}
