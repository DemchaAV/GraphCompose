package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.backend.fixed.pdf.handlers.PdfTableRowFragmentRenderHandler;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.payloads.TableRowFragmentPayload;
import com.demcha.compose.document.node.TextDirection;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.document.table.DocumentTableCell;
import com.demcha.compose.document.table.DocumentTableColumn;
import com.demcha.compose.document.table.DocumentTableStyle;
import com.demcha.compose.document.table.DocumentTableTextAnchor;
import com.demcha.compose.engine.components.content.table.TableResolvedCell;
import com.demcha.compose.engine.components.content.text.TextDecoration;
import com.demcha.compose.engine.components.content.text.TextStyle;
import com.demcha.compose.engine.render.pdf.PdfFont;
import com.demcha.compose.font.DefaultFonts;
import com.demcha.compose.font.FontFamilyDefinition;
import com.demcha.compose.font.FontName;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFontDescriptor;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * A table cell whose text is drawn partly in a taller fallback face is drawn inside its
 * padding: layout grows the cell's line to the tallest face its lines are drawn in, and
 * the PDF stands each line on the largest descent among the same faces, so an Amiri word
 * in a Helvetica cell neither crosses the row border nor reaches into the row above or
 * below. A header repeated on later pages grows alike, and rows follow the grown heights.
 * A table whose cells their own family draws is drawn byte for byte as without a chain.
 */
class PdfTableCellFallbackLineTest {

    private static final String ARABIC = "العربية";
    private static final String KANA = "かな";
    private static final double PADDING = 4;
    private static final double MARGIN = 24;
    private static final List<FontFamilyDefinition> CHAINED =
            List.of(helveticaFallingBackTo(FontName.AMIRI, FontName.GOTHIC_A1));
    private static final DocumentTextStyle HELVETICA_12 =
            DocumentTextStyle.builder().fontName(FontName.HELVETICA).size(12).build();

    @Test
    void aCellWithFallbackTextGrowsItsRowAndKeepsItsGlyphsInsideItsPadding() throws Exception {
        Consumer<PageFlowBuilder> content = page -> page.addTable(table -> table
                .columns(DocumentTableColumn.fixed(200), DocumentTableColumn.fixed(200))
                .defaultCellStyle(style(DocumentTableTextAnchor.CENTER_LEFT, null))
                .row("Latin " + ARABIC + " " + KANA, "Latin")
                .row("Latin", "Latin"));
        Laid chained = layOut(true, content);
        Laid plain = layOut(false, content);

        assertThat(chained.rows().get(0).height()).isGreaterThan(plain.rows().get(0).height());
        assertThat(chained.rows().get(1).height()).isEqualTo(plain.rows().get(1).height());
        assertThat(chained.rows().get(0).cells().get(0).lineHeight()).isCloseTo(amiriLineHeight(), within(1e-9));
        assertThat(chained.rows().get(0).cells().get(1).lineHeight())
                .as("the other cell of the row keeps its own line")
                .isEqualTo(plain.rows().get(0).cells().get(1).lineHeight());
        assertGlyphsInsideTheirCells(chained);
        assertThat(chained.glyphs()).anySatisfy(glyph -> assertThat(glyph.font()).contains("Amiri"));
        assertThat(chained.glyphs()).anySatisfy(glyph -> assertThat(glyph.font()).contains("Gothic"));
    }

    @Test
    void aRightAlignedRightToLeftCellKeepsItsGlyphsInsideItsPadding() throws Exception {
        Laid chained = layOut(true, page -> page.addTable(table -> table
                .columns(DocumentTableColumn.fixed(300))
                .defaultCellStyle(style(DocumentTableTextAnchor.CENTER_RIGHT, TextDirection.RTL))
                .row(ARABIC + " Latin")));

        assertGlyphsInsideTheirCells(chained);
        double right = chained.glyphs().stream().mapToDouble(glyph -> glyph.x() + glyph.width()).max().orElseThrow();
        assertThat(right).isCloseTo(MARGIN + 300 - PADDING, within(0.05));
    }

    @Test
    void aBottomAnchoredCellStandsItsTallestFaceOnItsPadding() throws Exception {
        Laid chained = layOut(true, page -> page.addTable(table -> table
                .columns(DocumentTableColumn.fixed(300))
                .defaultCellStyle(style(DocumentTableTextAnchor.BOTTOM_LEFT, null))
                .row("Latin " + ARABIC)));
        Box inner = chained.innerBoxes().get(0);

        double amiriBottom = chained.glyphs().stream().filter(glyph -> glyph.font().contains("Amiri"))
                .mapToDouble(Glyph::bottom).min().orElseThrow();
        assertThat(amiriBottom).isCloseTo(inner.bottom(), within(1e-3));
    }

    @Test
    void aTopAnchoredCellHangsItsTallestFaceFromItsPaddingAndStacksItsLinesAtTheGrownHeight() throws Exception {
        Laid chained = layOut(true, page -> page.addTable(table -> table
                .columns(DocumentTableColumn.fixed(300))
                .defaultCellStyle(style(DocumentTableTextAnchor.TOP_LEFT, null))
                .rowCells(DocumentTableCell.lines("Latin " + ARABIC, "Latin only", "Latin again"))));
        Box inner = chained.innerBoxes().get(0);

        double amiriTop = chained.glyphs().stream().filter(glyph -> glyph.font().contains("Amiri"))
                .mapToDouble(Glyph::top).max().orElseThrow();
        assertThat(amiriTop).as("Amiri draws no leading above its ascent").isCloseTo(inner.top(), within(1e-3));
        List<Double> baselines = chained.glyphs().stream().map(Glyph::baseline).distinct().sorted().toList();
        assertThat(baselines).hasSize(3);
        assertThat(baselines.get(1) - baselines.get(0)).isCloseTo(amiriLineHeight(), within(1e-3));
        assertThat(baselines.get(2) - baselines.get(1)).isCloseTo(amiriLineHeight(), within(1e-3));
        assertGlyphsInsideTheirCells(chained);
    }

    @Test
    void aRepeatedHeaderWithFallbackTextGrowsOnEveryPageAndRowsFollowTheGrownHeights() throws Exception {
        Consumer<PageFlowBuilder> content = page -> page.addTable(table -> {
            table.columns(DocumentTableColumn.fixed(300))
                    .defaultCellStyle(style(DocumentTableTextAnchor.CENTER_LEFT, null))
                    .header("Head " + ARABIC)
                    .repeatHeader();
            for (int i = 0; i < 30; i++) {
                table.row("Row " + i + (i % 3 == 0 ? " " + ARABIC : ""));
            }
        });
        Laid chained = layOut(true, content);
        Laid plain = layOut(false, content);

        assertThat(chained.pages()).isGreaterThan(plain.pages());
        List<Row> headers = chained.rows().stream().filter(row -> row.cells().get(0).lines().get(0).startsWith("Head")).toList();
        assertThat(headers).hasSize(chained.pages());
        assertThat(headers).allSatisfy(header -> assertThat(header.height()).isEqualTo(headers.get(0).height()));
        assertThat(headers.get(0).cells().get(0).lineHeight()).isCloseTo(amiriLineHeight(), within(1e-9));
        for (int i = 1; i < chained.rows().size(); i++) {
            Row above = chained.rows().get(i - 1);
            Row row = chained.rows().get(i);
            if (row.page() == above.page()) {
                assertThat(row.y() + row.height()).as("row %d meets the row above it", i)
                        .isCloseTo(above.y(), within(1e-6));
            }
        }
        assertGlyphsInsideTheirCells(chained);
    }

    @Test
    void aTableItsOwnFamilyDrawsIsTheSameBytesWithAndWithoutAChain() throws Exception {
        Consumer<PageFlowBuilder> content = page -> page.addTable(table -> table
                .columns(DocumentTableColumn.fixed(200), DocumentTableColumn.fixed(200))
                .defaultCellStyle(style(DocumentTableTextAnchor.CENTER_LEFT, null))
                .header("Head", "Amount")
                .rowCells(DocumentTableCell.lines("Latin one", "Latin two"), DocumentTableCell.text("12.00")));

        assertThat(layOut(true, content).pdf()).isEqualTo(layOut(false, content).pdf());
    }

    @Test
    void aCellBuiltWithoutALineHeightPlacesItsFallbackTextAsLayoutDoes() throws Exception {
        PlacedFragment fragment = layOut(true, page -> page.addTable(table -> table
                .columns(DocumentTableColumn.fixed(300))
                .defaultCellStyle(style(DocumentTableTextAnchor.CENTER_LEFT, null))
                .row("Latin " + ARABIC))).rowFragments().get(0);
        TableRowFragmentPayload measured = (TableRowFragmentPayload) fragment.payload();
        TableResolvedCell cell = measured.cells().get(0);
        TableResolvedCell unmeasured = new TableResolvedCell(cell.name(), cell.x(), cell.width(), cell.height(),
                cell.yOffset(), cell.lines(), cell.style(), cell.fillInsets(), cell.borderSides(), Double.NaN);
        PlacedFragment lower = new PlacedFragment(fragment.path(), fragment.fragmentIndex(), fragment.pageIndex(),
                fragment.x(), fragment.y() - 100, fragment.width(), fragment.height(),
                fragment.margin(), fragment.padding(), fragment.payload());

        byte[] pdf;
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(new PDRectangle(600, 400));
            document.addPage(page);
            try (PdfRenderSession session = new PdfRenderSession(document, List.of(page))) {
                PdfRenderEnvironment environment = new PdfRenderEnvironment(document,
                        PdfFontLibraryFactory.library(document, CHAINED), session,
                        new PdfTrackedFontResources(document), new PdfTextLayer(document));
                PdfTableRowFragmentRenderHandler handler = new PdfTableRowFragmentRenderHandler();
                handler.render(fragment, measured, environment);
                handler.render(lower, new TableRowFragmentPayload(List.of(unmeasured),
                        measured.startsPageFragment(), null, null), environment);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            pdf = out.toByteArray();
        }
        List<Double> amiriBaselines = glyphs(pdf).stream().filter(glyph -> glyph.font().contains("Amiri"))
                .map(Glyph::baseline).distinct().sorted().toList();

        assertThat(amiriBaselines).hasSize(2);
        assertThat(amiriBaselines.get(1) - amiriBaselines.get(0)).isCloseTo(100, within(1e-3));
    }

    private static DocumentTableStyle style(DocumentTableTextAnchor anchor, TextDirection direction) {
        return DocumentTableStyle.builder().textStyle(HELVETICA_12).padding(DocumentInsets.of(PADDING))
                .textAnchor(anchor).direction(direction).build();
    }

    /** Amiri's ascent, descent and leading at 12pt, from the face the PDF draws with. */
    private static double amiriLineHeight() throws IOException {
        try (PDDocument document = new PDDocument()) {
            return PdfFontLibraryFactory.library(document, CHAINED)
                    .getFont(FontName.AMIRI, PdfFont.class).orElseThrow()
                    .getLineHeight(new TextStyle(FontName.AMIRI, 12, TextDecoration.DEFAULT, Color.BLACK));
        }
    }

    /** Every glyph's face box — its ascent above and descent below the baseline — inside its cell's padding. */
    private static void assertGlyphsInsideTheirCells(Laid laid) {
        assertThat(laid.glyphs()).as("glyphs drawn").isNotEmpty();
        for (Glyph glyph : laid.glyphs()) {
            double centre = glyph.x() + glyph.width() / 2;
            Box box = laid.innerBoxes().stream()
                    .filter(inner -> inner.page() == glyph.page()
                            && centre >= inner.left() && centre <= inner.right()
                            && glyph.baseline() >= inner.bottom() - PADDING && glyph.baseline() <= inner.top() + PADDING)
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("no cell holds '" + glyph.unicode() + "'"));
            assertThat(glyph.top()).as("top of '%s' in %s", glyph.unicode(), glyph.font())
                    .isLessThanOrEqualTo(box.top() + 1e-3);
            assertThat(glyph.bottom()).as("bottom of '%s' in %s", glyph.unicode(), glyph.font())
                    .isGreaterThanOrEqualTo(box.bottom() - 1e-3);
        }
    }

    private static Laid layOut(boolean chained, Consumer<PageFlowBuilder> content) throws Exception {
        GraphCompose.DocumentBuilder builder = GraphCompose.document().pageSize(600, 400).margin(DocumentInsets.of(MARGIN));
        if (chained) {
            CHAINED.forEach(builder::registerFontFamily);
        }
        List<PlacedFragment> fragments = new ArrayList<>();
        byte[] pdf;
        try (DocumentSession session = builder.create()) {
            session.pageFlow(content);
            for (PlacedFragment fragment : session.layoutGraph().fragments()) {
                if (fragment.payload() instanceof TableRowFragmentPayload) {
                    fragments.add(fragment);
                }
            }
            pdf = session.render(PdfFixedLayoutBackend.builder().deterministic(true).build());
        }
        List<Row> rows = new ArrayList<>();
        List<Box> boxes = new ArrayList<>();
        for (PlacedFragment fragment : fragments) {
            TableRowFragmentPayload payload = (TableRowFragmentPayload) fragment.payload();
            rows.add(new Row(fragment.pageIndex(), fragment.y(), fragment.height(), payload.cells()));
            for (TableResolvedCell cell : payload.cells()) {
                double left = fragment.x() + cell.x() + PADDING;
                double bottom = fragment.y() + cell.yOffset() + PADDING;
                boxes.add(new Box(fragment.pageIndex(), left, bottom,
                        left + cell.width() - 2 * PADDING, bottom + cell.height() - 2 * PADDING));
            }
        }
        int pages;
        try (PDDocument document = Loader.loadPDF(pdf)) {
            pages = document.getNumberOfPages();
        }
        return new Laid(List.copyOf(fragments), List.copyOf(rows), List.copyOf(boxes), glyphs(pdf), pages, pdf);
    }

    private static List<Glyph> glyphs(byte[] pdf) throws IOException {
        List<Glyph> glyphs = new ArrayList<>();
        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDFTextStripper stripper = new PDFTextStripper() {
                @Override
                protected void processTextPosition(TextPosition position) {
                    if (position.getUnicode().isBlank()) {
                        return;
                    }
                    double baseline = getCurrentPage().getMediaBox().getHeight() - position.getYDirAdj();
                    PDFontDescriptor descriptor = position.getFont().getFontDescriptor();
                    double scale = position.getFontSizeInPt() / 1000.0;
                    glyphs.add(new Glyph(getCurrentPageNo() - 1, position.getUnicode(), position.getFont().getName(),
                            position.getXDirAdj(), position.getWidthDirAdj(), baseline,
                            baseline + descriptor.getAscent() * scale, baseline + descriptor.getDescent() * scale));
                }
            };
            stripper.getText(document);
        }
        return List.copyOf(glyphs);
    }

    private static FontFamilyDefinition helveticaFallingBackTo(FontName... chain) {
        return DefaultFonts.standardFamilies().stream()
                .filter(definition -> definition.name().equals(FontName.HELVETICA))
                .findFirst()
                .orElseThrow()
                .withFallbacks(List.of(chain));
    }

    private record Glyph(int page, String unicode, String font, double x, double width,
                         double baseline, double top, double bottom) {
    }

    private record Box(int page, double left, double bottom, double right, double top) {
    }

    private record Row(int page, double y, double height, List<TableResolvedCell> cells) {
    }

    private record Laid(List<PlacedFragment> rowFragments, List<Row> rows, List<Box> innerBoxes,
                        List<Glyph> glyphs, int pages, byte[] pdf) {
    }
}
