package com.demcha.compose.document.layout;

import com.demcha.compose.document.layout.payloads.ListItemSpec;
import com.demcha.compose.document.layout.payloads.MarkerContentItem;
import com.demcha.compose.document.layout.payloads.ParagraphLine;
import com.demcha.compose.document.node.ListMarker;
import com.demcha.compose.document.node.ListNode;
import com.demcha.compose.engine.components.content.text.TextStyle;
import com.demcha.compose.engine.measurement.TextMeasurementSystem;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.demcha.compose.document.layout.DocumentNodeAdapters.toTextStyle;

/**
 * Resolves the marker/content geometry of a list from its normalized items.
 *
 * <p>The marker's width is <b>measured</b>, in the list's own text style. It is
 * never counted in characters and never approximated by spaces — that
 * approximation is precisely what the legacy layout does and what this replaces.
 * The caller never computes any of these numbers; it asks for them.</p>
 *
 * <h2>Depth</h2>
 * <p>Nesting is an outline, not a fixed step: a child's marker starts where its
 * parent's <em>text</em> starts. Because {@link ListItemNormalizer} emits items
 * depth-first in source order, the most recent item one level up is exactly the
 * parent, so one array of content offsets resolves the whole tree in a single
 * pass — no tree walk, no per-item search, and nothing that grows with the
 * square of the item count.</p>
 *
 * <h2>Numbered and task markers share a column</h2>
 * <p>A marker's column is normally its own measured width. A marker that carries
 * a {@linkplain ListMarker#role() role} — a {@linkplain ListMarker#isNumbered()
 * number} or a {@linkplain ListMarker#isCheckbox() task box} — instead takes the
 * widest role-carrying marker at its depth anywhere in the list, the way a Word
 * list level shares one text position: the text of {@code 10.} starts where the
 * text of {@code 9.} does, of {@code iv)} where that of {@code i)} does, and a
 * task beside them where theirs does. Their children hang from that shared
 * origin. At a depth that mixes them with plain markers only the role-carrying
 * items share the column; a bullet or a typed marker keeps its own width, as
 * does every marker of a list that carries no role, whose geometry is what it
 * was before roles existed. The marker is still drawn left-aligned from its
 * {@code markerX}. One pass ahead of the main one reads each item's role; it
 * measures and allocates only when some marker carries one.</p>
 *
 * @author Artem Demchyshyn
 * @since 2.4.0
 */
final class ListMarkerGeometry {

    private ListMarkerGeometry() {
    }

    /**
     * Resolves geometry for every normalized item of a list.
     *
     * @param specs              normalized items, depth-first in source order
     * @param node               the list, for its marker gap and text style
     * @param availableItemWidth width one row may occupy, inside the list padding
     * @param measurement        text measurement service
     * @param drawnMarkers       the already-measured single line of each drawn
     *                           marker used in the list, keyed by the marker;
     *                           empty when every marker is text
     * @return one resolved item per spec, in the same order
     */
    static List<MarkerContentItem> resolve(List<ListItemSpec> specs,
                                           ListNode node,
                                           double availableItemWidth,
                                           TextMeasurementSystem measurement,
                                           Map<ListMarker, ParagraphLine> drawnMarkers) {
        if (specs.isEmpty()) {
            return List.of();
        }
        TextStyle style = toTextStyle(node.textStyle());
        List<MarkerContentItem> out = new ArrayList<>(specs.size());
        // contentX of the most recent item at each depth, which is where a child
        // of that item hangs its own marker.
        double[] contentXByDepth = new double[8];
        // A list normally shows the same handful of markers over and over — one
        // per depth — so each distinct one is measured once for the whole list
        // rather than once per row. The measurement system caches too, but that
        // still costs a lookup per item, and there is nothing to look up here.
        Map<String, Double> markerWidths = new HashMap<>();
        // null for a list whose markers carry no role, which is every list built
        // without numbering or tasks: those take no column but their own.
        double[] sharedColumnByDepth = sharedColumns(specs, style, measurement, drawnMarkers, markerWidths);

        for (ListItemSpec spec : specs) {
            int depth = spec.depth();
            contentXByDepth = ensureCapacity(contentXByDepth, depth + 1);

            // A depth with no item above it resolves to 0 rather than throwing:
            // the builder cannot produce that, but a hand-built node can, and a
            // list is not worth failing a render over.
            double markerX = depth == 0 ? 0.0 : contentXByDepth[depth - 1];

            boolean hasMarker = spec.hasMarker();
            ParagraphLine drawn = drawnMarkers.get(spec.marker());
            double markerWidth = markerWidth(spec, drawn, style, measurement, markerWidths);
            double columnWidth = sharedColumnByDepth != null && sharesColumn(spec)
                    ? sharedColumnByDepth[depth]
                    : markerWidth;
            double gap = hasMarker ? node.markerGap() : 0.0;
            double contentX = markerX + columnWidth + gap;
            // Floored at the width the text pipeline already treats as its
            // minimum, so a marker column wider than its container overflows the
            // way an over-long word does — rather than dropping to the engine's
            // zero-width behaviour, which renders an empty line and loses the
            // text. The marker itself is placed at markerX either way; nothing
            // here clips it.
            double contentWidth = Math.max(
                    ParagraphWrapping.MIN_TEXT_WIDTH, availableItemWidth - contentX);

            contentXByDepth[depth] = contentX;
            out.add(new MarkerContentItem(spec, markerX, markerWidth, columnWidth, gap, contentX, contentWidth,
                    drawn == null || !hasMarker ? List.of() : drawn.spans()));
        }
        return List.copyOf(out);
    }

    /**
     * The shared marker column of each depth — the widest role-carrying marker
     * measured there anywhere in the list — or {@code null} when no marker in
     * the list carries a role. Indexed by depth; a depth with no such marker
     * holds 0 and is never read.
     */
    private static double[] sharedColumns(List<ListItemSpec> specs,
                                          TextStyle style,
                                          TextMeasurementSystem measurement,
                                          Map<ListMarker, ParagraphLine> drawnMarkers,
                                          Map<String, Double> markerWidths) {
        double[] columns = null;
        for (ListItemSpec spec : specs) {
            if (!sharesColumn(spec)) {
                continue;
            }
            int depth = spec.depth();
            columns = columns == null ? new double[Math.max(8, depth + 1)] : ensureCapacity(columns, depth + 1);
            double width = markerWidth(spec, drawnMarkers.get(spec.marker()), style, measurement, markerWidths);
            columns[depth] = Math.max(columns[depth], width);
        }
        return columns;
    }

    /**
     * Whether an item's marker takes its depth's shared column: a visible marker
     * that says what it is — a number or a task box. The role is read first: it
     * is one field, and for a list without roles it is all this reads per item.
     */
    private static boolean sharesColumn(ListItemSpec spec) {
        return spec.marker().role() != null && spec.hasMarker();
    }

    /**
     * The measured width of an item's marker, 0 for a markerless item.
     *
     * <p>A drawn marker was measured as a line of inline runs before the
     * geometry pass, by the same pipeline that measures the item's own content,
     * so its width is the width of what it actually draws — a disc's diameter,
     * an icon's box — rather than of any text. A text marker is measured once
     * per distinct text for the whole list.</p>
     */
    private static double markerWidth(ListItemSpec spec,
                                      ParagraphLine drawn,
                                      TextStyle style,
                                      TextMeasurementSystem measurement,
                                      Map<String, Double> markerWidths) {
        double width;
        if (!spec.hasMarker()) {
            width = 0.0;
        } else if (drawn != null) {
            width = drawn.width();
        } else {
            width = markerWidths.computeIfAbsent(spec.markerText(),
                    text -> measurement.textWidth(style, text));
        }
        // Tracking is added once per code point, so a negative value larger
        // than a narrow marker's advance measures it narrower than nothing.
        // The marker column counts that as nothing: the text starts the gap
        // after markerX, and the marker is still drawn from markerX. Its
        // fragment and its line take the clamped width too; the marker is
        // always left-aligned, so nothing places it by where it ends.
        return Math.max(0.0, width);
    }

    private static double[] ensureCapacity(double[] values, int needed) {
        if (needed <= values.length) {
            return values;
        }
        int grown = values.length;
        while (grown < needed) {
            grown *= 2;
        }
        return Arrays.copyOf(values, grown);
    }
}
