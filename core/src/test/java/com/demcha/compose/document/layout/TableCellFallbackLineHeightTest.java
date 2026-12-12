package com.demcha.compose.document.layout;

import com.demcha.compose.document.node.TableNode;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.table.DocumentTableCell;
import com.demcha.compose.document.table.DocumentTableColumn;
import com.demcha.compose.document.table.DocumentTableStyle;
import com.demcha.compose.engine.components.content.table.TableResolvedCell;
import com.demcha.compose.engine.components.content.text.TextStyle;
import com.demcha.compose.engine.components.geometry.ContentSize;
import com.demcha.compose.engine.components.style.Margin;
import com.demcha.compose.engine.measurement.TextMeasurementSystem;
import com.demcha.compose.engine.measurement.TextMeasurementSystem.LineMetrics;
import com.demcha.compose.font.FontLibrary;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.mock;

/**
 * A table cell whose text is drawn partly in a taller fallback face grows its line height
 * to that face, as a paragraph line does, and its row grows with it: the row is as tall as
 * its tallest cell, and pages hold fewer such rows. A cell takes the largest ascent,
 * descent and leading among the faces any of its lines is drawn in, so all its lines
 * stand on one baseline offset. A measurement that does not measure fallbacks, and text
 * that falls back to nothing, leave every line at the style's height.
 */
class TableCellFallbackLineHeightTest {

    private static final LayoutCanvas CANVAS = LayoutCanvas.from(400, 272, Margin.of(36));

    private static final LineMetrics OWN = new LineMetrics(10.0, 2.0, 0.0);
    /** The face text holding {@code '#'} falls back to: taller on every side. */
    private static final LineMetrics TALL = new LineMetrics(16.0, 5.0, 1.0);
    /** The face text holding {@code '%'} falls back to: lower than the style's own, no higher. */
    private static final LineMetrics DEEP = new LineMetrics(9.0, 6.0, 0.0);
    /** The face text holding {@code '~'} falls back to: no taller than the style's own anywhere. */
    private static final LineMetrics SHORT = new LineMetrics(8.0, 1.0, 0.0);

    private static final TextMeasurementSystem FALLBACKS = new MarkedFallbacks();
    private static final TextMeasurementSystem NO_FALLBACKS = new OwnOnly();

    @Test
    void aCellWithFallbackTextGrowsItsLineAndItsRow() {
        ResolvedTable plain = resolve(FALLBACKS, row("plain", "v"), row("plain", "v"));
        ResolvedTable marked = resolve(FALLBACKS, row("plain", "v"), row("has #", "v"));

        assertThat(marked.cell(0, 0).lineHeight()).isEqualTo(OWN.lineHeight());
        assertThat(marked.cell(1, 0).lineHeight()).isEqualTo(TALL.lineHeight());
        assertThat(marked.rowHeight(0)).isEqualTo(plain.rowHeight(0));
        assertThat(marked.rowHeight(1) - plain.rowHeight(1))
                .isCloseTo(TALL.lineHeight() - OWN.lineHeight(), within(1e-9));
    }

    @Test
    void aRowIsAsTallAsItsTallestCellAndItsOtherCellsKeepTheirLine() {
        ResolvedTable plain = resolve(FALLBACKS, row("plain", "v"));
        ResolvedTable marked = resolve(FALLBACKS, row("plain", "has #"));

        assertThat(marked.rowHeight(0) - plain.rowHeight(0))
                .isCloseTo(TALL.lineHeight() - OWN.lineHeight(), within(1e-9));
        assertThat(marked.cell(0, 0).height()).isEqualTo(marked.rowHeight(0));
        assertThat(marked.cell(0, 1).height()).isEqualTo(marked.rowHeight(0));
        assertThat(marked.cell(0, 0).lineHeight()).isEqualTo(OWN.lineHeight());
        assertThat(marked.cell(0, 1).lineHeight()).isEqualTo(TALL.lineHeight());
    }

    @Test
    void withoutAFallbackMeasurementNoCellGrows() {
        ResolvedTable plain = resolve(NO_FALLBACKS, row("plain", "v"));
        ResolvedTable marked = resolve(NO_FALLBACKS, row("has #", "v"));

        assertThat(marked.rowHeight(0)).isEqualTo(plain.rowHeight(0));
        assertThat(marked.cell(0, 0).lineHeight()).isEqualTo(OWN.lineHeight());
    }

    @Test
    void textThatFallsBackToNothingKeepsTheStylesLine() {
        ResolvedTable fallbacks = resolve(FALLBACKS, row("plain words", "v"));
        ResolvedTable own = resolve(NO_FALLBACKS, row("plain words", "v"));

        assertThat(fallbacks.cell(0, 0).lineHeight()).isEqualTo(OWN.lineHeight());
        assertThat(fallbacks.rowHeight(0)).isEqualTo(own.rowHeight(0));
    }

    @Test
    void aFallbackFaceNoTallerThanTheStylesOwnKeepsTheStylesLine() {
        ResolvedTable plain = resolve(FALLBACKS, row("plain", "v"));
        ResolvedTable shorter = resolve(FALLBACKS, row("has ~", "v"));

        assertThat(shorter.cell(0, 0).lineHeight()).isEqualTo(OWN.lineHeight());
        assertThat(shorter.rowHeight(0)).isEqualTo(plain.rowHeight(0));
    }

    @Test
    void everyLineOfACellTakesTheLargestOfEachMetricAmongItsLines() {
        // One line reaches higher, the other lower: neither line alone is as tall as the
        // cell, whose lines all stand on the largest descent below the largest ascent.
        ResolvedTable plain = resolve(FALLBACKS, cells(DocumentTableCell.lines("plain", "plain", "plain")));
        ResolvedTable marked = resolve(FALLBACKS, cells(DocumentTableCell.lines("has #", "plain", "has %")));
        double grown = TALL.ascent() + DEEP.descent() + TALL.leading();

        assertThat(grown).isGreaterThan(TALL.lineHeight()).isGreaterThan(DEEP.lineHeight());
        assertThat(marked.cell(0, 0).lineHeight()).isCloseTo(grown, within(1e-9));
        assertThat(marked.rowHeight(0) - plain.rowHeight(0))
                .isCloseTo(3 * (grown - OWN.lineHeight()), within(1e-9));
    }

    @Test
    void aCellLooksAtItsLinesShapedAsTheyAreDrawn() {
        // The measurement falls back only on Arabic presentation forms, which the cell's
        // logical text holds once it is shaped.
        ResolvedTable marked = resolve(FALLBACKS, row("Latin عربي", "v"));

        assertThat(marked.cell(0, 0).lineHeight()).isEqualTo(TALL.lineHeight());
    }

    @Test
    void grownLinesKeepTheCellsLineSpacingBetweenThem() {
        DocumentTableStyle spaced = DocumentTableStyle.builder().lineSpacing(3).build();
        ResolvedTable plain = new ResolvedTable(prepare(FALLBACKS,
                List.of(cells(DocumentTableCell.lines("plain", "plain"))), spaced)
                .requirePreparedLayout(TableLayoutSupport.PreparedTableLayout.class).resolvedLayout());
        ResolvedTable marked = new ResolvedTable(prepare(FALLBACKS,
                List.of(cells(DocumentTableCell.lines("has #", "plain"))), spaced)
                .requirePreparedLayout(TableLayoutSupport.PreparedTableLayout.class).resolvedLayout());

        assertThat(marked.cell(0, 0).lineHeight()).isEqualTo(TALL.lineHeight());
        assertThat(marked.rowHeight(0) - plain.rowHeight(0))
                .as("two grown lines, the same spacing")
                .isCloseTo(2 * (TALL.lineHeight() - OWN.lineHeight()), within(1e-9));
    }

    @Test
    void aSpanningCellWithFallbackTextSharesItsGrowthAmongItsRows() {
        // Each spanned row holds one plain line; the spanning cell needs three grown lines,
        // more than the two rows hold, and the rows share the rest equally.
        List<List<DocumentTableCell>> rows = List.of(
                List.of(DocumentTableCell.lines("has #", "plain", "plain").rowSpan(2), DocumentTableCell.text("a")),
                List.of(DocumentTableCell.text("b")));
        List<List<DocumentTableCell>> plainRows = List.of(
                List.of(DocumentTableCell.lines("plain", "plain", "plain").rowSpan(2), DocumentTableCell.text("a")),
                List.of(DocumentTableCell.text("b")));
        ResolvedTable marked = resolve(FALLBACKS, rows);
        ResolvedTable plain = resolve(FALLBACKS, plainRows);
        double growth = 3 * (TALL.lineHeight() - OWN.lineHeight());

        assertThat(marked.cell(0, 0).lineHeight()).isEqualTo(TALL.lineHeight());
        assertThat(marked.cell(0, 0).height() - plain.cell(0, 0).height()).isCloseTo(growth, within(1e-9));
        assertThat(marked.rowHeight(0) - plain.rowHeight(0)).isCloseTo(growth / 2, within(1e-9));
        assertThat(marked.rowHeight(1) - plain.rowHeight(1)).isCloseTo(growth / 2, within(1e-9));
    }

    @Test
    void aPageHoldsFewerRowsThatGrew() {
        List<List<DocumentTableCell>> plainRows = Collections.nCopies(6, row("plain", "v"));
        List<List<DocumentTableCell>> markedRows = Collections.nCopies(6, row("has #", "v"));
        ResolvedTable plain = resolve(FALLBACKS, plainRows);
        double threePlainRows = plain.rowHeight(0) * 3;

        PreparedSplitResult<TableNode> plainSplit = split(prepare(FALLBACKS, plainRows), threePlainRows);
        PreparedSplitResult<TableNode> markedSplit = split(prepare(FALLBACKS, markedRows), threePlainRows);
        double markedRow = resolve(FALLBACKS, markedRows).rowHeight(0);

        assertThat(rows(plainSplit.head())).isEqualTo(3);
        assertThat(rows(markedSplit.head())).isEqualTo((int) Math.floor(threePlainRows / markedRow)).isLessThan(3);
        assertThat(rows(markedSplit.head()) + rows(markedSplit.tail())).isEqualTo(6);
    }

    private static List<DocumentTableCell> row(String first, String second) {
        return List.of(DocumentTableCell.text(first), DocumentTableCell.text(second));
    }

    private static List<DocumentTableCell> cells(DocumentTableCell... cells) {
        return List.of(cells);
    }

    @SafeVarargs
    private static ResolvedTable resolve(TextMeasurementSystem measurement, List<DocumentTableCell>... rows) {
        return resolve(measurement, List.of(rows));
    }

    private static ResolvedTable resolve(TextMeasurementSystem measurement, List<List<DocumentTableCell>> rows) {
        return new ResolvedTable(prepare(measurement, rows)
                .requirePreparedLayout(TableLayoutSupport.PreparedTableLayout.class).resolvedLayout());
    }

    private static PreparedNode<TableNode> prepare(TextMeasurementSystem measurement,
                                                   List<List<DocumentTableCell>> rows) {
        return prepare(measurement, rows, null);
    }

    private static PreparedNode<TableNode> prepare(TextMeasurementSystem measurement,
                                                   List<List<DocumentTableCell>> rows,
                                                   DocumentTableStyle cellStyle) {
        int columns = rows.get(0).size();
        TableNode table = new TableNode("Grid",
                Collections.nCopies(columns, DocumentTableColumn.fixed(150)),
                rows, cellStyle, Map.of(), Map.of(), null, null, null,
                DocumentInsets.zero(), DocumentInsets.zero(), 0, null);
        DocumentLayoutPassContext context = new DocumentLayoutPassContext(
                new NodeRegistry(), CANVAS, mock(FontLibrary.class), measurement, false,
                Map.of(), null, Map.of());
        return NodeDefinitionSupport.prepareTable(table, context, BoxConstraints.unboundedHeight(1000));
    }

    private static PreparedSplitResult<TableNode> split(PreparedNode<TableNode> prepared, double remaining) {
        return NodeDefinitionSupport.splitTable(prepared, new SplitRequest(
                new BoxConstraints(1000, remaining), remaining, 200, null));
    }

    private static int rows(PreparedNode<TableNode> piece) {
        assertThat(piece).as("piece").isNotNull();
        return piece.requirePreparedLayout(TableLayoutSupport.PreparedTableLayout.class)
                .resolvedLayout().rows().size();
    }

    private record ResolvedTable(TableLayoutSupport.ResolvedTableLayout layout) {

        double rowHeight(int row) {
            return layout.rowHeights().get(row);
        }

        TableResolvedCell cell(int row, int column) {
            return layout.rows().get(row).get(column);
        }
    }

    /** Each char one unit wide, the style's own face {@link #OWN}, and no fallbacks. */
    private static class OwnOnly implements TextMeasurementSystem {

        @Override
        public ContentSize measure(TextStyle style, String text) {
            return new ContentSize(text.length(), OWN.lineHeight());
        }

        @Override
        public LineMetrics lineMetrics(TextStyle style) {
            return OWN;
        }
    }

    /**
     * Text holding {@code '#'} or an Arabic presentation form falls back to {@link #TALL},
     * text holding {@code '%'} to {@link #DEEP}, text holding only {@code '~'} to {@link #SHORT}.
     */
    private static final class MarkedFallbacks extends OwnOnly implements FallbackLineMetrics {

        @Override
        public LineMetrics fallbackLineMetrics(TextStyle style, String text) {
            LineMetrics metrics = null;
            if (text.indexOf('#') >= 0 || text.codePoints().anyMatch(cp -> cp >= 0xFB50 && cp <= 0xFEFF)) {
                metrics = TALL;
            }
            if (text.indexOf('~') >= 0 && metrics == null) {
                metrics = SHORT;
            }
            if (text.indexOf('%') >= 0) {
                metrics = metrics == null ? DEEP : new LineMetrics(
                        Math.max(metrics.ascent(), DEEP.ascent()),
                        Math.max(metrics.descent(), DEEP.descent()),
                        Math.max(metrics.leading(), DEEP.leading()));
            }
            return metrics;
        }
    }
}
