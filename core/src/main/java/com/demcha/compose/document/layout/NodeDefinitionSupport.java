package com.demcha.compose.document.layout;

import com.demcha.compose.document.image.DocumentImageData;
import com.demcha.compose.document.layout.payloads.*;
import com.demcha.compose.document.node.*;
import com.demcha.compose.document.style.*;
import com.demcha.compose.engine.components.content.ImageData;
import com.demcha.compose.engine.components.content.barcode.BarcodeData;
import com.demcha.compose.engine.components.content.shape.Stroke;
import com.demcha.compose.engine.components.content.table.TableResolvedCell;
import com.demcha.compose.engine.components.layout.Anchor;
import com.demcha.compose.engine.components.style.Padding;

import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Shared support routines for built-in {@link NodeDefinition} implementations.
 *
 * <p>The implementation classes live in {@code document.layout.definitions},
 * while the low-level adapter seam remains package-private in
 * {@code document.layout}. This internal helper keeps that boundary narrow as
 * the Phase E.1 split moves node definitions out of
 * {@link BuiltInNodeDefinitions}.</p>
 *
 * @author Artem Demchyshyn
 */
public final class NodeDefinitionSupport {
    /**
     * Tolerance used by built-in layout definitions for zero-size checks.
     */
    public static final double EPS = 1e-6;

    private NodeDefinitionSupport() {
    }

    /**
     * Converts a public document stroke to the engine-level stroke payload.
     *
     * @param stroke document stroke, or {@code null}
     * @return engine stroke, or {@code null}
     */
    public static Stroke toStroke(DocumentStroke stroke) {
        return DocumentNodeAdapters.toStroke(stroke);
    }

    /**
     * Converts public document insets to engine-level padding.
     *
     * @param insets document insets, or {@code null}
     * @return engine padding
     */
    public static Padding toPadding(DocumentInsets insets) {
        return DocumentNodeAdapters.toPadding(insets);
    }

    /**
     * Converts a public document image source to the engine-level image payload.
     *
     * @param imageData document image source
     * @return engine image data
     */
    public static ImageData toImageData(DocumentImageData imageData) {
        return DocumentNodeAdapters.toImageData(imageData);
    }

    /**
     * Wraps an atomic leaf fragment with transform-begin / transform-end markers
     * when the transform is non-identity.
     *
     * @param leaf      resolved leaf fragment
     * @param placement resolved fragment placement
     * @param transform optional render-time transform
     * @return the leaf alone for identity transforms, otherwise begin/leaf/end
     */
    public static List<LayoutFragment> wrapAtomicWithTransform(LayoutFragment leaf,
                                                               FragmentPlacement placement,
                                                               DocumentTransform transform) {
        if (transform == null || transform.isIdentity()) {
            return List.of(leaf);
        }
        return List.of(
                new LayoutFragment(
                        placement.path(),
                        0,
                        leaf.localX(),
                        leaf.localY(),
                        leaf.width(),
                        leaf.height(),
                        new TransformBeginPayload(transform, placement.path())),
                new LayoutFragment(
                        placement.path(),
                        1,
                        leaf.localX(),
                        leaf.localY(),
                        leaf.width(),
                        leaf.height(),
                        leaf.payload()),
                new LayoutFragment(
                        placement.path(),
                        2,
                        0.0,
                        0.0,
                        0.0,
                        0.0,
                        new TransformEndPayload(placement.path())));
    }

    /**
     * Builds a non-visual anchor marker fragment spanning the node's resolved
     * top-left box, declaring {@code anchor} as an in-document navigation
     * destination. The marker draws nothing; the PDF backend records its
     * resolved page and position so internal links can resolve to it.
     *
     * @param anchor    non-blank anchor name
     * @param placement resolved fragment placement
     * @return one anchor marker fragment
     */
    public static LayoutFragment anchorMarkerFragment(String anchor, FragmentPlacement placement) {
        return new LayoutFragment(
                placement.path(),
                0,
                0.0,
                0.0,
                placement.width(),
                placement.height(),
                new AnchorMarkerPayload(anchor));
    }

    /**
     * Appends an {@link AnchorMarkerPayload} fragment to {@code base} when
     * {@code anchor} is non-null, otherwise returns {@code base} unchanged.
     *
     * @param base      already-emitted fragments
     * @param anchor    optional anchor name; {@code null} skips the marker
     * @param placement resolved fragment placement
     * @return {@code base}, optionally with an anchor marker appended
     */
    public static List<LayoutFragment> withAnchorMarker(List<LayoutFragment> base,
                                                        String anchor,
                                                        FragmentPlacement placement) {
        if (anchor == null) {
            return base;
        }
        List<LayoutFragment> out = new ArrayList<>(base.size() + 1);
        out.addAll(base);
        out.add(anchorMarkerFragment(anchor, placement));
        return List.copyOf(out);
    }

    /**
     * Builds a non-visual {@link BookmarkMarkerPayload} fragment at the placement's
     * top-left, declaring a PDF outline entry for a container.
     *
     * @param bookmark  the outline entry
     * @param placement resolved fragment placement
     * @return one bookmark marker fragment
     */
    public static LayoutFragment bookmarkMarkerFragment(DocumentBookmarkOptions bookmark,
                                                        FragmentPlacement placement) {
        return new LayoutFragment(
                placement.path(),
                0,
                0.0,
                0.0,
                placement.width(),
                placement.height(),
                new BookmarkMarkerPayload(bookmark));
    }

    /**
     * Appends a {@link BookmarkMarkerPayload} fragment to {@code base} when
     * {@code bookmark} is non-null, otherwise returns {@code base} unchanged.
     *
     * @param base      already-emitted fragments
     * @param bookmark  optional outline entry; {@code null} skips the marker
     * @param placement resolved fragment placement
     * @return {@code base}, optionally with a bookmark marker appended
     */
    public static List<LayoutFragment> withBookmarkMarker(List<LayoutFragment> base,
                                                          DocumentBookmarkOptions bookmark,
                                                          FragmentPlacement placement) {
        if (bookmark == null) {
            return base;
        }
        List<LayoutFragment> out = new ArrayList<>(base.size() + 1);
        out.addAll(base);
        out.add(bookmarkMarkerFragment(bookmark, placement));
        return List.copyOf(out);
    }

    /**
     * Emits an optional background/border decoration fragment.
     *
     * @param fillColor    optional fill color
     * @param stroke       optional uniform stroke
     * @param cornerRadius optional per-corner radius
     * @param sideBorders  optional per-side borders
     * @param placement    resolved placement
     * @return one shape fragment or an empty list when nothing should render
     */
    public static List<LayoutFragment> emitDecorationFragment(Color fillColor,
                                                              Stroke stroke,
                                                              DocumentCornerRadius cornerRadius,
                                                              SideBorders sideBorders,
                                                              FragmentPlacement placement) {
        return emitDecorationFragment(fillColor, stroke, cornerRadius == null ? 0.0 : cornerRadius.radius(),
                cornerRadius, sideBorders, placement);
    }

    /**
     * Emits an optional background/border decoration fragment.
     *
     * @param fillColor    optional fill color
     * @param stroke       optional uniform stroke
     * @param cornerRadius uniform corner radius
     * @param placement    resolved placement
     * @return one shape fragment or an empty list when nothing should render
     */
    public static List<LayoutFragment> emitDecorationFragment(Color fillColor,
                                                              Stroke stroke,
                                                              double cornerRadius,
                                                              FragmentPlacement placement) {
        return emitDecorationFragment(fillColor, stroke, cornerRadius, null, null, placement);
    }

    /**
     * Emits an optional background/border decoration fragment.
     *
     * @param fillColor    optional fill color
     * @param stroke       optional uniform stroke
     * @param cornerRadius uniform corner radius
     * @param sideBorders  optional per-side borders
     * @param placement    resolved placement
     * @return one shape fragment or an empty list when nothing should render
     */
    public static List<LayoutFragment> emitDecorationFragment(Color fillColor,
                                                              Stroke stroke,
                                                              double cornerRadius,
                                                              SideBorders sideBorders,
                                                              FragmentPlacement placement) {
        return emitDecorationFragment(fillColor, stroke, cornerRadius, null, sideBorders, placement);
    }

    /**
     * Converts public per-side borders to engine strokes.
     *
     * @param borders public border bundle
     * @return engine side borders, or {@code null} when no side is set
     */
    public static SideBorders toSideBorders(DocumentBorders borders) {
        if (borders == null || !borders.hasAny()) {
            return null;
        }
        return new SideBorders(
                toStroke(borders.top()),
                toStroke(borders.right()),
                toStroke(borders.bottom()),
                toStroke(borders.left()));
    }

    /**
     * Converts public barcode options to the engine barcode payload.
     *
     * @param options public barcode options
     * @return engine barcode data
     */
    public static BarcodeData toBarcodeData(DocumentBarcodeOptions options) {
        DocumentBarcodeType type = options.getType() == null ? DocumentBarcodeType.QR_CODE : options.getType();
        return BarcodeData.of(
                options.getContent(),
                switch (type) {
                    case CODE_128 -> com.demcha.compose.engine.components.content.barcode.BarcodeType.CODE_128;
                    case CODE_39 -> com.demcha.compose.engine.components.content.barcode.BarcodeType.CODE_39;
                    case EAN_13 -> com.demcha.compose.engine.components.content.barcode.BarcodeType.EAN_13;
                    case EAN_8 -> com.demcha.compose.engine.components.content.barcode.BarcodeType.EAN_8;
                    case UPC_A -> com.demcha.compose.engine.components.content.barcode.BarcodeType.UPC_A;
                    case PDF_417 -> com.demcha.compose.engine.components.content.barcode.BarcodeType.PDF_417;
                    case DATA_MATRIX -> com.demcha.compose.engine.components.content.barcode.BarcodeType.DATA_MATRIX;
                    case QR_CODE -> com.demcha.compose.engine.components.content.barcode.BarcodeType.QR_CODE;
                },
                options.getForeground() == null ? Color.BLACK : options.getForeground().color(),
                options.getBackground() == null ? Color.WHITE : options.getBackground().color(),
                options.getQuietZoneMargin());
    }

    /**
     * Resolves image display dimensions from requested size, scale, intrinsic
     * metadata, and available width.
     *
     * @param node           image node to measure
     * @param availableWidth parent available width
     * @return resolved image dimensions excluding padding
     */
    public static ImageDimensions resolveImageDimensions(ImageNode node, double availableWidth) {
        return resolveImageDimensions(node, availableWidth, toImageData(node.imageData()));
    }

    /**
     * As {@link #resolveImageDimensions(ImageNode, double)}, for a caller that already
     * holds the node's resolved data.
     *
     * <p>Resolving it is not free: {@code ImageSourceCache.fromBytes} copies the byte
     * array and hashes it whole, and a path-sourced image logs its arrival. A caller that
     * needs the data <em>and</em> the dimensions — the DOCX backend writes the bytes and
     * sizes the frame — paid all of that twice for one image, which on a large one is two
     * copies and two SHA-256 passes.</p>
     *
     * @param node           image node to measure
     * @param availableWidth parent available width
     * @param imageData      the node's already-resolved data; must be the node's own
     * @return resolved image dimensions excluding padding
     */
    public static ImageDimensions resolveImageDimensions(ImageNode node, double availableWidth,
                                                         ImageData imageData) {
        int intrinsicWidth = Math.max(1, imageData.getMetadata().width());
        int intrinsicHeight = Math.max(1, imageData.getMetadata().height());
        double ratio = intrinsicWidth / (double) intrinsicHeight;

        double requestedWidth = node.width() == null ? Double.NaN : node.width();
        double requestedHeight = node.height() == null ? Double.NaN : node.height();

        double width;
        double height;

        if (!Double.isNaN(requestedWidth) && !Double.isNaN(requestedHeight)) {
            width = requestedWidth;
            height = requestedHeight;
        } else if (!Double.isNaN(requestedWidth)) {
            width = requestedWidth;
            height = requestedWidth / ratio;
        } else if (!Double.isNaN(requestedHeight)) {
            height = requestedHeight;
            width = requestedHeight * ratio;
        } else if (node.scale() != null) {
            width = intrinsicWidth * node.scale();
            height = intrinsicHeight * node.scale();
        } else {
            width = intrinsicWidth;
            height = intrinsicHeight;
        }

        double maxWidth = Math.max(0.0, availableWidth - node.padding().horizontal());
        if (maxWidth > EPS && width > maxWidth) {
            double scale = maxWidth / width;
            width *= scale;
            height *= scale;
        }

        return new ImageDimensions(width, height);
    }

    /**
     * Measures a vertical composite node by preparing children inside the
     * padding-adjusted inner width, honouring the node's horizontal size
     * constraint.
     *
     * <p>A {@link DocumentFlowWidth#natural()} width leaves the measurement
     * exactly as it has always been: children are measured inside the width the
     * parent offers, and the box reports shrink-to-fit. A fixed width narrows the
     * measurement to {@link DocumentFlowWidth#resolve(double)} — clamped to the
     * parent's available width — and the box reports that width whether or not its
     * content fills it, so the decoration and the placed box are the width that was
     * asked for. The vertical axis is untouched either way: the height is the same
     * accumulated content height, measured through
     * {@link BoxConstraints#natural(double)} as before.</p>
     *
     * @param children    semantic child nodes
     * @param spacing     vertical spacing between children
     * @param padding     engine padding
     * @param ctx         prepare context
     * @param constraints parent constraints
     * @param flowWidth   the node's horizontal size constraint
     * @return measured outer size
     * @since 2.4.0
     */
    public static MeasureResult measureComposite(List<DocumentNode> children,
                                                 double spacing,
                                                 Padding padding,
                                                 PrepareContext ctx,
                                                 BoxConstraints constraints,
                                                 DocumentFlowWidth flowWidth) {
        // Resolving against the incoming width is idempotent, so this is correct
        // whether the caller already narrowed the constraints or not.
        double outerWidth = flowWidth.resolve(constraints.availableWidth());
        double innerWidth = Math.max(0.0, outerWidth - padding.horizontal());
        double totalHeight = padding.vertical();
        double maxWidth = 0.0;

        for (int index = 0; index < children.size(); index++) {
            DocumentNode child = children.get(index);
            PreparedNode<DocumentNode> childPrepared = ctx.prepare(
                    child,
                    BoxConstraints.natural(Math.max(0.0, innerWidth - child.margin().horizontal())));
            totalHeight += child.margin().vertical() + childPrepared.measureResult().height();
            maxWidth = Math.max(maxWidth, child.margin().horizontal() + childPrepared.measureResult().width());
            if (index < children.size() - 1) {
                totalHeight += spacing;
            }
        }

        return new MeasureResult(
                flowWidth.isFixed() ? outerWidth : Math.min(outerWidth, padding.horizontal() + maxWidth),
                totalHeight);
    }

    /**
     * Measures a horizontal row by preparing each child in its weighted slot.
     *
     * @param node        row node
     * @param padding     engine padding
     * @param ctx         prepare context
     * @param constraints parent constraints
     * @return measured outer row size
     */
    public static MeasureResult measureRow(RowNode node,
                                           Padding padding,
                                           PrepareContext ctx,
                                           BoxConstraints constraints) {
        double availableWidth = Math.max(0.0, constraints.availableWidth() - padding.horizontal());
        int n = node.children().size();
        double gap = node.gap();
        double totalGap = n > 1 ? gap * (n - 1) : 0.0;
        double slotsTotal = Math.max(0.0, availableWidth - totalGap);
        double[] slotWidths = new double[n];
        if (RowSlots.hasFlexLayout(node)) {
            slotWidths = RowSlots.distributeFlex(node.children(), gap, availableWidth, ctx);
        } else if (!node.columns().isEmpty()) {
            double[] intrinsic = RowSlots.intrinsicColumnWidths(node.children(), node.columns(), slotsTotal, ctx);
            slotWidths = RowSlots.distributeColumns(node.columns(), intrinsic, gap, availableWidth, node.name());
        } else if (node.weights().isEmpty()) {
            double share = n > 0 ? slotsTotal / n : 0.0;
            for (int i = 0; i < n; i++) {
                slotWidths[i] = share;
            }
        } else {
            RowSlots.validateWeightsMatchChildren(node.weights(), n);
            double total = 0.0;
            for (Double w : node.weights()) {
                total += w;
            }
            for (int i = 0; i < n; i++) {
                slotWidths[i] = total > 0.0 ? slotsTotal * (node.weights().get(i) / total) : slotsTotal / n;
            }
        }

        double maxChildHeight = 0.0;
        for (int i = 0; i < n; i++) {
            DocumentNode child = node.children().get(i);
            double childInner = Math.max(0.0, slotWidths[i] - child.margin().horizontal());
            PreparedNode<DocumentNode> childPrepared = ctx.prepare(child, BoxConstraints.natural(childInner));
            double childOuter = childPrepared.measureResult().height() + child.margin().vertical();
            if (childOuter > maxChildHeight) {
                maxChildHeight = childOuter;
            }
        }

        return new MeasureResult(constraints.availableWidth(), padding.vertical() + maxChildHeight);
    }

    /**
     * Measures a stack by preparing each layer inside the padding-adjusted
     * available width and taking the largest child outer box.
     *
     * @param node        layer stack node
     * @param padding     engine padding
     * @param ctx         prepare context
     * @param constraints parent constraints
     * @return measured outer stack size
     */
    public static MeasureResult measureStack(LayerStackNode node,
                                             Padding padding,
                                             PrepareContext ctx,
                                             BoxConstraints constraints) {
        double availableWidth = Math.max(0.0, constraints.availableWidth() - padding.horizontal());
        double maxOuterWidth = 0.0;
        double maxOuterHeight = 0.0;
        for (LayerStackNode.Layer layer : node.layers()) {
            DocumentNode child = layer.node();
            double childInner = Math.max(0.0, availableWidth - child.margin().horizontal());
            PreparedNode<DocumentNode> childPrepared = ctx.prepare(child, BoxConstraints.natural(childInner));
            double outerWidth = childPrepared.measureResult().width() + child.margin().horizontal();
            double outerHeight = childPrepared.measureResult().height() + child.margin().vertical();
            if (outerWidth > maxOuterWidth) {
                maxOuterWidth = outerWidth;
            }
            if (outerHeight > maxOuterHeight) {
                maxOuterHeight = outerHeight;
            }
        }
        double width = Math.min(constraints.availableWidth(), padding.horizontal() + maxOuterWidth);
        return new MeasureResult(width, padding.vertical() + maxOuterHeight);
    }

    /**
     * Prepares a table node through the package-local table layout support.
     *
     * @param node        table node
     * @param ctx         prepare context
     * @param constraints parent constraints
     * @return prepared table node
     */
    public static PreparedNode<TableNode> prepareTable(TableNode node,
                                                       PrepareContext ctx,
                                                       BoxConstraints constraints) {
        TableLayoutSupport.ResolvedTableLayoutWithContents resolved = TableLayoutSupport.resolveTableLayout(
                node, ctx, ctx.textMeasurement(), constraints.availableWidth());
        TableLayoutSupport.ResolvedTableLayout layout = resolved.layout();
        MeasureResult measure = new MeasureResult(
                layout.finalWidth() + node.padding().horizontal(),
                layout.totalHeight() + node.padding().vertical());
        PageGeometry pageGeometry = ctx.pageGeometry();
        return PreparedNode.leaf(node, measure,
                new TableLayoutSupport.PreparedTableLayout(
                        layout,
                        node.bookmarkOptions() != null,
                        node.anchor() != null,
                        resolved.preparedContents(),
                        pageGeometry == null || pageGeometry.hasUniformMargin()));
    }

    /**
     * Splits a prepared table while preserving repeated-header semantics.
     *
     * <p>Where every page has the same margin, the cut falls after the last row that
     * fits, unless a {@code rowSpan} cell crosses that boundary: then it moves up to
     * the last boundary no span crosses, so a spanning cell is not drawn past the page
     * bottom and the rows it covers do not open the next page without it. When that
     * leaves nothing but the repeated header rows the split gives no head and the table
     * moves to the next page. A group of rows held together by spans that would not fit
     * an empty page either, below any repeated header rows, keeps the row-boundary cut:
     * moving it gains nothing, and a split that gives no head on an empty page cannot be
     * placed at all.</p>
     *
     * <p>Where page margins differ, the cut falls after the last row that fits: a group
     * that moves can land on a page that cannot hold it, or send a later row to one that
     * cannot hold that row. A head still has to hold more than the repeated header rows.</p>
     *
     * <p>Wherever a cut crosses a spanning cell, the cell runs past the bottom of the
     * head, and can run past the bottom margin. The rest of the rows it covers open the
     * next page without it, below any repeated header rows.</p>
     *
     * <p>Where the repeated header rows and the body row after them do not fit an empty
     * page of this size together, the table splits there as it would without repeated
     * header rows. The table's own header rows end a page by themselves, and a page that
     * opens with such a row carries no copy of them: it holds that row and the rows that
     * fit after it, and the copy comes back from the next page on. A {@code rowSpan} group
     * that crosses the cut on such a page moves only where it fits below the copy on the
     * next page. On a page that already holds something, the header rows end it only
     * where every page has the same margin; where margins differ, the table moves to the
     * next page first, as a page with more room could hold the header and the row
     * together. A header, a copy of it, or a body row, that does not fit an empty page by
     * itself still gives no head there.</p>
     *
     * @param prepared prepared table node
     * @param request  split request
     * @return split result
     */
    public static PreparedSplitResult<TableNode> splitTable(PreparedNode<TableNode> prepared, SplitRequest request) {
        TableNode node = prepared.node();
        TableLayoutSupport.PreparedTableLayout preparedTable = prepared
                .requirePreparedLayout(TableLayoutSupport.PreparedTableLayout.class);
        TableLayoutSupport.ResolvedTableLayout layout = preparedTable.resolvedLayout();
        double innerAvailableHeight = Math.max(0.0, request.remainingHeight() - node.padding().vertical());

        int totalRows = node.rows().size();
        int headerCount = node.repeatedHeaderRowCount();
        if (headerCount > totalRows) {
            headerCount = totalRows;
        }

        int rowCount = 0;
        double consumed = 0.0;
        for (double rowHeight : layout.rowHeights()) {
            if (consumed + rowHeight > innerAvailableHeight + EPS) {
                break;
            }
            consumed += rowHeight;
            rowCount++;
        }

        if (rowCount <= 0) {
            return new PreparedSplitResult<>(null, prepared);
        }
        if (rowCount >= totalRows) {
            return PreparedSplitResult.whole(prepared);
        }

        if (headerCount > 0 && rowCount <= headerCount
            && !headerFitsWithNextRow(layout.rowHeights(), headerCount,
                Math.max(0.0, request.pageInnerHeight() - node.padding().vertical()))) {
            if (rowCount < headerCount) {
                // The header rows do not all fit the space left: the piece moves on, or,
                // on an empty page, is refused, as before.
                return new PreparedSplitResult<>(null, prepared);
            }
            return preparedTable.headerRowsRepeated()
                   ? splitWithoutHeaderCopy(prepared, request, headerCount, innerAvailableHeight)
                   : splitAfterOwnHeader(prepared, request, headerCount);
        }

        rowCount = cutOutsideSpanGroups(node, preparedTable, headerCount, rowCount, request);
        if (rowCount <= 0 || (headerCount > 0 && rowCount <= headerCount)) {
            return new PreparedSplitResult<>(null, prepared);
        }

        return new PreparedSplitResult<>(
                slice(prepared, 0, rowCount, true, false, 0),
                slice(prepared, rowCount, totalRows, false, true, headerCount));
    }

    /**
     * Whether a table's repeated header rows and the body row after them fit together
     * in {@code capacity}. A table with no body row after its header rows answers
     * {@code true}: there is no such pair.
     */
    private static boolean headerFitsWithNextRow(List<Double> rowHeights, int headerCount, double capacity) {
        if (headerCount >= rowHeights.size()) {
            return true;
        }
        return sumRowHeights(rowHeights, 0, headerCount + 1) <= capacity + EPS;
    }

    /**
     * Splits a table whose own header rows and first body row do not fit an empty page
     * of this size together, where the header rows fit the space left: they end this page
     * by themselves, as they would without repeating, and the rest of the table follows
     * below a copy of them ({@link #splitWithoutHeaderCopy} leaves the copy out on a page
     * of the same size). Gives no head on a page that already holds something where page
     * margins differ, so the table first moves to a page that may hold the pair.
     */
    private static PreparedSplitResult<TableNode> splitAfterOwnHeader(PreparedNode<TableNode> prepared,
                                                                    SplitRequest request,
                                                                    int headerCount) {
        boolean emptyPage = request.remainingHeight() >= request.pageInnerHeight() - EPS;
        if (!emptyPage && !everyPageHasSameMargin(request)) {
            return new PreparedSplitResult<>(null, prepared);
        }
        int totalRows = prepared.node().rows().size();
        return new PreparedSplitResult<>(
                slice(prepared, 0, headerCount, true, false, 0),
                slice(prepared, headerCount, totalRows, false, true, headerCount));
    }

    /**
     * Splits a piece that opens with a copy of the header rows, where the copy and the
     * piece's first body row do not fit an empty page of this size together: this page
     * leaves the copy out and takes the body rows that fit from the top. A {@code rowSpan}
     * group that crosses the cut moves to the next page as in any other piece, where it
     * fits there below the copy; the rest follows below a copy of the header again. Gives
     * no head where the first body row does not fit by itself.
     *
     * <p>Such a piece is only ever split at the top of a fresh page: the compiler opens
     * a new page before every piece that continues a table.</p>
     */
    private static PreparedSplitResult<TableNode> splitWithoutHeaderCopy(PreparedNode<TableNode> prepared,
                                                                       SplitRequest request,
                                                                       int headerCount,
                                                                       double innerAvailableHeight) {
        TableNode node = prepared.node();
        TableLayoutSupport.PreparedTableLayout preparedTable = prepared
                .requirePreparedLayout(TableLayoutSupport.PreparedTableLayout.class);
        List<Double> rowHeights = preparedTable.resolvedLayout().rowHeights();
        int totalRows = node.rows().size();
        int cut = headerCount;
        double consumed = 0.0;
        while (cut < totalRows && consumed + rowHeights.get(cut) <= innerAvailableHeight + EPS) {
            consumed += rowHeights.get(cut);
            cut++;
        }
        if (cut == headerCount) {
            return new PreparedSplitResult<>(null, prepared);
        }
        if (cut >= totalRows) {
            return new PreparedSplitResult<>(slice(prepared, headerCount, totalRows, false, true, 0), null);
        }
        // A rowSpan group that opens this page and crosses the cut keeps the row cut:
        // moving it would leave the page empty.
        int spanCut = cutOutsideSpanGroups(node, preparedTable, headerCount, cut, request);
        if (spanCut > headerCount) {
            cut = spanCut;
        }
        return new PreparedSplitResult<>(
                slice(prepared, headerCount, cut, false, false, 0),
                slice(prepared, cut, totalRows, false, true, headerCount));
    }

    private static boolean everyPageHasSameMargin(SplitRequest request) {
        PageGeometry pageGeometry = request.context() == null ? null : request.context().pageGeometry();
        return pageGeometry == null || pageGeometry.hasUniformMargin();
    }

    private static PreparedNode<TableNode> slice(PreparedNode<TableNode> prepared,
                                                 int fromInclusive,
                                                 int toExclusive,
                                                 boolean keepTopInsets,
                                                 boolean keepBottomInsets,
                                                 int prependHeaderRowCount) {
        TableLayoutSupport.PreparedTableLayout preparedTable = prepared
                .requirePreparedLayout(TableLayoutSupport.PreparedTableLayout.class);
        return TableLayoutSupport.sliceTablePreparedNode(
                prepared.node(), preparedTable.resolvedLayout(), preparedTable.preparedContents(),
                fromInclusive, toExclusive, keepTopInsets, keepBottomInsets, prependHeaderRowCount,
                preparedTable.movesSpanGroups(), preparedTable.headerRowsRepeated());
    }

    /**
     * A copy of a prepared table whose split moves {@code rowSpan} groups, or cuts
     * after the last row that fits, as {@code movesSpanGroups} says. Nothing else
     * changes: the copy keeps the node, its measurement and its resolved rows.
     *
     * <p>The compiler uses it to cut a table's first group under a {@code keepWithNext}
     * heading that stands at the top of its page, and to give the rest of the table its
     * moves back. A prepared node that does not carry a table's prepared layout gives
     * {@code null}, and so is never split this way.</p>
     *
     * @param prepared        any prepared node
     * @param movesSpanGroups whether the copy's split moves span groups
     * @param <E>             node type
     * @return the copy, the same node when it already answers so, or {@code null}
     */
    static <E extends DocumentNode> PreparedNode<E> withSpanGroupMoves(PreparedNode<E> prepared,
                                                                       boolean movesSpanGroups) {
        if (!(prepared.preparedLayout() instanceof TableLayoutSupport.PreparedTableLayout preparedTable)) {
            return null;
        }
        if (preparedTable.movesSpanGroups() == movesSpanGroups) {
            return prepared;
        }
        return new PreparedNode<>(
                prepared.node(),
                prepared.measureResult(),
                new TableLayoutSupport.PreparedTableLayout(
                        preparedTable.resolvedLayout(),
                        preparedTable.emitBookmark(),
                        preparedTable.emitAnchor(),
                        preparedTable.preparedContents(),
                        movesSpanGroups,
                        preparedTable.headerRowsRepeated()),
                prepared.compositeLayout());
    }

    /**
     * Splits a table piece after its first body row, where that row does not fit the
     * height the request leaves under the table's padding: the split this row opens
     * gives no head there ({@link #splitTable}), and on an empty page the table could
     * not be placed at all. The head is that row alone, without the copy of the header
     * rows a continuing piece opens with (a page that opens with a row that does not
     * fit below the copy carries none); the tail is the rest of the table below a copy
     * of the header rows, or {@code null} when the row is the piece's last, and the head
     * then keeps the table's bottom insets. The row is cut at its boundary, whatever
     * {@code rowSpan} cell crosses it.
     *
     * <p>Gives {@code null} for anything that does not carry a table's prepared layout,
     * for a piece that opens with the table's own repeated header rows (the split ends
     * a page after them, or a header taller than the page is refused), and for a piece
     * whose first body row fits: the split gave no head for another reason.</p>
     *
     * @param piece   any prepared node, split on an empty page
     * @param request the split request on that page
     * @param <E>     node type
     * @return the split after the first body row, or {@code null}
     */
    static <E extends DocumentNode> PreparedSplitResult<E> splitAfterTallFirstRow(PreparedNode<E> piece,
                                                                                SplitRequest request) {
        if (!(piece.preparedLayout() instanceof TableLayoutSupport.PreparedTableLayout preparedTable)
            || !(piece.node() instanceof TableNode node)) {
            return null;
        }
        List<Double> rowHeights = preparedTable.resolvedLayout().rowHeights();
        int totalRows = rowHeights.size();
        int headerCount = Math.min(node.repeatedHeaderRowCount(), totalRows);
        boolean opensWithCopy = headerCount > 0 && preparedTable.headerRowsRepeated();
        if (headerCount > 0 && !opensWithCopy) {
            return null;
        }
        int row = opensWithCopy ? headerCount : 0;
        double innerAvailableHeight = Math.max(0.0, request.remainingHeight() - node.padding().vertical());
        if (row >= totalRows || rowHeights.get(row) <= innerAvailableHeight + EPS) {
            return null;
        }
        @SuppressWarnings("unchecked")
        PreparedNode<TableNode> table = (PreparedNode<TableNode>) (PreparedNode<?>) piece;
        boolean lastRow = row + 1 >= totalRows;
        PreparedNode<TableNode> head = slice(table, row, row + 1, !opensWithCopy, lastRow, 0);
        PreparedNode<TableNode> tail = lastRow ? null : slice(table, row + 1, totalRows, false, true, headerCount);
        @SuppressWarnings("unchecked")
        PreparedSplitResult<E> split = (PreparedSplitResult<E>) (PreparedSplitResult<?>) new PreparedSplitResult<>(head, tail);
        return split;
    }

    /**
     * The rows of a table piece that are not a copy of the header rows: every row of a
     * table as authored, and the rows a continuing piece carries below its copy. A table
     * piece is always the authored table's last rows, below any copy, so the difference
     * between the table's count and a piece's is the index of the piece's first row in
     * the table. A prepared node that does not carry a table's prepared layout gives 0.
     *
     * @param piece any prepared node
     * @return the piece's own rows
     */
    static int tableOwnRowCount(PreparedNode<?> piece) {
        if (!(piece.preparedLayout() instanceof TableLayoutSupport.PreparedTableLayout preparedTable)
            || !(piece.node() instanceof TableNode node)) {
            return 0;
        }
        int totalRows = preparedTable.resolvedLayout().rowHeights().size();
        int copied = preparedTable.headerRowsRepeated() ? Math.min(node.repeatedHeaderRowCount(), totalRows) : 0;
        return totalRows - copied;
    }

    /**
     * Moves a table cut that a {@code rowSpan} cell crosses up to the last boundary
     * no span crosses, when the group of rows the spans hold together fits an empty
     * page as the piece that would start it. Returns {@code cut} unchanged when page
     * margins differ, when nothing crosses it, or when the group would not fit there
     * either.
     *
     * @param node          the table piece being split
     * @param preparedTable the piece's prepared layout
     * @param headerCount   repeated header rows at the top of the piece
     * @param cut           the boundary after the last row that fits
     * @param request       split request, whose page height is an empty page's
     * @return the boundary to cut at
     */
    private static int cutOutsideSpanGroups(TableNode node,
                                            TableLayoutSupport.PreparedTableLayout preparedTable,
                                            int headerCount,
                                            int cut,
                                            SplitRequest request) {
        if (!preparedTable.movesSpanGroups()) {
            return cut;
        }
        List<Double> rowHeights = preparedTable.resolvedLayout().rowHeights();
        int groupStart = TableLayoutSupport.lastUncrossedRowBoundary(node, cut);
        if (groupStart == cut) {
            return cut;
        }
        int groupEnd = TableLayoutSupport.firstUncrossedRowBoundary(node, cut);
        double needed;
        double capacity;
        if (groupStart > headerCount) {
            // The next page opens with the tail: the repeated header rows, then the
            // group. A tail keeps no top margin or padding (sliceTablePreparedNode).
            needed = sumRowHeights(rowHeights, 0, headerCount) + sumRowHeights(rowHeights, groupStart, groupEnd);
            capacity = request.pageInnerHeight() + node.margin().top() - node.padding().bottom();
        } else {
            // No head: this piece moves to the next page as it is.
            needed = sumRowHeights(rowHeights, 0, groupEnd);
            capacity = request.pageInnerHeight() - node.padding().vertical();
        }
        return needed <= capacity + EPS ? groupStart : cut;
    }

    private static double sumRowHeights(List<Double> rowHeights, int fromInclusive, int toExclusive) {
        double sum = 0.0;
        for (int i = fromInclusive; i < toExclusive; i++) {
            sum += rowHeights.get(i);
        }
        return sum;
    }

    /**
     * First-slice content height of a prepared table: the repeated header rows and the
     * first body row, which a head of {@link #splitTable} must carry at least
     * ({@code rowCount > headerCount}), extended to the end of the first body row's
     * {@code rowSpan} group where every page has the same margin.
     *
     * <p>Where every page has the same margin, the split does not cut a group of rows
     * that {@code rowSpan} cells hold together and that fits an empty page, so for such
     * a group this is the smallest head. Where page margins differ, the split cuts after
     * the last row that fits, so the first slice is the header rows plus the first body
     * row whatever spans it. With no repeated header ({@code repeatedHeaderRowCount == 0})
     * and no span this is just the first row.</p>
     *
     * <p>Where every page has the same margin, a first group taller than every page still
     * reports its whole height, although the split cuts it, so a box
     * that opens with the table sees a unit no page can hold and does not move. That
     * matches the split when the repeated header rows and the group's first row fit the
     * space left (it keeps the row-boundary cut there); when they do not, the table
     * moves on by itself, and the box stays behind. The {@code keepWithNext} lookahead
     * reads {@link #tableSmallestHeadHeight} for such a group as well. Backs
     * {@link com.demcha.compose.document.layout.definitions.TableDefinition#firstSliceHeight}.</p>
     *
     * @param prepared prepared table node
     * @return the summed height of the repeated header rows and the first body
     * group (where page margins differ, the first body row), or the whole content
     * height for a table with no rows
     */
    public static double tableFirstSliceHeight(PreparedNode<TableNode> prepared) {
        TableNode node = prepared.node();
        TableLayoutSupport.PreparedTableLayout preparedTable = prepared
                .requirePreparedLayout(TableLayoutSupport.PreparedTableLayout.class);
        List<Double> rowHeights = preparedTable.resolvedLayout().rowHeights();
        if (rowHeights.isEmpty()) {
            return prepared.measureResult().height();
        }
        int headerCount = Math.min(node.repeatedHeaderRowCount(), rowHeights.size());
        int firstRowEnd = Math.min(headerCount + 1, rowHeights.size());
        int sliceRows = preparedTable.movesSpanGroups()
                        ? TableLayoutSupport.firstUncrossedRowBoundary(node, firstRowEnd)
                        : firstRowEnd;
        return sumRowHeights(rowHeights, 0, sliceRows);
    }

    /**
     * The smallest head a prepared table that opens with a {@code rowSpan} group
     * could give if that group were cut: its repeated header rows plus its first body
     * row. The {@code keepWithNext} lookahead reads it when a heading and the table's
     * whole first group do not fit one page together.
     *
     * <p>Answers only for a table whose split moves span groups (every page has the
     * same margin) and whose first body row is held together with the rows below it.
     * Anything else, including any node that does not carry a table's prepared layout,
     * gives {@code NaN}: the first slice is then already the smallest head. Reads the
     * prepared layout only and calls no node definition.</p>
     *
     * @param prepared any prepared node
     * @return the header rows plus the first body row, or {@code NaN}
     */
    static double tableSmallestHeadHeight(PreparedNode<?> prepared) {
        if (!(prepared.preparedLayout() instanceof TableLayoutSupport.PreparedTableLayout preparedTable)
            || !preparedTable.movesSpanGroups()
            || !(prepared.node() instanceof TableNode node)) {
            return Double.NaN;
        }
        List<Double> rowHeights = preparedTable.resolvedLayout().rowHeights();
        int headerCount = Math.min(node.repeatedHeaderRowCount(), rowHeights.size());
        if (headerCount >= rowHeights.size()) {
            return Double.NaN;
        }
        int firstRowEnd = headerCount + 1;
        if (TableLayoutSupport.firstUncrossedRowBoundary(node, firstRowEnd) == firstRowEnd) {
            return Double.NaN;
        }
        return sumRowHeights(rowHeights, 0, firstRowEnd);
    }

    /**
     * Emits row fragments for a prepared table.
     *
     * @param prepared  prepared table node
     * @param ctx       fragment-emission context
     * @param placement resolved fragment placement
     * @return renderer-facing table row fragments
     */
    public static List<LayoutFragment> emitTableFragments(PreparedNode<TableNode> prepared,
                                                          FragmentContext ctx,
                                                          FragmentPlacement placement) {
        TableNode node = prepared.node();
        TableLayoutSupport.PreparedTableLayout preparedLayout = prepared
                .requirePreparedLayout(TableLayoutSupport.PreparedTableLayout.class);
        TableLayoutSupport.ResolvedTableLayout layout = preparedLayout.resolvedLayout();

        List<LayoutFragment> fragments = new ArrayList<>(layout.rows().size());
        double innerHeight = layout.totalHeight();
        double rowTopOffset = 0.0;

        for (int rowIndex = 0; rowIndex < layout.rows().size(); rowIndex++) {
            double rowHeight = layout.rowHeights().get(rowIndex);
            double localY = node.padding().bottom() + (innerHeight - rowTopOffset - rowHeight);
            fragments.add(new LayoutFragment(
                    placement.path(),
                    rowIndex,
                    node.padding().left(),
                    localY,
                    layout.finalWidth(),
                    rowHeight,
                    new TableRowFragmentPayload(
                            layout.rows().get(rowIndex),
                            rowIndex == 0,
                            node.linkTarget(),
                            rowIndex == 0 && preparedLayout.emitBookmark()
                                    ? node.bookmarkOptions()
                                    : null)));
            // Composed cells: dispatch each prepared child's fragments
            // at the cell's absolute table-local position. The child's
            // FragmentPlacement is constructed from the cell's box, its
            // position relative to the placement path, and the child's own
            // size (emitComposedCellFragments).
            List<TableResolvedCell> rowCells = layout.rows().get(rowIndex);
            for (TableResolvedCell cell : rowCells) {
                int columnIndex = locateCellColumn(layout, cell);
                TableLayoutSupport.CellKey key = new TableLayoutSupport.CellKey(rowIndex, columnIndex);
                PreparedNode<?> child = preparedLayout.preparedContents().get(key);
                if (child == null) {
                    continue;
                }
                fragments.addAll(emitComposedCellFragments(
                        child, ctx, placement,
                        node.padding().left() + cell.x(),
                        localY + cell.yOffset(),
                        cell.width(),
                        cell.height(),
                        cell.style()));
            }
            rowTopOffset += rowHeight;
        }

        if (preparedLayout.emitAnchor() && node.anchor() != null) {
            fragments.add(anchorMarkerFragment(node.anchor(), placement));
        }
        return List.copyOf(fragments);
    }

    /**
     * Computes the column index of a resolved cell by summing the
     * column widths to the left of {@code cell.x()}. Used to recover
     * the cell's logical column from its placed-fragment data so the
     * preparedContents map (keyed by {@code (row, column)}) can be
     * looked up.
     */
    private static int locateCellColumn(TableLayoutSupport.ResolvedTableLayout layout,
                                        TableResolvedCell cell) {
        double cumulative = 0.0;
        List<Double> widths = layout.columnWidths();
        for (int col = 0; col < widths.size(); col++) {
            if (Math.abs(cumulative - cell.x()) < 1e-6) {
                return col;
            }
            cumulative += widths.get(col);
        }
        // Fallback when arithmetic drift accumulates: pick the column
        // whose left edge is closest to the cell's x.
        double bestDelta = Double.POSITIVE_INFINITY;
        int bestCol = 0;
        cumulative = 0.0;
        for (int col = 0; col < widths.size(); col++) {
            double delta = Math.abs(cumulative - cell.x());
            if (delta < bestDelta) {
                bestDelta = delta;
                bestCol = col;
            }
            cumulative += widths.get(col);
        }
        return bestCol;
    }

    /**
     * Emits fragments for a composed cell's prepared child by
     * dispatching to the child's {@code NodeDefinition.emitFragments}
     * via {@link FragmentContext#emitChildFragments}. Positions the
     * child inside the cell's content area, at the cell's vertical
     * anchor.
     *
     * <p>The anchor is applied here for the same reason
     * {@code PdfTableRowFragmentRenderHandler.resolveTextLines} applies
     * it to text, and by the same rule: a cell is a box, its content is
     * shorter than that box whenever a taller sibling sets the row
     * height, and something has to say where in the box it sits.</p>
     *
     * <p>This method used to answer "the bottom", unconditionally — it
     * accepted {@code cellHeight} and never read it. On an ordinary row
     * that is invisible, because the row is usually as tall as its
     * tallest cell, so bottom and top coincide. On a cell spanning rows
     * it is not: {@code cellHeight} is the whole span, so a badge given
     * {@code rowSpan(2)} sat at the foot of both rows, and asking for
     * {@code TOP_LEFT} changed nothing because no branch read the anchor
     * at all. Composed content and text in one table disagreed for the
     * same reason — text centred, a node bottomed.</p>
     */
    private static List<LayoutFragment> emitComposedCellFragments(
            PreparedNode<?> child,
            FragmentContext ctx,
            FragmentPlacement parentPlacement,
            double cellLocalX,
            double cellLocalY,
            double cellWidth,
            double cellHeight,
            com.demcha.compose.engine.components.content.table.TableCellLayoutStyle style) {
        com.demcha.compose.engine.components.style.Padding padding =
                style.padding() == null
                        ? com.demcha.compose.engine.components.style.Padding.zero()
                        : style.padding();
        // The cell's inner box is the content's margin box — the same contract a
        // row slot uses — so the placement handed on below is the content box
        // inside it. TableLayoutSupport measures against exactly these two
        // quantities, which is what keeps the reserved row and the drawn content
        // the same size.
        DocumentInsets contentMargin = child.node().margin();
        // A composite child is given the cell's inner box to lay itself out in, as a row slot gives
        // one its slot, and so is text, which aligns in the width it is given: a page number
        // measures as wide as its digits, and set right it stands at the cell's right edge. A
        // leaf of a size of its own is laid out at the width it measured, as the flow and a row
        // slot place one. Given the cell's width, a picture fitted to 100pt in a 120pt column was
        // drawn in a box 112pt wide, and a 20pt circle as an ellipse 112pt wide.
        double innerWidth = Math.max(0.0,
                cellWidth - padding.horizontal() - contentMargin.horizontal());
        double childWidth = child.isComposite() || alignsInTheWidthItIsGiven(child.node())
                ? innerWidth
                : Math.min(innerWidth, Math.max(0.0, child.measureResult().width()));
        double childHeight = Math.max(0.0, child.measureResult().height());
        // Where in the cell's box the child sits. Follows resolveTextLines on
        // the vertical axis: same default (centre, from
        // TableCellLayoutStyle.DEFAULT), same mapping of BOTTOM and DEFAULT
        // onto the bottom edge, so text and composed content that fit their
        // cell land on the same line.
        //
        // Two deliberate differences. The horizontal half of the anchor is not
        // read: a composite child and text lay themselves out in the cell's
        // inner box, and a leaf of a size of its own starts at the cell's
        // content edge, as a row slot starts one, where a text line has its
        // own measured width. And slack is clamped at zero rather than allowed
        // to go negative — an over-tall child keeps starting at the bottom and
        // overflowing upward instead of being pushed below its own cell. No
        // input reachable today produces that: a row is sized from the content
        // it holds, so this is a guard, not a behaviour anyone can observe.
        double innerHeight = Math.max(0.0, cellHeight - padding.vertical());
        double slack = Math.max(0.0, innerHeight - childHeight - contentMargin.vertical());
        Anchor anchor = style.textAnchor() == null
                ? Anchor.centerLeft()
                : style.textAnchor();
        double contentBottom = padding.bottom() + contentMargin.bottom() + switch (anchor.v()) {
            case TOP -> slack;
            case MIDDLE -> slack / 2.0;
            case BOTTOM, DEFAULT -> 0.0;
        };
        // The cell paints its content area at (cellLocalX + padding.left,
        // cellLocalY + contentBottom). Build a placement at that
        // absolute location so the child node's emitFragments lays
        // its content out as if it were a top-level placement of the
        // cell's content area.
        double childAbsoluteX = parentPlacement.x() + cellLocalX + padding.left() + contentMargin.left();
        double childAbsoluteY = parentPlacement.y() + cellLocalY + contentBottom;
        String childPath = parentPlacement.path() + ".cell" + cellLocalX + "x" + cellLocalY;
        FragmentPlacement childPlacement = new FragmentPlacement(
                childPath,
                parentPlacement.path(),
                0,
                parentPlacement.depth() + 1,
                parentPlacement.pageIndex(),
                childAbsoluteX,
                childAbsoluteY,
                childWidth,
                childHeight,
                parentPlacement.startPage(),
                parentPlacement.endPage(),
                com.demcha.compose.engine.components.style.Margin.zero(),
                com.demcha.compose.engine.components.style.Padding.zero());
        // The child emits fragments with localX/localY relative to its
        // own placement. Translate those into the parent table fragment's
        // local coordinate system (relative to parentPlacement) so the
        // LayoutCompiler converts them to the correct absolute position
        // when placing the table's emitted fragments.
        List<LayoutFragment> childFragments = ctx.emitChildFragments(child, childPlacement);
        if (childFragments.isEmpty()) {
            return List.of();
        }
        double offsetX = cellLocalX + padding.left() + contentMargin.left();
        // Same anchor as the placement above. These two have to agree: the
        // placement decides where the child measures itself against, this
        // decides where its fragments land, and a difference between them
        // would paint the child somewhere its own layout never saw.
        double offsetY = cellLocalY + contentBottom;
        List<LayoutFragment> translated = new ArrayList<>(childFragments.size());
        for (LayoutFragment cf : childFragments) {
            translated.add(new LayoutFragment(
                    childPath,
                    cf.fragmentIndex(),
                    cf.localX() + offsetX,
                    cf.localY() + offsetY,
                    cf.width(),
                    cf.height(),
                    cf.payload()));
        }
        return translated;
    }

    /**
     * Whether a leaf sets its text in the width it is given rather than drawing at a size of its
     * own: a paragraph, a list, a page number and a page reference, each by its alignment.
     */
    private static boolean alignsInTheWidthItIsGiven(DocumentNode node) {
        return node instanceof ParagraphNode || node instanceof ListNode
               || node instanceof PageReferenceNode || node instanceof PageFieldNode;
    }

    private static List<LayoutFragment> emitDecorationFragment(Color fillColor,
                                                               Stroke stroke,
                                                               double cornerRadius,
                                                               DocumentCornerRadius perCornerRadius,
                                                               SideBorders sideBorders,
                                                               FragmentPlacement placement) {
        boolean hasFill = fillColor != null;
        boolean hasStroke = stroke != null
                            && stroke.strokeColor() != null
                            && stroke.strokeColor().color() != null
                            && stroke.width() > 0;
        boolean hasSideBorders = sideBorders != null && sideBorders.hasAny();
        if ((!hasFill && !hasStroke && !hasSideBorders) || placement.width() <= EPS || placement.height() <= EPS) {
            return List.of();
        }

        ShapeFragmentPayload payload = perCornerRadius != null
                ? new ShapeFragmentPayload(fillColor, stroke, perCornerRadius, null, null, sideBorders)
                : new ShapeFragmentPayload(fillColor, stroke, cornerRadius, null, null, sideBorders);
        return List.of(new LayoutFragment(
                placement.path(),
                0,
                0.0,
                0.0,
                placement.width(),
                placement.height(),
                payload));
    }

    /**
     * Resolved image dimensions excluding node padding.
     *
     * @param width  resolved width
     * @param height resolved height
     */
    public record ImageDimensions(double width, double height) {
    }
}
