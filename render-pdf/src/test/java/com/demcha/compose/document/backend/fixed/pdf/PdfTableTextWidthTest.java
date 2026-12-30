package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.backend.fixed.pdf.handlers.PdfTableRowFragmentRenderHandler;
import com.demcha.compose.document.dsl.TableBuilder;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.payloads.TableRowFragmentPayload;
import com.demcha.compose.document.node.TextDirection;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentLetterSpacing;
import com.demcha.compose.document.style.DocumentTextDecoration;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.document.table.DocumentTableCell;
import com.demcha.compose.document.table.DocumentTableColumn;
import com.demcha.compose.document.table.DocumentTableStyle;
import com.demcha.compose.document.table.DocumentTableTextAnchor;
import com.demcha.compose.engine.components.content.text.TextStyle;
import com.demcha.compose.engine.render.pdf.PdfFont;
import com.demcha.compose.font.FontFamilyDefinition;
import com.demcha.compose.font.FontLibrary;
import com.demcha.compose.font.FontName;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.cos.COSNumber;
import org.apache.pdfbox.pdfparser.PDFStreamParser;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Where a table cell's line starts, how long the mark under or through it is, and how often
 * the font is asked for the line's width to find out.
 *
 * <p>The expected numbers come from the font itself, read here through PDFBox alone (the font
 * file, or PDFBox's own metrics for Helvetica), and from the cell's geometry. The drawing
 * side of them is read back from the page: the pen position of the first glyph and the
 * marks, which are the filled rectangles less than a point high; the only others are the
 * cells' own fills.</p>
 */
class PdfTableTextWidthTest {

    private static final double MARGIN = 20;
    private static final double PADDING = 5;
    private static final double COLUMN = 200;
    private static final double INNER_LEFT = MARGIN + PADDING;
    private static final double INNER_RIGHT = MARGIN + COLUMN - PADDING;
    private static final double SIZE = 10;
    private static final double TRACKING = 1.5;
    private static final String EM_SPACE = "\u2003";
    private static final String SHALOM = "\u05e9\u05dc\u05d5\u05dd";
    private static final String SEOUL = "\uc11c\uc6b8";

    private static final String LATO = "/fonts/google/lato/Lato-Regular.ttf";
    private static final String DAVID_LIBRE = "/fonts/google/davidlibre/DavidLibre-Regular.ttf";
    private static final String GOTHIC_A1 = "/fonts/google/gothica1/GothicA1-Regular.ttf";
    private static final FontName LATO_WITH_FALLBACK = FontName.of("Lato with fallback");

    /** Every anchor of a cell, and the share of the free width that stands left of its line. */
    enum Place {
        DEFAULT(DocumentTableTextAnchor.DEFAULT, 0),
        LEFT(DocumentTableTextAnchor.CENTER_LEFT, 0),
        TOP_LEFT(DocumentTableTextAnchor.TOP_LEFT, 0),
        BOTTOM_LEFT(DocumentTableTextAnchor.BOTTOM_LEFT, 0),
        CENTRE(DocumentTableTextAnchor.CENTER, 0.5),
        RIGHT(DocumentTableTextAnchor.CENTER_RIGHT, 1),
        TOP_RIGHT(DocumentTableTextAnchor.TOP_RIGHT, 1),
        BOTTOM_RIGHT(DocumentTableTextAnchor.BOTTOM_RIGHT, 1);

        private final DocumentTableTextAnchor anchor;
        private final double freeWidthBefore;

        Place(DocumentTableTextAnchor anchor, double freeWidthBefore) {
            this.anchor = anchor;
            this.freeWidthBefore = freeWidthBefore;
        }

        double startOf(double width) {
            return INNER_LEFT + freeWidthBefore * (INNER_RIGHT - INNER_LEFT - width);
        }
    }

    @ParameterizedTest
    @EnumSource(Place.class)
    void aLineStandsAtItsPlaceAndItsMarkIsAsLongAsTheLine(Place place) throws Exception {
        double width = widthIn(LATO, "Total 12.50");

        assertDrawn(place, FontName.LATO, 0, null, "Total 12.50", width, width);
    }

    @ParameterizedTest
    @EnumSource(Place.class)
    void aLineWithACharacterTheFontLacksIsAsWideAsWhatIsDrawnForIt(Place place) throws Exception {
        double width = widthInHelvetica("a?b");

        assertDrawn(place, FontName.HELVETICA, 0, null, "a\u2192b", width, width);
    }

    @ParameterizedTest
    @EnumSource(Place.class)
    void aLetterSpacedLineIsWiderByOneSpacingForEachGlyph(Place place) throws Exception {
        double width = widthIn(LATO, "TOTAL") + 5 * TRACKING;

        assertDrawn(place, FontName.LATO, TRACKING, null, "TOTAL", width, width);
    }

    @ParameterizedTest
    @EnumSource(Place.class)
    void aRightToLeftLineIsPlacedByTheWidthOfItsGlyphs(Place place) throws Exception {
        double width = widthIn(DAVID_LIBRE, SHALOM);

        assertDrawn(place, FontName.DAVID_LIBRE, 0, TextDirection.RTL, SHALOM, width, width);
    }

    @ParameterizedTest
    @EnumSource(Place.class)
    void aLinePartlyDrawnByAFallbackFontIsAsWideAsItsPieces(Place place) throws Exception {
        double width = widthIn(LATO, "Latin ") + widthIn(GOTHIC_A1, SEOUL);

        assertDrawn(place, LATO_WITH_FALLBACK, 0, null, "Latin " + SEOUL, width, width);
    }

    /**
     * Measured as whitespace, an em space Helvetica lacks has no width, so the line is placed
     * as an empty one would be. The page still shows a {@code '?'} for it, and the mark is as
     * long as that.
     */
    @ParameterizedTest
    @EnumSource(Place.class)
    void aLineOfAWideSpaceTheFontLacksIsMarkedAsLongAsWhatIsDrawnForIt(Place place) throws Exception {
        assertDrawn(place, FontName.HELVETICA, 0, null, EM_SPACE, 0, widthInHelvetica("?"));
    }

    @ParameterizedTest
    @EnumSource(Place.class)
    void anEmptyCellDrawsNeitherGlyphsNorAMark(Place place) throws Exception {
        for (DocumentTextDecoration decoration : List.of(DocumentTextDecoration.DEFAULT,
                DocumentTextDecoration.UNDERLINE, DocumentTextDecoration.STRIKETHROUGH)) {
            Drawn drawn = draw(oneCell("", style(place, FontName.HELVETICA, decoration, 0, null)));

            assertThat(drawn.glyphs()).as("%s", decoration).isEmpty();
            assertThat(drawn.marks()).as("%s", decoration).isEmpty();
        }
    }

    @ParameterizedTest
    @EnumSource(Place.class)
    void eachLineOfACellHasItsOwnPlaceAndMark(Place place) throws Exception {
        List<String> lines = List.of("one", "a longer line", "12.50");
        Drawn drawn = draw(table -> table.columns(DocumentTableColumn.fixed(COLUMN))
                .rowCells(DocumentTableCell.lines(lines.toArray(String[]::new))
                        .withStyle(style(place, FontName.LATO, DocumentTextDecoration.UNDERLINE, 0, null))));

        assertThat(drawn.marks()).hasSize(3);
        for (int line = 0; line < 3; line++) {
            double width = widthIn(LATO, lines.get(line));
            assertThat(drawn.marks().get(line).x()).as(lines.get(line)).isCloseTo(place.startOf(width), within(0.01));
            assertThat(drawn.marks().get(line).width()).as(lines.get(line)).isCloseTo(width, within(0.01));
        }
    }

    @ParameterizedTest
    @EnumSource(Place.class)
    void aCellOverTwoRowsPlacesAndMarksItsLineByItsOwnWidth(Place place) throws Exception {
        double width = widthIn(LATO, "spans");
        DocumentTableStyle marked = style(place, FontName.LATO, DocumentTextDecoration.UNDERLINE, 0, null);
        DocumentTableStyle plain = style(Place.LEFT, FontName.LATO, DocumentTextDecoration.DEFAULT, 0, null);
        Drawn drawn = draw(table -> table
                .columns(DocumentTableColumn.fixed(COLUMN), DocumentTableColumn.fixed(100))
                .rowCells(DocumentTableCell.text("spans").withStyle(marked).rowSpan(2),
                        DocumentTableCell.text("a").withStyle(plain))
                .rowCells(DocumentTableCell.text("b").withStyle(plain)));

        assertThat(drawn.glyphs().get(0).x()).isCloseTo(place.startOf(width), within(0.01));
        assertThat(drawn.marks()).hasSize(1);
        assertThat(drawn.marks().get(0).x()).isCloseTo(place.startOf(width), within(0.01));
        assertThat(drawn.marks().get(0).width()).isCloseTo(width, within(0.01));
    }

    @Test
    void aLeftLineWithoutAMarkIsDrawnWithoutBeingMeasured() throws Exception {
        for (Place place : List.of(Place.DEFAULT, Place.LEFT, Place.TOP_LEFT, Place.BOTTOM_LEFT)) {
            assertThat(measuredWhileDrawing(place, DocumentTextDecoration.DEFAULT, "a\u2192b")).as("%s", place).isEmpty();
            assertThat(measuredWhileDrawing(place, DocumentTextDecoration.DEFAULT, EM_SPACE)).as("%s", place).isEmpty();
        }
    }

    @Test
    void aLeftLineWithAMarkIsMeasuredOnceForTheMark() throws Exception {
        for (DocumentTextDecoration mark : List.of(DocumentTextDecoration.UNDERLINE, DocumentTextDecoration.STRIKETHROUGH)) {
            assertThat(measuredWhileDrawing(Place.LEFT, mark, "a\u2192b")).as("%s", mark).containsExactly("a?b");
        }
    }

    @Test
    void aRightOrCentredLineIsMeasuredForItsPlaceAndAgainForItsMark() throws Exception {
        for (Place place : List.of(Place.CENTRE, Place.RIGHT, Place.TOP_RIGHT, Place.BOTTOM_RIGHT)) {
            assertThat(measuredWhileDrawing(place, DocumentTextDecoration.DEFAULT, "a\u2192b"))
                    .as("%s without a mark", place).containsExactly("a\u2192b");
            for (DocumentTextDecoration mark : List.of(DocumentTextDecoration.UNDERLINE,
                    DocumentTextDecoration.STRIKETHROUGH)) {
                assertThat(measuredWhileDrawing(place, mark, "a\u2192b"))
                        .as("%s %s", place, mark).containsExactly("a\u2192b", "a?b");
            }
        }
    }

    /** One cell, drawn without a mark, underlined and struck through. */
    private static void assertDrawn(Place place, FontName family, double tracking, TextDirection direction,
                                    String text, double placedWidth, double markWidth) throws Exception {
        double start = place.startOf(placedWidth);

        Drawn plain = draw(oneCell(text, style(place, family, DocumentTextDecoration.DEFAULT, tracking, direction)));
        assertThat(plain.glyphs().get(0).x()).as("start of the plain line").isCloseTo(start, within(0.01));
        assertThat(plain.marks()).as("marks of the plain line").isEmpty();

        for (DocumentTextDecoration decoration : List.of(DocumentTextDecoration.UNDERLINE,
                DocumentTextDecoration.STRIKETHROUGH)) {
            Drawn marked = draw(oneCell(text, style(place, family, decoration, tracking, direction)));
            assertThat(marked.glyphs().get(0).x()).as("start of the line, %s", decoration)
                    .isCloseTo(start, within(0.01));
            assertThat(marked.marks()).as("marks, %s", decoration).hasSize(1);
            Mark mark = marked.marks().get(0);
            assertThat(mark.x()).as("start of the mark, %s", decoration).isCloseTo(start, within(0.01));
            assertThat(mark.width()).as("length of the mark, %s", decoration).isCloseTo(markWidth, within(0.01));
            double baseline = marked.glyphs().get(0).y();
            if (decoration == DocumentTextDecoration.UNDERLINE) {
                assertThat(mark.y()).as("an underline is below the baseline").isLessThan(baseline);
            } else {
                assertThat(mark.y()).as("a strike-through is above the baseline").isGreaterThan(baseline);
            }
        }
    }

    /**
     * Draws one cell through the row handler with a font that notes what it is asked to
     * measure, and returns the texts in the order they were asked for.
     */
    private static List<String> measuredWhileDrawing(Place place, DocumentTextDecoration decoration, String text)
            throws Exception {
        PlacedFragment row;
        try (DocumentSession session = session()) {
            session.pageFlow(page -> page.addTable(
                    oneCell(text, style(place, FontName.HELVETICA, decoration, 0, null))));
            row = session.layoutGraph().fragments().stream()
                    .filter(fragment -> fragment.payload() instanceof TableRowFragmentPayload)
                    .findFirst().orElseThrow();
        }
        NotingFont font = new NotingFont();
        FontLibrary fonts = new FontLibrary();
        fonts.addFont(FontName.HELVETICA, PdfFont.class, font);
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(new PDRectangle(400, 200));
            document.addPage(page);
            try (PdfRenderSession session = new PdfRenderSession(document, List.of(page))) {
                new PdfTableRowFragmentRenderHandler().render(row, (TableRowFragmentPayload) row.payload(),
                        new PdfRenderEnvironment(document, fonts, session,
                                new PdfTrackedFontResources(document), new PdfTextLayer(document)));
            }
            assertThat(tokens(page)).as("the line reached the page")
                    .anyMatch(token -> token instanceof Operator operator && operator.getName().equals("Tj"));
        }
        return font.measured;
    }

    /** Helvetica that keeps the texts whose width it was asked for. */
    private static final class NotingFont extends PdfFont {
        private final List<String> measured = new ArrayList<>();

        private NotingFont() {
            super(helvetica(), helvetica(), helvetica(), helvetica());
        }

        @Override
        public double getTextWidth(TextStyle style, String text) {
            measured.add(text);
            return super.getTextWidth(style, text);
        }
    }

    private static PDFont helvetica() {
        return new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    }

    private static double widthInHelvetica(String text) throws IOException {
        return helvetica().getStringWidth(text) / 1000 * SIZE;
    }

    /** The advance of {@code text} in a bundled font file, read without GraphCompose. */
    private static double widthIn(String resource, String text) throws IOException {
        try (PDDocument document = new PDDocument();
             InputStream file = PdfTableTextWidthTest.class.getResourceAsStream(resource)) {
            return PDType0Font.load(document, file).getStringWidth(text) / 1000 * SIZE;
        }
    }

    private static DocumentTableStyle style(Place place, FontName family, DocumentTextDecoration decoration,
                                            double tracking, TextDirection direction) {
        DocumentTableStyle.Builder style = DocumentTableStyle.builder()
                .textStyle(DocumentTextStyle.builder().fontName(family).size(SIZE).decoration(decoration)
                        .letterSpacing(DocumentLetterSpacing.points(tracking)).build())
                .padding(DocumentInsets.of(PADDING))
                .textAnchor(place.anchor);
        return direction == null ? style.build() : style.direction(direction).build();
    }

    private static Consumer<TableBuilder> oneCell(String text, DocumentTableStyle style) {
        return table -> table.columns(DocumentTableColumn.fixed(COLUMN))
                .rowCells(DocumentTableCell.text(text).withStyle(style));
    }

    private static DocumentSession session() {
        return GraphCompose.document().pageSize(400, 200).margin(DocumentInsets.of(MARGIN))
                .registerFontFamily(FontFamilyDefinition.classpath(LATO_WITH_FALLBACK, LATO)
                        .fallback(FontName.GOTHIC_A1).build())
                .create();
    }

    private static Drawn draw(Consumer<TableBuilder> table) throws Exception {
        byte[] pdf;
        try (DocumentSession session = session()) {
            session.pageFlow(page -> page.addTable(table));
            pdf = session.toPdfBytes();
        }
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return new Drawn(DrawnPen.placements(pdf), marks(document.getPage(0)));
        }
    }

    private static List<Mark> marks(PDPage page) throws IOException {
        List<Mark> marks = new ArrayList<>();
        List<Object> tokens = tokens(page);
        for (int index = 0; index < tokens.size(); index++) {
            if (tokens.get(index) instanceof Operator operator && operator.getName().equals("re")
                    && number(tokens.get(index - 1)) < 1) {
                assertThat(tokens.get(index + 1)).as("the mark is filled")
                        .isInstanceOfSatisfying(Operator.class, next -> assertThat(next.getName()).isEqualTo("f"));
                marks.add(new Mark(number(tokens.get(index - 4)), number(tokens.get(index - 3)),
                        number(tokens.get(index - 2))));
            }
        }
        return marks;
    }

    private static List<Object> tokens(PDPage page) throws IOException {
        return new PDFStreamParser(page).parse();
    }

    private static double number(Object token) {
        return ((COSNumber) token).floatValue();
    }

    private record Mark(double x, double y, double width) {
    }

    private record Drawn(List<DrawnPen.Placement> glyphs, List<Mark> marks) {
    }
}
