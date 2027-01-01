package com.demcha.compose.document.backend.semantic.docx;

import com.demcha.compose.document.layout.DocumentGraph;
import com.demcha.compose.document.layout.LayoutAnchorNode;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.PlacedNode;
import com.demcha.compose.document.layout.payloads.ImageFragmentPayload;
import com.demcha.compose.document.layout.payloads.ParagraphFragmentPayload;
import com.demcha.compose.document.layout.payloads.ParagraphLine;
import com.demcha.compose.document.layout.payloads.ParagraphLineGeometry;
import com.demcha.compose.document.layout.payloads.ShapeClipBeginPayload;
import com.demcha.compose.document.layout.payloads.ShapeClipEndPayload;
import com.demcha.compose.document.layout.payloads.TableRowFragmentPayload;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.node.InlineRun;
import com.demcha.compose.document.node.InlineTextRun;
import com.demcha.compose.document.node.ListItem;
import com.demcha.compose.document.node.ListNode;
import com.demcha.compose.document.node.PageBreakNode;
import com.demcha.compose.document.node.ParagraphNode;
import com.demcha.compose.document.node.TableNode;
import com.demcha.compose.document.table.DocumentTableCell;
import com.demcha.compose.engine.components.content.table.TableResolvedCell;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.TreeSet;

/**
 * The numbers the compiled layout already worked out, addressed by the node that owns them.
 *
 * <p>The semantic export writes what the document says and leaves what it does not know to
 * Word. Two of the things it does not know matter most to how the file looks: how tall a
 * line of text is, and how wide a table's columns came out. Both are measurements over the
 * font, which this backend has no runtime for — but the engine made them already, and a
 * backend that asks for {@code requiresResolvedLayout()} is handed them.</p>
 *
 * <p>A {@link LayoutGraph} addresses everything by a path built from each node's name (or
 * its kind, when it has none) and its index among its siblings. That path is rebuilt here
 * by walking the same tree the compiler walked, so a node can be handed over and its
 * geometry looked up — no signature in the writers has to carry a path around, and nothing
 * depends on the writers visiting nodes in the compiler's order.</p>
 *
 * <p>Every accessor answers "I do not know" rather than guessing: an empty index — which is
 * what an export without a compiled layout gets — makes the whole class inert and the
 * writers fall back to what they can work out themselves.</p>
 *
 * @author Artem Demchyshyn
 */
final class DocxLayoutMetrics {

    /** What an export with no compiled layout uses: every question answers "unknown". */
    static final DocxLayoutMetrics EMPTY =
            new DocxLayoutMetrics(new IdentityHashMap<>(), java.util.Set.of(), Map.of(), Map.of(), List.of(), 0, null);

    private final Map<DocumentNode, String> paths;
    // Nodes one instance of which stands at more than one place — see placedMoreThanOnce.
    private final java.util.Set<DocumentNode> repeated;
    private final Map<String, List<PlacedFragment>> fragments;
    private final Map<String, PlacedNode> placed;
    // Every fragment, in the order the page paints them.
    private final List<PlacedFragment> painted;
    private final int pageCount;
    // The margin each page was laid out against, or null with no layout.
    private final com.demcha.compose.document.layout.PageGeometry pageGeometry;
    // A table's measured cells by name, filled on first use — see measuredCellsOf.
    private final Map<DocumentNode, Map<String, TableResolvedCell>> measuredCells = new IdentityHashMap<>();
    private final Map<DocumentNode, Map<String, List<CellBox>>> cellBoxes = new IdentityHashMap<>();
    // The rows of a table the layout placed, by index, filled on first use — see placedRowsOf.
    private final Map<DocumentNode, Map<String, Integer>> placedRows = new IdentityHashMap<>();
    // How far past a page's content height the layout lets a block that cannot split stand, in
    // points, as rounding: a row no taller than that still fits its page — see tallRowsOf.
    private static final double PAGE_FIT_TOLERANCE = 0.5;
    // The rows of a table the layout placed taller than their page, filled on first use — see tallRowsOf.
    private final Map<DocumentNode, java.util.Set<String>> tallRows = new IdentityHashMap<>();
    // The heights of a table's placed rows, by index, filled on first use — see rowHeightsOf.
    private final Map<DocumentNode, Map<String, Double>> rowHeights = new IdentityHashMap<>();
    // Paragraphs and lists composed in table cells, paired with their fragments on first use.
    private Map<DocumentNode, List<PlacedFragment>> composedText;
    // The text and pictures of each page, indexed on first use — see textOnPage.
    private Map<Integer, List<PlacedFragment>> textByPage;
    // Each page's fragments in paint order, indexed on first use — see clipsOf.
    private Map<Integer, List<PlacedFragment>> paintedByPage;
    // Where each page's lowest box ends, filled on first use — see lowestBoxOn.
    private Map<Integer, Double> lowestBoxes;
    // Each fragment's place in the paint order, indexed on first use — see paintIndexOf.
    private Map<PlacedFragment, Integer> paintIndex;
    // A table's first own row on each page, filled on first use — see colourUnderCell.
    private final Map<DocumentNode, Map<Integer, PlacedFragment>> firstRows = new IdentityHashMap<>();
    // The node at each path, indexed on first use — see aRowsOwnFill.
    private Map<String, DocumentNode> nodesByPath;

    private DocxLayoutMetrics(Map<DocumentNode, String> paths,
                              java.util.Set<DocumentNode> repeated,
                              Map<String, List<PlacedFragment>> fragments,
                              Map<String, PlacedNode> placed,
                              List<PlacedFragment> painted,
                              int pageCount,
                              com.demcha.compose.document.layout.PageGeometry pageGeometry) {
        this.paths = paths;
        this.repeated = repeated;
        this.fragments = fragments;
        this.placed = placed;
        this.painted = painted;
        this.pageCount = pageCount;
        this.pageGeometry = pageGeometry;
    }

    /**
     * Indexes a compiled layout against the tree it was compiled from.
     *
     * @param graph  the document being exported
     * @param layout the layout compiled from it, or {@code null}
     * @return an index, or {@link #EMPTY} when there is no layout to index
     */
    static DocxLayoutMetrics of(DocumentGraph graph, LayoutGraph layout) {
        if (graph == null) {
            return EMPTY;
        }
        Map<DocumentNode, String> paths = new IdentityHashMap<>();
        for (int index = 0; index < graph.roots().size(); index++) {
            indexPaths(graph.roots().get(index), null, index, paths);
        }
        Map<DocumentNode, String> cells = new IdentityHashMap<>();
        for (DocumentNode root : graph.roots()) {
            if (root != null) {
                indexCells(root, paths.get(root), paths, cells);
            }
        }
        paths.putAll(cells);
        java.util.Set<DocumentNode> seen = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        java.util.Set<DocumentNode> repeated = java.util.Collections.newSetFromMap(new IdentityHashMap<>());
        for (DocumentNode root : graph.roots()) {
            countPlaces(root, seen, repeated);
        }
        if (layout == null) {
            // No measurements, but the paths still name the nodes — which is what a
            // diagnostic note needs to say where in the document it came from.
            return new DocxLayoutMetrics(paths, repeated, Map.of(), Map.of(), List.of(), 0, null);
        }
        // A list whose items hold blocks is laid out as pieces, its items in runs of rows between the
        // blocks: the items' lines are the list's own, as a list without blocks lays them out at its
        // own path, and are read as its (itemLines), in the order the layout placed them.
        java.util.Set<String> listsOfPieces = new java.util.HashSet<>();
        for (Map.Entry<DocumentNode, String> entry : paths.entrySet()) {
            if (entry.getKey() instanceof ListNode list && !DocxWrittenTree.itemBlocks(list).isEmpty()) {
                listsOfPieces.add(entry.getValue());
            }
        }
        Map<String, List<PlacedFragment>> fragments = new HashMap<>();
        for (PlacedFragment fragment : layout.fragments()) {
            fragments.computeIfAbsent(fragment.path(), key -> new ArrayList<>()).add(fragment);
            java.util.regex.Matcher rows = listsOfPieces.isEmpty() || fragment.path() == null
                    ? null : LIST_ROWS.matcher(fragment.path());
            if (rows != null && rows.find() && listsOfPieces.contains(fragment.path().substring(0, rows.start()))) {
                fragments.computeIfAbsent(fragment.path().substring(0, rows.start()), key -> new ArrayList<>())
                        .add(fragment);
            }
        }
        Map<String, PlacedNode> placed = new HashMap<>();
        for (PlacedNode node : layout.nodes()) {
            placed.putIfAbsent(node.path(), node);
        }
        return new DocxLayoutMetrics(paths, repeated, fragments, placed, layout.fragments(), layout.totalPages(),
                layout.pageGeometry());
    }

    /**
     * The margin the layout set a page against: the canvas's, or a per-page margin's.
     *
     * @param page the page, from 0
     * @return its margin, or {@code null} with no layout behind this index
     */
    com.demcha.compose.engine.components.style.Margin marginOf(int page) {
        return pageGeometry == null ? null : pageGeometry.marginForPage(page);
    }

    /**
     * Where the page paints a fragment among all of the layout's: a later one is painted over an
     * earlier one, as the layout lists them — a stack's layers by their z-index.
     *
     * @return the fragment's place, from 0, or -1 for one the layout does not hold
     */
    int paintIndexOf(PlacedFragment fragment) {
        if (paintIndex == null) {
            Map<PlacedFragment, Integer> index = new IdentityHashMap<>();
            for (int place = 0; place < painted.size(); place++) {
                index.putIfAbsent(painted.get(place), place);
            }
            paintIndex = index;
        }
        return paintIndex.getOrDefault(fragment, -1);
    }

    /**
     * Where the page paints a node's own content: its first own fragment's place
     * ({@link #paintIndexOf}), or -1 where the layout holds none.
     */
    int paintIndexOf(DocumentNode node) {
        List<PlacedFragment> own = ownFragments(node);
        return own.isEmpty() ? -1 : paintIndexOf(own.get(0));
    }

    /** Walks every place a node stands — in the flow, and in a table's composed cells — adding those seen twice. */
    private static void countPlaces(DocumentNode node, java.util.Set<DocumentNode> seen,
                                    java.util.Set<DocumentNode> repeated) {
        if (node == null) {
            return;
        }
        if (!seen.add(node)) {
            repeated.add(node);
        }
        if (node instanceof TableNode table) {
            for (List<DocumentTableCell> row : table.rows()) {
                for (DocumentTableCell cell : row) {
                    if (cell != null) {
                        countPlaces(cell.content(), seen, repeated);
                    }
                }
            }
        }
        for (DocumentNode child : node.children()) {
            countPlaces(child, seen, repeated);
        }
        if (node instanceof ListNode list) {
            for (List<DocumentNode> blocks : DocxWrittenTree.itemBlocks(list)) {
                for (DocumentNode block : blocks) {
                    countPlaces(block, seen, repeated);
                }
            }
        }
    }

    /**
     * Whether one instance of a node stands at more than one place: added twice to the flow, or
     * in the flow and in a table's composed cell. The layout lays out each place apart, at a width
     * of its own, and this index, keyed by the node, finds the lines of only one of them.
     */
    boolean placedMoreThanOnce(DocumentNode node) {
        return repeated.contains(node);
    }

    /**
     * How many pages the layout ran to.
     *
     * @return the page count, or 0 when there is no layout behind this index
     */
    int pageCount() {
        return pageCount;
    }

    /**
     * Rebuilds {@code LayoutCompiler.pathFor} over the authored tree.
     *
     * <p>The rule is the compiler's: a node is named by its own name when it has one and by
     * its kind when it does not, suffixed with its index among its siblings, and joined to
     * its parent's path with a slash. Separators in a name are replaced the same way, so a
     * name carrying one cannot collide with the structure. What a table's cells hold is not
     * walked: the layout gives it no path ({@link #indexCells}).</p>
     */
    private static void indexPaths(DocumentNode node,
                                   String parentPath,
                                   int childIndex,
                                   Map<DocumentNode, String> into) {
        if (node == null) {
            return;
        }
        String path = parentPath == null ? segment(node, childIndex) : parentPath + "/" + segment(node, childIndex);
        into.put(node, path);
        List<DocumentNode> children = node.children();
        for (int index = 0; index < children.size(); index++) {
            indexPaths(children.get(index), path, index, into);
        }
    }

    /**
     * The path of the piece a list holding blocks lays the blocks of its {@code item}-th item holding
     * any out in ({@link DocxWrittenTree#itemBlocks}): the layout prepares such a list as a column
     * of pieces, a run of its items — {@code ListItemRows} — before each item's blocks —
     * {@code ListItemBlocks} — so that item's blocks are its piece {@code 2 * item + 1}.
     */
    private static String blocksPiece(String listPath, int item) {
        return listPath + "/" + LIST_BLOCKS + "[" + (2 * item + 1) + "]";
    }

    /** The kind the layout names the piece holding a list item's blocks by. */
    private static final String LIST_BLOCKS = "ListItemBlocks";

    /** The kind the layout names a run of a list's items by, in a list holding blocks. */
    private static final java.util.regex.Pattern LIST_ROWS = java.util.regex.Pattern.compile("/ListItemRows\\[\\d+]$");

    /**
     * Names what the tables of a tree hold in their cells, which the layout lays out under its
     * table and gives no path of its own: under the table's path by its cell, {@code row[r]/cell[c]}
     * — the row's index among the table's rows and the cell's among the cells authored for that
     * row, not its column in the grid — then by its own segment. No layout path lies under a
     * table's, so a node there still finds no placement of its own.
     *
     * <p>A list item's blocks, which are not among the list's children either, are named here too:
     * under the piece the layout lays them out in ({@link #blocksPiece}), which is a path the layout
     * knows, so a block finds its placement.</p>
     *
     * <p>A node the flow names ({@link #indexPaths}) keeps that path, which the layout knows, and
     * what it holds is named under it; one standing in several cells takes the last.</p>
     *
     * @param node  a node of the tree, walked from its root
     * @param path  the node's path
     * @param flow  the flow's paths
     * @param cells where the paths of what cells hold go
     */
    private static void indexCells(DocumentNode node, String path, Map<DocumentNode, String> flow,
                                   Map<DocumentNode, String> cells) {
        List<DocumentNode> children = node.children();
        for (int index = 0; index < children.size(); index++) {
            DocumentNode child = children.get(index);
            indexCells(child, placeOf(child, path + "/" + segment(child, index), flow, cells), flow, cells);
        }
        if (node instanceof ListNode list) {
            List<List<DocumentNode>> blocks = DocxWrittenTree.itemBlocks(list);
            for (int item = 0; item < blocks.size(); item++) {
                for (int index = 0; index < blocks.get(item).size(); index++) {
                    DocumentNode block = blocks.get(item).get(index);
                    indexCells(block, placeOf(block, blocksPiece(path, item) + "/" + segment(block, index), flow, cells),
                            flow, cells);
                }
            }
        }
        if (node instanceof TableNode table) {
            for (int row = 0; row < table.rows().size(); row++) {
                List<DocumentTableCell> authored = table.rows().get(row);
                for (int cell = 0; cell < authored.size(); cell++) {
                    DocumentNode content = authored.get(cell).content();
                    if (content != null) {
                        indexCells(content, placeOf(content, path + "/row[" + row + "]/cell[" + cell + "]/"
                                                             + segment(content, 0), flow, cells), flow, cells);
                    }
                }
            }
        }
    }

    /** A node's path: the flow's where the flow names it, or else this place's, the last it is found at. */
    private static String placeOf(DocumentNode node, String here, Map<DocumentNode, String> flow,
                                  Map<DocumentNode, String> cells) {
        String named = flow.get(node);
        if (named != null) {
            return named;
        }
        cells.put(node, here);
        return here;
    }

    /** A node's name, or its kind where it has none, and its index among its siblings. */
    private static String segment(DocumentNode node, int index) {
        String base = node.name() == null || node.name().isBlank() ? node.nodeKind() : node.name().trim();
        return base.replace('\\', '_').replace('/', '_') + "[" + index + "]";
    }

    /** @return true when there is no layout behind this index */
    boolean isEmpty() {
        return fragments.isEmpty();
    }

    /**
     * The height of one line of a table cell's text, as the layout measured it.
     *
     * <p>A paragraph's line height is on its own fragment; a table cell's is on the resolved
     * cell inside its row's fragment. Cells are found by the name the layout gives them —
     * the table's name, or its node kind when it has none, then the row and the column —
     * because a composed cell's nested table emits its rows under the <em>owner's</em> path,
     * so position alone would find the inner table's cells as readily as the outer's.</p>
     *
     * @param table  the table node
     * @param row    the cell's logical row
     * @param column the cell's first column
     * @return the measured height, or empty when the layout does not carry one
     */
    OptionalDouble cellLineHeight(DocumentNode table, int row, int column) {
        TableResolvedCell measured = measuredCell(table, row, column);
        return measured == null ? OptionalDouble.empty() : OptionalDouble.of(measured.lineHeight());
    }

    /**
     * A table cell as the layout measured it — its lines' height and the style it drew them in —
     * found by name as {@link #cellLineHeight} finds it.
     *
     * @param table  the table node
     * @param row    the cell's logical row
     * @param column the cell's first column
     * @return the cell, or {@code null} when the layout does not carry its lines' height
     */
    TableResolvedCell measuredCell(DocumentNode table, int row, int column) {
        String owner = table.name() == null || table.name().isBlank() ? table.nodeKind() : table.name();
        return measuredCellsOf(table).get(owner + "__row_" + row + "__cell_" + column);
    }

    /**
     * Every measured cell of one table, by name — built the first time a cell of that table is
     * asked about.
     *
     * <p>Scanning the table's rows once per cell made a table's export quadratic in its size:
     * measured, doubling a 1000-row table's rows took its export from 545ms to 1463ms. One
     * pass per table and a lookup per cell keeps it linear.</p>
     */
    private Map<String, TableResolvedCell> measuredCellsOf(DocumentNode table) {
        return measuredCells.computeIfAbsent(table, node -> {
            Map<String, TableResolvedCell> byName = new HashMap<>();
            for (PlacedFragment fragment : fragmentsOf(node)) {
                if (fragment.payload() instanceof TableRowFragmentPayload payload) {
                    for (TableResolvedCell cell : payload.cells()) {
                        if (cell.hasMeasuredLineHeight()) {
                            byName.putIfAbsent(cell.name(), cell);
                        }
                    }
                }
            }
            return byName;
        });
    }

    /**
     * Where the layout placed one of a table's cells, found by its name among the table's own
     * rows (see {@link #ownRows}): the page and the box, in the page's points, y up.
     *
     * @param page   the page, counted within the section
     * @param left   the cell's left edge
     * @param bottom the cell's bottom edge
     * @param right  the cell's right edge
     * @param top    the cell's top edge
     */
    record CellBox(int page, double left, double bottom, double right, double top) {

        /** Whether a fragment lies in the box on its page, a point either side allowed. */
        boolean holds(PlacedFragment fragment) {
            double slack = 1;
            return fragment.pageIndex() == page
                   && fragment.x() >= left - slack && fragment.x() + fragment.width() <= right + slack
                   && fragment.y() >= bottom - slack && fragment.y() + fragment.height() <= top + slack;
        }

        /**
         * Whether a fragment reaches into the box on its page at all: a fixed box wider than its
         * column stands in its cell, though the cell does not hold it.
         */
        boolean overlaps(PlacedFragment fragment) {
            return fragment.pageIndex() == page
                   && fragment.x() < right && fragment.x() + fragment.width() > left
                   && fragment.y() < top && fragment.y() + fragment.height() > bottom;
        }
    }

    /**
     * Every box the layout placed one of a table's cells in, in the order it placed them: one
     * for a row placed once, one a page for a header repeated on every page, as many as the
     * layout placed it otherwise; empty when it placed none by that name.
     *
     * @param table  the table node
     * @param row    the cell's logical row
     * @param column the cell's first column
     */
    List<CellBox> cellBoxes(DocumentNode table, int row, int column) {
        String owner = table.name() == null || table.name().isBlank() ? table.nodeKind() : table.name();
        return cellBoxes.computeIfAbsent(table, node -> {
            Map<String, List<CellBox>> byName = new HashMap<>();
            // Only the table's own rows: a table composed in one of its cells, unnamed as it may
            // be, emits rows under the owner's path whose cells carry the owner's names.
            for (PlacedFragment fragment : ownRows(node)) {
                if (fragment.payload() instanceof TableRowFragmentPayload payload) {
                    for (TableResolvedCell cell : payload.cells()) {
                        double bottom = fragment.y() + cell.yOffset();
                        double left = fragment.x() + cell.x();
                        byName.computeIfAbsent(cell.name(), name -> new ArrayList<>()).add(
                                new CellBox(fragment.pageIndex(), left, bottom, left + cell.width(), bottom + cell.height()));
                    }
                }
            }
            return byName;
        }).getOrDefault(owner + "__row_" + row + "__cell_" + column, List.of());
    }

    /**
     * Whether the layout placed one of a table's rows.
     *
     * <p>A row is found by the name its cells carry — the table's name, or its node kind when
     * it has none, then {@code __row_} and the row's index in the table — and only among the
     * table's own rows (see {@link #ownRows}), because a nested table with no name of its own
     * carries the same kind as the owner.</p>
     *
     * @param table the table node
     * @param row   the row's index in the table
     * @return true when the layout carries a placement for that row
     */
    boolean placedRow(DocumentNode table, int row) {
        return placedRowsOf(table).containsKey(String.valueOf(row));
    }

    /**
     * Whether the layout placed one of a table's rows on a page that holds it: placed
     * ({@link #placedRow}), and no taller than the content height of the page it opens.
     *
     * <p>A table splits only between rows, so the layout places a row taller than its page
     * whole on that page, past its bottom margin. No page holds that row whole, however Word is
     * told to keep it: Word sets it at least as tall as the layout made it and clips it at the
     * page's foot, where left free it runs on to the next pages. Such a row is written as an
     * export without a layout writes it — neither kept whole nor held at a height
     * ({@link #rowHeight}).</p>
     *
     * @param table the table node
     * @param row   the row's index in the table
     * @return true when the layout placed the row and its page holds it
     */
    boolean placedRowOnItsPage(DocumentNode table, int row) {
        return placedRow(table, row) && !tallRowsOf(table).contains(String.valueOf(row));
    }

    /**
     * The page the layout placed one of a table's rows on, found as {@link #placedRow} finds it.
     *
     * @param table the table node
     * @param row   the row's index in the table
     * @return the page, counted within the section, or -1 when the row was not placed
     */
    int rowPage(DocumentNode table, int row) {
        return placedRowsOf(table).getOrDefault(String.valueOf(row), -1);
    }

    /**
     * How tall the layout made one of a table's rows, found as {@link #placedRow} finds it.
     *
     * <p>A row repeated on every page — a header — is the same height each time. A row whose
     * placements disagree is answered as unknown rather than with one of them, and so is a row
     * taller than its page ({@link #placedRowOnItsPage}): a height no page holds is not one to
     * hold the row at.</p>
     *
     * @param table the table node
     * @param row   the row's index in the table
     * @return the height in points, or empty when the row was not placed, its height is unclear,
     *         or it is taller than its page
     */
    OptionalDouble rowHeight(DocumentNode table, int row) {
        String key = String.valueOf(row);
        Double height = rowHeightsOf(table).get(key);
        return height == null || height.isNaN() || tallRowsOf(table).contains(key)
                ? OptionalDouble.empty()
                : OptionalDouble.of(height);
    }

    private Map<String, Double> rowHeightsOf(DocumentNode table) {
        return rowHeights.computeIfAbsent(table, node -> {
            Map<String, Double> heights = new HashMap<>();
            for (PlacedFragment fragment : ownRows(node)) {
                String row = rowKeyOf(node, fragment);
                if (row != null) {
                    heights.merge(row, fragment.height(),
                            (first, next) -> Math.abs(first - next) <= 0.01 ? first : Double.NaN);
                }
            }
            return heights;
        });
    }

    /**
     * Where the lowest of a table's own rows on a page ends, measured up from the page's foot as
     * {@link #lowestContentOn} measures.
     *
     * @param table the table node
     * @param page  the page, from 0
     * @return the height above the page's foot, or NaN where the table has no row of its own there
     */
    double lowestRowOn(DocumentNode table, int page) {
        double lowest = Double.NaN;
        for (PlacedFragment fragment : ownRows(table)) {
            if (fragment.pageIndex() == page) {
                lowest = Double.isNaN(lowest) ? fragment.y() : Math.min(lowest, fragment.y());
            }
        }
        return lowest;
    }

    /**
     * The index part of each placed row's name, kept as the text the layout wrote rather than
     * parsed: a row is looked up by writing its index the same way, so a name that only
     * resembles the pattern matches nothing instead of failing the export. Each is kept with
     * the page it was placed on.
     */
    private Map<String, Integer> placedRowsOf(DocumentNode table) {
        return placedRows.computeIfAbsent(table, node -> {
            Map<String, Integer> rows = new HashMap<>();
            for (PlacedFragment fragment : ownRows(node)) {
                String row = rowKeyOf(node, fragment);
                if (row != null) {
                    rows.putIfAbsent(row, fragment.pageIndex());
                }
            }
            return rows;
        });
    }

    /**
     * The index part of the name a table's row fragment carries in its first cell — the table's
     * name, or its node kind when it has none, then {@code __row_}, the index and
     * {@code __cell_} — or {@code null} for a name that does not follow that pattern.
     */
    private static String rowKeyOf(DocumentNode table, PlacedFragment fragment) {
        String prefix = (table.name() == null || table.name().isBlank()
                ? table.nodeKind()
                : table.name()) + "__row_";
        String name = ((TableRowFragmentPayload) fragment.payload()).cells().get(0).name();
        int end = name == null || !name.startsWith(prefix)
                ? -1
                : name.indexOf("__cell_", prefix.length());
        return end >= 0 ? name.substring(prefix.length(), end) : null;
    }

    /**
     * The index part of each of a table's rows the layout placed taller than the content height
     * of the page it put the row on, as {@link #rowKeyOf} gives it.
     *
     * <p>Taller by more than {@link #PAGE_FIT_TOLERANCE}: the layout places a block that cannot
     * split, a table in a row's column among them, on a page it overruns by less, and such a row
     * is one a page holds, as it always was.</p>
     */
    private java.util.Set<String> tallRowsOf(DocumentNode table) {
        return tallRows.computeIfAbsent(table, node -> {
            if (pageGeometry == null) {
                return java.util.Set.of();
            }
            java.util.Set<String> rows = new java.util.HashSet<>();
            for (PlacedFragment fragment : ownRows(node)) {
                String row = rowKeyOf(node, fragment);
                if (row != null && fragment.height()
                        > pageGeometry.innerHeightForPage(fragment.pageIndex()) + PAGE_FIT_TOLERANCE) {
                    rows.add(row);
                }
            }
            return rows;
        });
    }

    /**
     * Whether the layout placed a node at all.
     *
     * @param node any authored node
     * @return true when the layout carries a placement for it
     */
    boolean placed(DocumentNode node) {
        return placedFor(node) != null;
    }

    /**
     * How wide the layout placed a node's box.
     *
     * @param node any authored node
     * @return the width in points, or empty when the layout placed nothing for it
     */
    OptionalDouble placedWidth(DocumentNode node) {
        PlacedNode placedNode = placedFor(node);
        return placedNode == null || placedNode.placementWidth() <= 0
                ? OptionalDouble.empty()
                : OptionalDouble.of(placedNode.placementWidth());
    }

    /**
     * The space the layout puts between two lines of a node's text, beyond the lines' own
     * height — a paragraph's or a list's {@code lineSpacing}.
     *
     * @param node any node that lays its text out as paragraph lines
     * @return the gap in points, 0 when there is none or nothing was laid out
     */
    double lineGap(DocumentNode node) {
        for (PlacedFragment fragment : textFragmentsOf(node)) {
            if (fragment.payload() instanceof ParagraphFragmentPayload paragraph) {
                return Math.max(0, paragraph.lineGap());
            }
        }
        return 0;
    }

    /**
     * The lines each item of a list was laid out on, in the order the items were placed.
     *
     * <p>A list lays each item out as a fragment of its own. A list whose markers stand in a
     * column of their own lays the marker out as one more fragment, level with its item's
     * text and as tall: the two are one item, its text's lines the item's, and the marker's
     * single line does not make the item a wrapped one. The text is the fragment to the right,
     * or the later where the two start together — a marker that draws nothing, with no gap. A list
     * composed in a table cell has its items among its table's fragments, the ones it is matched to
     * ({@link #matchComposedText}).</p>
     *
     * @param list a list node
     * @return every item's text, empty when the list laid out nothing
     */
    List<ItemText> itemLines(DocumentNode list) {
        List<ItemText> items = new ArrayList<>();
        java.util.Set<String> marks = marksOf(list);
        PlacedFragment previous = null;
        for (PlacedFragment fragment : textFragmentsOf(list)) {
            if (!(fragment.payload() instanceof ParagraphFragmentPayload paragraph)) {
                continue;
            }
            boolean sameItem = previous != null && level(previous, fragment);
            ItemText text = new ItemText(paragraph.lines(), fragment.x() + paragraph.padding().left(),
                    fragment.pageIndex(), fragment.pageIndex(), Math.max(0, paragraph.lineGap()),
                    textBoxOf(fragment, paragraph), sameItem || opensWithAMark(marks, paragraph));
            if (!sameItem) {
                items.add(text);
            } else if (text.x() >= items.get(items.size() - 1).x()) {
                items.set(items.size() - 1, text);
            }
            previous = fragment;
        }
        return items;
    }

    /**
     * The lines each item of a list was laid out on ({@link #itemLines(DocumentNode)}), an item the
     * page runs onto the next put together from its pieces.
     *
     * <p>Such an item is a fragment a page, so the list lays out more pieces than it has items, and
     * no piece could be told to be which item's: every item of the list was written without its
     * lineSpacing, 10.15pt apart in Word where the page sets them 14.6pt. A piece going on with an
     * item is the first on its page, right under one that ended the page before, and opens with no
     * marker. Every such piece is among those that are first on their page, so where these are as
     * many as the pieces the list has over, they are the ones; where an item starts a page too,
     * the ones with no marker are. Where neither count agrees — an item with no marker starts a
     * page, or a line going on opens as a marker does — every piece is left as it is.</p>
     *
     * @param list a list node
     * @param rows how many rows its page has to set: the items it writes and the markers drawn alone
     * @return every item's text, or the pieces as laid out where they are not matched to the items
     */
    List<ItemText> itemLines(DocumentNode list, int rows) {
        List<ItemText> pieces = itemLines(list);
        int over = pieces.size() - rows;
        if (over <= 0) {
            return pieces;
        }
        java.util.Set<Integer> goingOn = new java.util.HashSet<>();
        for (int index = 1; index < pieces.size(); index++) {
            if (pieces.get(index).page() == pieces.get(index - 1).page() + 1) {
                goingOn.add(index);
            }
        }
        if (goingOn.size() != over) {
            goingOn.removeIf(index -> pieces.get(index).marked());
        }
        if (goingOn.size() != over) {
            return pieces;
        }
        List<ItemText> joined = new ArrayList<>();
        for (int index = 0; index < pieces.size(); index++) {
            if (goingOn.contains(index)) {
                joined.set(joined.size() - 1, joined.get(joined.size() - 1).goingOnWith(pieces.get(index)));
            } else {
                joined.add(pieces.get(index));
            }
        }
        return joined;
    }

    /** The marks a list sets before its items as text: its own marker's and those of its tree's items. */
    private static java.util.Set<String> marksOf(DocumentNode node) {
        if (!(node instanceof ListNode list)) {
            return java.util.Set.of();
        }
        List<com.demcha.compose.document.node.ListMarker> markers = new ArrayList<>(List.of(list.marker()));
        addMarkers(list.nestedItems(), 0, markers);
        java.util.Set<String> marks = new java.util.HashSet<>();
        for (com.demcha.compose.document.node.ListMarker marker : markers) {
            if (marker.isVisible() && !marker.isRich()) {
                marks.add(marker.prefix().strip());
            }
        }
        return marks;
    }

    /** Whether a piece of a list's text opens with one of the list's marks, set in the text itself. */
    private static boolean opensWithAMark(java.util.Set<String> marks, ParagraphFragmentPayload piece) {
        if (piece.lines().isEmpty()) {
            return false;
        }
        // A tree's item is set in by no-break spaces, which strip leaves.
        String text = piece.lines().get(0).text().replace('\u00a0', ' ').strip();
        return marks.stream().anyMatch(text::startsWith);
    }

    /**
     * An item's text as a list laid it out.
     *
     * @param lines   its lines
     * @param x       where its text starts across the page, in points — the box's left edge as
     *                well, held apart from it because an item the page laid no line of has no box
     * @param page    the page it was set on, the one it starts on where it runs onto the next
     * @param endPage the page it ends on
     * @param lineGap the gap the page sets between its lines, in points
     * @param box     where the page sets that same text, which the item's paragraph is offered to
     *                the shapes beside with ({@code DocxSemanticBackend.offerASeat}); {@code null}
     *                for an item the page laid no line of, which has no text to stand beside
     * @param marked  whether its marker stands before it, in its text or in a column of its own
     */
    record ItemText(List<ParagraphLine> lines, double x, int page, int endPage, double lineGap, TextBox box,
                    boolean marked) {

        /**
         * How tall the page sets the item's lines together, as {@link #linesHeight(DocumentNode)}
         * reads a paragraph's. Empty where a picture makes one of them taller than its text, or
         * the item runs over pages.
         */
        OptionalDouble linesHeight() {
            return onOnePage() ? DocxLayoutMetrics.linesHeight(lines, lineGap) : OptionalDouble.empty();
        }

        /** The distance the page sets its lines apart, or empty where they are not of one height. */
        OptionalDouble pitch() {
            return lines.isEmpty() || lines.stream().anyMatch(line -> !setByText(line)
                                                       || Math.abs(line.lineHeight() - lines.get(0).lineHeight()) > 0.01)
                    ? OptionalDouble.empty() : OptionalDouble.of(lines.get(0).lineHeight() + lineGap);
        }

        /** Whether the page sets all of it on one page. */
        boolean onOnePage() {
            return page == endPage;
        }

        /** This item with the piece of it the next page opens with. */
        ItemText goingOnWith(ItemText next) {
            List<ParagraphLine> all = new ArrayList<>(lines);
            all.addAll(next.lines);
            return new ItemText(List.copyOf(all), x, page, next.endPage, lineGap, box == null ? next.box : box, marked);
        }
    }

    /**
     * How many lines the layout set a node's text on, over every page it reached.
     *
     * @param node any node that lays its text out as paragraph lines
     * @return the number of lines, 0 when it laid out none
     */
    int lineCount(DocumentNode node) {
        int lines = 0;
        for (PlacedFragment fragment : textFragmentsOf(node)) {
            if (fragment.payload() instanceof ParagraphFragmentPayload paragraph) {
                lines += paragraph.lines().size();
            }
        }
        return lines;
    }

    /**
     * Where the layout placed a node's box.
     *
     * @param node any authored node
     * @return the placement, or {@code null} when the layout placed nothing for it
     */
    PlacedNode placement(DocumentNode node) {
        return placedFor(node);
    }

    /**
     * Whether the layout placed a node, and placed all of it on one page.
     *
     * @param node any authored node
     * @return true when the node starts and ends on the same page
     */
    boolean onOnePage(DocumentNode node) {
        PlacedNode placedNode = placedFor(node);
        return placedNode != null && placedNode.startPage() == placedNode.endPage();
    }

    /**
     * How far a page zone's content sits from the page edge it belongs to, as laid out on
     * the pages it is drawn on.
     *
     * <p>Word places a footer by the distance from the page's bottom edge to the bottom of
     * the footer, and a header by the distance from the top edge to the top of the header.
     * The engine does not state either: a zone is a band of a given height against the
     * edge, and its content is laid out inside it from the top. So the distance is read
     * from where the content actually landed — the lowest edge of a footer's fragments, the
     * highest edge of a header's — rather than rebuilt from the band's parts.</p>
     *
     * <p>Zone fragments are spliced into the graph under {@code @page-zone[page][index]},
     * outside the node paths this index is built from, so they are found by that prefix — on
     * any page of those asked about, because a zone that skips the first page has nothing on it.
     * A band sits at the same place on every page it is drawn on, so every page gives the same
     * distance; content built otherwise for the first page is asked about apart.</p>
     *
     * @param zoneIndex  the zone's position in the session's zone list
     * @param pages      the pages read, by index counted from 0
     * @param header     whether it is a header, measured from the top edge
     * @param pageHeight the page's height in points
     * @return the distance in points, or empty when the layout carries no such zone there
     */
    OptionalDouble zoneDistanceFromEdge(int zoneIndex, java.util.function.IntPredicate pages, boolean header,
                                        double pageHeight) {
        java.util.regex.Pattern zone =
                java.util.regex.Pattern.compile("^@page-zone\\[\\d+]\\[" + zoneIndex + "]");
        double lowest = Double.POSITIVE_INFINITY;
        double highest = Double.NEGATIVE_INFINITY;
        for (Map.Entry<String, List<PlacedFragment>> entry : fragments.entrySet()) {
            if (!zone.matcher(entry.getKey()).find()) {
                continue;
            }
            for (PlacedFragment fragment : entry.getValue()) {
                if (pages.test(fragment.pageIndex())) {
                    lowest = Math.min(lowest, fragment.y());
                    highest = Math.max(highest, fragment.y() + fragment.height());
                }
            }
        }
        if (lowest == Double.POSITIVE_INFINITY) {
            return OptionalDouble.empty();
        }
        return OptionalDouble.of(header ? pageHeight - highest : lowest);
    }

    /**
     * The text a page zone's content laid out on a page: each node's first fragment of
     * paragraph lines, by its path within the content.
     *
     * <p>A zone's content is compiled on its own, its paths as a document's of that one root,
     * and spliced in under {@code @page-zone[page][index]} (see {@link #zoneDistanceFromEdge}).
     * The export builds the content again, so it finds its nodes here by those paths
     * ({@link #pathsWithin}).</p>
     *
     * @param zoneIndex the zone's position in the section's zone list
     * @param page      the page's index, counted from 0 — the first the zone is drawn on among
     *                  those it is written for ({@link #zoneFirstPage(int, java.util.function.IntPredicate)})
     * @return the fragments by path, empty when the layout carries no such zone on that page
     */
    Map<String, PlacedFragment> zoneText(int zoneIndex, int page) {
        return zoneFragments(zoneIndex, page, fragment -> fragment.payload() instanceof ParagraphFragmentPayload paragraph
                                                          && !paragraph.lines().isEmpty());
    }

    /**
     * The pictures a page zone's content laid out on a page: each node's first picture
     * fragment, the box the page draws it in, by its path within the content (see
     * {@link #zoneText}).
     *
     * @param zoneIndex the zone's position in the section's zone list
     * @param page      the page's index, counted from 0
     * @return the fragments by path, empty when the layout carries no such zone on that page
     */
    Map<String, PlacedFragment> zonePictures(int zoneIndex, int page) {
        return zoneFragments(zoneIndex, page, fragment -> fragment.payload() instanceof ImageFragmentPayload);
    }

    /** Each node's first fragment a page zone laid out on a page that is of a kind, by its path within the content. */
    private Map<String, PlacedFragment> zoneFragments(int zoneIndex, int page,
                                                      java.util.function.Predicate<PlacedFragment> kind) {
        if (page < 0) {
            return Map.of();
        }
        String prefix = "@page-zone[" + page + "][" + zoneIndex + "]";
        Map<String, PlacedFragment> found = new HashMap<>();
        for (Map.Entry<String, List<PlacedFragment>> entry : fragments.entrySet()) {
            if (!entry.getKey().startsWith(prefix)) {
                continue;
            }
            for (PlacedFragment fragment : entry.getValue()) {
                if (kind.test(fragment)) {
                    found.putIfAbsent(entry.getKey().substring(prefix.length()), fragment);
                    break;
                }
            }
        }
        return found;
    }

    /**
     * Under how many paths the layout registers each anchor: a node of a kind the export does not
     * know registers its own, which only the layout tells, though a table's composed cells all
     * register under the table's one. A page zone's, for which the file holds no bookmark, is left
     * out.
     *
     * @return each anchor's count of paths, empty without a layout
     */
    Map<String, Integer> anchorPaths() {
        Map<String, java.util.Set<String>> paths = new HashMap<>();
        for (Map.Entry<String, List<PlacedFragment>> entry : fragments.entrySet()) {
            if (entry.getKey().startsWith("@page-zone")) {
                continue;
            }
            for (PlacedFragment fragment : entry.getValue()) {
                if (fragment.payload() instanceof com.demcha.compose.document.layout.payloads.AnchorMarkerPayload marker
                    && !marker.anchor().isEmpty()) {
                    paths.computeIfAbsent(marker.anchor(), key -> new java.util.HashSet<>()).add(entry.getKey());
                }
            }
        }
        Map<String, Integer> counts = new HashMap<>();
        paths.forEach((anchor, registering) -> counts.put(anchor, registering.size()));
        return counts;
    }

    /**
     * The anchors the layout registers under one path on more than one page, and on how many:
     * a node in a table's header row is drawn again on every page the header repeats on, and the
     * page sends a link to it to the last ({@link com.demcha.compose.document.snapshot.PageIndex}).
     * A page zone's, for which the file holds no bookmark, is left out.
     *
     * @return each such anchor's count of pages, empty without a layout
     */
    Map<String, Integer> anchorsDrawnAgain() {
        Map<String, Integer> pages = new HashMap<>();
        for (Map.Entry<String, List<PlacedFragment>> entry : fragments.entrySet()) {
            if (entry.getKey().startsWith("@page-zone")) {
                continue;
            }
            Map<String, java.util.Set<Integer>> onPages = new HashMap<>();
            for (PlacedFragment fragment : entry.getValue()) {
                if (fragment.payload() instanceof com.demcha.compose.document.layout.payloads.AnchorMarkerPayload marker
                    && !marker.anchor().isEmpty()) {
                    onPages.computeIfAbsent(marker.anchor(), key -> new java.util.HashSet<>()).add(fragment.pageIndex());
                }
            }
            onPages.forEach((anchor, drawn) -> {
                if (drawn.size() > 1) {
                    pages.merge(anchor, drawn.size(), Math::max);
                }
            });
        }
        return pages;
    }

    /**
     * The first page a page zone is drawn on.
     *
     * @param zoneIndex the zone's position in the section's zone list
     * @return the page's index, counted from 0, or -1 when the layout carries no such zone
     */
    int zoneFirstPage(int zoneIndex) {
        return zoneFirstPage(zoneIndex, page -> true);
    }

    /**
     * The first page a page zone is drawn on among some, which {@link #zoneText} reads it from:
     * a zone built otherwise for the first page is read for the others on the second page that
     * draws it.
     *
     * @param zoneIndex the zone's position in the section's zone list
     * @param pages     the pages asked about, by index counted from 0
     * @return the page's index, counted from 0, or -1 when the layout draws no such zone on any of them
     */
    int zoneFirstPage(int zoneIndex, java.util.function.IntPredicate pages) {
        java.util.regex.Pattern zone =
                java.util.regex.Pattern.compile("^@page-zone\\[\\d+]\\[" + zoneIndex + "]");
        // The page a zone's fragment is drawn on is the one its path names.
        int first = Integer.MAX_VALUE;
        for (Map.Entry<String, List<PlacedFragment>> entry : fragments.entrySet()) {
            if (zone.matcher(entry.getKey()).find()) {
                for (PlacedFragment fragment : entry.getValue()) {
                    if (pages.test(fragment.pageIndex())) {
                        first = Math.min(first, fragment.pageIndex());
                    }
                }
            }
        }
        return first == Integer.MAX_VALUE ? -1 : first;
    }

    /**
     * The paths the layout gives a tree compiled as a document of its own root: a page zone's
     * content, which the layout lays out apart from the body.
     *
     * @param root the tree's root
     * @return each node's path
     */
    static Map<DocumentNode, String> pathsWithin(DocumentNode root) {
        Map<DocumentNode, String> paths = new IdentityHashMap<>();
        indexPaths(root, null, 0, paths);
        return paths;
    }

    /**
     * The path a note names a node by, to say where in the document it came from: the one the
     * layout graph addresses it by, or, for what a table's cell is composed of, its table's by its
     * cell ({@link #indexPaths}).
     *
     * @param node any authored node
     * @return its path, or null for a node of no tree this index was built from
     */
    String pathOf(DocumentNode node) {
        return node == null ? null : paths.get(node);
    }

    /**
     * The paths of a node and of the blocks holding it, nearest first: where a drawing it paints
     * looks for the paragraph that carries it ({@code DocxDrawingAnchors}).
     *
     * <p>A container the tree starts at is taken to be the page's flow, holding every block on its
     * pages and so none in particular, and is left out: a page flow is one, and every document of
     * the fidelity corpus starts at one. A painted container added at the root is left out too,
     * its drawings going to the paragraph nearest them. Any other node the tree starts at — a
     * section or a stack added at the root — is a block and stays, as does a container further in.
     * A path the tree does not name — a pass of the layout's own, a timeline's rail — has no
     * holders.</p>
     *
     * @param path a node's path ({@link #pathOf})
     * @return its holders' paths, itself first; empty for a path no node of the tree has
     */
    List<String> holdersOf(String path) {
        if (path == null || !nodesByPath().containsKey(path)) {
            return List.of();
        }
        List<String> holders = new ArrayList<>();
        for (String holder = path; holder != null; ) {
            int last = holder.lastIndexOf('/');
            String above = last < 0 ? null : holder.substring(0, last);
            if (above == null && nodesByPath().get(holder) instanceof com.demcha.compose.document.node.ContainerNode) {
                break;
            }
            holders.add(holder);
            holder = above;
        }
        return holders;
    }

    /**
     * The height of one line of the paragraph's text, as the engine measured it.
     *
     * <p>The height of the text on the laid-out lines — the tallest of them, since Word has
     * one height for a paragraph and a shorter one would clip the rest — rather than the
     * paragraph's own style's. The two are the same while every run is set in the
     * paragraph's style. They part when the runs carry a style of their own: a skill rating
     * of dots with a 7.8pt space between each, in a paragraph left at the default size, is a
     * 9.4pt line on the page, and the style's 13pt made every skill row of a CV sidebar
     * 3.6pt taller in Word. Runs larger than the style make the line taller the same way,
     * where the style's height clipped them. An inline picture does not count; the lines
     * that hold one are made room for separately ({@code makeRoomForPictures}). A line with
     * no text at all — an empty line, one holding only a picture — has the style's height,
     * and counts with it. In a paragraph of more than one line, a blank {@code bulletOffset},
     * which the export writes as an indent, does not count towards its line
     * ({@link #writtenTextHeight}).</p>
     *
     * <p>Where the page sets the lines further apart than the tallest of them and the gap —
     * lines of different heights, each set its own height — the page's mean distance between
     * their baselines, less the gap, is the height instead: Word sets every line that far apart,
     * and the first and last lines' baselines stand that far apart on both.</p>
     *
     * <p>Read from every fragment the node emitted: a paragraph split across a page boundary
     * emits one fragment per page, and its tallest line may be on any of them.</p>
     *
     * @param node any node that lays its text out as paragraph lines
     * @return the line height in points, or empty when the node laid out nothing
     */
    OptionalDouble lineHeight(DocumentNode node) {
        double text = 0;
        double style = 0;
        double pitches = 0;
        int pairs = 0;
        double heights = 0;
        int textLines = 0;
        // Only lines on one fragment, of more than one line, are written other than at their
        // tallest — what a paragraph's lines fall short of the page, at whatever height they are
        // written, is owed below it (linesHeight) — and a line of its own is set at its laid-out
        // height where nothing would make up a shorter one (riseIntoItsLine, holdPicturesInTheLine).
        boolean ownWay = textFragmentsOf(node).size() == 1 && lineCount(node) > 1;
        // The layout sets the prefix before the lines its strategy names, and only there.
        com.demcha.compose.document.style.DocumentTextIndent strategy =
                ownWay && node instanceof ParagraphNode paragraphNode
                && !paragraphNode.bulletOffset().isEmpty()
                        ? paragraphNode.indentStrategy()
                        : com.demcha.compose.document.style.DocumentTextIndent.NONE;
        boolean firstPrefixed = strategy == com.demcha.compose.document.style.DocumentTextIndent.FIRST_LINE
                                || strategy == com.demcha.compose.document.style.DocumentTextIndent.ALL_LINES;
        boolean wrappedPrefixed = strategy == com.demcha.compose.document.style.DocumentTextIndent.FROM_SECOND_LINE
                                  || strategy == com.demcha.compose.document.style.DocumentTextIndent.ALL_LINES;
        for (PlacedFragment fragment : textFragmentsOf(node)) {
            if (fragment.payload() instanceof ParagraphFragmentPayload paragraph) {
                ParagraphLine above = null;
                for (ParagraphLine line : paragraph.lines()) {
                    boolean prefixed = above == null ? firstPrefixed : wrappedPrefixed;
                    text = Math.max(text, prefixed ? writtenTextHeight(line) : line.textLineHeight());
                    if (setByText(line)) {
                        heights += line.lineHeight();
                        textLines++;
                    }
                    // A line a picture makes taller is made room for on its own (makeRoomForPictures).
                    if (above != null && setByText(above) && setByText(line)) {
                        pitches += above.baselineOffsetFromBottom() + Math.max(0, paragraph.lineGap())
                                   + line.lineHeight() - line.baselineOffsetFromBottom();
                        pairs++;
                    }
                    above = line;
                }
                if (style <= 0) {
                    style = paragraph.lineHeight();
                }
            }
        }
        if (text > 0) {
            // Word sets every line of a paragraph one height apart; the page sets each pair of
            // lines its own distance apart. Where those differ, the page's mean distance — less
            // the gap Word is given on top (applyLineGap) — keeps the first and last lines where
            // the page has them, never below the tallest written line, which would clip it. Nor
            // above the lines' mean height: the paragraph would come out taller than the page,
            // and a surplus only comes out of the space below it (settleTheLinesWithThePage).
            if (ownWay && pairs > 0 && textLines > 0) {
                double pitch = pitches / pairs - Math.max(0, lineGap(node));
                text = Math.max(text, Math.min(pitch, heights / textLines));
            }
            return OptionalDouble.of(text);
        }
        return style > 0 ? OptionalDouble.of(style) : OptionalDouble.empty();
    }

    /**
     * How tall the page sets a node's lines together: each line's own height and the gap
     * between each two. Empty when the lines are not on one fragment, or a picture makes one
     * of them taller than its text — those are made room for on their own.
     *
     * @param node any node that lays its text out as paragraph lines
     * @return the height in points, or empty
     */
    OptionalDouble linesHeight(DocumentNode node) {
        List<PlacedFragment> fragments = textFragmentsOf(node);
        if (fragments.size() != 1 || !(fragments.get(0).payload() instanceof ParagraphFragmentPayload paragraph)) {
            return OptionalDouble.empty();
        }
        return linesHeight(paragraph.lines(), Math.max(0, paragraph.lineGap()));
    }

    /** Lines' heights and the gap between each two, or empty where there are none or one is not set by its text. */
    private static OptionalDouble linesHeight(List<ParagraphLine> lines, double gap) {
        if (lines.isEmpty()) {
            return OptionalDouble.empty();
        }
        double height = gap * (lines.size() - 1);
        for (ParagraphLine line : lines) {
            if (!setByText(line)) {
                return OptionalDouble.empty();
            }
            height += line.lineHeight();
        }
        return OptionalDouble.of(height);
    }

    /**
     * The page's mean distance between the baselines of a node's lines, the gap included, over
     * each two neighbouring lines as tall as their text. Empty when the lines are not on one
     * fragment, or no two neighbours are.
     *
     * @param node any node that lays its text out as paragraph lines
     * @return the distance in points, or empty
     */
    OptionalDouble linePitch(DocumentNode node) {
        List<PlacedFragment> fragments = textFragmentsOf(node);
        if (fragments.size() != 1 || !(fragments.get(0).payload() instanceof ParagraphFragmentPayload paragraph)) {
            return OptionalDouble.empty();
        }
        double pitches = 0;
        int pairs = 0;
        ParagraphLine above = null;
        for (ParagraphLine line : paragraph.lines()) {
            if (above != null && setByText(above) && setByText(line)) {
                pitches += above.baselineOffsetFromBottom() + Math.max(0, paragraph.lineGap())
                           + line.lineHeight() - line.baselineOffsetFromBottom();
                pairs++;
            }
            above = line;
        }
        return pairs == 0 ? OptionalDouble.empty() : OptionalDouble.of(pitches / pairs);
    }

    /** Whether a line is as tall as its text, nothing inline making it taller. */
    private static boolean setByText(ParagraphLine line) {
        return Math.abs(line.lineHeight() - line.textLineHeight()) < 0.01;
    }

    /**
     * The height of a line's text the export writes: the line's own, less a leading span of
     * blank prefix the page sets in the paragraph's style ({@code bulletOffset}), which the
     * export writes as an indent and not as text. The page measures that span with the rest,
     * so a prefix in a face taller than the runs made a wrapped line taller than its text.
     */
    private static double writtenTextHeight(ParagraphLine line) {
        List<com.demcha.compose.document.layout.payloads.ParagraphSpan> spans = line.spans();
        if (spans.size() < 2
            || !(spans.get(0) instanceof com.demcha.compose.document.layout.payloads.ParagraphTextSpan prefix)
            || !prefix.text().isBlank()) {
            return line.textLineHeight();
        }
        double height = 0;
        for (int i = 1; i < spans.size(); i++) {
            if (spans.get(i) instanceof com.demcha.compose.document.layout.payloads.ParagraphTextSpan span) {
                height = Math.max(height, span.height());
            }
        }
        return height > 0 ? Math.min(height, line.textLineHeight()) : line.textLineHeight();
    }

    /**
     * The first line a node laid out as paragraph lines: its height, its text's ascent and
     * how far its baseline sits above its bottom.
     *
     * @param node any node that lays out as paragraph lines
     * @return the line, or empty when the node laid out nothing
     */
    java.util.Optional<ParagraphLine> firstLine(DocumentNode node) {
        for (PlacedFragment fragment : textFragmentsOf(node)) {
            if (fragment.payload() instanceof ParagraphFragmentPayload paragraph && !paragraph.lines().isEmpty()) {
                return java.util.Optional.of(paragraph.lines().get(0));
            }
        }
        return java.util.Optional.empty();
    }

    /**
     * How far right of its marker a list's first item's text starts, as the page sets it: the
     * marker's width and the gap after it. A list whose marker the page draws is laid out as
     * a fragment for the marker and one for the item's text beside it.
     *
     * @param list the list
     * @return the distance in points, or empty when the list laid out no marker beside its text
     */
    OptionalDouble markerToText(DocumentNode list) {
        return markerToText(list, null);
    }

    /**
     * How far right of its marker a list's first item's text starts, the marker drawn or, when
     * {@code markerText} is given, a marker of that text laid out as a fragment of its own.
     *
     * @param list       the list
     * @param markerText the marker's letters, or {@code null} for a drawn marker
     * @return the distance in points, or empty when the list laid out no such marker beside its text
     */
    OptionalDouble markerToText(DocumentNode list, String markerText) {
        List<PlacedFragment> own = textFragmentsOf(list);
        int index = markerFragment(own, markerText);
        return index < 0 ? OptionalDouble.empty() : OptionalDouble.of(own.get(index + 1).x() - own.get(index).x());
    }

    /**
     * The line a list's first item's marker of the text given is set in, as the page sets it
     * (see {@link #markerToText(DocumentNode, String)}): its width, and the pieces of it in the
     * sizes they are set in. A marker the layout matched is a fragment of one line.
     */
    java.util.Optional<ParagraphLine> markerLine(DocumentNode list, String markerText) {
        List<PlacedFragment> own = textFragmentsOf(list);
        int index = markerFragment(own, markerText);
        if (index < 0 || !(own.get(index).payload() instanceof ParagraphFragmentPayload marker)) {
            return java.util.Optional.empty();
        }
        return java.util.Optional.of(marker.lines().get(0));
    }

    /** Where among a list's fragments its first marker beside its text is, or -1. */
    private static int markerFragment(List<PlacedFragment> own, String markerText) {
        for (int index = 0; index + 1 < own.size(); index++) {
            if (own.get(index).payload() instanceof ParagraphFragmentPayload marker
                && own.get(index + 1).payload() instanceof ParagraphFragmentPayload text
                && isMarker(marker, markerText) && !isMarker(text, markerText) && !drawsOnly(text)) {
                return index;
            }
        }
        return -1;
    }

    private static boolean isMarker(ParagraphFragmentPayload paragraph, String markerText) {
        if (markerText == null) {
            return drawsOnly(paragraph);
        }
        String letters = markerText.strip();
        return !letters.isEmpty() && paragraph.lines().size() == 1
               && paragraph.lines().get(0).text().strip().equals(letters);
    }

    /** Whether a paragraph fragment holds nothing but drawings — a list's drawn marker. */
    private static boolean drawsOnly(ParagraphFragmentPayload paragraph) {
        return !paragraph.lines().isEmpty() && paragraph.lines().stream().allMatch(line -> !line.spans().isEmpty()
                && line.spans().stream().noneMatch(span -> span instanceof com.demcha.compose.document.layout.payloads.ParagraphTextSpan));
    }

    /**
     * Where a node's first line of text starts, measured up from the foot of its page: the top
     * of the first fragment holding its lines, inside the paragraph's padding, where the page
     * starts setting them.
     *
     * @param node any node that lays out as paragraph lines
     * @return the top in points, or empty when the node laid out nothing
     */
    OptionalDouble firstLineTop(DocumentNode node) {
        for (PlacedFragment fragment : textFragmentsOf(node)) {
            if (fragment.payload() instanceof ParagraphFragmentPayload paragraph && !paragraph.lines().isEmpty()) {
                return OptionalDouble.of(ParagraphLineGeometry.contentTop(fragment.y(), fragment.height(),
                        paragraph.padding().top()));
            }
        }
        return OptionalDouble.empty();
    }

    /**
     * Where the page sets a node's first lines of text: the content box of the first fragment
     * holding them, inside the paragraph's padding.
     *
     * @param node any node that lays out as paragraph lines
     * @return the box, or empty when the node laid out nothing
     */
    java.util.Optional<TextBox> firstTextBox(DocumentNode node) {
        for (PlacedFragment fragment : textFragmentsOf(node)) {
            if (fragment.payload() instanceof ParagraphFragmentPayload paragraph) {
                TextBox box = textBoxOf(fragment, paragraph);
                if (box != null) {
                    return java.util.Optional.of(box);
                }
            }
        }
        return java.util.Optional.empty();
    }

    /**
     * Where the page sets the lines of one fragment of paragraph text: its content box, inside the
     * paragraph's padding, and its first line's baseline. {@code null} for a fragment holding no
     * line.
     */
    private static TextBox textBoxOf(PlacedFragment fragment, ParagraphFragmentPayload paragraph) {
        if (paragraph.lines().isEmpty()) {
            return null;
        }
        double top = ParagraphLineGeometry.contentTop(fragment.y(), fragment.height(), paragraph.padding().top());
        ParagraphLine first = paragraph.lines().get(0);
        return new TextBox(fragment.pageIndex(),
                fragment.x() + paragraph.padding().left(),
                fragment.x() + fragment.width() - paragraph.padding().right(),
                top, top - first.lineHeight() + first.baselineOffsetFromBottom());
    }

    /**
     * The content box of a node's first fragment of text, and its first line's baseline.
     *
     * @param page     the page, counted within the section
     * @param left     its left edge, from the page's left edge
     * @param right    its right edge, from the page's left edge
     * @param top      its top edge, measured up from the foot of the page
     * @param baseline its first line's baseline, measured up from the foot of the page
     */
    record TextBox(int page, double left, double right, double top, double baseline) {
    }

    /**
     * Every line a node laid out, page after page, in order.
     *
     * @param node any node that lays out as paragraph lines
     * @return the lines, empty when the node laid out none
     */
    List<ParagraphLine> lines(DocumentNode node) {
        List<ParagraphLine> lines = new ArrayList<>();
        for (PlacedFragment fragment : textFragmentsOf(node)) {
            if (fragment.payload() instanceof ParagraphFragmentPayload paragraph) {
                lines.addAll(paragraph.lines());
            }
        }
        return lines;
    }

    /**
     * The width of a node's widest laid-out line when every line of it is one word: a word with
     * nowhere to break — an address, a link — longer than the width it is given is set whole,
     * wider than that width. A node with a line of several words has none: the page broke it
     * where it fits, and the room a long word would take would let those lines take more words.
     *
     * @param node any node that lays out as paragraph lines
     * @return the width in points, 0 when any line holds more than one word or none is laid out
     */
    double unbrokenWidth(DocumentNode node) {
        double widest = 0;
        for (PlacedFragment fragment : textFragmentsOf(node)) {
            if (fragment.payload() instanceof ParagraphFragmentPayload paragraph) {
                for (ParagraphLine line : paragraph.lines()) {
                    String text = line.text().strip();
                    if (text.chars().anyMatch(Character::isWhitespace)) {
                        return 0;
                    }
                    if (!text.isEmpty()) {
                        widest = Math.max(widest, line.width());
                    }
                }
            }
        }
        return widest;
    }

    /**
     * The text a node laid out as paragraph lines, as the layout wrote it.
     *
     * <p>A page reference's number is known only once the document is paginated, so the
     * layout resolves it and lays out the number as text; this reads that text back rather
     * than resolving the page a second time.</p>
     *
     * @param node any node that lays out as paragraph lines
     * @return the laid-out text, or empty when the node laid out nothing
     */
    java.util.Optional<String> laidOutText(DocumentNode node) {
        for (PlacedFragment fragment : fragmentsOf(node)) {
            if (fragment.payload() instanceof ParagraphFragmentPayload paragraph
                && !paragraph.lines().isEmpty()) {
                StringBuilder text = new StringBuilder();
                paragraph.lines().forEach(line -> text.append(line.text()));
                return java.util.Optional.of(text.toString());
            }
        }
        return java.util.Optional.empty();
    }

    /**
     * The resolved width of every column of a table.
     *
     * <p>Derived from the cells rather than from the column specs, because that is where
     * the answer is: an {@code auto} column's width is its content's, and the resolved
     * cells carry the width it came out at. The boundaries are collected across every row
     * so a row whose cells span columns contributes its edges without hiding the ones a
     * plainer row shows.</p>
     *
     * @param node the table being written
     * @return one width per column in order, or {@code null} when the table laid out nothing
     */
    double[] tableColumns(DocumentNode node, int columnCount) {
        PlacedNode placedTable = placedFor(node);
        if (placedTable == null || placedTable.placementWidth() <= 0) {
            return null;
        }
        double width = rowsWidth(placedTable);

        TreeSet<Double> boundaries = new TreeSet<>();
        for (PlacedFragment fragment : ownRows(node)) {
            for (TableResolvedCell cell : ((TableRowFragmentPayload) fragment.payload()).cells()) {
                boundaries.add(round(cell.x()));
            }
        }
        if (boundaries.isEmpty()) {
            return null;
        }
        boundaries.add(round(width));
        double[] widths = widthsBetween(new ArrayList<>(boundaries));
        // The grid has to be the table's own. A column count that disagrees with the one
        // the table resolves means something else contributed a boundary, and a wrong grid
        // is worse than none: Word would place every column edge where it was told.
        return widths != null && widths.length == columnCount ? widths : null;
    }

    /**
     * Where each of a row's children starts, and how wide the row is.
     *
     * <p>A row divides its width by weights, by an even split, by explicit columns or by
     * the flex path, and two of those measure their children. The layout resolved whichever
     * applied, so this reads the answer instead of reproducing the rule.</p>
     *
     * <p>Only the <em>starts</em> are read, because only they are the slots'. A placed
     * child is as wide as its own content — a paragraph reading "Left" measures a few
     * points whatever slot it was given — so its width says nothing about where its column
     * ends. Where the next one begins does, and the gap between them is a number the row
     * itself states.</p>
     *
     * @param row the row being carried as a one-row table
     * @return {@code {rowWidth, x0, x1, ...}}, the starts relative to the row's left edge,
     *         or {@code null} when the row or one of its children laid out nothing
     */
    double[] rowChildStarts(DocumentNode row) {
        PlacedNode rowNode = placedFor(row);
        if (rowNode == null || rowNode.placementWidth() <= 0) {
            return null;
        }
        List<DocumentNode> children = row.children();
        if (children.isEmpty()) {
            return null;
        }
        double[] starts = new double[1 + children.size()];
        starts[0] = rowNode.placementWidth();
        for (int index = 0; index < children.size(); index++) {
            PlacedNode child = placedFor(children.get(index));
            if (child == null) {
                return null;
            }
            starts[1 + index] = child.placementX() - rowNode.placementX();
        }
        return starts;
    }

    /**
     * The row fragments that belong to the table itself, each carrying at least one cell.
     *
     * <p>A table whose cell is built from another table emits that inner table's rows under
     * the <em>owner's</em> path, so the fragments at one path are not all one table's. A row
     * of this table spans this table; a nested one stops short, and mixing the two produced a
     * grid with more columns than the table has.</p>
     */
    private List<PlacedFragment> ownRows(DocumentNode table) {
        PlacedNode placedTable = placedFor(table);
        if (placedTable == null || placedTable.placementWidth() <= 0) {
            return List.of();
        }
        double width = rowsWidth(placedTable);
        List<PlacedFragment> rows = new ArrayList<>();
        for (PlacedFragment fragment : fragmentsOf(table)) {
            if (!(fragment.payload() instanceof TableRowFragmentPayload row) || row.cells().isEmpty()) {
                continue;
            }
            double rowRight = 0;
            for (TableResolvedCell cell : row.cells()) {
                rowRight = Math.max(rowRight, cell.x() + cell.width());
            }
            if (Math.abs(rowRight - width) <= 0.5) {
                rows.add(fragment);
            }
        }
        return rows;
    }

    /**
     * How wide a table's rows are: its placement less its padding on either side, which the
     * page draws the rows inside. Measured against the placement itself, a table with side
     * padding matched none of its rows, and lost its grid, its row heights and its unbroken
     * rows to Word's own.
     */
    private static double rowsWidth(PlacedNode table) {
        return table.placementWidth() - table.padding().left() - table.padding().right();
    }

    private List<PlacedFragment> fragmentsOf(DocumentNode node) {
        String path = paths.get(node);
        return path == null ? List.of() : fragments.getOrDefault(path, List.of());
    }

    /**
     * The fragments that hold a node's lines of text: its own, or — for a paragraph or a list
     * composed in a table cell, which the layout gives no path of its own — the ones its table laid
     * out for it.
     */
    private List<PlacedFragment> textFragmentsOf(DocumentNode node) {
        List<PlacedFragment> own = fragmentsOf(node);
        if (!own.isEmpty() || !(node instanceof ParagraphNode || node instanceof ListNode) || fragments.isEmpty()) {
            return own;
        }
        if (composedText == null) {
            composedText = matchComposedText();
        }
        return composedText.getOrDefault(node, List.of());
    }

    /**
     * Pairs every paragraph and every list composed in a table cell with the fragments its table
     * laid out for it.
     *
     * <p>A composed cell's content is laid out under the table's path, so its paragraphs' lines
     * sit among the table's own fragments and not at a path of their own. Without them a
     * paragraph in a cell was written at the height Word gives the face — 13.4pt for a 9pt
     * Gothic A1 line the page sets at 9.1 — and every row of such a table ran taller than the
     * page's. Cells are laid out in order, and so is what each holds, so the paragraphs and lists
     * are walked in that order, and each takes its fragment in its turn. A paragraph takes the
     * first fragment not yet taken whose text is its own as authored; where none is, the first
     * whose lines set its markdown as the page reads it, marks dropped, in its faces and sizes
     * ({@link #byMarkdown}), or in proportion where it is auto-sized. Were it matched after the
     * nodes that follow it, its line would go to one whose text is its own with the marks
     * dropped: a plain {@code Active} after {@code **Active**}, a list's item {@code 0.00} after
     * {@code **0.00**}. A paragraph whose text no fragment carries so is left without one, as
     * before. A list takes the run of lines that holds its items as the page lays them out,
     * opening at a line no node before it took ({@link #itemFragments}).</p>
     */
    private Map<DocumentNode, List<PlacedFragment>> matchComposedText() {
        Map<DocumentNode, List<PlacedFragment>> matched = new IdentityHashMap<>();
        for (DocumentNode table : paths.keySet()) {
            List<PlacedFragment> own = table instanceof TableNode ? fragmentsOf(table) : List.of();
            if (own.isEmpty()) {
                // A table composed in a cell has none: the table holding it lays its lines out.
                continue;
            }
            TableNode tableNode = (TableNode) table;
            List<DocumentNode> composed = new ArrayList<>();
            collectComposedText(tableNode, composed);
            if (composed.isEmpty()) {
                continue;
            }
            // One queue per text, in layout order: each paragraph takes the first of its own text
            // still waiting, and each list the first run its first item's opens, so pairing a table
            // is linear in its cells.
            TableLines lines = new TableLines();
            for (PlacedFragment fragment : own) {
                if (fragment.payload() instanceof ParagraphFragmentPayload) {
                    lines.add(fragment);
                }
            }
            for (DocumentNode node : composed) {
                if (node instanceof ListNode list) {
                    List<PlacedFragment> items = itemFragments(list, lines);
                    if (!items.isEmpty()) {
                        items.forEach(lines::take);
                        matched.put(list, items);
                    }
                    continue;
                }
                ParagraphNode paragraph = (ParagraphNode) node;
                java.util.ArrayDeque<PlacedFragment> waiting = waitingFor(lines.byText, authoredText(paragraph));
                PlacedFragment fragment = waiting != null ? waiting.peek() : byMarkdown(paragraph, lines);
                if (fragment != null) {
                    lines.take(fragment);
                    matched.put(paragraph, List.of(fragment));
                }
            }
        }
        return matched;
    }

    /**
     * The fragment of a paragraph no line of its text as authored is waiting for, by its text as
     * the page reads its markdown, where its session does: marks dropped, and only a fragment whose
     * lines set the pieces as they are read; {@code null} where none is. Matched in its turn, before
     * the paragraphs after it: a plain one of the same text, marks dropped, would take this one's
     * line first — {@code **Active**} at 14pt beside {@code Active} at 9pt — and be written at its
     * height, this one left with no line and its marks written as letters. A fragment of the same
     * text in another face or size is another paragraph's: taken, its lines would cut this one's
     * letters. One whose own line holds other letters — a {@code bulletOffset}'s before its text —
     * finds none of its own waiting here, and takes a later paragraph's line where that sets its
     * pieces as they are read, in the same faces and sizes, or in proportion where it is
     * auto-sized.
     */
    private static PlacedFragment byMarkdown(ParagraphNode paragraph, TableLines lines) {
        if (!DocxMarkdown.mayRead(paragraph) || paragraph.textStyle() == null) {
            return null;
        }
        List<DocxMarkdown.Piece> pieces = DocxMarkdown.read(paragraph.text(), paragraph.textStyle());
        java.util.ArrayDeque<PlacedFragment> waiting = waitingFor(lines.byText, DocxMarkdown.text(pieces));
        return waiting == null ? null : waiting.stream()
                .filter(candidate -> setsThePieces(paragraph, pieces, candidate)).findFirst().orElse(null);
    }

    /**
     * Whether a fragment's lines set a paragraph's markdown pieces as they are read
     * ({@link DocxMarkdown#laidOutIn}) — an auto-sized paragraph's at sizes in proportion
     * ({@link DocxMarkdown#scaleIn}), the size the page fits it to not known before its lines are
     * found. A fragment whose lines lead with a prefix's letters carries other text than the
     * pieces, and is never offered.
     */
    private static boolean setsThePieces(ParagraphNode paragraph, List<DocxMarkdown.Piece> pieces, PlacedFragment fragment) {
        List<ParagraphLine> lines = ((ParagraphFragmentPayload) fragment.payload()).lines();
        return paragraph.autoSize() != null
                ? !Double.isNaN(DocxMarkdown.scaleIn(pieces, lines, ""))
                : DocxMarkdown.laidOutIn(pieces, lines, "");
    }

    /** The fragments of a text still waiting for a paragraph, or {@code null} where none is. */
    private static java.util.ArrayDeque<PlacedFragment> waitingFor(Map<String, java.util.ArrayDeque<PlacedFragment>> byText,
                                                                  String text) {
        String key = comparable(text);
        java.util.ArrayDeque<PlacedFragment> waiting = key.isEmpty() ? null : byText.get(key);
        return waiting == null || waiting.isEmpty() ? null : waiting;
    }

    /**
     * A table's lines of text in layout order, each with its text as {@link #comparable} has it, and
     * the ones no paragraph or list composed in its cells has taken yet, a queue per text.
     */
    private static final class TableLines {
        private final List<PlacedFragment> fragments = new ArrayList<>();
        private final Map<PlacedFragment, Integer> index = new IdentityHashMap<>();
        private final List<String> keys = new ArrayList<>();
        private final Map<String, java.util.ArrayDeque<PlacedFragment>> byText = new HashMap<>();

        void add(PlacedFragment fragment) {
            StringBuilder text = new StringBuilder();
            ((ParagraphFragmentPayload) fragment.payload()).lines().forEach(line -> text.append(line.text()));
            String key = comparable(text.toString());
            index.put(fragment, fragments.size());
            fragments.add(fragment);
            keys.add(key);
            byText.computeIfAbsent(key, ignored -> new java.util.ArrayDeque<>()).add(fragment);
        }

        void take(PlacedFragment fragment) {
            java.util.ArrayDeque<PlacedFragment> waiting = byText.get(keys.get(index.get(fragment)));
            // A paragraph takes the first of its text, and a list's lines are mostly the first of theirs.
            if (waiting.peekFirst() == fragment) {
                waiting.pollFirst();
            } else {
                waiting.removeIf(line -> line == fragment);
            }
        }
    }

    /**
     * An item of a list as its table's lines hold it: the text of the line the page sets it in, its
     * marker and indent before it where the page sets them in its text, and the marker the page sets
     * in a column of its own before it, or {@code null} for none.
     */
    private record ItemLine(String text, com.demcha.compose.document.node.ListMarker column) {
    }

    /**
     * The fragments a list composed in a table cell was laid out in, among its table's lines in
     * layout order: the run that holds each of its items in turn, opening at a line of its first
     * item's no paragraph or list before it took — a line whose text is the item's as the page lays
     * it out, its marker and indent before it where the page sets them in its text
     * ({@link DocxMarkdown#items}), and, for a {@code hangingIndent} list, the item's marker before it
     * where the page sets one in a column of its own, level with it ({@link #itemLines}). Its lines
     * after the opening are the list's own: the table lays a cell's content out whole, in order.
     *
     * <p>Empty, the list left without lines as before, where no run of its table's lines holds its
     * items so: an item of runs, whose text is not read here; a blank item the page sets a marker
     * alone for, as in the flow; an item the page runs onto the next page, laid out as a piece on
     * each; one whose text the page reads as markdown, its marks dropped.</p>
     */
    private static List<PlacedFragment> itemFragments(ListNode list, TableLines lines) {
        List<ItemLine> items = itemLinesOf(list);
        if (items.isEmpty()) {
            return List.of();
        }
        // A run opens at its first item's line, or at the marker set level before it.
        java.util.ArrayDeque<PlacedFragment> openings = lines.byText.get(items.get(0).text());
        for (PlacedFragment opening : openings == null ? List.<PlacedFragment>of() : openings) {
            int at = lines.index.get(opening);
            boolean marked = at > 0 && isTheMarker(lines, at - 1, items.get(0));
            List<PlacedFragment> run = itemsFrom(lines, marked ? at - 1 : at, items);
            if (run != null) {
                return run;
            }
        }
        return List.of();
    }

    /** The lines from {@code start} on that hold the items in turn, or {@code null} where they do not. */
    private static List<PlacedFragment> itemsFrom(TableLines lines, int start, List<ItemLine> items) {
        List<PlacedFragment> run = new ArrayList<>();
        int at = start;
        for (ItemLine item : items) {
            if (at < lines.fragments.size() && isTheMarker(lines, at, item)) {
                run.add(lines.fragments.get(at++));
            }
            if (at >= lines.fragments.size() || !lines.keys.get(at).equals(item.text())) {
                return null;
            }
            run.add(lines.fragments.get(at++));
        }
        return run;
    }

    /**
     * Whether the line at {@code at} is an item's marker set in a column of its own: the line the page
     * lays out for a visible marker just before its item's text, level with it — only a drawing, for a
     * drawn one. A marker that draws nothing lays out no line, so the line level before the item's is
     * another node's: a paragraph's in the cell before.
     */
    private static boolean isTheMarker(TableLines lines, int at, ItemLine item) {
        if (item.column() == null || !item.column().isVisible() || at + 1 >= lines.fragments.size()
            || !lines.keys.get(at + 1).equals(item.text()) || !level(lines.fragments.get(at), lines.fragments.get(at + 1))) {
            return false;
        }
        return !item.column().isRich() || drawsOnly((ParagraphFragmentPayload) lines.fragments.get(at).payload());
    }

    /**
     * Every item a list writes, as its table's lines would hold it ({@link ItemLine}), in the order
     * {@link DocxMarkdown#items} reads them; empty for a list that cannot be matched: one holding an
     * item of runs, a blank item of a {@code hangingIndent} list, or an item of no text.
     */
    private static List<ItemLine> itemLinesOf(ListNode list) {
        if (holdsAnItemOfRuns(list.nestedItems())) {
            return List.of();
        }
        List<com.demcha.compose.document.node.ListMarker> markers = new ArrayList<>();
        for (String item : list.items()) {
            if (!com.demcha.compose.document.node.ListMarker.normalizeItemText(item, list.normalizeMarkers()).isBlank()) {
                markers.add(list.marker());
            } else if (list.hangingIndent() && list.nestedItems().isEmpty() && list.marker().isVisible()) {
                // The page draws its marker as a row of its own, which the export does not write.
                return List.of();
            }
        }
        addMarkers(list.nestedItems(), 0, markers);
        // One reading an item, in the same order: no item of runs, which the readings leave out.
        List<DocxMarkdown.ItemReading> readings = DocxMarkdown.items(list);
        List<ItemLine> items = new ArrayList<>();
        for (int index = 0; index < readings.size(); index++) {
            DocxMarkdown.ItemReading reading = readings.get(index);
            String text = comparable(reading.prefix() + reading.text());
            if (text.isEmpty()) {
                return List.of();
            }
            items.add(new ItemLine(text, list.hangingIndent() ? markers.get(index) : null));
        }
        return items;
    }

    /** The marker each item of a tree takes, its own or its depth's, depth first. */
    private static void addMarkers(List<ListItem> items, int depth,
                                   List<com.demcha.compose.document.node.ListMarker> into) {
        for (ListItem item : items) {
            into.add(item.marker() != null ? item.marker() : com.demcha.compose.document.node.ListMarker.defaultForDepth(depth));
            addMarkers(item.children(), depth + 1, into);
        }
    }

    /** Whether two fragments stand level, one line of a list's item: its marker and its text. */
    private static boolean level(PlacedFragment one, PlacedFragment other) {
        return one.pageIndex() == other.pageIndex()
               && Math.abs(one.y() - other.y()) < 0.01
               && Math.abs(one.height() - other.height()) < 0.01;
    }

    private static boolean holdsAnItemOfRuns(List<ListItem> items) {
        for (ListItem item : items) {
            if (item.isRich() || holdsAnItemOfRuns(item.children())) {
                return true;
            }
        }
        return false;
    }

    /** The paragraphs and lists a table's composed cells hold, nested tables' included, in layout order. */
    private static void collectComposedText(TableNode table, List<DocumentNode> into) {
        for (List<DocumentTableCell> row : table.rows()) {
            for (DocumentTableCell cell : row) {
                if (cell != null && cell.content() != null) {
                    collectText(cell.content(), into);
                }
            }
        }
    }

    private static void collectText(DocumentNode node, List<DocumentNode> into) {
        if (node instanceof ParagraphNode || node instanceof ListNode) {
            into.add(node);
            return;
        }
        if (node instanceof TableNode nested) {
            collectComposedText(nested, into);
        }
        for (DocumentNode child : node.children()) {
            collectText(child, into);
        }
    }

    static String authoredText(ParagraphNode paragraph) {
        if (paragraph.inlineRuns() == null || paragraph.inlineRuns().isEmpty()) {
            return paragraph.text() == null ? "" : paragraph.text();
        }
        // As the layout writes a line's text: a run's text and a chip's, and nothing for a
        // picture, an icon or a shape. Leaving the paragraph out instead left its fragment for a
        // later paragraph of the same text to take, with this one's line.
        StringBuilder text = new StringBuilder();
        for (InlineRun run : paragraph.inlineRuns()) {
            if (run instanceof InlineTextRun textRun && textRun.text() != null) {
                text.append(textRun.text());
            } else if (run instanceof com.demcha.compose.document.node.InlineHighlightRun chip && chip.text() != null) {
                text.append(chip.text());
            }
        }
        return text.toString();
    }

    private static final java.util.regex.Pattern WHITESPACE = java.util.regex.Pattern.compile("\\s+");

    /** Text as both sides can agree on it: wrapping drops spaces, and a style may set capitals. */
    private static String comparable(String text) {
        return WHITESPACE.matcher(text).replaceAll("").toLowerCase(java.util.Locale.ROOT);
    }

    /**
     * Every line of text and every picture the layout set on one page, whatever node set it.
     *
     * @param page the page, as a fragment counts it
     * @return those fragments, empty when there are none or there is no layout
     */
    List<PlacedFragment> textOnPage(int page) {
        if (textByPage == null) {
            textByPage = new HashMap<>();
            for (List<PlacedFragment> atPath : fragments.values()) {
                for (PlacedFragment fragment : atPath) {
                    if (fragment.payload() instanceof ParagraphFragmentPayload
                        || fragment.payload() instanceof com.demcha.compose.document.layout.payloads.ImageFragmentPayload) {
                        textByPage.computeIfAbsent(fragment.pageIndex(), key -> new ArrayList<>()).add(fragment);
                    }
                }
            }
        }
        return textByPage.getOrDefault(page, List.of());
    }

    /**
     * The fragments a node painted itself, not its children's.
     *
     * @param node a node of the graph
     * @return its fragments in paint order, empty when it painted none or there is no layout
     */
    List<PlacedFragment> ownFragments(DocumentNode node) {
        return fragmentsOf(node);
    }

    /**
     * The colour the page shows under a node: what it painted before the node's first fragment,
     * at that fragment's centre, each fill laid over the one before on the page's white.
     *
     * <p>For a translucent colour Word can only hold opaque, flattened against it, so the file
     * shows on first opening the colour the page shows — a white rule at half strength over a
     * page's navy sidebar is a pale navy, not white.</p>
     *
     * @param node a node of the graph
     * @return that colour, or empty where nothing tells: no layout, no fragment of the node's
     *         own — content composed in a table cell has none — or something under it whose colour
     *         at that point the layout does not carry: a picture, a barcode, a gradient, a fill
     *         under a transform
     */
    java.util.Optional<java.awt.Color> colourUnder(DocumentNode node) {
        return colourUnder(paths.get(node));
    }

    /**
     * The colour the page shows under the node at a path, as {@link #colourUnder(DocumentNode)}.
     *
     * @param path a node's path, or {@code null}
     * @return that colour, or empty where nothing tells
     */
    java.util.Optional<java.awt.Color> colourUnder(String path) {
        List<PlacedFragment> own = path == null ? List.of() : fragments.getOrDefault(path, List.of());
        if (own.isEmpty()) {
            return java.util.Optional.empty();
        }
        PlacedFragment first = own.get(0);
        return colourUnder(first, first.x() + first.width() / 2, first.y() + first.height() / 2);
    }

    /**
     * The colour the page shows under one of a table's cells, at the cell's centre, painted
     * before the table's first row on the page where the cell first stands.
     *
     * @param table  the table node
     * @param row    the cell's logical row
     * @param column the cell's first column
     * @return that colour, or empty where nothing tells, as {@link #colourUnder(DocumentNode)}
     */
    java.util.Optional<java.awt.Color> colourUnderCell(DocumentNode table, int row, int column) {
        if (isEmpty()) {
            // Nothing to tell, and the index with no layout is shared: its caches stay empty.
            return java.util.Optional.empty();
        }
        List<CellBox> boxes = cellBoxes(table, row, column);
        if (boxes.isEmpty()) {
            return java.util.Optional.empty();
        }
        CellBox box = boxes.get(0);
        PlacedFragment firstRow = firstRows.computeIfAbsent(table, node -> {
            Map<Integer, PlacedFragment> byPage = new HashMap<>();
            for (PlacedFragment rowFragment : ownRows(node)) {
                byPage.putIfAbsent(rowFragment.pageIndex(), rowFragment);
            }
            return byPage;
        }).get(box.page());
        return firstRow == null ? java.util.Optional.empty()
                : colourUnder(firstRow, (box.left() + box.right()) / 2, (box.bottom() + box.top()) / 2);
    }

    /**
     * What the page painted at a point before a fragment, over its white, as Word shows it:
     * rectangles, ellipses, polygons, paths and table cells in their fill colours, a row's own fill
     * left out. Written, that fill is its panel's shading, and only what the row holds stands on
     * it, read off the panel as written; what the page lays over the row from outside it Word
     * writes before or after the panel, over what is under the row. Kept from its panel, the fill
     * is not written at all. A picture, a barcode, a
     * gradient, a fill drawn under a transform, or what the layout paints in a payload this does
     * not know, covering the point, leaves the colour unknown.
     */
    private java.util.Optional<java.awt.Color> colourUnder(PlacedFragment above, double x, double y) {
        List<PlacedFragment> page = paintedOn(above.pageIndex());
        int until = indexOf(page, above);
        if (until < 0) {
            return java.util.Optional.empty();
        }
        java.awt.Color colour = java.awt.Color.WHITE;
        int turned = 0;
        for (int index = 0; index < until; index++) {
            PlacedFragment fragment = page.get(index);
            Object payload = fragment.payload();
            if (payload instanceof com.demcha.compose.document.layout.payloads.TransformBeginPayload) {
                turned++;
                continue;
            }
            if (payload instanceof com.demcha.compose.document.layout.payloads.TransformEndPayload) {
                turned = Math.max(0, turned - 1);
                continue;
            }
            if (payload == null || PAINTS_NO_FILL.contains(payload.getClass()) || aRowsOwnFill(fragment)) {
                continue;
            }
            java.awt.Color fill = solidFillAt(fragment, x, y);
            if (!colourKnownAt(fragment, x, y) || (fill != null && turned > 0)) {
                return java.util.Optional.empty();
            }
            if (fill != null) {
                colour = DocxTranslucency.flatten(fill, colour);
            }
        }
        return java.util.Optional.of(colour);
    }

    /**
     * The payloads that paint no fill: text and strokes are ink over what is under them, and the
     * rest mark a place or open and close a clip.
     */
    private static final java.util.Set<Class<?>> PAINTS_NO_FILL = java.util.Set.of(
            ParagraphFragmentPayload.class,
            com.demcha.compose.document.layout.payloads.LineFragmentPayload.class,
            ShapeClipBeginPayload.class,
            ShapeClipEndPayload.class,
            com.demcha.compose.document.layout.payloads.AnchorMarkerPayload.class,
            com.demcha.compose.document.layout.payloads.BookmarkMarkerPayload.class,
            com.demcha.compose.document.layout.payloads.LayoutAnchorPayload.class);

    /**
     * Whether a fragment is a row's own fill, which nothing written outside the row's panel stands
     * on in Word (see {@link #colourUnder(PlacedFragment, double, double)}).
     */
    private boolean aRowsOwnFill(PlacedFragment fragment) {
        if (!(fragment.payload() instanceof com.demcha.compose.document.layout.payloads.ShapeFragmentPayload)) {
            return false;
        }
        return nodesByPath().get(fragment.path()) instanceof com.demcha.compose.document.node.RowNode;
    }

    /**
     * The node a fragment belongs to: the node at its path, or at the nearest path holding it
     * where the fragment draws a part of a node.
     *
     * @return the node, or {@code null} where no path holding the fragment's names a node
     */
    DocumentNode nodeOf(String fragmentPath) {
        for (String path = fragmentPath; path != null; ) {
            DocumentNode node = nodesByPath().get(path);
            if (node != null) {
                return node;
            }
            int cut = path.lastIndexOf('/');
            path = cut > 0 ? path.substring(0, cut) : null;
        }
        return null;
    }

    /** The nodes this index knows, by path, built when first asked. */
    private Map<String, DocumentNode> nodesByPath() {
        if (nodesByPath == null) {
            nodesByPath = new HashMap<>();
            paths.forEach((node, path) -> nodesByPath.putIfAbsent(path, node));
        }
        return nodesByPath;
    }

    /**
     * The solid colour a fragment fills a point with, or null where it fills none there — a
     * gradient included, which has no one colour ({@link #colourKnownAt} says so).
     */
    private static java.awt.Color solidFillAt(PlacedFragment fragment, double x, double y) {
        Object payload = fragment.payload();
        if (payload instanceof TableRowFragmentPayload row) {
            java.awt.Color fill = null;
            for (TableResolvedCell cell : row.cells()) {
                double left = fragment.x() + cell.x();
                double bottom = fragment.y() + cell.yOffset();
                if (cell.style() != null && cell.style().fillColor() != null
                    && x >= left && x <= left + cell.width() && y >= bottom && y <= bottom + cell.height()) {
                    fill = cell.style().fillColor();
                }
            }
            return fill;
        }
        if (payload instanceof com.demcha.compose.document.layout.payloads.ShapeFragmentPayload shape) {
            java.awt.Color fill = shape.fillPaint() == null ? shape.fillColor() : solidColourOf(shape.fillPaint());
            return fill != null && DocxInkOutline.box(fragment, shape.cornerRadius()).contains(x, y) ? fill : null;
        }
        if (payload instanceof com.demcha.compose.document.layout.payloads.EllipseFragmentPayload ellipse) {
            return ellipse.fillColor() != null && DocxInkOutline.ellipse(fragment.x(), fragment.y(),
                    fragment.width(), fragment.height()).contains(x, y) ? ellipse.fillColor() : null;
        }
        if (payload instanceof com.demcha.compose.document.layout.payloads.PolygonFragmentPayload polygon) {
            return polygon.fillColor() != null
                   && DocxInkOutline.polygon(polygon.points(), fragment).contains(x, y) ? polygon.fillColor() : null;
        }
        if (payload instanceof com.demcha.compose.document.layout.payloads.PathFragmentPayload path) {
            java.awt.Color fill = path.fillPaint() == null ? path.fillColor() : solidColourOf(path.fillPaint());
            return fill != null && DocxInkOutline.path(path.segments(), fragment).contains(x, y) ? fill : null;
        }
        return null;
    }

    /**
     * Whether the colour a fragment paints at a point is one the layout carries: false for a
     * gradient over the point, and for a picture, a barcode or a payload this does not know whose
     * box holds it.
     */
    private static boolean colourKnownAt(PlacedFragment fragment, double x, double y) {
        Object payload = fragment.payload();
        if (payload instanceof TableRowFragmentPayload
            || payload instanceof com.demcha.compose.document.layout.payloads.EllipseFragmentPayload
            || payload instanceof com.demcha.compose.document.layout.payloads.PolygonFragmentPayload) {
            return true;
        }
        if (payload instanceof com.demcha.compose.document.layout.payloads.ShapeFragmentPayload shape) {
            return shape.fillPaint() == null || solidColourOf(shape.fillPaint()) != null
                   || !DocxInkOutline.box(fragment, shape.cornerRadius()).contains(x, y);
        }
        if (payload instanceof com.demcha.compose.document.layout.payloads.PathFragmentPayload path) {
            return path.fillPaint() == null || solidColourOf(path.fillPaint()) != null
                   || !DocxInkOutline.path(path.segments(), fragment).contains(x, y);
        }
        return x < fragment.x() || x > fragment.x() + fragment.width()
               || y < fragment.y() || y > fragment.y() + fragment.height();
    }

    /** A paint's one colour, or null for a gradient, which has none. */
    private static java.awt.Color solidColourOf(com.demcha.compose.document.style.DocumentPaint paint) {
        return paint instanceof com.demcha.compose.document.style.DocumentPaint.Solid solid ? solid.color().color() : null;
    }

    /**
     * What a node clips, on each page it opens a clip: the fragment opening the clip, and what
     * the page paints after it until the clip closes — the node's layers, and anything they
     * clip in turn.
     *
     * @param node a node of the graph
     * @return its clips, empty when it opens none or there is no layout
     */
    List<Clip> clipsOf(DocumentNode node) {
        List<Clip> clips = new ArrayList<>();
        for (PlacedFragment opening : fragmentsOf(node)) {
            if (!(opening.payload() instanceof ShapeClipBeginPayload begin)) {
                continue;
            }
            List<PlacedFragment> page = paintedOn(opening.pageIndex());
            int from = indexOf(page, opening);
            if (from < 0) {
                continue;
            }
            int to = from + 1;
            // Up to the close of this clip; a clip the page never closes runs to the page's end.
            while (to < page.size() && !(page.get(to).payload() instanceof ShapeClipEndPayload end
                                         && end.ownerPath().equals(begin.ownerPath()))) {
                to++;
            }
            clips.add(new Clip(opening, page.subList(from + 1, to)));
        }
        return clips;
    }

    /**
     * A clip a node opens on a page.
     *
     * @param opening the fragment opening it, whose box the clip's outline is set in
     * @param painted what the page paints inside it, in paint order
     */
    record Clip(PlacedFragment opening, List<PlacedFragment> painted) {
    }

    /**
     * Where a page's content ends, in points up from the page's foot: the bottom of its lowest
     * fragment. A page's backgrounds, its zones and a timeline's rail — fragments under a path of
     * the layout's own, starting {@code @} — are drawn elsewhere and take no room in the flow.
     *
     * @param page the page, from 0
     * @return the bottom of its lowest fragment, or {@code NaN} where it holds no content
     */
    double lowestContentOn(int page) {
        return lowestContentOn(page, path -> true);
    }

    /**
     * Where a page's content ends, as {@link #lowestContentOn(int)} reads it, counting only the
     * fragments whose path a test accepts.
     *
     * @param page    the page, from 0
     * @param counted which fragments' paths count
     * @return the bottom of the lowest fragment counted, or {@code NaN} where none is
     */
    double lowestContentOn(int page, java.util.function.Predicate<String> counted) {
        double lowest = Double.NaN;
        for (PlacedFragment fragment : paintedOn(page)) {
            if (fragment.path() != null && !fragment.path().startsWith("@") && counted.test(fragment.path())) {
                lowest = Double.isNaN(lowest) ? fragment.y() : Math.min(lowest, fragment.y());
            }
        }
        return lowest;
    }

    /**
     * Where the lowest box that stands on one page alone ends there, its margin below it counted,
     * in points up from the page's foot. It sees the room {@link #lowestContentOn(int)} does not,
     * a spacer's or a section's padding, which paint nothing. The box of a section begun on a page
     * before does not say where it ends, so its padding and margin count below what it holds. A
     * page break is a box of no height at the top of the page it opens, and does not count.
     *
     * @param page the page, from 0
     * @return the foot of the lowest box, or {@code NaN} where the page holds none
     */
    double lowestBoxOn(int page) {
        if (lowestBoxes == null) {
            lowestBoxes = new HashMap<>();
            for (PlacedNode box : placed.values()) {
                if (box.startPage() == box.endPage() && !box.path().startsWith("@")
                    && !PageBreakNode.class.getSimpleName().equals(box.nodeKind())) {
                    double foot = box.placementY() - Math.max(0, box.margin().bottom());
                    PlacedNode around = placed.get(box.parentPath());
                    while (around != null && around.startPage() < box.endPage() && around.endPage() == box.endPage()) {
                        foot -= Math.max(0, around.padding().bottom()) + Math.max(0, around.margin().bottom());
                        around = placed.get(around.parentPath());
                    }
                    lowestBoxes.merge(box.startPage(), foot, Math::min);
                }
            }
        }
        return lowestBoxes.getOrDefault(page, Double.NaN);
    }

    /**
     * Whether only its paint says where the node at a path ends on a page, and no box that
     * {@link #lowestBoxOn} reads. So it is for a node begun on an earlier page, and for text that
     * hangs below a block around it, a canvas or a layer stack: the document writes that text in
     * the flow, and what the page draws beside it goes under it there. A timeline's entry leaves a
     * fragment on each of its pages but paints nothing, so what it holds is read instead.
     *
     * @param page the page, from 0
     * @param path the path of a node, as its fragments carry it
     * @return true when the node's paint has to be read
     */
    boolean endsWhereItPaints(int page, String path) {
        PlacedNode box = placed.get(path);
        if (box == null || LayoutAnchorNode.class.getSimpleName().equals(box.nodeKind())) {
            return false;
        }
        if (box.startPage() < page) {
            return true;
        }
        if (fragments.getOrDefault(path, List.of()).stream()
                .noneMatch(fragment -> fragment.payload() instanceof ParagraphFragmentPayload)) {
            return false;
        }
        for (PlacedNode around = placed.get(box.parentPath()); around != null; around = placed.get(around.parentPath())) {
            if (around.startPage() == page && around.endPage() == page
                && box.placementY() < around.placementY() - 0.01) {
                return true;
            }
        }
        return false;
    }

    private List<PlacedFragment> paintedOn(int page) {
        if (paintedByPage == null) {
            paintedByPage = new HashMap<>();
            for (PlacedFragment fragment : painted) {
                paintedByPage.computeIfAbsent(fragment.pageIndex(), key -> new ArrayList<>()).add(fragment);
            }
        }
        return paintedByPage.getOrDefault(page, List.of());
    }

    /** The position of a fragment in a page's list, by identity: two fragments may be equal. */
    private static int indexOf(List<PlacedFragment> page, PlacedFragment fragment) {
        for (int index = 0; index < page.size(); index++) {
            if (page.get(index) == fragment) {
                return index;
            }
        }
        return -1;
    }

    /**
     * The drawing the layout paints in a pass of its own rather than for a node of the tree: a
     * timeline's rail. The other passes are written as what they are — page backgrounds as page
     * fills, page zones as headers and footers, page fields as fields — so only the rail is
     * named; drawn again here, a header's band would stand in the body over the header's text.
     *
     * @return those fragments, by page
     */
    List<PlacedFragment> passFragments() {
        List<PlacedFragment> passes = new ArrayList<>();
        for (Map.Entry<String, List<PlacedFragment>> entry : fragments.entrySet()) {
            String path = entry.getKey();
            if (path != null && path.startsWith("@timeline-rail")) {
                passes.addAll(entry.getValue());
            }
        }
        // The index is a hash map: order by page, then path and index, so the output does not
        // depend on hash order.
        passes.sort(java.util.Comparator.comparingInt(PlacedFragment::pageIndex)
                .thenComparing(PlacedFragment::path)
                .thenComparingInt(PlacedFragment::fragmentIndex));
        return passes;
    }

    /**
     * The block the layout anchors that a drawing of its own pass starts in on its page: the
     * innermost anchored node whose slice on that page holds the drawing's top-left corner and runs
     * on below it — its top and side edges included, its foot not, since a block above whose foot
     * the drawing starts at does not hold it. A timeline's rail on a page starts at the top of the
     * first of the timeline's entries there, or at its first marker, on that entry's left edge
     * where it runs beside the markers and through the markers where it runs through them. Each
     * entry and each marker is an anchored node, so the block is the entry the rail starts in, or
     * that entry's marker where the rail starts in or on it: the innermost, and a block the entry
     * holds. A timeline in another one's entry is held by its own entry or marker before the outer
     * entry.
     *
     * @param pass a fragment of a pass of the layout's own ({@link #passFragments})
     * @return that block's path, or {@code null} where no anchored node's slice holds the corner
     */
    String anchoredBlockAt(PlacedFragment pass) {
        // How far off a box's edge the corner may lie and still be on it: the layout's sums round.
        double edge = 0.01;
        double x = pass.x();
        double top = pass.y() + pass.height();
        String innermost = null;
        double smallest = Double.POSITIVE_INFINITY;
        for (PlacedFragment fragment : paintedOn(pass.pageIndex())) {
            if (!(fragment.payload() instanceof com.demcha.compose.document.layout.payloads.LayoutAnchorPayload)
                || fragment.path() == null || !nodesByPath().containsKey(fragment.path())) {
                continue;
            }
            boolean holds = x >= fragment.x() - edge && x <= fragment.x() + fragment.width() + edge
                            && top > fragment.y() + edge && top <= fragment.y() + fragment.height() + edge;
            double area = fragment.width() * fragment.height();
            if (holds && area < smallest) {
                innermost = fragment.path();
                smallest = area;
            }
        }
        return innermost;
    }

    /**
     * The timelines whose entries are each a row alone, with the parts of the rail drawn over them.
     *
     * <p>A timeline's rail is found through the block that holds it ({@link #anchoredBlockAt}): an
     * entry or a marker, anchored under its timeline. The timeline's entries are the anchors of
     * that timeline that hold another of its anchors — an entry holds its marker — in their order.
     * Only a timeline every entry of which holds its header row and nothing else is returned: its
     * entries are written as tables of one row each, which is what the rail can be written along.
     * An entry with a body laid out below its row — under a rail through the markers, in the row's
     * content column — is not, and its timeline keeps its drawn rail.</p>
     *
     * @return those timelines, each with its rail's parts by page and its entries in order
     */
    List<RailedTimeline> railedTimelines() {
        Map<Object, List<PlacedFragment>> railsByTimeline = new IdentityHashMap<>();
        List<Object> timelines = new ArrayList<>();
        for (PlacedFragment rail : passFragments()) {
            String block = anchoredBlockAt(rail);
            if (!(nodesByPath().get(block)
                    instanceof com.demcha.compose.document.layout.LayoutAnchorNode anchor)) {
                continue;
            }
            Object timeline = anchor.id().groupKey();
            if (!railsByTimeline.containsKey(timeline)) {
                timelines.add(timeline);
            }
            railsByTimeline.computeIfAbsent(timeline, key -> new ArrayList<>()).add(rail);
        }
        List<RailedTimeline> railed = new ArrayList<>();
        for (Object timeline : timelines) {
            List<RailedEntry> entries = entriesOf(timeline);
            if (entries != null) {
                railed.add(new RailedTimeline(List.copyOf(railsByTimeline.get(timeline)), entries));
            }
        }
        return railed;
    }

    /** A timeline's entries, each its header row and that row's box, or null where one is more. */
    private List<RailedEntry> entriesOf(Object timeline) {
        List<com.demcha.compose.document.layout.LayoutAnchorNode> anchors = new ArrayList<>();
        for (DocumentNode node : paths.keySet()) {
            if (node instanceof com.demcha.compose.document.layout.LayoutAnchorNode anchor
                && anchor.id().groupKey() == timeline) {
                anchors.add(anchor);
            }
        }
        List<com.demcha.compose.document.layout.LayoutAnchorNode> entries = new ArrayList<>();
        for (com.demcha.compose.document.layout.LayoutAnchorNode anchor : anchors) {
            if (holdsAnchorOf(anchor.child(), timeline)) {
                entries.add(anchor);
            }
        }
        if (entries.isEmpty()) {
            return null;
        }
        entries.sort(java.util.Comparator.comparingInt(anchor -> anchor.id().index()));
        List<RailedEntry> rows = new ArrayList<>();
        for (com.demcha.compose.document.layout.LayoutAnchorNode entry : entries) {
            if (!(entry.child() instanceof com.demcha.compose.document.node.SectionNode section)
                || section.children().size() != 1) {
                return null;
            }
            DocumentNode only = section.children().get(0);
            if (only instanceof com.demcha.compose.document.layout.HorizontalBandsNode bands) {
                only = bands.child();
            }
            PlacedNode box = only instanceof com.demcha.compose.document.node.RowNode ? placedFor(only) : null;
            PlacedFragment slice = null;
            for (PlacedFragment fragment : fragmentsOf(entry)) {
                if (box != null && fragment.pageIndex() == box.startPage()
                    && fragment.payload() instanceof com.demcha.compose.document.layout.payloads.LayoutAnchorPayload) {
                    slice = fragment;
                    break;
                }
            }
            if (slice == null) {
                return null;
            }
            // The entry has no padding above its row, so the row's top is the entry's on its page.
            double top = slice.y() + slice.height();
            rows.add(new RailedEntry((com.demcha.compose.document.node.RowNode) only, box.startPage(),
                    box.placementX(), top, top - box.placementHeight()));
        }
        return rows;
    }

    private static boolean holdsAnchorOf(DocumentNode node, Object timeline) {
        for (DocumentNode child : node.children()) {
            if (child instanceof com.demcha.compose.document.layout.LayoutAnchorNode anchor
                && anchor.id().groupKey() == timeline || holdsAnchorOf(child, timeline)) {
                return true;
            }
        }
        return false;
    }

    /**
     * A timeline whose entries are each a row alone.
     *
     * @param rails   its rail's parts, a fragment per page, by page
     * @param entries its entries, in order
     */
    record RailedTimeline(List<PlacedFragment> rails, List<RailedEntry> entries) {
    }

    /**
     * An entry of a {@link RailedTimeline}: its header row, and where the layout put that row.
     *
     * @param row    the row
     * @param page   the page the row stands on
     * @param left   the row's left edge, in points from the page's left
     * @param top    its top edge, as the layout measures up from the page's foot
     * @param bottom its foot, measured the same way
     */
    record RailedEntry(com.demcha.compose.document.node.RowNode row, int page, double left, double top,
                       double bottom) {
    }

    /**
     * How far inside its parent's content box the layout placed a node, on the left and on
     * the right, in points.
     *
     * <p>For content laid out in a column another node resolved — a timeline entry's body in
     * the header row's content column — whose place across the page is the layout's and not
     * the tree's.</p>
     *
     * @param node a placed node
     * @return {@code {left, right}}, never negative, or {@code null} when the node or its
     *         parent was not placed
     */
    double[] insideParent(DocumentNode node) {
        double[] content = parentContent(node);
        if (content == null) {
            return null;
        }
        PlacedNode box = placedFor(node);
        return new double[]{
                Math.max(0, box.placementX() - content[0]),
                Math.max(0, content[1] - (box.placementX() + box.placementWidth()))};
    }

    /**
     * The left and right edges of the content box of the node a node was placed in, as page
     * positions in points.
     *
     * @param node a placed node
     * @return {@code {left, right}}, or {@code null} when the node or its parent was not placed
     */
    double[] parentContent(DocumentNode node) {
        PlacedNode box = placedFor(node);
        if (box == null || box.parentPath() == null) {
            return null;
        }
        PlacedNode parent = placed.get(box.parentPath());
        if (parent == null) {
            return null;
        }
        return new double[]{parent.placementX() + parent.padding().left(),
                parent.placementX() + parent.placementWidth() - parent.padding().right()};
    }

    /**
     * Whether the layout placed something after a node in the same parent — a block under it
     * in a section.
     *
     * @param node a placed node
     * @return true when a later sibling was placed
     */
    boolean followedInItsParent(DocumentNode node) {
        PlacedNode box = placedFor(node);
        if (box == null || box.parentPath() == null) {
            return false;
        }
        if (lastChildIndex == null) {
            lastChildIndex = new HashMap<>();
            for (PlacedNode other : placed.values()) {
                if (other.parentPath() != null) {
                    lastChildIndex.merge(other.parentPath(), other.childIndex(), Math::max);
                }
            }
        }
        return lastChildIndex.getOrDefault(box.parentPath(), -1) > box.childIndex();
    }

    /** The highest child index the layout placed under each parent path, built when first asked. */
    private Map<String, Integer> lastChildIndex;

    /**
     * The node the layout placed a node in.
     *
     * @param node a placed node
     * @return its parent, or {@code null} when the node was not placed or its parent is not a
     *         node this index knows
     */
    DocumentNode parentOf(DocumentNode node) {
        PlacedNode box = placedFor(node);
        return box == null || box.parentPath() == null ? null : nodesByPath().get(box.parentPath());
    }

    /** The placed node for a semantic node, or null when this index knows neither. */
    private PlacedNode placedFor(DocumentNode node) {
        String path = paths.get(node);
        return path == null ? null : placed.get(path);
    }

    /**
     * How many nodes the layout placed directly inside a node: those whose parent path is its own.
     * A definition can lay out other children than the node lists ({@code NodeDefinition.children}),
     * which this tells apart from the nodes it lists by count.
     *
     * @param node any authored node
     * @return the count, 0 where the layout placed the node nothing to hold
     */
    int placedChildCount(DocumentNode node) {
        String path = paths.get(node);
        if (path == null) {
            return 0;
        }
        if (placedChildren == null) {
            placedChildren = new HashMap<>();
            for (PlacedNode placedNode : placed.values()) {
                if (placedNode.parentPath() != null) {
                    placedChildren.merge(placedNode.parentPath(), 1, Integer::sum);
                }
            }
        }
        return placedChildren.getOrDefault(path, 0);
    }

    /** How many nodes the layout placed under each parent path, built on first use. */
    private Map<String, Integer> placedChildren;

    /** Consecutive differences of an ascending boundary list. */
    private static double[] widthsBetween(List<Double> boundaries) {
        if (boundaries.size() < 2) {
            return null;
        }
        double[] widths = new double[boundaries.size() - 1];
        for (int index = 0; index < widths.length; index++) {
            widths[index] = boundaries.get(index + 1) - boundaries.get(index);
        }
        return widths;
    }

    /**
     * Rounds to a hundredth of a point before two edges are compared.
     *
     * <p>Column boundaries are arrived at by addition, so the same edge reached along two
     * rows can differ in the last bits and split one column into two of nearly zero width.
     * A hundredth of a point is a twentieth of a twip: far below anything Word can write,
     * and far above the noise.</p>
     */
    private static double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
