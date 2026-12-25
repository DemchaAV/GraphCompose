package com.demcha.compose.document.backend.fixed.pdf.handlers;

import com.demcha.compose.document.backend.fixed.pdf.PdfFragmentRenderHandler;
import com.demcha.compose.document.backend.fixed.pdf.PdfRenderEnvironment;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.payloads.TableRowFragmentPayload;
import com.demcha.compose.engine.components.content.shape.Side;
import com.demcha.compose.engine.components.content.table.TableResolvedCell;
import com.demcha.compose.engine.components.content.text.TextStyle;
import com.demcha.compose.engine.components.layout.Anchor;
import com.demcha.compose.engine.components.layout.HAnchor;
import com.demcha.compose.engine.components.style.Padding;
import com.demcha.compose.engine.render.pdf.PdfFont;
import com.demcha.compose.engine.text.TextControlSanitizer;
import com.demcha.compose.engine.text.bidi.ArabicShaper;
import com.demcha.compose.engine.text.bidi.BidiParagraphResolver;
import com.demcha.compose.engine.text.bidi.BidiVisualOrder;
import com.demcha.compose.font.FontFallbackResolver;
import com.demcha.compose.font.FontLibrary;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDFont;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Renders atomic table-row fragments emitted by the semantic table node.
 */
public final class PdfTableRowFragmentRenderHandler
        implements PdfFragmentRenderHandler<TableRowFragmentPayload> {
    private static final double EPS = 1e-6;


    /**
     * Creates the table-row fragment renderer.
     */
    public PdfTableRowFragmentRenderHandler() {
    }

    @Override
    public Class<TableRowFragmentPayload> payloadType() {
        return TableRowFragmentPayload.class;
    }

    @Override
    public void render(PlacedFragment fragment,
                       TableRowFragmentPayload payload,
                       PdfRenderEnvironment environment) throws IOException {
        renderFills(fragment, payload, environment);
        renderBordersAndText(fragment, payload, environment);
    }

    /**
     * Paints table cell backgrounds for one row fragment.
     *
     * <p>The canonical PDF backend batches this method for all contiguous row
     * fragments of a table before rendering borders. Painting fills under the
     * eventual stroke avoids sub-pixel page-background seams around row-span
     * joins.</p>
     *
     * @param fragment    placed row fragment to render
     * @param payload     table-row payload carrying the resolved cells
     * @param environment active PDF render environment
     * @throws java.io.IOException if writing to the PDF content stream fails
     */
    public void renderFills(PlacedFragment fragment,
                            TableRowFragmentPayload payload,
                            PdfRenderEnvironment environment) throws IOException {
        PDPageContentStream stream = environment.pageSurface(fragment.pageIndex());

        for (TableResolvedCell cell : payload.cells()) {
            double cellX = fragment.x() + cell.x();
            double cellY = fragment.y() + cell.yOffset();
            renderCellFill(stream, environment, cell, cellX, cellY);
        }
    }

    /**
     * Paints table cell borders and text for one row fragment.
     *
     * @param fragment    placed row fragment to render
     * @param payload     table-row payload carrying the resolved cells
     * @param environment active PDF render environment
     * @throws java.io.IOException if writing to the PDF content stream fails
     */
    public void renderBordersAndText(PlacedFragment fragment,
                                     TableRowFragmentPayload payload,
                                     PdfRenderEnvironment environment) throws IOException {
        PDPageContentStream stream = environment.pageSurface(fragment.pageIndex());
        FontLibrary fonts = environment.fonts();

        for (TableResolvedCell cell : payload.cells()) {
            double cellX = fragment.x() + cell.x();
            // yOffset is 0 for single-row cells and negative for
            // spanning cells — see TableResolvedCell javadoc. Adding it
            // shifts the spanning cell's bottom edge DOWNWARD in PDF
            // coordinates so the cell rectangle covers all the rows it
            // merges instead of overflowing above the starting row.
            double cellY = fragment.y() + cell.yOffset();
            renderCellBorders(stream, environment, cell, cellX, cellY, fragment.width(), payload.startsPageFragment());
            renderCellText(stream, environment, fonts, cell, cellX, cellY);
        }
    }

    private void renderCellFill(PDPageContentStream stream,
                                PdfRenderEnvironment environment,
                                TableResolvedCell cell,
                                double cellX,
                                double cellY) throws IOException {
        if (cell.style().fillColor() != null) {
            if (cell.width() > 0 && cell.height() > 0) {
                stream.saveGraphicsState();
                try {
                    PdfAlphaSupport.applyFillAlpha(environment, stream, cell.style().fillColor());
                    stream.setNonStrokingColor(cell.style().fillColor());
                    stream.addRect((float) cellX, (float) cellY, (float) cell.width(), (float) cell.height());
                    stream.fill();
                } finally {
                    stream.restoreGraphicsState();
                }
            }
        }
    }

    private void renderCellBorders(PDPageContentStream stream,
                                   PdfRenderEnvironment environment,
                                   TableResolvedCell cell,
                                   double cellX,
                                   double cellY,
                                   double rowWidth,
                                   boolean startsPageFragment) throws IOException {
        if (cell.style().stroke() == null || cell.style().stroke().width() <= 0) {
            return;
        }

        Set<Side> sides = effectiveBorderSides(cell, startsPageFragment);
        if (sides.isEmpty()) {
            return;
        }

        stream.saveGraphicsState();
        try {
            double strokeWidth = cell.style().stroke().width();
            PdfAlphaSupport.applyStrokeAlpha(environment, stream, cell.style().stroke().strokeColor().color());
            stream.setStrokingColor(cell.style().stroke().strokeColor().color());
            stream.setLineWidth((float) strokeWidth);
            // Default butt caps. Adjacent cells' perpendicular borders
            // would otherwise leave a ~1px notch at every cell corner
            // after rasterization (the line endpoint is exactly at the
            // corner so the two strokes don't overlap perpendicular to
            // each other). To fix that we manually extend HORIZONTAL
            // border lines by half the stroke width on internal joins,
            // which covers the corner pixel without the overhead of a
            // global line-cap change. External table edges stay clamped
            // to the real cell box so row separators never protrude
            // outside the table.
            double cap = strokeWidth / 2.0;
            double leftCap = isOuterLeftEdge(cell) ? 0.0 : cap;
            double rightCap = isOuterRightEdge(cell, rowWidth) ? 0.0 : cap;
            if (sides.contains(Side.TOP)) {
                line(stream, cellX - leftCap, cellY + cell.height(),
                        cellX + cell.width() + rightCap, cellY + cell.height());
            }
            if (sides.contains(Side.BOTTOM)) {
                line(stream, cellX - leftCap, cellY, cellX + cell.width() + rightCap, cellY);
            }
            if (sides.contains(Side.LEFT)) {
                line(stream, cellX, cellY, cellX, cellY + cell.height());
            }
            if (sides.contains(Side.RIGHT)) {
                line(stream, cellX + cell.width(), cellY, cellX + cell.width(), cellY + cell.height());
            }
        } finally {
            stream.restoreGraphicsState();
        }
    }

    private boolean isOuterLeftEdge(TableResolvedCell cell) {
        return cell.x() <= EPS;
    }

    private boolean isOuterRightEdge(TableResolvedCell cell, double rowWidth) {
        return Math.abs((cell.x() + cell.width()) - rowWidth) <= EPS;
    }

    private void renderCellText(PDPageContentStream stream,
                                PdfRenderEnvironment environment,
                                FontLibrary fonts,
                                TableResolvedCell cell,
                                double cellX,
                                double cellY) throws IOException {
        PdfFont font = fonts.getFont(cell.style().textStyle().fontName(), PdfFont.class).orElseThrow();
        List<ResolvedTextLine> lines = resolveTextLines(environment, fonts, font, cell, cellX, cellY);

        stream.saveGraphicsState();
        try {
            PdfAlphaSupport.applyFillAlpha(environment, stream, cell.style().textStyle().color());
            PDFont face = font.fontType(cell.style().textStyle().decoration());
            float size = (float) cell.style().textStyle().size();
            double letterSpacing = cell.style().textStyle().letterSpacing();
            // A tracked cell draws with a letter-spaced face whose widths carry the spacing (see
            // PdfRenderEnvironment#letterSpacedFont), so readers that ignore ActualText do not
            // split its words into letters. One style, one decision: the face has to serve every
            // line it would draw, handed over joined on line breaks. A reordered line — every line
            // of a right-to-left cell, and any line that needs bidi — keeps the plain face and Tc.
            // Only a tracked cell sanitises its lines ahead of drawing them, because only it needs
            // their text for that decision. A line fallback families draw part of is not the
            // face's to serve either: each of its pieces asks for a letter-spaced face of its
            // own family, unless the line is reordered.
            String[] trackedTexts = letterSpacing == 0.0 ? null : new String[lines.size()];
            PdfRenderEnvironment.LetterSpacedFont spaced = null;
            if (trackedTexts != null) {
                StringBuilder drawn = new StringBuilder();
                for (int index = 0; index < lines.size(); index++) {
                    ResolvedTextLine line = lines.get(index);
                    if (line.pieces() != null) {
                        continue;
                    }
                    trackedTexts[index] = font.sanitizeForRender(cell.style().textStyle(), line.text());
                    if (!line.reordered() && !trackedTexts[index].isEmpty()) {
                        drawn.append(trackedTexts[index]).append('\n');
                    }
                }
                spaced = environment.letterSpacedFont(face, size, letterSpacing, drawn.toString());
            }
            PDFont cellFace = spaced == null ? face : spaced.font();
            float cellSpacing = spaced == null ? (float) letterSpacing : spaced.characterSpacing();
            stream.setFont(cellFace, size);
            stream.setNonStrokingColor(cell.style().textStyle().color());
            if (cellSpacing != 0f) {
                // One style for the whole cell, so Tc is set once here. Emitted
                // only when there is spacing to apply: this q..Q block starts at
                // the page default of zero, so writing "0 Tc" would add a byte to
                // every table ever rendered and change nothing about any of them.
                // The enclosing restoreGraphicsState puts Tc back, so a tracked
                // cell cannot spread the next one.
                stream.setCharacterSpacing(cellSpacing);
            }
            PDFont currentFace = cellFace;
            float currentSpacing = cellSpacing;
            List<PdfTextDecorations.Segment> decorations = null;
            for (int index = 0; index < lines.size(); index++) {
                ResolvedTextLine line = lines.get(index);
                if (line.text().isEmpty()) {
                    continue;
                }
                // Sanitise per-line so a single unsupported glyph in a
                // cell does not crash the whole table render.
                if (line.pieces() != null) {
                    // Pieces in their own families, one after another in one text block, so
                    // the pen advances by each piece's width as layout measured them.
                    if (line.written() != null) {
                        stream.beginMarkedContent(PdfActualText.tag(),
                                PdfActualText.properties(line.written()));
                    }
                    if (line.reordered()) {
                        environment.markReorderedText();
                    }
                    stream.beginText();
                    stream.newLineAtOffset((float) line.x(), (float) line.baselineY());
                    for (FallbackPieces.Piece piece : line.pieces()) {
                        if (piece.text().isEmpty()) {
                            continue;
                        }
                        PDFont pieceFace = piece.face();
                        float pieceSpacing = (float) letterSpacing;
                        if (pieceSpacing != 0f && !line.reordered()) {
                            PdfRenderEnvironment.LetterSpacedFont pieceSpaced = environment.letterSpacedFont(
                                    pieceFace, size, letterSpacing, piece.text());
                            if (pieceSpaced != null) {
                                pieceFace = pieceSpaced.font();
                                pieceSpacing = pieceSpaced.characterSpacing();
                            }
                        }
                        if (pieceFace != currentFace) {
                            stream.setFont(pieceFace, size);
                            currentFace = pieceFace;
                        }
                        if (pieceSpacing != currentSpacing) {
                            stream.setCharacterSpacing(pieceSpacing);
                            currentSpacing = pieceSpacing;
                        }
                        stream.showText(piece.text());
                    }
                    stream.endText();
                    if (line.written() != null) {
                        stream.endMarkedContent();
                    }
                    if (PdfTextDecorations.drawsMark(cell.style().textStyle().decoration())) {
                        if (decorations == null) {
                            decorations = new ArrayList<>();
                        }
                        decorations.add(new PdfTextDecorations.Segment(
                                line.x(), line.baselineY(), line.width(),
                                cell.style().textStyle().size(),
                                cell.style().textStyle().color(),
                                cell.style().textStyle().decoration()));
                    }
                    continue;
                }
                String safeText = trackedTexts != null
                        ? trackedTexts[index]
                        : font.sanitizeForRender(cell.style().textStyle(), line.text());
                boolean plainLine = spaced != null && line.reordered();
                PDFont lineFace = plainLine ? face : cellFace;
                float lineSpacing = plainLine ? (float) letterSpacing : cellSpacing;
                if (lineFace != currentFace) {
                    stream.setFont(lineFace, size);
                    currentFace = lineFace;
                }
                if (lineSpacing != currentSpacing) {
                    stream.setCharacterSpacing(lineSpacing);
                    currentSpacing = lineSpacing;
                }
                // A reordered line goes out wrapped in what it says, so a reader copying
                // the cell gets the letters that were typed rather than the order they
                // happen to be painted in.
                if (line.written() != null) {
                    stream.beginMarkedContent(PdfActualText.tag(),
                            PdfActualText.properties(line.written()));
                }
                if (line.reordered()) {
                    // Only a reordered line needs it: the correction it turns on
                    // rewrites shaped-glyph ToUnicode and costs a second pass over
                    // the whole document. A tracked Latin cell states its text for
                    // the extractor's benefit and has nothing reordered.
                    environment.markReorderedText();
                }
                stream.beginText();
                stream.newLineAtOffset((float) line.x(), (float) line.baselineY());
                stream.showText(safeText);
                stream.endText();
                if (line.written() != null) {
                    stream.endMarkedContent();
                }
                if (PdfTextDecorations.drawsMark(cell.style().textStyle().decoration())) {
                    if (decorations == null) {
                        decorations = new ArrayList<>();
                    }
                    decorations.add(new PdfTextDecorations.Segment(
                            line.x(), line.baselineY(),
                            markWidth(font, cell.style().textStyle(), line, safeText),
                            cell.style().textStyle().size(),
                            cell.style().textStyle().color(),
                            cell.style().textStyle().decoration()));
                }
            }
            if (decorations != null) {
                PdfTextDecorations.draw(environment, stream, decorations);
            }
        } finally {
            stream.restoreGraphicsState();
        }
    }

    /**
     * The width of the mark under or through a line its own family draws: the width that
     * placed the line, when it was placed by one.
     *
     * <p>{@link PdfFont#getTextWidth} replaces the characters the font lacks before it
     * measures, so the line's text and {@code safeText}, which the page draws for it, have
     * one width, except on a line of whitespace only. That it measures as it is, and a line
     * with a wide space the font lacks comes out as zero, while the page draws a
     * {@code '?'}: there the mark is measured on what is drawn.</p>
     */
    private double markWidth(PdfFont font, TextStyle style, ResolvedTextLine line, String safeText) {
        boolean placedByItsWidth = !Double.isNaN(line.width());
        return placedByItsWidth && !line.text().isBlank()
                ? line.width()
                : font.getTextWidth(style, safeText);
    }

    private List<ResolvedTextLine> resolveTextLines(PdfRenderEnvironment environment,
                                                    FontLibrary fonts,
                                                    PdfFont font,
                                                    TableResolvedCell cell,
                                                    double cellX,
                                                    double cellY) {
        Padding padding = cell.style().padding() == null ? Padding.zero() : cell.style().padding();
        Anchor anchor = cell.style().textAnchor() == null ? Anchor.centerLeft() : cell.style().textAnchor();

        double innerX = cellX + padding.left();
        double innerY = cellY + padding.bottom();
        double innerWidth = Math.max(0, cell.width() - padding.horizontal());
        double innerHeight = Math.max(0, cell.height() - padding.vertical());
        List<String> safeLines = sanitizeLines(cell.lines());

        List<DrawnLine> drawnLines = new ArrayList<>(safeLines.size());
        boolean rightToLeft = cell.style().rightToLeft();
        boolean placedByWidth = anchor.h() == HAnchor.RIGHT || anchor.h() == HAnchor.CENTER;
        PdfFont.VerticalMetrics metrics = font.verticalMetrics(cell.style().textStyle());
        // The faces the cell's lines are drawn in. Layout grew the cell's line height to the
        // tallest of them (largest ascent, descent and leading), so the baseline stands
        // above the bottom of each line by the largest descent among the same faces.
        double ascent = metrics.ascent();
        double descent = metrics.descent();
        double leading = metrics.leading();
        boolean fallsBack = false;
        for (String logical : safeLines) {
            DrawnLine drawn = drawnLine(environment, fonts, font, cell, logical, rightToLeft, placedByWidth);
            if (drawn.pieces() != null) {
                fallsBack = true;
                for (FallbackPieces.Piece piece : drawn.pieces()) {
                    PdfFont.VerticalMetrics face = piece.font().verticalMetrics(piece.style());
                    ascent = Math.max(ascent, face.ascent());
                    descent = Math.max(descent, face.descent());
                    leading = Math.max(leading, face.leading());
                }
            }
            drawnLines.add(drawn);
        }

        // The height the row was sized with, when the layout says it. Measuring it again
        // here gives the same number — both go through the faces' vertical metrics — but
        // one number read in two places cannot come apart the way two computations can.
        double lineHeight;
        if (cell.hasMeasuredLineHeight()) {
            lineHeight = cell.lineHeight();
        } else {
            lineHeight = fallsBack
                    ? ascent + descent + leading
                    : font.getLineHeight(cell.style().textStyle());
        }
        double baselineOffset = fallsBack ? descent : metrics.baselineOffsetFromBottom();
        // Lines stand a line height and the cell's line spacing apart: the block the layout
        // sized the row for, so the anchor places the text the row was made to hold.
        double lineSpacing = cell.style().lineSpacing() == null ? 0.0 : cell.style().lineSpacing();
        int lineCount = Math.max(1, safeLines.size());
        double blockHeight = lineHeight * lineCount + lineSpacing * (lineCount - 1);

        double blockY = switch (anchor.v()) {
            case TOP -> innerY + innerHeight - blockHeight;
            case MIDDLE -> innerY + (innerHeight - blockHeight) / 2.0;
            case BOTTOM, DEFAULT -> innerY;
        };

        List<ResolvedTextLine> resolved = new ArrayList<>(safeLines.size());
        for (int lineIndex = 0; lineIndex < drawnLines.size(); lineIndex++) {
            DrawnLine drawn = drawnLines.get(lineIndex);
            double lineX = switch (anchor.h()) {
                case RIGHT -> innerX + innerWidth - drawn.width();
                case CENTER -> innerX + (innerWidth - drawn.width()) / 2.0;
                case LEFT, DEFAULT -> innerX;
            };
            double lineBoxY = blockY + (lineHeight + lineSpacing) * (safeLines.size() - lineIndex - 1);
            double baselineY = lineBoxY + baselineOffset;
            resolved.add(new ResolvedTextLine(drawn.text(), drawn.written(), drawn.reordered(),
                    lineX, baselineY, drawn.pieces(), drawn.width()));
        }

        return List.copyOf(resolved);
    }

    /**
     * Shapes, orders and cuts one line of a cell into what the page draws, before the line
     * is placed. A line its own family draws whole is measured only when
     * {@code placedByWidth}: at the left edge of its cell only a mark needs the number, and
     * the line is measured when that mark is drawn.
     */
    private DrawnLine drawnLine(PdfRenderEnvironment environment,
                                FontLibrary fonts,
                                PdfFont font,
                                TableResolvedCell cell,
                                String logical,
                                boolean rightToLeft,
                                boolean placedByWidth) {
        // A PDF is painted: it draws the characters it is handed, in the order it is
        // handed them. So the whole transform happens here — joined forms first,
        // because that is what the layout measured this column against, then display
        // order. The cell's own text stays logical for everyone else to read.
        String shaped = ArabicShaper.shape(logical);
        boolean reordered = rightToLeft || BidiParagraphResolver.requiresBidi(shaped);
        // Cut on the shaped logical line, the string layout measured the column by; a
        // line its own family draws whole keeps the single-font path.
        List<FontFallbackResolver.Segment> fallbackRuns =
                environment.fallbackRuns(cell.style().textStyle(), shaped);
        List<FallbackPieces.Piece> pieces = fallbackRuns.isEmpty()
                ? null
                : FallbackPieces.ofMixedText(fonts, cell.style().textStyle(), shaped, fallbackRuns, rightToLeft);
        String drawn;
        double lineWidth;
        if (pieces == null) {
            drawn = reordered ? BidiVisualOrder.visualize(shaped, rightToLeft) : shaped;
            lineWidth = placedByWidth ? font.getTextWidth(cell.style().textStyle(), drawn) : Double.NaN;
        } else {
            StringBuilder joined = new StringBuilder();
            for (FallbackPieces.Piece piece : pieces) {
                joined.append(piece.text());
            }
            drawn = joined.toString();
            lineWidth = FallbackPieces.width(pieces);
        }
        // Tracked glyphs need the same statement of intent a reordered line
        // needs, for a different reason: an extractor puts word breaks where
        // it sees wide gaps, and tracking is the act of widening them. The
        // cell states its own text so a reader takes that instead.
        boolean states = reordered || cell.style().textStyle().letterSpacing() != 0.0;
        return new DrawnLine(drawn, states ? PdfActualText.writtenTextOf(logical) : null,
                reordered, pieces, lineWidth);
    }

    private Set<Side> effectiveBorderSides(TableResolvedCell cell, boolean startsPageFragment) {
        EnumSet<Side> sides = cell.borderSides().isEmpty()
                ? EnumSet.noneOf(Side.class)
                : EnumSet.copyOf(cell.borderSides());
        if (startsPageFragment) {
            sides.add(Side.TOP);
        }
        return sides;
    }

    private void line(PDPageContentStream stream, double x1, double y1, double x2, double y2) throws IOException {
        stream.moveTo((float) x1, (float) y1);
        stream.lineTo((float) x2, (float) y2);
        stream.stroke();
    }

    private List<String> sanitizeLines(List<String> lines) {
        if (lines == null || lines.isEmpty()) {
            return List.of("");
        }

        List<String> result = new ArrayList<>(lines.size());
        for (String line : lines) {
            // The formatting controls survive this pass, as they do for a paragraph. They
            // are instructions to two readers further down — the shaper reads the joining
            // controls to decide whether two letters connect, the algorithm reads the
            // direction marks and isolates — and both run below this line. Stripping them
            // here handed the shaper a different word than the author wrote and ran the
            // algorithm over a different string than the one layout resolved the cell's
            // direction from. They are dropped at the glyph seam, once both have read them.
            result.add(TextControlSanitizer.removeExceptFormattingControls(line).trim());
        }
        return List.copyOf(result);
    }

    /**
     * @param text     what the page draws: shaped, and in display order
     * @param written  the same line as the author typed it, or {@code null} when the two
     *                 are the same line and nothing needs stating
     */
    /**
     * One drawn line of a cell.
     *
     * <p>{@code written} and {@code reordered} are not the same question, which is
     * why both are carried. A line states its own text when the glyphs and the
     * meaning have come apart for <em>any</em> reason — reordering, or tracking
     * wide enough that an extractor invents word breaks. Only reordering needs
     * the shaped-glyph ToUnicode correction, and that correction costs a second
     * serialization pass over the whole document.</p>
     *
     * <p>{@code pieces} is set only for a line fallback families draw part of: its
     * pieces in drawing order, each in its own family, and {@code width} their sum. Any
     * other line has a {@code width} only when its cell places it by one, right or centred;
     * otherwise {@code width} is NaN.</p>
     */
    private record ResolvedTextLine(String text, String written, boolean reordered,
                                    double x, double baselineY,
                                    List<FallbackPieces.Piece> pieces, double width) {
    }

    /**
     * One line of a cell as it is drawn, before it is placed: the fields of
     * {@link ResolvedTextLine} other than its position.
     */
    private record DrawnLine(String text, String written, boolean reordered,
                             List<FallbackPieces.Piece> pieces, double width) {
    }
}
