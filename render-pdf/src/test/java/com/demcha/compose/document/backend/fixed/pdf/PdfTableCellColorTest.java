package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.backend.fixed.pdf.handlers.PdfTableRowFragmentRenderHandler;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.payloads.TableRowFragmentPayload;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentStroke;
import com.demcha.compose.document.style.DocumentTextDecoration;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.document.table.DocumentTableCell;
import com.demcha.compose.document.table.DocumentTableColumn;
import com.demcha.compose.document.table.DocumentTableStyle;
import com.demcha.compose.engine.components.content.shape.Side;
import com.demcha.compose.engine.components.content.shape.Stroke;
import com.demcha.compose.engine.components.content.table.TableCellLayoutStyle;
import com.demcha.compose.engine.components.content.table.TableResolvedCell;
import com.demcha.compose.engine.components.content.text.TextDecoration;
import com.demcha.compose.engine.components.content.text.TextStyle;
import com.demcha.compose.engine.components.layout.Anchor;
import com.demcha.compose.engine.components.style.Padding;
import com.demcha.compose.engine.render.pdf.PdfFont;
import com.demcha.compose.font.FontLibrary;
import com.demcha.compose.font.FontName;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdfparser.PDFStreamParser;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.color.PDColor;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.util.Matrix;
import org.apache.pdfbox.util.Vector;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.awt.geom.GeneralPath;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * The colour, the colour space and the alpha of what a table cell with text paints: its fill,
 * each line of its border, its glyphs, and the mark under or through them.
 *
 * <p>They are read from the graphics state at the moment something is painted, by PDFBox's own
 * interpreter of page content, so the tests say what a page shows and not which operators say
 * it. Only {@link #aTableOfTextNamesNoColourSpace()} is about the operators.</p>
 */
class PdfTableCellColorTest {

    private static final double LEFT = 20;
    private static final double BOTTOM = 100;
    private static final double CELL_HEIGHT = 20;
    private static final double BORDER = 0.5;
    private static final String RGB = "DeviceRGB";
    private static final Set<Side> EVERY_SIDE = Set.of(Side.TOP, Side.BOTTOM, Side.LEFT, Side.RIGHT);

    private static final Color NAVY = new Color(12, 34, 86);
    private static final Color CORAL = new Color(240, 101, 67);

    /**
     * An opaque fill, border and text each come right after a translucent one, so an alpha that stays shows.
     * The last cell but one has the colours of the cell before it, so a colour left out because it was
     * written last shows too.
     */
    private static final List<Cell> CELLS = List.of(
            new Cell(new Color(200, 30, 61), new Color(11, 90, 201), new Color(250, 241, 22), TextDecoration.DEFAULT),
            new Cell(new Color(3, 128, 64, 80), new Color(90, 14, 7), new Color(33, 66, 99), TextDecoration.UNDERLINE),
            new Cell(new Color(222, 210, 5), new Color(140, 2, 160, 51), new Color(8, 88, 47), TextDecoration.STRIKETHROUGH),
            new Cell(null, new Color(70, 170, 71), new Color(180, 20, 119, 128), TextDecoration.UNDERLINE),
            new Cell(new Color(17, 18, 190), null, new Color(1, 2, 3), TextDecoration.STRIKETHROUGH),
            new Cell(new Color(101, 202, 44), new Color(255, 0, 128), new Color(0, 255, 254), TextDecoration.DEFAULT),
            new Cell(new Color(101, 202, 44), new Color(255, 0, 128), new Color(0, 255, 254), TextDecoration.DEFAULT),
            new Cell(Color.WHITE, Color.GRAY, Color.BLACK, TextDecoration.DEFAULT));

    /**
     * The numbers a cell writes for a colour are the ones PDFBox writes when it is given the
     * {@link Color}. The expected side is PDFBox's own call. Each of the three channels takes
     * every value from 0 to 255 in the fills, in the borders and in the text.
     */
    @Test
    void everyValueOfEveryChannelIsTheNumberPdfBoxWritesForIt() throws Exception {
        List<Color> fills = everyValueOfEveryChannel(0);
        List<Color> borders = everyValueOfEveryChannel(85);
        List<Color> texts = everyValueOfEveryChannel(170);
        List<Cell> cells = IntStream.range(0, 256)
                .mapToObj(index -> new Cell(fills.get(index), borders.get(index), texts.get(index), TextDecoration.DEFAULT))
                .toList();

        List<Paint> row = paintRow(nothing -> { }, cells, "x", Set.of(Side.TOP), nothing -> { });

        assertThat(numbers(row, Kind.FILL)).hasSize(256).isEqualTo(numbers(paintedByPdfBox(fills), Kind.FILL));
        assertThat(numbers(row, Kind.LINE)).hasSize(256).isEqualTo(numbers(paintedByPdfBox(borders), Kind.LINE));
        assertThat(numbers(row, Kind.GLYPH)).hasSize(256).isEqualTo(numbers(paintedByPdfBox(texts), Kind.FILL));
    }

    @Test
    void everyPartOfEveryCellInARowHasItsOwnColourAndAlpha() throws Exception {
        List<Paint> row = paintRow(nothing -> { }, CELLS, "abc", EVERY_SIDE, nothing -> { });

        assertThat(row).extracting(Paint::seen).containsExactlyElementsOf(everyPartOfTheCells());
    }

    @Test
    void whatIsPaintedAfterARowHasTheColoursThePageBeganWith() throws Exception {
        List<Paint> page = paintRow(nothing -> { }, CELLS, "abc", EVERY_SIDE, PdfTableCellColorTest::probe);

        assertThat(lastTwo(page)).extracting(Paint::kind).containsExactly(Kind.FILL, Kind.LINE);
        assertThat(lastTwo(page)).allSatisfy(paint -> {
            assertThat(paint.space()).isEqualTo("DeviceGray");
            assertThat(paint.numbers()).containsExactly(0f);
            assertThat(paint.alpha()).isEqualTo(1f);
        });
    }

    @Test
    void aRowPaintsItsOwnColoursOverThoseSetBeforeItAndLeavesThem() throws Exception {
        List<Paint> page = paintRow(stream -> {
            stream.setNonStrokingColor(0.1f, 0.2f, 0.3f, 0.4f);
            stream.setStrokingColor(CORAL);
        }, CELLS, "abc", EVERY_SIDE, PdfTableCellColorTest::probe);

        assertThat(page.subList(0, page.size() - 2)).extracting(Paint::seen)
                .containsExactlyElementsOf(everyPartOfTheCells());
        Paint fill = lastTwo(page).get(0);
        assertThat(fill.space()).isEqualTo("DeviceCMYK");
        assertThat(fill.numbers()).containsExactly(0.1f, 0.2f, 0.3f, 0.4f);
        assertThat(fill.alpha()).isEqualTo(1f);
        assertThat(lastTwo(page).get(1).seen()).isEqualTo(seen(Kind.LINE, CORAL));
    }

    @Test
    void aTableBetweenColouredParagraphsAndTheParagraphsKeepTheirColours() throws Exception {
        Color cellFill = new Color(230, 220, 10, 90);
        Color cellBorder = new Color(150, 40, 41, 60);
        Color cellText = new Color(20, 120, 60);
        List<Paint> page = paintDocument(session -> session.pageFlow(flow -> flow
                .addParagraph(paragraph -> paragraph.text("before").textStyle(text(NAVY)))
                .addTable(table -> table.columns(DocumentTableColumn.fixed(100))
                        .rowCells(cell("cell", cellFill, cellBorder, cellText)))
                .addParagraph(paragraph -> paragraph.text("after").textStyle(text(CORAL)))
                .addParagraph(paragraph -> paragraph.text("plain"))));

        List<Seen> expected = new ArrayList<>();
        addGlyphs(expected, "before", NAVY);
        expected.add(seen(Kind.FILL, cellFill));
        EVERY_SIDE.forEach(side -> expected.add(seen(Kind.LINE, cellBorder)));
        addGlyphs(expected, "cell", cellText);
        addGlyphs(expected, "after", CORAL);
        addGlyphs(expected, "plain", Color.BLACK);
        assertThat(page).extracting(Paint::seen).containsExactlyElementsOf(expected);
    }

    @Test
    void aCellOverTwoRowsHasItsColoursOverBothOfThem() throws Exception {
        Color spanFill = new Color(40, 90, 200, 70);
        Color spanBorder = new Color(200, 10, 90);
        Color upperFill = new Color(250, 200, 150);
        Color upperBorder = new Color(9, 99, 19, 140);
        Color lowerFill = new Color(150, 250, 200);
        Color lowerBorder = new Color(60, 50, 40);
        List<Paint> page = paintDocument(session -> session.pageFlow(flow -> flow.addTable(table -> table
                .columns(DocumentTableColumn.fixed(100), DocumentTableColumn.fixed(100))
                .rowCells(cell("span", spanFill, spanBorder, NAVY).rowSpan(2), cell("up", upperFill, upperBorder, CORAL))
                .rowCells(cell("low", lowerFill, lowerBorder, Color.BLACK)))));

        Map<Color, Color> borderOfFill = Map.of(spanFill, spanBorder, upperFill, upperBorder, lowerFill, lowerBorder);
        List<Paint> fills = page.stream().filter(paint -> paint.kind() == Kind.FILL).toList();
        assertThat(fills).extracting(Paint::seen).containsExactlyInAnyOrder(
                seen(Kind.FILL, spanFill), seen(Kind.FILL, upperFill), seen(Kind.FILL, lowerFill));
        assertThat(boxOf(fills, spanFill).getHeight())
                .isCloseTo(boxOf(fills, upperFill).getHeight() + boxOf(fills, lowerFill).getHeight(), within(0.01));

        List<Paint> lines = page.stream().filter(paint -> paint.kind() == Kind.LINE).toList();
        assertThat(lines).extracting(Paint::seen).containsOnly(
                seen(Kind.LINE, spanBorder), seen(Kind.LINE, upperBorder), seen(Kind.LINE, lowerBorder));
        borderOfFill.forEach((fill, border) -> {
            Rectangle2D cell = boxOf(fills, fill);
            Rectangle2D around = new Rectangle2D.Double(cell.getX() - BORDER, cell.getY() - BORDER,
                    cell.getWidth() + 2 * BORDER, cell.getHeight() + 2 * BORDER);
            assertThat(lines.stream().filter(line -> line.seen().equals(seen(Kind.LINE, border)))).isNotEmpty()
                    .allSatisfy(line -> {
                        assertThat(around.contains(line.box().getMinX(), line.box().getMinY())).isTrue();
                        assertThat(around.contains(line.box().getMaxX(), line.box().getMaxY())).isTrue();
                    });
        });
        assertThat(lines.stream().filter(line -> line.seen().equals(seen(Kind.LINE, spanBorder)))
                .mapToDouble(line -> line.box().getHeight()).max().orElseThrow())
                .isCloseTo(boxOf(fills, spanFill).getHeight(), within(0.01));
    }

    /**
     * This holds the size of the file and nothing a reader sees: a name of the colour space
     * before each colour would be written for every fill, border and text of every cell.
     */
    @Test
    void aTableOfTextNamesNoColourSpace() throws Exception {
        byte[] pdf = pdf(session -> session.pageFlow(flow -> flow.addTable(table -> {
            table.columns(DocumentTableColumn.fixed(100), DocumentTableColumn.fixed(100));
            for (DocumentTextDecoration mark : List.of(DocumentTextDecoration.DEFAULT,
                    DocumentTextDecoration.UNDERLINE, DocumentTextDecoration.STRIKETHROUGH)) {
                table.rowCells(cell("a", NAVY, CORAL, Color.WHITE, mark),
                        cell("b", new Color(5, 6, 7, 80), new Color(8, 9, 10, 80), new Color(11, 12, 13, 80), mark));
            }
        })));

        try (PDDocument document = Loader.loadPDF(pdf)) {
            List<String> operators = new PDFStreamParser(document.getPage(0)).parse().stream()
                    .filter(Operator.class::isInstance).map(token -> ((Operator) token).getName()).toList();
            assertThat(operators).contains("re", "f", "S", "Tj").doesNotContain("cs", "CS");
        }
    }

    /** What a cell of the row is given; no fill or no border when {@code null}. */
    private record Cell(Color fill, Color border, Color text, TextDecoration mark) {
    }

    /** A mark is told from a cell's fill by its height, which is less than a point. */
    private enum Kind { FILL, MARK, LINE, GLYPH }

    /** One thing a page paints: with which colour and alpha, and where; a glyph has no box. */
    private record Paint(Kind kind, Rectangle2D box, PDColor color, float alpha) {
        List<Float> numbers() {
            List<Float> numbers = new ArrayList<>();
            for (float number : color.getComponents()) {
                numbers.add(number);
            }
            return numbers;
        }

        String space() {
            return color.getColorSpace().getName();
        }

        Seen seen() {
            int[] channels = color.getComponents().length == 3
                    ? IntStream.range(0, 3).map(index -> Math.round(color.getComponents()[index] * 255)).toArray()
                    : new int[0];
            return new Seen(kind, Arrays.toString(channels), Math.round(alpha() * 255), space());
        }
    }

    /** A {@link Paint} in the values of a {@link Color}. */
    private record Seen(Kind kind, String channels, int alpha, String space) {
    }

    private static Seen seen(Kind kind, Color color) {
        return new Seen(kind, Arrays.toString(new int[]{color.getRed(), color.getGreen(), color.getBlue()}),
                color.getAlpha(), RGB);
    }

    /** What a row of {@link #CELLS} with "abc" in each paints, in order: the fills, then cell by cell the rest. */
    private static List<Seen> everyPartOfTheCells() {
        List<Seen> parts = new ArrayList<>();
        for (Cell cell : CELLS) {
            if (cell.fill() != null) {
                parts.add(seen(Kind.FILL, cell.fill()));
            }
        }
        for (Cell cell : CELLS) {
            if (cell.border() != null) {
                EVERY_SIDE.forEach(side -> parts.add(seen(Kind.LINE, cell.border())));
            }
            addGlyphs(parts, "abc", cell.text());
            if (cell.mark() != TextDecoration.DEFAULT) {
                parts.add(seen(Kind.MARK, cell.text()));
            }
        }
        return parts;
    }

    private static void addGlyphs(List<Seen> glyphs, String text, Color color) {
        text.chars().forEach(ignored -> glyphs.add(seen(Kind.GLYPH, color)));
    }

    /** 256 colours; red, green and blue each take every value from 0 to 255 once. */
    private static List<Color> everyValueOfEveryChannel(int first) {
        return IntStream.range(0, 256).map(index -> (index + first) % 256)
                .mapToObj(value -> new Color(value, 255 - value, value ^ 0x55)).toList();
    }

    private static List<List<Float>> numbers(List<Paint> paints, Kind kind) {
        return paints.stream().filter(paint -> paint.kind() == kind).map(Paint::numbers).toList();
    }

    private static List<Paint> lastTwo(List<Paint> paints) {
        return paints.subList(paints.size() - 2, paints.size());
    }

    private static Rectangle2D boxOf(List<Paint> fills, Color color) {
        return fills.stream().filter(fill -> fill.seen().equals(seen(Kind.FILL, color))).findFirst().orElseThrow().box();
    }

    /** A rectangle and a line in whatever colours the page has at this point. */
    private static void probe(PDPageContentStream stream) throws IOException {
        stream.addRect(5, 5, 10, 10);
        stream.fill();
        stream.moveTo(5, 30);
        stream.lineTo(15, 30);
        stream.stroke();
    }

    /** A rectangle and a line in each colour, set by PDFBox's own calls for a {@link Color}. */
    private static List<Paint> paintedByPdfBox(List<Color> colors) throws IOException {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(new PDRectangle(400, 200));
            document.addPage(page);
            try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
                for (Color color : colors) {
                    stream.saveGraphicsState();
                    stream.setNonStrokingColor(color);
                    stream.setStrokingColor(color);
                    probe(stream);
                    stream.restoreGraphicsState();
                }
            }
            return Painter.read(page);
        }
    }

    private interface Drawing {
        void on(PDPageContentStream stream) throws IOException;
    }

    /** Draws one row of cells through the row handler, with something before and after it on the same page. */
    private static List<Paint> paintRow(Drawing before, List<Cell> cells, String text, Set<Side> sides,
                                        Drawing after) throws Exception {
        double width = 360.0 / cells.size();
        List<TableResolvedCell> resolved = new ArrayList<>();
        for (Cell cell : cells) {
            TableCellLayoutStyle style = new TableCellLayoutStyle(Padding.zero(), cell.fill(),
                    cell.border() == null ? null : new Stroke(cell.border(), BORDER),
                    new TextStyle(FontName.HELVETICA, 10, cell.mark(), cell.text()), Anchor.centerLeft());
            resolved.add(new TableResolvedCell("cell", resolved.size() * width, width, CELL_HEIGHT,
                    List.of(text), style, Padding.zero(), sides));
        }
        TableRowFragmentPayload payload = new TableRowFragmentPayload(resolved, false, null, null);
        PlacedFragment row = PlacedFragment.withZeroInsets("row", 0, 0, LEFT, BOTTOM, 360, CELL_HEIGHT, payload);

        PDFont helvetica = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        FontLibrary fonts = new FontLibrary();
        fonts.addFont(FontName.HELVETICA, PdfFont.class, new PdfFont(helvetica, helvetica, helvetica, helvetica));
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(new PDRectangle(400, 200));
            document.addPage(page);
            try (PdfRenderSession session = new PdfRenderSession(document, List.of(page))) {
                before.on(session.pageSurface(0));
                new PdfTableRowFragmentRenderHandler().render(row, payload,
                        new PdfRenderEnvironment(document, fonts, session,
                                new PdfTrackedFontResources(document), new PdfTextLayer(document)));
                after.on(session.pageSurface(0));
            }
            return Painter.read(page);
        }
    }

    private static DocumentTextStyle text(Color color) {
        return DocumentTextStyle.builder().fontName(FontName.HELVETICA).size(10).color(DocumentColor.of(color)).build();
    }

    private static DocumentTableCell cell(String text, Color fill, Color border, Color color) {
        return cell(text, fill, border, color, DocumentTextDecoration.DEFAULT);
    }

    private static DocumentTableCell cell(String text, Color fill, Color border, Color color,
                                          DocumentTextDecoration mark) {
        return DocumentTableCell.text(text).withStyle(DocumentTableStyle.builder()
                .fillColor(DocumentColor.of(fill))
                .stroke(DocumentStroke.of(DocumentColor.of(border), BORDER))
                .textStyle(DocumentTextStyle.builder().fontName(FontName.HELVETICA).size(10)
                        .color(DocumentColor.of(color)).decoration(mark).build())
                .padding(DocumentInsets.of(4))
                .build());
    }

    private static byte[] pdf(Consumer<DocumentSession> content) throws Exception {
        try (DocumentSession session = GraphCompose.document().pageSize(400, 300).margin(DocumentInsets.of(LEFT)).create()) {
            content.accept(session);
            return session.toPdfBytes();
        }
    }

    private static List<Paint> paintDocument(Consumer<DocumentSession> content) throws Exception {
        try (PDDocument document = Loader.loadPDF(pdf(content))) {
            return Painter.read(document.getPage(0));
        }
    }

    /** Runs a page and notes the graphics state each time something is painted. */
    private static final class Painter extends PDFGraphicsStreamEngine {
        private final List<Paint> paints = new ArrayList<>();
        private final GeneralPath path = new GeneralPath();

        private Painter(PDPage page) {
            super(page);
        }

        static List<Paint> read(PDPage page) throws IOException {
            Painter painter = new Painter(page);
            painter.processPage(page);
            return painter.paints;
        }

        @Override
        public void fillPath(int windingRule) {
            Rectangle2D box = path.getBounds2D();
            paints.add(new Paint(box.getHeight() < 1 ? Kind.MARK : Kind.FILL, box,
                    getGraphicsState().getNonStrokingColor(), (float) getGraphicsState().getNonStrokeAlphaConstant()));
            path.reset();
        }

        @Override
        public void strokePath() {
            paints.add(new Paint(Kind.LINE, path.getBounds2D(),
                    getGraphicsState().getStrokingColor(), (float) getGraphicsState().getAlphaConstant()));
            path.reset();
        }

        @Override
        protected void showGlyph(Matrix textRenderingMatrix, PDFont font, int code, Vector displacement) {
            paints.add(new Paint(Kind.GLYPH, null,
                    getGraphicsState().getNonStrokingColor(), (float) getGraphicsState().getNonStrokeAlphaConstant()));
        }

        @Override
        public void appendRectangle(Point2D p0, Point2D p1, Point2D p2, Point2D p3) {
            path.moveTo(p0.getX(), p0.getY());
            path.lineTo(p1.getX(), p1.getY());
            path.lineTo(p2.getX(), p2.getY());
            path.lineTo(p3.getX(), p3.getY());
            path.closePath();
        }

        @Override
        public void moveTo(float x, float y) {
            path.moveTo(x, y);
        }

        @Override
        public void lineTo(float x, float y) {
            path.lineTo(x, y);
        }

        @Override
        public void curveTo(float x1, float y1, float x2, float y2, float x3, float y3) {
            path.curveTo(x1, y1, x2, y2, x3, y3);
        }

        @Override
        public Point2D getCurrentPoint() {
            return path.getCurrentPoint();
        }

        @Override
        public void closePath() {
            path.closePath();
        }

        @Override
        public void endPath() {
            path.reset();
        }

        @Override
        public void clip(int windingRule) {
            // Nothing here depends on what a clip hides.
        }

        @Override
        public void fillAndStrokePath(int windingRule) {
            throw new AssertionError("neither a table nor a paragraph fills and strokes one path");
        }

        @Override
        public void shadingFill(COSName shadingName) {
            throw new AssertionError("no gradient on these pages");
        }

        @Override
        public void drawImage(PDImage image) {
            throw new AssertionError("no picture on these pages");
        }
    }
}
