/*
 * (c) 2026 Glowing Cat Software
 */
package com.glowingcat;

import javax.swing.*;
import javax.swing.event.TreeExpansionEvent;
import javax.swing.event.TreeExpansionListener;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import javax.swing.tree.TreePath;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The outline sidebar: the document's headings as a tree. Click a heading to go to it; drag a
 * heading to move its section (see {@link OutlineSections}).
 */
final class OutlinePanel extends JPanel {

    /** What the outline asks of the editor. */
    interface Listener {
        /** The user chose a heading; {@code focusEditor} is true after a mouse click. */
        void goTo(int line, boolean focusEditor);

        /** The user dropped a heading; returns false if the move was refused. */
        boolean move(int srcLine, int parentLine, int childIndex);
    }

    private static final DataFlavor HEADING_FLAVOR = new DataFlavor(Integer.class, "Outline heading line");

    private final JTree tree = new JTree(new DefaultTreeModel(new DefaultMutableTreeNode()));
    private final CardLayout cards = new CardLayout();
    private final JPanel cardPanel = new JPanel(cards);
    private final Listener listener;

    private String snapshot;
    private OutlineParser.Heading root = new OutlineParser.Heading(0, "", -1);
    private final Map<OutlineParser.Heading, DefaultMutableTreeNode> nodes = new IdentityHashMap<>();
    private final Map<OutlineParser.Heading, String> keys = new IdentityHashMap<>();
    /** Headings the user collapsed, by title path, so a rebuild keeps them collapsed. */
    private final Set<String> collapsed = new HashSet<>();
    private boolean updating;

    OutlinePanel(Listener listener) {
        super(new BorderLayout());
        this.listener = listener;
        setBorder(BorderFactory.createTitledBorder(Messages.get("outline.title")));

        tree.setRootVisible(false);
        tree.setShowsRootHandles(true);
        tree.setToggleClickCount(0);
        tree.setRowHeight(0);
        tree.setToolTipText(Messages.get("outline.hint"));
        tree.setDragEnabled(true);
        tree.setDropMode(DropMode.INSERT);
        tree.setTransferHandler(new HeadingTransferHandler());
        ToolTipManager.sharedInstance().registerComponent(tree);

        tree.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                // Option/Alt-click on a heading's arrow opens or closes everything under it,
                // whichever the plain click would have done to the heading itself
                if (!SwingUtilities.isLeftMouseButton(e) || !e.isAltDown()) return;
                TreePath path = arrowPathAt(e.getX(), e.getY());
                if (path == null) return;
                boolean open = !tree.isExpanded(path);
                // After the tree's own toggle of the heading (if it made one)
                SwingUtilities.invokeLater(() -> setSubtreeExpanded(path, open));
            }

            @Override
            public void mouseClicked(MouseEvent e) {
                if (!SwingUtilities.isLeftMouseButton(e)) return;
                TreePath path = tree.getPathForLocation(e.getX(), e.getY());
                if (path == null) return;
                goTo(path, true);
            }
        });
        tree.addKeyListener(new KeyAdapter() {
            @Override
            public void keyReleased(KeyEvent e) {
                int k = e.getKeyCode();
                if (k == KeyEvent.VK_UP || k == KeyEvent.VK_DOWN || k == KeyEvent.VK_ENTER
                        || k == KeyEvent.VK_HOME || k == KeyEvent.VK_END) {
                    TreePath path = tree.getSelectionPath();
                    if (path != null) goTo(path, k == KeyEvent.VK_ENTER);
                }
            }
        });
        tree.addTreeExpansionListener(new TreeExpansionListener() {
            @Override public void treeExpanded(TreeExpansionEvent e) { remember(e.getPath(), false); }
            @Override public void treeCollapsed(TreeExpansionEvent e) { remember(e.getPath(), true); }
        });

        JLabel empty = new JLabel(Messages.get("outline.empty"), SwingConstants.CENTER);
        empty.setForeground(Color.GRAY);
        cardPanel.add(new JScrollPane(tree), "tree");
        cardPanel.add(empty, "empty");
        add(cardPanel, BorderLayout.CENTER);
        cards.show(cardPanel, "empty");
    }

    /** The text the tree was built from, or null before the first {@link #setText}. */
    String snapshot() { return snapshot; }

    /** Rebuilds the tree for {@code text} (nothing happens if it is the text already shown). */
    void setText(String text) {
        if (text.equals(snapshot)) return;
        snapshot = text;
        root = OutlineParser.parse(text);
        rebuild();
    }

    /** Selects the heading whose section contains {@code line}, without navigating. */
    void selectHeadingAt(int line) {
        OutlineParser.Heading best = null;
        for (OutlineParser.Heading h : OutlineParser.flatten(root)) {
            if (h.line <= line) best = h;
            else break;
        }
        DefaultMutableTreeNode node = best == null ? null : nodes.get(best);
        updating = true;
        try {
            if (node == null) {
                tree.clearSelection();
            } else {
                TreePath path = new TreePath(node.getPath());
                tree.setSelectionPath(path);
                tree.scrollPathToVisible(path);
            }
        } finally {
            updating = false;
        }
    }

    private void goTo(TreePath path, boolean focusEditor) {
        Object o = ((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject();
        if (o instanceof OutlineParser.Heading h && !h.isRoot()) listener.goTo(h.line, focusEditor);
    }

    /** The heading whose expand/collapse arrow is at (x, y), or null if the point isn't on an arrow. */
    TreePath arrowPathAt(int x, int y) {
        TreePath path = tree.getClosestPathForLocation(x, y);
        if (path == null || tree.getModel().isLeaf(path.getLastPathComponent())) return null;
        java.awt.Rectangle row = tree.getPathBounds(path);
        if (row == null || y < row.y || y >= row.y + row.height) return null;
        // The arrow is drawn in the indent to the left of the heading's text
        return x < row.x ? path : null;
    }

    /**
     * Opens ({@code expanded} true) or closes the heading at {@code path} and every heading
     * under it. Closed subheadings stay closed when the heading is opened again by a plain click.
     */
    void setSubtreeExpanded(TreePath path, boolean expanded) {
        DefaultMutableTreeNode node = (DefaultMutableTreeNode) path.getLastPathComponent();
        if (expanded) {
            java.util.Enumeration<javax.swing.tree.TreeNode> all = node.preorderEnumeration();
            while (all.hasMoreElements()) {
                DefaultMutableTreeNode n = (DefaultMutableTreeNode) all.nextElement();
                if (!n.isLeaf()) tree.expandPath(new TreePath(n.getPath()));
            }
        } else {
            // Deepest first, so each collapse is of a heading that is still listed
            java.util.Enumeration<javax.swing.tree.TreeNode> all = node.postorderEnumeration();
            while (all.hasMoreElements()) {
                DefaultMutableTreeNode n = (DefaultMutableTreeNode) all.nextElement();
                if (!n.isLeaf()) tree.collapsePath(new TreePath(n.getPath()));
            }
        }
    }

    /** The tree, for tests. */
    JTree tree() { return tree; }

    private void remember(TreePath path, boolean isCollapsed) {
        if (updating) return;
        Object o = ((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject();
        if (!(o instanceof OutlineParser.Heading h)) return;
        String key = keys.get(h);
        if (key == null) return;
        if (isCollapsed) collapsed.add(key);
        else collapsed.remove(key);
    }

    private void rebuild() {
        updating = true;
        try {
            nodes.clear();
            keys.clear();
            DefaultMutableTreeNode rootNode = new DefaultMutableTreeNode(root);
            nodes.put(root, rootNode);
            addChildren(rootNode, root, "", new HashMap<>());
            ((DefaultTreeModel) tree.getModel()).setRoot(rootNode);
            for (OutlineParser.Heading h : OutlineParser.flatten(root)) {
                if (!h.children.isEmpty() && !collapsed.contains(keys.get(h))) {
                    tree.expandPath(new TreePath(nodes.get(h).getPath()));
                }
            }
            cards.show(cardPanel, root.children.isEmpty() ? "empty" : "tree");
        } finally {
            updating = false;
        }
    }

    private void addChildren(DefaultMutableTreeNode parentNode, OutlineParser.Heading parent,
                             String parentKey, Map<String, Integer> seen) {
        for (OutlineParser.Heading h : parent.children) {
            String base = parentKey + "\u0001" + h.level + h.title;
            int n = seen.merge(base, 1, Integer::sum);
            String key = base + "#" + n;
            keys.put(h, key);
            DefaultMutableTreeNode node = new DefaultMutableTreeNode(h);
            nodes.put(h, node);
            parentNode.add(node);
            addChildren(node, h, key, new HashMap<>());
        }
    }

    // ---- Dragging a heading ----

    private final class HeadingTransferHandler extends TransferHandler {
        @Override
        public int getSourceActions(JComponent c) { return MOVE; }

        @Override
        protected Transferable createTransferable(JComponent c) {
            TreePath path = tree.getSelectionPath();
            if (path == null) return null;
            Object o = ((DefaultMutableTreeNode) path.getLastPathComponent()).getUserObject();
            if (!(o instanceof OutlineParser.Heading h) || h.isRoot()) return null;
            Integer line = h.line;
            return new Transferable() {
                public DataFlavor[] getTransferDataFlavors() { return new DataFlavor[] {HEADING_FLAVOR}; }
                public boolean isDataFlavorSupported(DataFlavor f) { return HEADING_FLAVOR.equals(f); }
                public Object getTransferData(DataFlavor f) throws UnsupportedFlavorException {
                    if (!isDataFlavorSupported(f)) throw new UnsupportedFlavorException(f);
                    return line;
                }
            };
        }

        @Override
        public boolean canImport(TransferSupport support) {
            if (!support.isDrop() || !support.isDataFlavorSupported(HEADING_FLAVOR)) return false;
            if (!(support.getDropLocation() instanceof JTree.DropLocation dl) || dl.getPath() == null) return false;
            OutlineParser.Heading src = dragged(support);
            Object target = ((DefaultMutableTreeNode) dl.getPath().getLastPathComponent()).getUserObject();
            // A section can't go inside itself
            return src != null && target instanceof OutlineParser.Heading t && !src.contains(t);
        }

        @Override
        public boolean importData(TransferSupport support) {
            if (!canImport(support)) return false;
            JTree.DropLocation dl = (JTree.DropLocation) support.getDropLocation();
            OutlineParser.Heading src = dragged(support);
            DefaultMutableTreeNode parentNode = (DefaultMutableTreeNode) dl.getPath().getLastPathComponent();
            OutlineParser.Heading parent = (OutlineParser.Heading) parentNode.getUserObject();
            int index = dl.getChildIndex() < 0 ? parent.children.size() : dl.getChildIndex();
            boolean moved = listener.move(src.line, parent.line, index);
            if (!moved) UIManager.getLookAndFeel().provideErrorFeedback(tree);
            return moved;
        }

        private OutlineParser.Heading dragged(TransferSupport support) {
            try {
                int line = (Integer) support.getTransferable().getTransferData(HEADING_FLAVOR);
                for (OutlineParser.Heading h : OutlineParser.flatten(root)) {
                    if (h.line == line) return h;
                }
            } catch (Exception ex) {
                // not ours
            }
            return null;
        }
    }

    /** The headings, for tests and callers that need the parsed tree. */
    List<OutlineParser.Heading> headings() { return OutlineParser.flatten(root); }
}
