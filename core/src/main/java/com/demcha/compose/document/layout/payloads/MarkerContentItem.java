package com.demcha.compose.document.layout.payloads;

import java.util.List;
import java.util.Objects;

/**
 * One list item under
 * {@link com.demcha.compose.document.layout.ListItemLayout#MARKER_CONTENT},
 * with its geometry resolved.
 *
 * <p>All four x values are relative to the <b>item's own start</b> — the left
 * edge of the box the list gives each row, inside the list's padding — not to
 * the page. Placement adds the item origin exactly once, so the same numbers
 * hold whether the list sits at the page margin, inside a card, or on the second
 * page of a split.</p>
 *
 * <pre>
 *   |&lt;- markerX ->|&lt;- markerColumnWidth ->|&lt;- markerGap ->|&lt;- contentWidth ->|
 *   |             •                                        Item text that
 *   |                                                      wraps to here
 *   ^ item start                                           ^ contentX
 * </pre>
 *
 * <p>{@code contentX} is what every visual line of the item shares — the first
 * line, the lines it wraps onto, and the lines that continue on the next page.
 * That is the whole point of the layout: in the legacy one each of those was
 * approximated separately by a run of spaces.</p>
 *
 * <p>The marker column is the marker's own measured width, except for a marker
 * that carries a {@linkplain com.demcha.compose.document.node.ListMarker#role()
 * role} — a number or a task box: those share one column per depth of the list,
 * as wide as the widest of them, so that {@code 9.} and {@code 10.} start their
 * text at one x. The marker itself is drawn from {@code markerX} at its measured
 * width either way.</p>
 *
 * @param spec                 the item's authored depth, marker and content
 * @param markerX              where the marker starts; {@code 0} at depth 0, and
 *                             at deeper levels the {@code contentX} of the
 *                             parent row, so a marker lines up with the text of
 *                             the item it hangs under
 * @param measuredMarkerWidth  the marker's measured glyph width — measured, never
 *                             assumed and never derived from character count;
 *                             {@code 0} for a markerless item
 * @param markerColumnWidth    the width of the column the marker sits in, from
 *                             {@code markerX} to where {@code markerGap} starts:
 *                             {@code measuredMarkerWidth} for a marker without a
 *                             role, and for a numbered or task marker the widest
 *                             such marker at the item's depth anywhere in the
 *                             list; never less than {@code measuredMarkerWidth}
 * @param markerGap            the gap applied after the marker column; the
 *                             list's {@code markerGap} for an item with a marker,
 *                             and {@code 0} for one without, so a markerless row
 *                             starts flush instead of at an unexplained inset
 * @param contentX             {@code markerX + markerColumnWidth + markerGap}
 * @param contentWidth         the width the item's text wraps within
 * @param markerSpans          the measured pieces a drawn marker is made of —
 *                             a disc, an icon, a glyph in a colour of its own —
 *                             and empty for a text marker, whose one span the
 *                             emit phase builds from the item's own first line
 *                             so that it shares that line's metrics
 * @author Artem Demchyshyn
 * @since 2.4.0
 */
public record MarkerContentItem(
        ListItemSpec spec,
        double markerX,
        double measuredMarkerWidth,
        double markerColumnWidth,
        double markerGap,
        double contentX,
        double contentWidth,
        List<ParagraphSpan> markerSpans
) {

    /**
     * Validates that the resolved geometry is finite and self-consistent.
     *
     * @throws IllegalArgumentException when any value is not finite, when a
     *                                  width or offset is negative, when the
     *                                  marker column is narrower than the
     *                                  marker, or when {@code contentX} does not
     *                                  equal {@code markerX + markerColumnWidth + markerGap}
     * @since 2.6.0
     */
    public MarkerContentItem {
        Objects.requireNonNull(spec, "spec");
        markerSpans = markerSpans == null ? List.of() : List.copyOf(markerSpans);
        requireFinite(markerX, "markerX");
        requireFinite(measuredMarkerWidth, "measuredMarkerWidth");
        requireFinite(markerColumnWidth, "markerColumnWidth");
        requireFinite(markerGap, "markerGap");
        requireFinite(contentX, "contentX");
        requireFinite(contentWidth, "contentWidth");
        // A column narrower than its marker would start the text inside the
        // marker it follows.
        if (markerColumnWidth < measuredMarkerWidth - 1e-9) {
            throw new IllegalArgumentException(
                    "markerColumnWidth must hold the marker: "
                    + markerColumnWidth + " < measuredMarkerWidth " + measuredMarkerWidth);
        }
        // Checked rather than trusted: contentX is the number every line of the
        // item is placed at, so a resolver that computed it a different way from
        // its own parts would misalign the item in a way no width assertion sees.
        double expected = markerX + markerColumnWidth + markerGap;
        if (Math.abs(contentX - expected) > 1e-9) {
            throw new IllegalArgumentException(
                    "contentX must be markerX + measuredMarkerWidth + markerGap for a marker in a"
                    + " column of its own, and markerX + markerColumnWidth + markerGap in a shared one: "
                    + contentX + " != " + expected);
        }
    }

    /**
     * Creates an item whose marker column is its own measured width.
     *
     * @param spec                the item's authored depth, marker and content
     * @param markerX             where the marker starts
     * @param measuredMarkerWidth the marker's measured width, which is also its column
     * @param markerGap           the gap applied after the marker
     * @param contentX            {@code markerX + measuredMarkerWidth + markerGap}
     * @param contentWidth        the width the item's text wraps within
     * @param markerSpans         the measured pieces of a drawn marker; empty for a
     *                            text marker
     */
    public MarkerContentItem(ListItemSpec spec,
                             double markerX,
                             double measuredMarkerWidth,
                             double markerGap,
                             double contentX,
                             double contentWidth,
                             List<ParagraphSpan> markerSpans) {
        this(spec, markerX, measuredMarkerWidth, measuredMarkerWidth, markerGap, contentX, contentWidth,
                markerSpans);
    }

    /**
     * Creates an item whose marker is text, so it has no pre-measured spans.
     *
     * @param spec                the item's authored depth, marker and content
     * @param markerX             where the marker starts
     * @param measuredMarkerWidth the marker's measured width
     * @param markerGap           the gap applied between marker and content
     * @param contentX            {@code markerX + measuredMarkerWidth + markerGap}
     * @param contentWidth        the width the item's text wraps within
     */
    public MarkerContentItem(ListItemSpec spec,
                             double markerX,
                             double measuredMarkerWidth,
                             double markerGap,
                             double contentX,
                             double contentWidth) {
        this(spec, markerX, measuredMarkerWidth, markerGap, contentX, contentWidth, List.of());
    }

    /**
     * Returns whether this item's marker is drawn rather than typed.
     *
     * @return {@code true} when the marker has pre-measured spans
     */
    public boolean hasDrawnMarker() {
        return !markerSpans.isEmpty();
    }

    private static void requireFinite(double value, String name) {
        if (Double.isNaN(value) || Double.isInfinite(value) || value < 0) {
            throw new IllegalArgumentException(name + " must be finite and non-negative: " + value);
        }
    }

    /**
     * Returns the item's nesting depth.
     *
     * @return zero-based depth
     */
    public int depth() {
        return spec.depth();
    }

    /**
     * Returns the marker text to draw, without the separator the legacy prefix
     * path appends.
     *
     * @return marker text, empty for a markerless item
     */
    public String markerText() {
        return spec.markerText();
    }

    /**
     * Returns the item's text.
     *
     * @return item content
     */
    public String content() {
        return spec.content();
    }
}
