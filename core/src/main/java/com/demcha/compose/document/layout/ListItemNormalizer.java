package com.demcha.compose.document.layout;

import com.demcha.compose.document.layout.payloads.ListItemSpec;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.node.ListItem;
import com.demcha.compose.document.node.ListMarker;
import com.demcha.compose.document.node.ListNode;

import java.util.ArrayList;
import java.util.List;

/**
 * Flattens an authored list into {@link ListItemSpec}s for
 * {@link ListItemLayout#MARKER_CONTENT}.
 *
 * <p>This is the structural counterpart to the legacy flatten in
 * {@code TextFlowSupport}. Both walk the same tree in the same depth-first
 * order and produce one entry per rendered row; the difference is what they
 * produce. The legacy walk concatenates — depth becomes non-breaking spaces,
 * the marker becomes a text prefix, and the row is a single string. This one
 * keeps the three apart, because a marker that has become characters at the
 * front of a string can no longer be measured as a marker.</p>
 *
 * <p>Marker resolution is identical to the legacy walk and deliberately shares
 * {@link ListMarker#defaultForDepth(int)} with it, so a list does not change
 * which glyph it shows when it opts in — only where that glyph sits.</p>
 *
 * @author Artem Demchyshyn
 * @since 2.4.0
 */
final class ListItemNormalizer {

    private ListItemNormalizer() {
    }

    /**
     * Normalizes every rendered row of a list, flat or nested, in source order.
     *
     * @param node authored list node
     * @return one spec per rendered row; empty when the list renders nothing
     */
    static List<ListItemSpec> normalize(ListNode node) {
        return normalize(node, null);
    }

    /**
     * Normalizes every rendered row of a list and reports the blocks each row's
     * item holds.
     *
     * @param node   authored list node
     * @param blocks receives one entry per returned row, in the same order: the
     *               blocks of the row's item, empty for an item without any (and
     *               for every row of a flat list); {@code null} when the caller
     *               does not need them
     * @return one spec per rendered row; empty when the list renders nothing
     */
    static List<ListItemSpec> normalize(ListNode node, List<List<DocumentNode>> blocks) {
        List<ListItemSpec> out = new ArrayList<>();
        if (node.nestedItems().isEmpty()) {
            for (String item : node.items()) {
                String content = ListMarker.normalizeItemText(item, node.normalizeMarkers());
                if (rendersSomething(node.marker(), content)) {
                    out.add(new ListItemSpec(0, node.marker(), content));
                    if (blocks != null) {
                        blocks.add(List.of());
                    }
                }
            }
            return List.copyOf(out);
        }
        normalizeNested(node, node.nestedItems(), 0, out, blocks);
        return List.copyOf(out);
    }

    /**
     * Whether an item puts anything on the page — the rule that decides which
     * authored items survive normalization.
     *
     * <p>Authored cardinality is preserved: an item whose text is empty but
     * whose marker is visible is a <b>marker-only row</b> and is kept, because
     * the author asked for that marker and opting into marker geometry is not a
     * reason to lose it. Only an item with neither text nor marker draws
     * nothing, and that is the case the existing normalized-content contract
     * already omits.</p>
     */
    private static boolean rendersSomething(ListMarker marker, String content) {
        return !content.isBlank() || marker.isVisible();
    }

    private static void normalizeNested(ListNode node,
                                        List<ListItem> items,
                                        int depth,
                                        List<ListItemSpec> out,
                                        List<List<DocumentNode>> blocks) {
        for (ListItem item : items) {
            ListMarker marker = item.marker() != null
                    ? item.marker()
                    : ListMarker.defaultForDepth(depth);
            String content = ListMarker.normalizeItemText(item.label(), node.normalizeMarkers());
            // A rich item renders whatever its runs draw, which its label — their
            // plain-text reading — need not describe: runs of an icon and a chip
            // carry no text at all and are still content. An item holding blocks
            // keeps its row even when its lead draws nothing: the row is what
            // places its blocks, in the column its text would start in.
            boolean rendered = item.isRich() || item.hasBlocks() || rendersSomething(marker, content);
            if (rendered) {
                out.add(new ListItemSpec(depth, marker, content, item.runs()));
                if (blocks != null) {
                    blocks.add(item.blocks());
                }
            }
            // Children are walked either way: an item that draws nothing is a
            // reason to skip that one row, never a reason to lose the sub-tree
            // hanging off it. They hang at the level the row itself would have
            // occupied, not one deeper — there is no visible row to hang under,
            // and indenting them past a level that was never drawn would leave
            // them looking inset from nothing.
            if (!item.children().isEmpty()) {
                normalizeNested(node, item.children(), rendered ? depth + 1 : depth, out, blocks);
            }
        }
    }
}
