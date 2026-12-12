package com.demcha.compose.document.layout;

import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.node.TableNode;
import com.demcha.compose.document.node.TextDirection;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.table.DocumentTableCell;
import com.demcha.compose.engine.components.content.shape.Side;
import com.demcha.compose.engine.components.content.table.TableCellContent;
import com.demcha.compose.engine.components.content.table.TableCellLayoutStyle;
import com.demcha.compose.engine.components.content.table.TableColumnLayout;
import com.demcha.compose.engine.components.content.table.TableResolvedCell;
import com.demcha.compose.engine.components.layout.Anchor;
import com.demcha.compose.engine.components.style.Padding;
import com.demcha.compose.engine.measurement.TextMeasurementSystem;
import com.demcha.compose.engine.text.bidi.ArabicShaper;
import com.demcha.compose.engine.text.bidi.BidiParagraphResolver;

import java.util.*;

import static com.demcha.compose.document.layout.DocumentNodeAdapters.*;

/**
 * Package-private support helpers for {@code TableNode} layout.
 *
 * <p>Extracted from {@code BuiltInNodeDefinitions} to keep the registry file
 * focused on definition wiring instead of cell-resolution arithmetic. Only
 * {@link TableLayoutSupport} and {@code BuiltInNodeDefinitions} are expected to
 * reference these helpers.</p>
 */
final class TableLayoutSupport {
    private static final double EPS = 1e-6;

    private TableLayoutSupport() {
    }

    /**
     * Resolves the table layout. Composed-content cells (those authored
     * via {@link DocumentTableCell#node(DocumentNode)}) require a
     * {@link PrepareContext} so their child sub-tree can be prepared
     * against the cell's resolved inner width — pass {@code null} when
     * the table is known to contain only plain-text cells (the helper
     * will still throw if it encounters a composed cell).
     */
    static ResolvedTableLayoutWithContents resolveTableLayout(TableNode node,
                                                              PrepareContext prepareContext,
                                                              TextMeasurementSystem measurement,
                                                              double availableWidth) {
        validateRowsExist(node);
        int columnCount = resolveColumnCount(node);
        List<List<LogicalCell>> logicalRows = buildLogicalRows(node);
        List<TableColumnLayout> normalizedSpecs = normalizeSpecs(node, columnCount);
        TableCellLayoutStyle[][] stylesGrid = buildStylesGrid(node, logicalRows, columnCount);
        double innerAvailableWidth = Math.max(0.0, availableWidth - node.padding().horizontal());
        double[] naturalWidths = resolveNaturalColumnWidths(normalizedSpecs, logicalRows, stylesGrid,
                columnCount, measurement, prepareContext, innerAvailableWidth);
        double naturalWidth = sum(naturalWidths);
        double[] finalWidths = resolveFinalColumnWidths(node, normalizedSpecs, naturalWidths, naturalWidth);
        double finalWidth = sum(finalWidths);

        if (finalWidth > innerAvailableWidth + EPS) {
            throw new IllegalStateException("Table '" + displayName(node) + "' width " + finalWidth
                                            + " exceeds available width " + innerAvailableWidth + ".");
        }

        // Prepare composed cell content (cells authored via
        // DocumentTableCell.node(...)) before row-height resolution so
        // the prepared child's measured height feeds the row-height
        // pass. The prepared map is keyed by the cell's logical
        // (startRow, startColumn) and is returned alongside the
        // resolved layout so emit can dispatch the child fragments.
        Map<CellKey, PreparedNode<?>> preparedContents = prepareComposedCellContents(
                node, logicalRows, stylesGrid, finalWidths, prepareContext);

        // Two-pass row height resolution. First pass: row height = max of
        // natural heights of the single-row cells starting in that row.
        // Second pass: for every spanning cell, ensure the SUM of its
        // covered row heights is at least its natural height; if short,
        // distribute the deficit equally across the spanned rows. This
        // keeps single-row content predictable while still satisfying
        // tall spanned content.
        double[] rowHeightsArr = new double[node.rows().size()];
        for (int rowIndex = 0; rowIndex < logicalRows.size(); rowIndex++) {
            for (LogicalCell logical : logicalRows.get(rowIndex)) {
                if (logical.rowSpan() != 1) {
                    continue;
                }
                TableCellLayoutStyle style = stylesGrid[rowIndex][logical.startColumn()];
                double height = naturalCellHeight(logical, style, measurement, preparedContents);
                rowHeightsArr[rowIndex] = Math.max(rowHeightsArr[rowIndex], height);
            }
        }
        for (int rowIndex = 0; rowIndex < logicalRows.size(); rowIndex++) {
            for (LogicalCell logical : logicalRows.get(rowIndex)) {
                if (logical.rowSpan() == 1) {
                    continue;
                }
                TableCellLayoutStyle style = stylesGrid[rowIndex][logical.startColumn()];
                double need = naturalCellHeight(logical, style, measurement, preparedContents);
                double have = sumRange(rowHeightsArr, logical.startRow(),
                        logical.startRow() + logical.rowSpan());
                if (need <= have + EPS) {
                    continue;
                }
                double share = (need - have) / logical.rowSpan();
                for (int r = logical.startRow(); r < logical.startRow() + logical.rowSpan(); r++) {
                    rowHeightsArr[r] += share;
                }
            }
        }

        List<List<TableResolvedCell>> rows = new ArrayList<>(logicalRows.size());
        List<Double> rowHeights = new ArrayList<>(logicalRows.size());

        for (int rowIndex = 0; rowIndex < logicalRows.size(); rowIndex++) {
            List<LogicalCell> rowCells = logicalRows.get(rowIndex);
            rowHeights.add(rowHeightsArr[rowIndex]);

            List<TableResolvedCell> resolved = new ArrayList<>(rowCells.size());
            for (LogicalCell logical : rowCells) {
                TableCellLayoutStyle style = stylesGrid[rowIndex][logical.startColumn()];
                double x = sumRange(finalWidths, 0, logical.startColumn());
                double width = sumRange(finalWidths, logical.startColumn(), logical.startColumn() + logical.colSpan());
                // Spanning cells take the SUM of their covered row heights,
                // so they visually merge across rows when rendered.
                double height = sumRange(rowHeightsArr, logical.startRow(),
                        logical.startRow() + logical.rowSpan());
                // PDF y grows up, the row fragment's y is the row's bottom
                // line, and a single-row cell's bottom equals the row
                // fragment's bottom (yOffset = 0). A multi-row cell's
                // bottom must sit at the bottom of its LAST spanned row,
                // which in PDF coordinates is BELOW the starting row's
                // bottom by the cumulative height of the rows below the
                // starting one — hence the negative offset.
                double yOffset = -sumRange(rowHeightsArr,
                        logical.startRow() + 1,
                        logical.startRow() + logical.rowSpan());
                resolved.add(new TableResolvedCell(
                        cellName(node, rowIndex, logical.startColumn()),
                        x,
                        width,
                        height,
                        yOffset,
                        logical.sanitizedLines(),
                        style,
                        fillInsets(stylesGrid, rowIndex, logical.startColumn(), logical.colSpan()),
                        borderSides(stylesGrid, rowIndex, logical.startColumn(), logical.colSpan()),
                        // The same measurement the row was sized with, carried so that a
                        // renderer placing the text — and a semantic export that has no font
                        // runtime at all — uses the number the page was laid out with.
                        cellLineHeight(logical.sanitizedLines(), style, measurement)));
            }
            rows.add(List.copyOf(resolved));
        }

        ResolvedTableLayout resolved = new ResolvedTableLayout(
                toList(finalWidths),
                List.copyOf(rowHeights),
                List.copyOf(rows),
                naturalWidth,
                finalWidth,
                rowHeights.stream().mapToDouble(Double::doubleValue).sum());
        return new ResolvedTableLayoutWithContents(resolved, preparedContents);
    }

    /**
     * Walks every logical cell, prepares composed children
     * ({@link DocumentTableCell#hasComposedContent()} == true) against
     * the cell's resolved inner width, and returns the prepared map.
     * Plain-text cells are skipped. When a composed cell is encountered
     * but {@code prepareContext} is {@code null} (e.g. a unit test that
     * called the helper directly without a context), the helper throws.
     */
    private static Map<CellKey, PreparedNode<?>> prepareComposedCellContents(
            TableNode node,
            List<List<LogicalCell>> logicalRows,
            TableCellLayoutStyle[][] stylesGrid,
            double[] finalWidths,
            PrepareContext prepareContext) {
        Map<CellKey, PreparedNode<?>> prepared = new LinkedHashMap<>();
        for (int rowIndex = 0; rowIndex < logicalRows.size(); rowIndex++) {
            for (LogicalCell logical : logicalRows.get(rowIndex)) {
                DocumentTableCell src = logical.source();
                if (src == null || !src.hasComposedContent()) {
                    continue;
                }
                if (prepareContext == null) {
                    throw new IllegalStateException(
                            "Table '" + displayName(node) + "' has a composed cell at ("
                            + rowIndex + ", " + logical.startColumn() + ") but no PrepareContext was supplied.");
                }
                double cellOuterWidth = sumRange(finalWidths, logical.startColumn(),
                        logical.startColumn() + logical.colSpan());
                TableCellLayoutStyle style = stylesGrid[rowIndex][logical.startColumn()];
                Padding padding = style.padding() == null ? Padding.zero() : style.padding();
                double cellInnerWidth = Math.max(0.0, cellOuterWidth - padding.horizontal());
                // The cell's inner box is the content's MARGIN box, as a row slot
                // is: measure inside the margin, because the fragment pass places
                // the content inside it too. Measuring at the full inner width
                // instead re-wrapped the content narrower than the row was sized
                // for, and it painted below its own table.
                double contentWidth = Math.max(0.0,
                        cellInnerWidth - src.content().margin().horizontal());
                PreparedNode<?> child = prepareContext.prepare(src.content(),
                        BoxConstraints.unboundedHeight(contentWidth));
                prepared.put(new CellKey(rowIndex, logical.startColumn()), child);
            }
        }
        return prepared;
    }

    /**
     * Returns the natural height of a logical cell. Composed cells use
     * their prepared child's measured height (plus the cell's own
     * padding, mirroring the text-cell formula). Plain-text cells fall
     * through to the existing line-based formula.
     */
    private static double naturalCellHeight(LogicalCell logical,
                                            TableCellLayoutStyle style,
                                            TextMeasurementSystem measurement,
                                            Map<CellKey, PreparedNode<?>> preparedContents) {
        if (logical.source() != null && logical.source().hasComposedContent()) {
            PreparedNode<?> prepared = preparedContents.get(
                    new CellKey(logical.startRow(), logical.startColumn()));
            if (prepared == null) {
                throw new IllegalStateException(
                        "Composed cell at (" + logical.startRow() + ", " + logical.startColumn()
                        + ") was not prepared.");
            }
            Padding padding = style.padding() == null ? Padding.zero() : style.padding();
            // The content's own vertical margin is part of what the cell has to
            // reserve — placement offsets it by margin.top, so a height that
            // ignored the margin dropped the content through the cell floor.
            double margin = logical.source().content().margin().vertical();
            return prepared.measureResult().height() + margin + padding.vertical();
        }
        return cellNaturalHeight(logical.sanitizedLines(), style, measurement);
    }

    /**
     * The last row boundary at or above {@code maxBoundary} that no {@code rowSpan}
     * cell crosses. Boundary {@code b} is the line between rows {@code b - 1} and
     * {@code b}; it is crossed when a cell that starts above it covers a row below it.
     * Returns {@code maxBoundary} itself (capped at the row count) when nothing
     * crosses it, and {@code 0} when every boundary above it is crossed.
     *
     * <p>Reads the authored rows: a spanning cell is authored once, in the row it
     * starts in, so an authored row index is the cell's grid row.</p>
     *
     * @param node        the table piece being split
     * @param maxBoundary the boundary the rows that fit would cut at
     * @return the boundary a split may cut at
     */
    static int lastUncrossedRowBoundary(TableNode node, int maxBoundary) {
        List<List<DocumentTableCell>> rows = node.rows();
        int limit = Math.min(maxBoundary, rows.size());
        // reach = the row below the lowest one any cell starting in rows [0, r) covers.
        int reach = 0;
        int last = 0;
        for (int r = 0; r < limit; r++) {
            if (reach <= r) {
                last = r;
            }
            for (DocumentTableCell cell : rows.get(r)) {
                reach = Math.max(reach, r + cell.rowSpan());
            }
        }
        return reach <= limit ? limit : last;
    }

    /**
     * The first row boundary at or below {@code minBoundary} that no {@code rowSpan}
     * cell crosses, capped at the row count: where the run of rows that the spans
     * around {@code minBoundary} hold together ends.
     *
     * @param node        the table piece being split
     * @param minBoundary the boundary to start from
     * @return the first boundary at or below it that nothing crosses
     */
    static int firstUncrossedRowBoundary(TableNode node, int minBoundary) {
        List<List<DocumentTableCell>> rows = node.rows();
        int end = Math.min(minBoundary, rows.size());
        for (int r = 0; r < end; r++) {
            for (DocumentTableCell cell : rows.get(r)) {
                end = Math.max(end, Math.min(rows.size(), r + cell.rowSpan()));
            }
        }
        return end;
    }

    static PreparedNode<TableNode> sliceTablePreparedNode(TableNode source,
                                                          ResolvedTableLayout layout,
                                                          int fromInclusive,
                                                          int toExclusive,
                                                          boolean keepTopInsets,
                                                          boolean keepBottomInsets,
                                                          boolean movesSpanGroups) {
        return sliceTablePreparedNode(source, layout, Map.of(), fromInclusive, toExclusive,
                keepTopInsets, keepBottomInsets, 0, movesSpanGroups, false);
    }

    /**
     * Backward-compat overload that defaults the prepared-content map
     * to empty. Used by call sites that pre-date Phase B and only
     * handle plain-text cells.
     */
    static PreparedNode<TableNode> sliceTablePreparedNode(TableNode source,
                                                          ResolvedTableLayout layout,
                                                          int fromInclusive,
                                                          int toExclusive,
                                                          boolean keepTopInsets,
                                                          boolean keepBottomInsets,
                                                          int prependHeaderRowCount,
                                                          boolean movesSpanGroups) {
        return sliceTablePreparedNode(source, layout, Map.of(), fromInclusive, toExclusive,
                keepTopInsets, keepBottomInsets, prependHeaderRowCount, movesSpanGroups, false);
    }

    /**
     * Slices the prepared table layout into a fragment that contains
     * {@code prependHeaderRowCount} rows from the start of the source
     * table followed by the body slice {@code [fromInclusive,
     * toExclusive)}. When {@code prependHeaderRowCount == 0} the result
     * is identical to the no-header overload.
     *
     * <p>Used by {@code TableDefinition.split} to repeat the leading
     * header rows at the top of every continuation page when the table
     * has {@code repeatedHeaderRowCount > 0}. {@code movesSpanGroups} is the source
     * table's own, so every piece of a table follows one rule.</p>
     *
     * <p>A slice that starts with the source's first row keeps its header rows, and
     * {@code sourceHeaderRowsRepeated} says whether those are a copy; a slice with
     * prepended header rows starts with a copy. A slice that starts below the first row
     * and gets no header rows has none: its {@code repeatedHeaderRowCount} is zero.</p>
     */
    static PreparedNode<TableNode> sliceTablePreparedNode(TableNode source,
                                                          ResolvedTableLayout layout,
                                                          Map<CellKey, PreparedNode<?>> preparedContents,
                                                          int fromInclusive,
                                                          int toExclusive,
                                                          boolean keepTopInsets,
                                                          boolean keepBottomInsets,
                                                          int prependHeaderRowCount,
                                                          boolean movesSpanGroups,
                                                          boolean sourceHeaderRowsRepeated) {
        List<List<TableResolvedCell>> bodyRows = layout.rows().subList(fromInclusive, toExclusive);
        List<Double> bodyHeights = layout.rowHeights().subList(fromInclusive, toExclusive);
        List<List<DocumentTableCell>> bodySource = source.rows().subList(fromInclusive, toExclusive);

        List<List<TableResolvedCell>> rows;
        List<Double> rowHeights;
        List<List<DocumentTableCell>> fragmentSourceRows;
        if (prependHeaderRowCount > 0) {
            List<List<TableResolvedCell>> headerRows = layout.rows().subList(0, prependHeaderRowCount);
            List<Double> headerHeights = layout.rowHeights().subList(0, prependHeaderRowCount);
            List<List<DocumentTableCell>> headerSource = source.rows().subList(0, prependHeaderRowCount);

            List<List<TableResolvedCell>> combinedRows = new java.util.ArrayList<>(headerRows.size() + bodyRows.size());
            combinedRows.addAll(headerRows);
            combinedRows.addAll(bodyRows);
            rows = List.copyOf(combinedRows);

            List<Double> combinedHeights = new java.util.ArrayList<>(headerHeights.size() + bodyHeights.size());
            combinedHeights.addAll(headerHeights);
            combinedHeights.addAll(bodyHeights);
            rowHeights = List.copyOf(combinedHeights);

            List<List<DocumentTableCell>> combinedSource = new java.util.ArrayList<>(headerSource.size() + bodySource.size());
            combinedSource.addAll(headerSource);
            combinedSource.addAll(bodySource);
            fragmentSourceRows = combinedSource;
        } else {
            // bodyRows / bodyHeights are sub-list views of the source layout's
            // rows() / rowHeights(), which resolveTableLayout already built with
            // List.copyOf — so the views are unmodifiable as-is. Re-copying them
            // here allocated O(slice) per split, and because a table's tail is
            // re-sliced on every continuation page that made pagination
            // O(rows x pages). Reuse the views directly: the result is
            // byte-identical, and the fragment layout is transient — emit reads
            // individual rows into fragments, so nothing long-lived retains the
            // view beyond what the copy would have retained anyway.
            rows = bodyRows;
            rowHeights = bodyHeights;
            fragmentSourceRows = bodySource;
        }
        boolean startsWithHeader = prependHeaderRowCount > 0 || fromInclusive == 0;
        boolean headerRowsRepeated = prependHeaderRowCount > 0 || (fromInclusive == 0 && sourceHeaderRowsRepeated);
        double totalHeight = rowHeights.stream().mapToDouble(Double::doubleValue).sum();
        var fixedColumns = layout.columnWidths().stream()
                .map(com.demcha.compose.document.table.DocumentTableColumn::fixed)
                .toList();

        TableNode fragmentNode = new TableNode(
                source.name(),
                fixedColumns,
                fragmentSourceRows,
                source.defaultCellStyle(),
                source.rowStyles(),
                source.columnStyles(),
                layout.finalWidth(),
                source.linkTarget(),
                keepTopInsets ? source.bookmarkOptions() : null,
                new DocumentInsets(
                        keepTopInsets ? source.padding().top() : 0.0,
                        source.padding().right(),
                        keepBottomInsets ? source.padding().bottom() : 0.0,
                        source.padding().left()),
                new DocumentInsets(
                        keepTopInsets ? source.margin().top() : 0.0,
                        source.margin().right(),
                        keepBottomInsets ? source.margin().bottom() : 0.0,
                        source.margin().left()),
                // A slice that starts with header rows (its own or prepended ones)
                // keeps the repeat-header contract: they live at indices
                // [0, repeatedHeaderRowCount) of fragmentSourceRows. A slice that
                // starts below them without a copy has none.
                startsWithHeader ? source.repeatedHeaderRowCount() : 0,
                keepTopInsets ? source.anchor() : null);

        ResolvedTableLayout fragmentLayout = new ResolvedTableLayout(
                layout.columnWidths(),
                rowHeights,
                rows,
                layout.naturalWidth(),
                layout.finalWidth(),
                totalHeight);

        MeasureResult measure = new MeasureResult(
                layout.finalWidth() + fragmentNode.padding().horizontal(),
                totalHeight + fragmentNode.padding().vertical());
        Map<CellKey, PreparedNode<?>> sliceContents = sliceComposedCellContents(
                preparedContents, fromInclusive, toExclusive, prependHeaderRowCount);
        return PreparedNode.leaf(fragmentNode, measure,
                new PreparedTableLayout(fragmentLayout, keepTopInsets, keepTopInsets, sliceContents,
                        movesSpanGroups, headerRowsRepeated));
    }

    /**
     * Subsets the composed-content map to the slice's row range and
     * remaps the keys to the fragment's local row indices. The prepended
     * header rows (if any) keep their original keys at [0,
     * prependHeaderRowCount); body rows shift by
     * (prependHeaderRowCount - fromInclusive).
     */
    private static Map<CellKey, PreparedNode<?>> sliceComposedCellContents(
            Map<CellKey, PreparedNode<?>> source,
            int fromInclusive,
            int toExclusive,
            int prependHeaderRowCount) {
        if (source.isEmpty()) {
            return Map.of();
        }
        Map<CellKey, PreparedNode<?>> result = new LinkedHashMap<>();
        for (Map.Entry<CellKey, PreparedNode<?>> entry : source.entrySet()) {
            CellKey key = entry.getKey();
            int row = key.row();
            if (row < prependHeaderRowCount) {
                // Header rows kept at their original (0-based) positions.
                result.put(key, entry.getValue());
            } else if (row >= fromInclusive && row < toExclusive) {
                int localRow = prependHeaderRowCount + (row - fromInclusive);
                result.put(new CellKey(localRow, key.column()), entry.getValue());
            }
        }
        return result;
    }

    /**
     * Pairs each placement from {@link TableGrid} with the layout's view of its content.
     *
     * <p>The placement itself — which grid rectangle an authored cell occupies, and whether
     * the authored rows describe a valid grid at all — is {@link TableGrid}'s, because the
     * DOCX backend has to reach the same answer and two implementations of that walk would
     * drift apart unnoticed.</p>
     */
    private static List<List<LogicalCell>> buildLogicalRows(TableNode node) {
        List<List<TableGrid.Placement>> placements = TableGrid.resolve(node);
        List<List<LogicalCell>> result = new ArrayList<>(placements.size());
        for (List<TableGrid.Placement> sourceRow : placements) {
            List<LogicalCell> logical = new ArrayList<>(sourceRow.size());
            for (TableGrid.Placement placement : sourceRow) {
                TableCellContent content = toTableCell(placement.cell());
                logical.add(new LogicalCell(placement.row(), placement.column(),
                        placement.colSpan(), placement.rowSpan(),
                        content, placement.cell(), sanitizeCellLines(content)));
            }
            result.add(List.copyOf(logical));
        }
        return List.copyOf(result);
    }

    private static TableCellLayoutStyle[][] buildStylesGrid(TableNode node,
                                                            List<List<LogicalCell>> logicalRows,
                                                            int columnCount) {
        TableCellLayoutStyle tableDefault = toTableStyle(node.defaultCellStyle());
        Map<Integer, TableCellLayoutStyle> rowStyleOverrides = toTableStyles(node.rowStyles());
        Map<Integer, TableCellLayoutStyle> columnStyleOverrides = toTableStyles(node.columnStyles());
        TableCellLayoutStyle[][] grid = new TableCellLayoutStyle[logicalRows.size()][columnCount];

        for (int rowIndex = 0; rowIndex < logicalRows.size(); rowIndex++) {
            TableCellLayoutStyle rowOverride = rowStyleOverrides.get(rowIndex);
            for (LogicalCell logical : logicalRows.get(rowIndex)) {
                // The author's cascade merges on its own, and the built-in defaults go
                // underneath it afterwards, because a field nobody set has to stay
                // recognisable as unset. The edge a right-to-left cell sits at is decided
                // by asking exactly that about the anchor, and merging DEFAULT in first
                // answers "somebody set it" for every cell in every table.
                TableCellLayoutStyle authored = TableCellLayoutStyle.merge(
                        tableDefault, columnStyleOverrides.get(logical.startColumn()));
                authored = TableCellLayoutStyle.merge(authored, rowOverride);
                authored = TableCellLayoutStyle.merge(authored, logical.content().styleOverride());
                TableCellLayoutStyle resolved = TableCellLayoutStyle.merge(
                        TableCellLayoutStyle.DEFAULT,
                        answerDirection(authored, logical.sanitizedLines()));
                // Propagate the spanning cell's resolved style to every
                // grid position it occupies (across rowSpan rows AND
                // colSpan columns) so neighbour-style lookups for borders
                // and fill insets correctly detect a single shared cell.
                for (int r = logical.startRow(); r < logical.startRow() + logical.rowSpan(); r++) {
                    for (int c = logical.startColumn(); c < logical.startColumn() + logical.colSpan(); c++) {
                        grid[r][c] = resolved;
                    }
                }
            }
        }

        return grid;
    }

    /**
     * Turns the cell's declared direction into the one it is drawn with.
     *
     * <p>A renderer must not have to ask this question. It sees one cell at a time, and
     * three of them asking separately — with three notions of what "the text" is — is how
     * a Word export and a PDF come to disagree about the same table. So the answer is
     * decided once, here, and travels in the resolved style.</p>
     *
     * <p>The cell is the paragraph for UAX&nbsp;#9 purposes: {@code AUTO} reads the first
     * strong character of the whole cell, not of each line. A cell whose second line opens
     * on Latin would otherwise run the other way from its first.</p>
     *
     * <p>Direction also decides the edge, but only when nobody asked for one. That is the
     * rule paragraphs already follow — alignment says where a line sits, direction says
     * which way it runs, and they meet only in the default.</p>
     */
    private static TableCellLayoutStyle answerDirection(TableCellLayoutStyle authored,
                                                        List<String> lines) {
        BidiParagraphResolver.BaseDirection declared = authored.direction();
        if (declared == null || declared == BidiParagraphResolver.BaseDirection.LEFT_TO_RIGHT) {
            return authored;
        }
        boolean rightToLeft = declared == BidiParagraphResolver.BaseDirection.RIGHT_TO_LEFT
                || ParagraphDirection.resolve(String.join("\n", lines), TextDirection.AUTO)
                        == TextDirection.RTL;
        if (!rightToLeft) {
            return authored.toBuilder()
                    .direction(BidiParagraphResolver.BaseDirection.LEFT_TO_RIGHT)
                    .build();
        }
        return authored.toBuilder()
                .direction(BidiParagraphResolver.BaseDirection.RIGHT_TO_LEFT)
                .textAnchor(authored.textAnchor() == null
                        ? Anchor.centerRight()
                        : authored.textAnchor())
                .build();
    }

    private static double[] resolveNaturalColumnWidths(List<TableColumnLayout> normalizedSpecs,
                                                       List<List<LogicalCell>> logicalRows,
                                                       TableCellLayoutStyle[][] stylesGrid,
                                                       int columnCount,
                                                       TextMeasurementSystem measurement,
                                                       PrepareContext prepareContext,
                                                       double innerAvailableWidth) {
        double[] widths = new double[columnCount];
        double[] singleCellRequired = new double[columnCount];

        for (int rowIndex = 0; rowIndex < logicalRows.size(); rowIndex++) {
            for (LogicalCell logical : logicalRows.get(rowIndex)) {
                if (logical.colSpan() != 1) {
                    continue;
                }
                int col = logical.startColumn();
                double required = composedAutoCellNaturalWidth(logical, normalizedSpecs.get(col),
                        stylesGrid[rowIndex][col], prepareContext, innerAvailableWidth);
                if (required < 0.0) {
                    required = cellNaturalWidth(logical.sanitizedLines(), stylesGrid[rowIndex][col], measurement);
                }
                singleCellRequired[col] = Math.max(singleCellRequired[col], required);
            }
        }

        for (int columnIndex = 0; columnIndex < columnCount; columnIndex++) {
            TableColumnLayout spec = normalizedSpecs.get(columnIndex);
            if (spec.isFixed()) {
                if (spec.requiredFixedWidth() + EPS < singleCellRequired[columnIndex]) {
                    throw new IllegalStateException("Fixed column " + columnIndex + " width " + spec.requiredFixedWidth()
                                                    + " is smaller than required natural width " + singleCellRequired[columnIndex] + ".");
                }
                widths[columnIndex] = spec.requiredFixedWidth();
            } else {
                widths[columnIndex] = singleCellRequired[columnIndex];
            }
        }

        for (int rowIndex = 0; rowIndex < logicalRows.size(); rowIndex++) {
            for (LogicalCell logical : logicalRows.get(rowIndex)) {
                if (logical.colSpan() == 1) {
                    continue;
                }
                int startCol = logical.startColumn();
                int endCol = startCol + logical.colSpan();
                double need = cellNaturalWidth(logical.sanitizedLines(), stylesGrid[rowIndex][startCol], measurement);
                double have = sumRange(widths, startCol, endCol);
                if (need <= have + EPS) {
                    continue;
                }
                distributeDeficit(widths, normalizedSpecs, startCol, endCol, need - have, rowIndex, logical.colSpan());
            }
        }

        return widths;
    }

    private static void distributeDeficit(double[] widths,
                                          List<TableColumnLayout> normalizedSpecs,
                                          int startCol,
                                          int endCol,
                                          double deficit,
                                          int rowIndex,
                                          int colSpan) {
        List<Integer> autoColumns = new ArrayList<>();
        for (int col = startCol; col < endCol; col++) {
            if (normalizedSpecs.get(col).isAuto()) {
                autoColumns.add(col);
            }
        }
        if (autoColumns.isEmpty()) {
            throw new IllegalStateException("Spanned cell at row " + rowIndex + " over " + colSpan
                                            + " fixed columns starting at " + startCol + " requires extra width " + deficit
                                            + " but all spanned columns are fixed.");
        }
        double share = deficit / autoColumns.size();
        for (int col : autoColumns) {
            widths[col] += share;
        }
    }

    private static double[] resolveFinalColumnWidths(TableNode node,
                                                     List<TableColumnLayout> normalizedSpecs,
                                                     double[] naturalWidths,
                                                     double naturalWidth) {
        double[] finalWidths = naturalWidths.clone();
        if (node.width() == null) {
            return finalWidths;
        }
        if (node.width() + EPS < naturalWidth) {
            throw new IllegalStateException("Requested table width " + node.width()
                                            + " is smaller than natural width " + naturalWidth + ".");
        }

        double extra = node.width() - naturalWidth;
        if (extra <= EPS) {
            return finalWidths;
        }

        List<Integer> autoColumns = new ArrayList<>();
        for (int index = 0; index < normalizedSpecs.size(); index++) {
            if (normalizedSpecs.get(index).isAuto()) {
                autoColumns.add(index);
            }
        }

        if (autoColumns.isEmpty()) {
            finalWidths[finalWidths.length - 1] += extra;
            return finalWidths;
        }

        double share = extra / autoColumns.size();
        for (Integer autoColumn : autoColumns) {
            finalWidths[autoColumn] += share;
        }
        return finalWidths;
    }

    /**
     * Natural width contribution of a composed cell that sits in an AUTO column:
     * the child's intrinsic content width plus the cell padding, so the AUTO
     * column grows to fit composed content (e.g. an inline-code chip) instead of
     * being sized to zero by its plain-text siblings. The child is measured
     * against the table's inner width, so the result is already clamped to what
     * the table can give — it never forces the table past its available width.
     *
     * <p>Returns a negative sentinel when this is not a composed cell in an AUTO
     * column, so the caller falls back to the plain-text {@link #cellNaturalWidth}
     * formula. Composed cells in FIXED columns keep contributing nothing: the
     * column width is fixed and an over-wide child wraps/breaks inside it.</p>
     */
    private static double composedAutoCellNaturalWidth(LogicalCell logical,
                                                       TableColumnLayout spec,
                                                       TableCellLayoutStyle style,
                                                       PrepareContext prepareContext,
                                                       double innerAvailableWidth) {
        DocumentTableCell src = logical.source();
        if (src == null || !src.hasComposedContent() || !spec.isAuto() || prepareContext == null) {
            return -1.0;
        }
        Padding padding = style.padding() == null ? Padding.zero() : style.padding();
        double childInner = Math.max(0.0, innerAvailableWidth - padding.horizontal());
        double natural = prepareContext.prepare(src.content(), BoxConstraints.natural(childInner))
                .measureResult().width();
        return natural + padding.horizontal();
    }

    /**
     * The width the cell needs, measured on the glyphs it will actually be drawn with.
     *
     * <p>Arabic is measured shaped. An unjoined string is wider than the joined one the
     * page draws, so measuring the logical form sizes an auto column to text that never
     * appears — and reordering, which is the other half of the transform, moves no glyph
     * and changes no advance, so it has nothing to say here.</p>
     */
    private static double cellNaturalWidth(List<String> sanitizedLines,
                                           TableCellLayoutStyle style,
                                           TextMeasurementSystem measurement) {
        Padding padding = style.padding() == null ? Padding.zero() : style.padding();
        double maxWidth = 0.0;
        for (String line : sanitizedLines) {
            maxWidth = Math.max(maxWidth,
                    measurement.textWidth(style.textStyle(), ArabicShaper.shape(line)));
        }
        return maxWidth + padding.horizontal();
    }

    private static double cellNaturalHeight(List<String> sanitizedLines,
                                            TableCellLayoutStyle style,
                                            TextMeasurementSystem measurement) {
        Padding padding = style.padding() == null ? Padding.zero() : style.padding();
        int lineCount = Math.max(1, sanitizedLines.size());
        return (lineCount * cellLineHeight(sanitizedLines, style, measurement))
               + ((lineCount - 1) * tableCellLineSpacing(style))
               + padding.vertical();
    }

    /**
     * The height of each line of a text cell.
     *
     * <p>A cell stacks its lines at one height. A line drawn partly in a taller fallback
     * face grows to that face, as a paragraph line does ({@link FallbackLineMetrics}), so
     * the cell's lines take the largest ascent, the largest descent and the largest
     * leading among its style's own face and the fallback faces any of its lines is drawn
     * in: every line of the cell then holds the tallest of them, standing on one baseline
     * offset that a renderer can derive from the same faces. Lines are looked at shaped,
     * as their width is measured and as they are drawn. A renderer that drops control
     * characters or trims the line before drawing it sees a subset of these characters, so
     * the faces it draws in are never taller than the ones the cell was sized for.</p>
     *
     * @return the style's line height when no line falls back to a taller face; otherwise
     *         the sum of the largest ascent, descent and leading among the faces
     */
    private static double cellLineHeight(List<String> sanitizedLines,
                                         TableCellLayoutStyle style,
                                         TextMeasurementSystem measurement) {
        if (!(measurement instanceof FallbackLineMetrics)) {
            return measurement.lineHeight(style.textStyle());
        }
        TextMeasurementSystem.LineMetrics own = measurement.lineMetrics(style.textStyle());
        TextMeasurementSystem.LineMetrics grown = own;
        for (String line : sanitizedLines) {
            grown = FallbackLineMetrics.grow(grown, measurement, style.textStyle(), ArabicShaper.shape(line));
        }
        // grow hands back its base itself when nothing is taller: the style's height is then
        // computed exactly as it was before fallbacks were looked at.
        return grown == own ? measurement.lineHeight(style.textStyle()) : grown.lineHeight();
    }

    private static double tableCellLineSpacing(TableCellLayoutStyle style) {
        return style.lineSpacing() == null ? 0.0 : style.lineSpacing();
    }

    private static List<TableColumnLayout> normalizeSpecs(TableNode node, int columnCount) {
        List<TableColumnLayout> normalized = new ArrayList<>(columnCount);
        List<TableColumnLayout> columns = toTableColumns(node.columns());
        for (int columnIndex = 0; columnIndex < columnCount; columnIndex++) {
            normalized.add(columnIndex < columns.size() ? columns.get(columnIndex) : TableColumnLayout.auto());
        }
        return List.copyOf(normalized);
    }

    private static int resolveColumnCount(TableNode node) {
        return TableGrid.columnCount(node);
    }

    private static void validateRowsExist(TableNode node) {
        if (node.rows().isEmpty()) {
            throw new IllegalStateException("Table '" + displayName(node) + "' must contain at least one row.");
        }
    }

    private static EnumSet<Side> borderSides(TableCellLayoutStyle[][] stylesGrid,
                                             int rowIndex,
                                             int startCol,
                                             int colSpan) {
        EnumSet<Side> sides = EnumSet.of(Side.BOTTOM, Side.RIGHT);
        if (ownsTopBoundary(stylesGrid, rowIndex, startCol, colSpan)) {
            sides.add(Side.TOP);
        }
        if (ownsLeftBoundary(stylesGrid, rowIndex, startCol)) {
            sides.add(Side.LEFT);
        }
        return sides;
    }

    private static Padding fillInsets(TableCellLayoutStyle[][] stylesGrid,
                                      int rowIndex,
                                      int startCol,
                                      int colSpan) {
        TableCellLayoutStyle ownStyle = stylesGrid[rowIndex][startCol];
        double ownStroke = strokeWidth(ownStyle);
        double topInset = topBoundaryStrokeWidth(stylesGrid, rowIndex, startCol, colSpan) / 2.0;
        double rightInset = ownStroke / 2.0;
        double bottomInset = ownStroke / 2.0;
        double leftInset = leftBoundaryStrokeWidth(stylesGrid, rowIndex, startCol) / 2.0;
        return new Padding(topInset, rightInset, bottomInset, leftInset);
    }

    private static double topBoundaryStrokeWidth(TableCellLayoutStyle[][] stylesGrid,
                                                 int rowIndex,
                                                 int startCol,
                                                 int colSpan) {
        if (ownsTopBoundary(stylesGrid, rowIndex, startCol, colSpan)) {
            return strokeWidth(stylesGrid[rowIndex][startCol]);
        }
        double maxAbove = 0.0;
        for (int col = startCol; col < startCol + colSpan; col++) {
            maxAbove = Math.max(maxAbove, strokeWidth(stylesGrid[rowIndex - 1][col]));
        }
        return maxAbove;
    }

    private static double leftBoundaryStrokeWidth(TableCellLayoutStyle[][] stylesGrid,
                                                  int rowIndex,
                                                  int startCol) {
        if (ownsLeftBoundary(stylesGrid, rowIndex, startCol)) {
            return strokeWidth(stylesGrid[rowIndex][startCol]);
        }
        return strokeWidth(stylesGrid[rowIndex][startCol - 1]);
    }

    private static boolean ownsTopBoundary(TableCellLayoutStyle[][] stylesGrid,
                                           int rowIndex,
                                           int startCol,
                                           int colSpan) {
        if (rowIndex == 0) {
            return true;
        }
        for (int col = startCol; col < startCol + colSpan; col++) {
            if (hasVisibleStroke(stylesGrid[rowIndex - 1][col])) {
                return false;
            }
        }
        return true;
    }

    // Note: row colSpan-sum validation is no longer a separate pass — the
    // occupancy-grid algorithm in buildLogicalRows enforces both
    // colSpan/rowSpan bounds and per-row coverage with precise diagnostics
    // (missing cell, extra cell, overlap, out-of-bounds span).

    private static boolean ownsLeftBoundary(TableCellLayoutStyle[][] stylesGrid,
                                            int rowIndex,
                                            int startCol) {
        return startCol == 0 || !hasVisibleStroke(stylesGrid[rowIndex][startCol - 1]);
    }

    private static double strokeWidth(TableCellLayoutStyle style) {
        if (style == null || style.stroke() == null) {
            return 0.0;
        }
        return style.stroke().width();
    }

    private static boolean hasVisibleStroke(TableCellLayoutStyle style) {
        return strokeWidth(style) > EPS;
    }

    private static List<String> sanitizeCellLines(TableCellContent cell) {
        List<String> sanitized = new ArrayList<>(cell.lines().size());
        for (String line : cell.lines()) {
            sanitized.add(line == null ? "" : line.replace('\r', ' ').replace('\n', ' '));
        }
        return List.copyOf(sanitized);
    }

    private static List<Double> toList(double[] values) {
        List<Double> result = new ArrayList<>(values.length);
        for (double value : values) {
            result.add(value);
        }
        return List.copyOf(result);
    }

    private static double sum(double[] values) {
        double total = 0.0;
        for (double value : values) {
            total += value;
        }
        return total;
    }

    private static double sumRange(double[] values, int fromInclusive, int toExclusive) {
        double total = 0.0;
        for (int i = fromInclusive; i < toExclusive; i++) {
            total += values[i];
        }
        return total;
    }

    private static String cellName(TableNode node, int rowIndex, int columnIndex) {
        return displayName(node) + "__row_" + rowIndex + "__cell_" + columnIndex;
    }

    private static String displayName(DocumentNode node) {
        if (node.name() == null || node.name().isBlank()) {
            return node.nodeKind();
        }
        return node.name();
    }

    /**
     * Prepared layout payload attached to {@code TableNode} prepared nodes.
     *
     * <p>{@code preparedContents} carries the prepared sub-tree for any
     * {@code DocumentTableCell} authored via {@link DocumentTableCell#node(DocumentNode)};
     * keyed by the cell's logical {@code (startRow, startColumn)} and
     * empty for tables that contain only plain-text cells.</p>
     *
     * <p>{@code movesSpanGroups} says how {@link NodeDefinitionSupport#splitTable} cuts
     * the table. {@code true}, where every page has the same margin
     * ({@link PageGeometry#hasUniformMargin()}) or there is no page geometry, lets it
     * move rows held together by {@code rowSpan} cells to the next page; {@code false}
     * cuts after the last row that fits. It is set once, when the table is prepared,
     * and its pieces keep it.</p>
     *
     * <p>{@code headerRowsRepeated} says that the piece's leading repeated header rows
     * are a copy a split put above the rows that continue the table, not the table's
     * own header. The split prints the table's own header alone on a page when the
     * header and the next body row do not fit an empty page of that size together, but
     * leaves a copy out instead: printing the copy alone would place no row of the
     * table.</p>
     */
    record PreparedTableLayout(
            ResolvedTableLayout resolvedLayout,
            boolean emitBookmark,
            boolean emitAnchor,
            Map<CellKey, PreparedNode<?>> preparedContents,
            boolean movesSpanGroups,
            boolean headerRowsRepeated
    ) implements PreparedNodeLayout {
        PreparedTableLayout {
            preparedContents = preparedContents == null ? Map.of() : Map.copyOf(preparedContents);
        }

        /**
         * A prepared layout whose header rows, if any, are the table's own.
         */
        PreparedTableLayout(ResolvedTableLayout resolvedLayout,
                            boolean emitBookmark,
                            boolean emitAnchor,
                            Map<CellKey, PreparedNode<?>> preparedContents,
                            boolean movesSpanGroups) {
            this(resolvedLayout, emitBookmark, emitAnchor, preparedContents, movesSpanGroups, false);
        }
    }

    /**
     * Logical (row, column) coordinate identifying a cell's starting
     * position. Used as the key for the {@code preparedContents} map
     * on {@link PreparedTableLayout}.
     */
    record CellKey(int row, int column) {
    }

    /**
     * Resolved table layout (column widths, row heights, resolved cells).
     */
    record ResolvedTableLayout(
            List<Double> columnWidths,
            List<Double> rowHeights,
            List<List<TableResolvedCell>> rows,
            double naturalWidth,
            double finalWidth,
            double totalHeight
    ) {
    }

    /**
     * Logical cell: a single user-authored cell after the cell-grid pre-pass
     * has resolved its starting position and colSpan/rowSpan extent. A
     * spanning cell appears once at its starting (row, column); the
     * positions it occupies in subsequent rows are tracked by the
     * occupancy grid built in {@link #buildLogicalRows(TableNode)} and
     * are skipped when iterating later source rows. {@code source} is the
     * original public {@link DocumentTableCell}, retained so the layout
     * can detect composed-content cells via
     * {@link DocumentTableCell#hasComposedContent()}. {@code sanitizedLines} is
     * the cell's text with control characters cleaned, computed once here and
     * reused by the width, height and resolve passes instead of re-sanitizing the
     * content three times.
     */
    private record LogicalCell(int startRow, int startColumn, int colSpan, int rowSpan,
                               TableCellContent content, DocumentTableCell source,
                               List<String> sanitizedLines) {
    }

    /**
     * Bundles the resolved table layout with the prepared composed-cell
     * content map so {@link com.demcha.compose.document.layout.NodeDefinitionSupport#prepareTable}
     * can attach the map to the {@link PreparedTableLayout}.
     */
    record ResolvedTableLayoutWithContents(
            ResolvedTableLayout layout,
            Map<CellKey, PreparedNode<?>> preparedContents) {
        ResolvedTableLayoutWithContents {
            preparedContents = preparedContents == null ? Map.of() : Map.copyOf(preparedContents);
        }
    }
}
