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

        for (ListItemSpec spec : specs) {
            int depth = spec.depth();
            contentXByDepth = ensureCapacity(contentXByDepth, depth + 1);

            // A depth with no item above it resolves to 0 rather than throwing:
            // the builder cannot produce that, but a hand-built node can, and a
            // list is not worth failing a render over.
            double markerX = depth == 0 ? 0.0 : contentXByDepth[depth - 1];

            boolean hasMarker = spec.hasMarker();
            // A drawn marker was measured as a line of inline runs before this
            // loop, by the same pipeline that measures the item's own content, so
            // its width is the width of what it actually draws — a disc's
            // diameter, an icon's box — rather than of any text.
            ParagraphLine drawn = drawnMarkers.get(spec.marker());
            double markerWidth;
            if (!hasMarker) {
                markerWidth = 0.0;
            } else if (drawn != null) {
                markerWidth = drawn.width();
            } else {
                markerWidth = markerWidths.computeIfAbsent(spec.markerText(),
                        text -> measurement.textWidth(style, text));
            }
            // Tracking is added once per code point, so a negative value larger
            // than a narrow marker's advance measures it narrower than nothing.
            // The marker column counts that as nothing: the text starts the gap
            // after markerX, and the marker is still drawn from markerX. Its
            // fragment and its line take the clamped width too; the marker is
            // always left-aligned, so nothing places it by where it ends.
            markerWidth = Math.max(0.0, markerWidth);
            double gap = hasMarker ? node.markerGap() : 0.0;
            double contentX = markerX + markerWidth + gap;
            // Floored at the width the text pipeline already treats as its
            // minimum, so a marker column wider than its container overflows the
            // way an over-long word does — rather than dropping to the engine's
            // zero-width behaviour, which renders an empty line and loses the
            // text. The marker itself is placed at markerX either way; nothing
            // here clips it.
            double contentWidth = Math.max(
                    ParagraphWrapping.MIN_TEXT_WIDTH, availableItemWidth - contentX);

            contentXByDepth[depth] = contentX;
            out.add(new MarkerContentItem(spec, markerX, markerWidth, gap, contentX, contentWidth,
                    drawn == null || !hasMarker ? List.of() : drawn.spans()));
        }
        return List.copyOf(out);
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
