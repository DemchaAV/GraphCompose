package com.demcha.compose.document.api;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.backend.fixed.pptx.PptxFixedLayoutBackend;
import com.demcha.compose.document.backend.semantic.docx.DocxSemanticBackend;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.dsl.ParagraphBuilder;
import com.demcha.compose.document.dsl.RichText;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.payloads.ParagraphFragmentPayload;
import com.demcha.compose.document.layout.payloads.ParagraphLine;
import com.demcha.compose.document.layout.payloads.ParagraphTextSpan;
import com.demcha.compose.document.node.DocumentLinkOptions;
import com.demcha.compose.document.node.TextDirection;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextDecoration;
import com.demcha.compose.document.style.DocumentTextIndent;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.engine.components.content.text.TextDecoration;
import com.demcha.compose.font.FontName;
import com.demcha.compose.testing.layout.LayoutSnapshotAssertions;
import com.demcha.compose.testing.visual.PdfVisualRegression;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFShape;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.apache.poi.xslf.usermodel.XSLFTextParagraph;
import org.apache.poi.xslf.usermodel.XSLFTextShape;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * A line break inside a rich-text run breaks the line, exactly as the same
 * line break does in plain paragraph text.
 *
 * <p>Plain text and inline runs are laid out by two different paths. The plain
 * path splits the text at its line breaks first and then removes the remaining
 * control characters from each line; the inline path removed them first, and a
 * line break is one of them, so the split that followed never saw it and
 * {@code "First." + "\n" + "Second."} drew as one line, {@code "First.Second."}.</p>
 *
 * <p>Most cases below therefore hold the rich paragraph to the plain one written
 * with the same characters: the same lines, at the same positions on the same
 * pages. The cases plain text cannot express — a style or a link carried across
 * the break, a chip — are asserted on their own.</p>
 */
class RichTextNewlineTest {

    private static final double EPS = 0.001;
    private static final DocumentColor INK = DocumentColor.rgb(28, 32, 44);
    private static final DocumentTextStyle BODY = DocumentTextStyle.builder()
            .fontName(FontName.LATO).size(11).color(INK).build();
    private static final DocumentTextStyle HEBREW = DocumentTextStyle.builder()
            .fontName(FontName.DAVID_LIBRE).size(13).color(INK).build();

    // --- the same lines as plain text -------------------------------------

    @Test
    void aLineBreakInARunOfItsOwnBreaksTheLine() throws Exception {
        Laid rich = assertSameAsPlainText("First.\nSecond.", r -> r.plain("First.").plain("\n").plain("Second."));

        assertThat(rich.rowTexts()).containsExactly("First.", "Second.");
    }

    @Test
    void aLineBreakInsideAtTheStartOrAtTheEndOfARunBreaksTheLine() throws Exception {
        assertThat(assertSameAsPlainText("First.\nSecond.", r -> r.plain("First.\nSecond.")).rowTexts())
                .as("inside a run").containsExactly("First.", "Second.");
        assertThat(assertSameAsPlainText("First.\nSecond.", r -> r.plain("First.").plain("\nSecond.")).rowTexts())
                .as("at the start of a run").containsExactly("First.", "Second.");
        assertThat(assertSameAsPlainText("First.\nSecond.", r -> r.plain("First.\n").plain("Second.")).rowTexts())
                .as("at the end of a run").containsExactly("First.", "Second.");
    }

    @Test
    void twoLineBreaksLeaveAnEmptyLine() throws Exception {
        Laid rich = assertSameAsPlainText("First.\n\nSecond.", r -> r.plain("First.\n\nSecond."));

        assertThat(rich.lineTexts()).containsExactly("First.", "", "Second.");
        Laid single = laid(p -> p.rich(r -> r.plain("First.\nSecond.")));
        double oneStep = single.rows().get(1).y() - single.rows().get(0).y();
        assertThat(rich.rows().get(1).y() - rich.rows().get(0).y())
                .as("the empty line takes a line's height")
                .isEqualTo(2 * oneStep, within(EPS));
    }

    @Test
    void aParagraphHoldingOnlyALineBreakIsTwoEmptyLines() throws Exception {
        Laid rich = assertSameAsPlainText("\n", r -> r.plain("\n"));

        assertThat(rich.lineTexts()).containsExactly("", "");
    }

    @Test
    void windowsAndClassicMacLineEndingsAreOneBreakEach() throws Exception {
        assertThat(assertSameAsPlainText("First.\r\nSecond.", r -> r.plain("First.\r\nSecond.")).lineTexts())
                .containsExactly("First.", "Second.");
        assertThat(assertSameAsPlainText("First.\rSecond.", r -> r.plain("First.\rSecond.")).lineTexts())
                .containsExactly("First.", "Second.");
    }

    @Test
    void anotherControlCharacterIsStillRemoved() throws Exception {
        Laid rich = assertSameAsPlainText("Fir\u0007st.\nSec\u0000ond.", r -> r.plain("Fir\u0007st.\nSec\u0000ond."));

        assertThat(rich.rowTexts()).containsExactly("First.", "Second.");
    }

    @Test
    void theTextAfterABreakWrapsOnItsOwn() throws Exception {
        String text = "Go.\nThe text after the break is long enough to wrap twice in this column.";
        Laid rich = assertSameAsPlainText(text, 150, 300, r -> r.plain(text));

        assertThat(rich.rowTexts().get(0)).isEqualTo("Go.");
        assertThat(rich.rowTexts()).hasSizeGreaterThanOrEqualTo(3);
    }

    @Test
    void aPageBreakCanFallBetweenTheTwoLines() throws Exception {
        // A page with room for one line only: the second line opens the next page.
        Laid rich = assertSameAsPlainText("First.\nSecond.", 200, 56, r -> r.plain("First.").plain("\n").plain("Second."));

        assertThat(rich.rows()).extracting(Row::page).containsExactly(0, 1);
        assertThat(rich.rowTexts()).containsExactly("First.", "Second.");
    }

    @Test
    void aRightToLeftParagraphBreaksTheSameWay() throws Exception {
        // The two paths hand a right-to-left line to the page differently — plain text
        // as one string, inline runs one span per word — so the text a PDF reader
        // recovers from a line differs in order and spacing even without a break, and
        // is compared here as the letters it holds. Where each line sits is not
        // allowed to differ.
        Laid rich = assertSameAsPlainText("שלום עולם\nשנה טובה", 300, 200, HEBREW, TextDirection.RTL, false,
                r -> r.plain("שלום עולם").plain("\n").plain("שנה טובה"));

        assertThat(rich.lineTexts()).containsExactly("שלום עולם", "שנה טובה");
        assertThat(rich.rows()).hasSize(2);
    }

    @Test
    void theLineAfterABreakTakesTheIndentOfALineAfterABreakInPlainText() throws Exception {
        // A bulleted paragraph: the line after the break is a new logical line, and the
        // indent strategy decides whether it opens under the bullet's text.
        for (DocumentTextIndent indent : List.of(DocumentTextIndent.FROM_SECOND_LINE, DocumentTextIndent.ALL_LINES)) {
            Laid rich = assertSameAsPlainText("First.\nSecond.", 300, 200, BODY, null, true,
                    p -> p.bulletOffset("• ").indentStrategy(indent),
                    r -> r.plain("First.").plain("\n").plain("Second."));

            assertThat(rich.rows()).as("%s", indent).hasSize(2);
            assertThat(rich.rows().get(1).text()).as("%s", indent).endsWith("Second.");
        }
    }

    @Test
    void autoSizeGivesABrokenRunTheSizePlainTextGets() throws Exception {
        // Auto-size picks the largest size at which the paragraph is one line. A line
        // break makes it two lines at every size, so both take the smallest size.
        Laid plain = laid(136, 200, BODY, null, p -> p.autoSize(24, 8).text("Short\nShort"));
        Laid rich = laid(136, 200, BODY, null, p -> p.autoSize(24, 8).rich(r -> r.plain("Short\nShort")));

        assertThat(plain.spanSizes()).as("plain text").containsExactly(8.0, 8.0);
        assertThat(rich.spanSizes()).as("rich text").containsExactly(8.0, 8.0);
        assertThat(rich.fragmentHeights()).as("the paragraph's height")
                .usingElementComparator((a, b) -> Math.abs(a - b) <= EPS ? 0 : Double.compare(a, b))
                .isEqualTo(plain.fragmentHeights());
        assertThat(rich.rows()).extracting(Row::y)
                .usingElementComparator((a, b) -> Math.abs(a - b) <= EPS ? 0 : Double.compare(a, b))
                .isEqualTo(plain.rows().stream().map(Row::y).toList());
    }

    // --- what plain text cannot say -----------------------------------------

    @Test
    void aStyleAndALinkCarryOnBothSidesOfTheBreak() throws Exception {
        Laid rich = laid(p -> p.rich(r -> r
                .bold("Bold before\nbold after")
                .plain("\n")
                .link("Link before\nlink after", "https://example.com/newline")));

        assertThat(rich.lineTexts()).containsExactly("Bold before", "bold after", "Link before", "link after");
        List<List<ParagraphTextSpan>> spans = rich.lineSpans();
        for (int line = 0; line < 2; line++) {
            assertThat(spans.get(line)).as("line %d", line).isNotEmpty().allSatisfy(span ->
                    assertThat(span.textStyle().decoration()).isEqualTo(TextDecoration.BOLD));
        }
        for (int line = 2; line < 4; line++) {
            assertThat(spans.get(line)).as("line %d", line).isNotEmpty().allSatisfy(span ->
                    assertThat(span.linkTarget()).as(span.text()).isNotNull());
        }

        // And the page links both lines of the link, each where it is drawn.
        List<PDRectangle> links = rich.linkRects();
        for (Row row : rich.rows().subList(2, 4)) {
            assertThat(links)
                    .as("a link annotation over \"%s\"", row.text())
                    .anySatisfy(rect -> assertThat(rich.pageHeight() - row.y())
                            .isBetween((double) rect.getLowerLeftY() - EPS, (double) rect.getUpperRightY() + EPS));
        }
        assertThat(rich.rows().subList(0, 2))
                .as("and nothing links the bold lines")
                .allSatisfy(row -> assertThat(links).noneSatisfy(rect -> assertThat(rich.pageHeight() - row.y())
                        .isBetween((double) rect.getLowerLeftY(), (double) rect.getUpperRightY())));
    }

    @Test
    void aChipStillTurnsItsLineBreakIntoASpace() throws Exception {
        Laid rich = laid(p -> p.rich(r -> r
                .plain("Status: ")
                .chip("in\nreview", INK, DocumentColor.rgb(230, 232, 240))));

        assertThat(rich.lineTexts()).containsExactly("Status: in review");
        assertThat(rich.rows()).hasSize(1);
    }

    // --- the other backends ---------------------------------------------------

    @Test
    void wordGetsOneBreakPerLineBreak() throws Exception {
        assertThat(docxBreaks(r -> r.plain("First.").plain("\n").plain("Second."))).isEqualTo(1);
        assertThat(docxBreaks(r -> r.plain("First.\nSecond."))).isEqualTo(1);
        assertThat(docxBreaks(r -> r.plain("First.\r\nSecond."))).isEqualTo(1);
        assertThat(docxBreaks(r -> r.plain("First.\n\nSecond."))).isEqualTo(2);
    }

    @Test
    void powerPointDrawsTwoLines() throws Exception {
        byte[] pptx = export(session -> session.render(new PptxFixedLayoutBackend()),
                p -> p.rich(r -> r.plain("First.").plain("\n").plain("Second.")));

        List<String> drawn = pptxLines(pptx);
        assertThat(drawn).as("each line drawn on its own").contains("First.", "Second.");
        assertThat(drawn).noneMatch(line -> line.contains("First.Second."));
    }

    // --- the baselines --------------------------------------------------------

    /**
     * The layout snapshot pins each paragraph's box, so a paragraph that loses or
     * gains a line names itself; the picture shows the lines inside the box.
     *
     * <p>Every run on the sheet names a bundled face, so the PDF embeds every font
     * it draws with and the baseline rasterises the same on every host.</p>
     */
    @Test
    void theSheetHoldsItsLayoutAndItsPicture() throws Exception {
        DocumentTextStyle bold = DocumentTextStyle.builder()
                .fontName(FontName.LATO).size(11).color(INK).decoration(DocumentTextDecoration.BOLD).build();
        try (DocumentSession document = GraphCompose.document()
                .pageSize(300, 330)
                .margin(DocumentInsets.of(18))
                .create()) {
            document.pageFlow(page -> page
                    .name("RichTextNewlineSheet")
                    .spacing(10)
                    .addParagraph(p -> p.name("OwnRun").textStyle(BODY)
                            .rich(r -> r.plain("A run of its own:").plain("\n").plain("the next line.")))
                    .addParagraph(p -> p.name("InsideARun").textStyle(BODY)
                            .rich(r -> r.plain("Inside a run,\nand at its end.\n").plain("Then the next run.")))
                    .addParagraph(p -> p.name("EmptyLine").textStyle(BODY)
                            .rich(r -> r.plain("Two breaks\n\nleave an empty line.")))
                    .addParagraph(p -> p.name("StyleAndLink").textStyle(BODY)
                            .rich(r -> r.style("Bold before\nbold after", bold).plain("\n")
                                    .with("Link before\nlink after", BODY,
                                            new DocumentLinkOptions("https://example.com/newline"))))
                    .addParagraph(p -> p.name("Chip").textStyle(BODY)
                            .rich(r -> r.plain("A chip stays one line: ")
                                    .highlight("in\nreview", BODY, DocumentColor.rgb(230, 232, 240), 3,
                                            DocumentInsets.symmetric(1, 4))))
                    .addParagraph(p -> p.name("RightToLeft").textStyle(HEBREW).direction(TextDirection.RTL)
                            .rich(r -> r.plain("שלום עולם").plain("\n").plain("שנה טובה"))));

            LayoutSnapshotAssertions.assertMatches(document, "rich-text-newline/sheet");
            byte[] pdf = document.toPdfBytes();
            assertEveryFontIsEmbedded(pdf);
            PdfVisualRegression.standard()
                    .perPixelTolerance(6)
                    .mismatchedPixelBudget(300L * 330 / 70)
                    .assertMatchesBaseline("rich-text-newline", pdf);
        }
    }

    private static void assertEveryFontIsEmbedded(byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDResources resources = document.getPage(0).getResources();
            for (COSName name : resources.getFontNames()) {
                PDFont font = resources.getFont(name);
                assertThat(font.isEmbedded())
                        .as("%s must be embedded, or this baseline is host-specific", font.getName())
                        .isTrue();
            }
        }
    }

    // --- helpers ----------------------------------------------------------------

    private static Laid assertSameAsPlainText(String plain, Consumer<RichText> rich) throws Exception {
        return assertSameAsPlainText(plain, 300, 200, rich);
    }

    private static Laid assertSameAsPlainText(String plain, double width, double height,
                                              Consumer<RichText> rich) throws Exception {
        return assertSameAsPlainText(plain, width, height, BODY, null, true, rich);
    }

    /**
     * Lays the same characters out once as plain text and once as rich text, and
     * requires the same lines at the same places on the same pages.
     *
     * @param drawnInOrder whether each drawn line must also read back as the same
     *                     text; when {@code false} it must hold the same letters
     */
    private static Laid assertSameAsPlainText(String plain, double width, double height,
                                              DocumentTextStyle style, TextDirection direction,
                                              boolean drawnInOrder,
                                              Consumer<RichText> rich) throws Exception {
        return assertSameAsPlainText(plain, width, height, style, direction, drawnInOrder, p -> { }, rich);
    }

    /**
     * @param setup what both paragraphs share besides their text: an indent, a bullet
     */
    private static Laid assertSameAsPlainText(String plain, double width, double height,
                                              DocumentTextStyle style, TextDirection direction,
                                              boolean drawnInOrder,
                                              Consumer<ParagraphBuilder> setup,
                                              Consumer<RichText> rich) throws Exception {
        Laid expected = laid(width, height, style, direction, p -> setup.accept(p.text(plain)));
        Laid actual = laid(width, height, style, direction, p -> setup.accept(p.rich(rich)));

        assertThat(actual.lineTexts()).as("the laid-out lines").isEqualTo(expected.lineTexts());
        assertThat(actual.fragmentHeights()).as("the paragraph's height on each page")
                .usingElementComparator((a, b) -> Math.abs(a - b) <= EPS ? 0 : Double.compare(a, b))
                .isEqualTo(expected.fragmentHeights());
        assertThat(actual.rows()).as("the drawn lines").hasSameSizeAs(expected.rows());
        for (int index = 0; index < expected.rows().size(); index++) {
            Row want = expected.rows().get(index);
            Row got = actual.rows().get(index);
            assertThat(got.page()).as("row %d page", index).isEqualTo(want.page());
            if (drawnInOrder) {
                assertThat(got.text()).as("row %d text", index).isEqualTo(want.text());
            } else {
                assertThat(letters(got.text())).as("row %d letters", index).isEqualTo(letters(want.text()));
            }
            assertThat(got.x()).as("row %d x", index).isEqualTo(want.x(), within(EPS));
            assertThat(got.y()).as("row %d y", index).isEqualTo(want.y(), within(EPS));
        }
        return actual;
    }

    /** The letters of a drawn line in code-point order, without its spaces. */
    private static String letters(String text) {
        return text.codePoints()
                .filter(codePoint -> !Character.isWhitespace(codePoint) && !Character.isSpaceChar(codePoint))
                .sorted()
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
                .toString();
    }

    private static Laid laid(Consumer<ParagraphBuilder> paragraph) throws Exception {
        return laid(300, 200, BODY, null, paragraph);
    }

    private static Laid laid(double width, double height, DocumentTextStyle style, TextDirection direction,
                             Consumer<ParagraphBuilder> paragraph) throws Exception {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(width, height)
                .margin(DocumentInsets.of(18))
                .create()) {
            session.pageFlow(page -> page.addParagraph(p -> {
                p.textStyle(style);
                if (direction != null) {
                    p.direction(direction);
                }
                paragraph.accept(p);
            }));
            List<PlacedFragment> fragments = session.layoutGraph().fragments().stream()
                    .filter(f -> f.payload() instanceof ParagraphFragmentPayload)
                    .toList();
            return new Laid(fragments, session.toPdfBytes(), height);
        }
    }

    private static int docxBreaks(Consumer<RichText> rich) throws Exception {
        byte[] docx = export(session -> session.export(new DocxSemanticBackend()), p -> p.rich(rich));
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(docx))) {
            XWPFParagraph paragraph = document.getParagraphs().stream()
                    .filter(candidate -> candidate.getText().contains("First."))
                    .findFirst()
                    .orElseThrow();
            String xml = paragraph.getCTP().xmlText();
            assertThat(xml).as("no line break left inside a text element").doesNotContain("\n").doesNotContain("\r");
            return xml.split("<w:br/>", -1).length - 1;
        }
    }

    @FunctionalInterface
    private interface Export {
        byte[] from(DocumentSession session) throws Exception;
    }

    private static byte[] export(Export export, Consumer<ParagraphBuilder> paragraph) throws Exception {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(300, 200)
                .margin(DocumentInsets.of(18))
                .create()) {
            session.pageFlow(page -> page.addParagraph(p -> {
                p.textStyle(BODY);
                paragraph.accept(p);
            }));
            return export.from(session);
        }
    }

    private static List<String> pptxLines(byte[] pptx) throws IOException {
        List<String> lines = new ArrayList<>();
        try (XMLSlideShow show = new XMLSlideShow(new ByteArrayInputStream(pptx))) {
            for (XSLFSlide slide : show.getSlides()) {
                for (XSLFShape shape : slide.getShapes()) {
                    if (shape instanceof XSLFTextShape textShape) {
                        for (XSLFTextParagraph paragraph : textShape.getTextParagraphs()) {
                            String text = paragraph.getText();
                            if (!text.isBlank()) {
                                lines.add(text);
                            }
                        }
                    }
                }
            }
        }
        return lines;
    }

    /** One drawn line of glyphs: its page, its left edge, its baseline from the top, its text. */
    private record Row(int page, double x, double y, String text) {
    }

    private record Laid(List<PlacedFragment> fragments, byte[] pdf, double pageHeight) {

        List<ParagraphLine> lines() {
            return fragments.stream()
                    .flatMap(f -> ((ParagraphFragmentPayload) f.payload()).lines().stream())
                    .toList();
        }

        List<String> lineTexts() {
            return lines().stream().map(ParagraphLine::text).toList();
        }

        List<List<ParagraphTextSpan>> lineSpans() {
            return lines().stream()
                    .map(line -> line.spans().stream()
                            .filter(ParagraphTextSpan.class::isInstance)
                            .map(ParagraphTextSpan.class::cast)
                            .filter(span -> !span.text().isBlank())
                            .toList())
                    .toList();
        }

        /** The font size each laid-out line is drawn at: its first text span's, else its paragraph's. */
        List<Double> spanSizes() {
            List<Double> sizes = new ArrayList<>();
            for (PlacedFragment fragment : fragments) {
                ParagraphFragmentPayload payload = (ParagraphFragmentPayload) fragment.payload();
                for (ParagraphLine line : payload.lines()) {
                    sizes.add(line.spans().stream()
                            .filter(ParagraphTextSpan.class::isInstance)
                            .map(span -> ((ParagraphTextSpan) span).textStyle().size())
                            .findFirst()
                            .orElse(payload.textStyle().size()));
                }
            }
            return sizes;
        }

        List<Double> fragmentHeights() {
            return fragments.stream().map(PlacedFragment::height).toList();
        }

        List<String> rowTexts() {
            return rows().stream().map(Row::text).toList();
        }

        /** Every glyph the PDF draws, grouped into lines by page and baseline, top to bottom. */
        List<Row> rows() {
            Map<String, List<TextPosition>> byLine = new TreeMap<>();
            Map<String, Integer> pages = new TreeMap<>();
            try (PDDocument document = Loader.loadPDF(pdf)) {
                PDFTextStripper stripper = new PDFTextStripper() {
                    @Override
                    protected void writeString(String text, List<TextPosition> positions) {
                        for (TextPosition position : positions) {
                            if (position.getUnicode().isBlank()) {
                                continue;
                            }
                            String key = String.format(Locale.ROOT, "%04d:%012.3f",
                                    getCurrentPageNo() - 1, position.getYDirAdj());
                            byLine.computeIfAbsent(key, k -> new ArrayList<>()).add(position);
                            pages.put(key, getCurrentPageNo() - 1);
                        }
                    }
                };
                stripper.setSortByPosition(true);
                stripper.getText(document);
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            List<Row> rows = new ArrayList<>();
            byLine.forEach((key, positions) -> {
                List<TextPosition> sorted = positions.stream()
                        .sorted(Comparator.comparingDouble(TextPosition::getXDirAdj))
                        .toList();
                StringBuilder text = new StringBuilder();
                sorted.forEach(position -> text.append(position.getUnicode()));
                rows.add(new Row(pages.get(key), sorted.get(0).getXDirAdj(), sorted.get(0).getYDirAdj(),
                        text.toString()));
            });
            return rows;
        }

        List<PDRectangle> linkRects() {
            List<PDRectangle> rects = new ArrayList<>();
            try (PDDocument document = Loader.loadPDF(pdf)) {
                for (PDPage page : document.getPages()) {
                    for (PDAnnotation annotation : page.getAnnotations()) {
                        if (annotation instanceof PDAnnotationLink) {
                            rects.add(annotation.getRectangle());
                        }
                    }
                }
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            return rects;
        }
    }
}
