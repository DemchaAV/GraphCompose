package com.demcha.compose.document.backend.semantic.docx;

import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.node.ListItem;
import com.demcha.compose.document.node.ListNode;
import com.demcha.compose.document.node.TableNode;
import com.demcha.compose.document.table.DocumentTableCell;

import java.util.ArrayList;
import java.util.List;

/**
 * What the export reaches under a node, for the passes that read the document before any of it is
 * written.
 *
 * <p>A table holds the content of a cell built from a node in the cell, not among its children.
 * Walked by its children alone, the document lost what its tables' cells are built from to the
 * passes made before the body: a face set only in a cell was not shipped
 * ({@link DocxFontTable}), and a heading in a cell named a heading style the styles part did not
 * define. A list holds the blocks of its items in the items, not among its children, and the
 * export writes them as it writes any block.</p>
 *
 * @author Artem Demchyshyn
 */
final class DocxWrittenTree {

    private DocxWrittenTree() {
    }

    /**
     * A node's children and, for a table, the content of each cell built from a node, row by row;
     * for a list, the blocks of its items ({@link #itemBlocks}), item by item.
     *
     * @param node a node of the document
     * @return what the export reaches directly under it, whether or not it ends up writing it
     */
    static List<DocumentNode> under(DocumentNode node) {
        if (node instanceof ListNode list) {
            List<List<DocumentNode>> blocks = itemBlocks(list);
            if (blocks.isEmpty()) {
                return node.children();
            }
            List<DocumentNode> under = new ArrayList<>(node.children());
            blocks.forEach(under::addAll);
            return under;
        }
        if (!(node instanceof TableNode table)) {
            return node.children();
        }
        List<DocumentNode> under = new ArrayList<>(node.children());
        for (List<DocumentTableCell> row : table.rows()) {
            for (DocumentTableCell cell : row) {
                if (cell != null && cell.content() != null) {
                    under.add(cell.content());
                }
            }
        }
        return under;
    }

    /**
     * The blocks of each of a list's items that holds any, in the order the page lays the items
     * out: an item, then the items under it.
     *
     * <p>The layout lays such a list out as pieces, one run of items after another, each run
     * followed by the blocks of the item it ends with. So the blocks of the {@code k}-th item here
     * stand in the list's piece {@code 2k + 1} ({@link DocxLayoutMetrics}).</p>
     *
     * @param list a list
     * @return the blocks of each item that holds blocks; empty for a list none of whose items do
     */
    static List<List<DocumentNode>> itemBlocks(ListNode list) {
        List<List<DocumentNode>> blocks = new ArrayList<>();
        collectBlocks(list.nestedItems(), blocks);
        return blocks;
    }

    private static void collectBlocks(List<ListItem> items, List<List<DocumentNode>> into) {
        for (ListItem item : items) {
            if (item.hasBlocks()) {
                into.add(item.blocks());
            }
            collectBlocks(item.children(), into);
        }
    }
}
