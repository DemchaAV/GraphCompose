package com.demcha.compose.document.layout;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.backend.fixed.pdf.PdfFontLibraryFactory;
import com.demcha.compose.document.dsl.ListBuilder;
import com.demcha.compose.document.layout.payloads.ListItemSpec;
import com.demcha.compose.document.layout.payloads.MarkerContentItem;
import com.demcha.compose.document.layout.payloads.PreparedListLayout;
import com.demcha.compose.document.node.ListMarker;
import com.demcha.compose.document.node.ListNode;
import com.demcha.compose.document.node.ListNumberFormat;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.engine.components.style.Margin;
import com.demcha.compose.engine.measurement.FontLibraryTextMeasurementSystem;
import com.demcha.compose.engine.measurement.TextMeasurementSystem;
import com.demcha.compose.engine.render.pdf.PdfFont;
import com.demcha.compose.font.FontLibrary;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static com.demcha.compose.document.layout.DocumentNodeAdapters.toTextStyle;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.within;

/**
 * Numbered and task markers share one marker column per depth of a list, as wide
 * as the widest of them, so their text starts at one x — the way a Word list
 * level shares one text position. A marker without a role keeps its own width.
 *
 * <p>Measured at the default 14pt style with the default 4pt marker gap.</p>
 */
class ListSharedMarkerColumnTest {

    private static final double AVAILABLE = 296.0;
    private static final double EPS = 1e-9;
    private static final double GAP = ListNode.DEFAULT_MARKER_GAP;

    // --- numbered levels -----------------------------------------------------

    @Test
    void decimalItemsOneToTwelveShareTheColumnOfTheWidestNumber() throws Exception {
        try (Measurer measurer = new Measurer()) {
            List<MarkerContentItem> items = measurer.all(l -> numberedItems(l.numbered(), 12));
            double column = maxWidth(measurer, numerals(ListNumberFormat.DECIMAL, "", ".", 12));

            assertThat(measurer.width("10.")).as("the premise: 10. is wider than 9.")
                    .isGreaterThan(measurer.width("9."));
            assertThat(items).hasSize(12).allSatisfy(item -> {
                assertThat(item.markerX()).isZero();
                assertThat(item.markerColumnWidth()).isEqualTo(column, within(EPS));
                assertThat(item.contentX()).isEqualTo(column + GAP, within(EPS));
                assertThat(item.measuredMarkerWidth())
                        .as("the marker is still drawn at its own width")
                        .isEqualTo(measurer.width(item.markerText()), within(EPS));
            });
            assertThat(items.get(8).contentX()).isEqualTo(items.get(9).contentX(), within(EPS));
            assertThat(items.get(8).contentWidth()).isEqualTo(AVAILABLE - column - GAP, within(EPS));
        }
    }

    @Test
    void lowerRomanItemsShareTheColumnOfTheWidestNumeral() throws Exception {
        try (Measurer measurer = new Measurer()) {
            List<MarkerContentItem> items = measurer.all(l -> numberedItems(
                    l.numbered(ListNumberFormat.LOWER_ROMAN, "", ")"), 8));
            double column = maxWidth(measurer, numerals(ListNumberFormat.LOWER_ROMAN, "", ")", 8));

            assertThat(column).as("viii) sets it").isEqualTo(measurer.width("viii)"), within(EPS));
            assertThat(items).extracting(MarkerContentItem::markerText)
                    .containsExactly("i)", "ii)", "iii)", "iv)", "v)", "vi)", "vii)", "viii)");
            assertThat(items).allSatisfy(item ->
                    assertThat(item.contentX()).isEqualTo(column + GAP, within(EPS)));
        }
    }

    @Test
    void aPrefixAndSuffixAreMeasuredWithTheNumeral() throws Exception {
        try (Measurer measurer = new Measurer()) {
            List<MarkerContentItem> items = measurer.all(l -> numberedItems(
                    l.numbered(ListNumberFormat.LOWER_ALPHA, "(", ")"), 13));
            List<String> markers = numerals(ListNumberFormat.LOWER_ALPHA, "(", ")", 13);
            double column = maxWidth(measurer, markers);

            assertThat(items).extracting(MarkerContentItem::markerText).isEqualTo(markers);
            assertThat(column).as("wider than the numeral alone")
                    .isGreaterThan(measurer.width("m"));
            assertThat(items).allSatisfy(item ->
                    assertThat(item.contentX()).isEqualTo(column + GAP, within(EPS)));
        }
    }

    // --- task boxes -----------------------------------------------------------

    @Test
    void taskBoxesOfTwoSizesShareTheLargerOnesColumn() throws Exception {
        try (Measurer measurer = new Measurer()) {
            List<MarkerContentItem> items = measurer.all(l -> l
                    .item(i -> i.text("small").marker(ListMarker.checkbox(true, 8, null, null)))
                    .item(i -> i.text("large").marker(ListMarker.checkbox(false, 20, null, null))));
            MarkerContentItem small = items.get(0);
            MarkerContentItem large = items.get(1);

            assertThat(small.measuredMarkerWidth()).isLessThan(large.measuredMarkerWidth());
            assertThat(small.markerColumnWidth()).isEqualTo(large.measuredMarkerWidth(), within(EPS));
            assertThat(small.contentX()).isEqualTo(large.contentX(), within(EPS));
            assertThat(small.hasDrawnMarker()).as("the small box is still drawn at its own size").isTrue();
        }
    }

    @Test
    void aDrawnBoxWiderThanTheNumbersSetsTheirColumn() throws Exception {
        try (Measurer measurer = new Measurer()) {
            List<MarkerContentItem> items = measurer.all(l -> {
                numberedItems(l.numbered(), 3);
                l.item(i -> i.text("large task").marker(ListMarker.checkbox(false, 30, null, null)));
            });
            MarkerContentItem box = items.get(3);

            assertThat(box.measuredMarkerWidth()).isGreaterThan(measurer.width("3."));
            assertThat(items).allSatisfy(item -> {
                assertThat(item.markerColumnWidth()).isEqualTo(box.measuredMarkerWidth(), within(EPS));
                assertThat(item.contentX()).isEqualTo(box.measuredMarkerWidth() + GAP, within(EPS));
            });
        }
    }

    @Test
    void aTaskBesideNumberedItemsTakesTheirColumn() throws Exception {
        try (Measurer measurer = new Measurer()) {
            List<MarkerContentItem> items = measurer.all(l -> {
                numberedItems(l.numbered(), 10);
                l.addTask(false, r -> r.plain("a task"));
            });
            MarkerContentItem task = items.get(10);

            assertThat(task.spec().marker().isCheckbox()).isTrue();
            assertThat(task.measuredMarkerWidth()).as("a box narrower than 10.")
                    .isLessThan(measurer.width("10."));
            assertThat(task.contentX()).isEqualTo(items.get(9).contentX(), within(EPS));
            assertThat(task.contentX()).isEqualTo(items.get(0).contentX(), within(EPS));
        }
    }

    // --- depth ------------------------------------------------------------------

    @Test
    void aNestedNumberedLevelHangsFromTheSharedColumnOfItsParents() throws Exception {
        try (Measurer measurer = new Measurer()) {
            List<MarkerContentItem> items = measurer.all(l -> {
                l.numbered().numberedFor(1, ListNumberFormat.LOWER_ALPHA, "", ")");
                for (int i = 1; i <= 10; i++) {
                    if (i == 9 || i == 10) {
                        l.addItem("Parent " + i, c -> c.addItem("child a").addItem("child b"));
                    } else {
                        l.addItem("Parent " + i);
                    }
                }
            });
            MarkerContentItem nine = items.get(8);
            MarkerContentItem underNine = items.get(9);
            MarkerContentItem ten = items.get(11);
            MarkerContentItem underTen = items.get(12);

            assertThat(nine.markerText()).isEqualTo("9.");
            assertThat(ten.markerText()).isEqualTo("10.");
            assertThat(underNine.markerX()).as("under 9., not 9.'s own width")
                    .isEqualTo(nine.contentX(), within(EPS));
            assertThat(underNine.markerX()).isEqualTo(underTen.markerX(), within(EPS));
            assertThat(underNine.contentX()).isEqualTo(underTen.contentX(), within(EPS));
            double childColumn = Math.max(measurer.width("a)"), measurer.width("b)"));
            assertThat(underNine.markerColumnWidth())
                    .as("each depth measures its own column, not its parents'")
                    .isEqualTo(childColumn, within(EPS));
        }
    }

    @Test
    void siblingSubListsAtOneDepthShareTheWidestNumeralOfThatDepth() throws Exception {
        try (Measurer measurer = new Measurer()) {
            List<MarkerContentItem> items = measurer.all(l -> l
                    .numbered().numberedFor(1, ListNumberFormat.LOWER_ALPHA, "", ")")
                    .addItem("first", c -> {
                        for (int i = 0; i < 13; i++) {
                            c.addItem("child " + i);
                        }
                    })
                    .addItem("second", c -> c.addItem("only child")));
            MarkerContentItem m = items.get(13);
            MarkerContentItem lone = items.get(15);

            assertThat(m.markerText()).isEqualTo("m)");
            assertThat(lone.markerText()).isEqualTo("a)");
            double column = maxWidth(measurer, numerals(ListNumberFormat.LOWER_ALPHA, "", ")", 13));
            assertThat(lone.markerColumnWidth()).isEqualTo(column, within(EPS));
            assertThat(lone.contentX() - lone.markerX())
                    .isEqualTo(m.contentX() - m.markerX(), within(EPS));
        }
    }

    // --- markers without a role ------------------------------------------------

    @Test
    void atAMixedDepthOnlyTheNumberedItemsShareTheColumn() throws Exception {
        try (Measurer measurer = new Measurer()) {
            List<MarkerContentItem> items = measurer.all(l -> {
                numberedItems(l.numbered(), 10);
                l.item(i -> i.text("own bullet").marker(ListMarker.bullet()));
            });
            MarkerContentItem bullet = items.get(10);

            assertThat(bullet.markerColumnWidth()).isEqualTo(measurer.width("•"), within(EPS));
            assertThat(bullet.contentX()).isEqualTo(measurer.width("•") + GAP, within(EPS));
            assertThat(items.get(0).contentX()).isEqualTo(measurer.width("10.") + GAP, within(EPS));
        }
    }

    @Test
    void typedNumbersWithoutARoleKeepTheirOwnWidths() throws Exception {
        try (Measurer measurer = new Measurer()) {
            List<MarkerContentItem> items = measurer.all(l -> l
                    .item(i -> i.text("nine").marker(ListMarker.custom("9.")))
                    .item(i -> i.text("ten").marker(ListMarker.custom("10."))));

            assertThat(items).allSatisfy(item -> {
                assertThat(item.spec().marker().role()).isNull();
                assertThat(item.markerColumnWidth()).isEqualTo(item.measuredMarkerWidth(), within(EPS));
            });
            assertThat(items.get(0).contentX()).isEqualTo(measurer.width("9.") + GAP, within(EPS));
            assertThat(items.get(1).contentX()).isEqualTo(measurer.width("10.") + GAP, within(EPS));
        }
    }

    @Test
    void aListWithoutRolesTakesNoColumnButEachMarkersOwn() throws Exception {
        try (Measurer measurer = new Measurer()) {
            List<MarkerContentItem> items = measurer.all(l -> l
                    .markerFor(1, ListMarker.custom("MMM"))
                    .addItem("top", c -> c.addItem("child").item(i -> i.text("x").marker(ListMarker.dash())))
                    .addItem("second"));

            assertThat(items).hasSize(4).allSatisfy(item ->
                    assertThat(item.markerColumnWidth()).isEqualTo(item.measuredMarkerWidth(), within(EPS)));
            assertThat(items.get(2).contentX())
                    .isEqualTo(items.get(2).markerX() + measurer.width(ListMarker.dash().value().trim()) + GAP, within(EPS));
        }
    }

    @Test
    void aColumnNarrowerThanItsMarkerIsRefused() {
        ListItemSpec spec = new ListItemSpec(0, ListMarker.decimal(10), "Item");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new MarkerContentItem(spec, 0, 12, 11, 4, 15, 100, List.of()))
                .withMessageContaining("markerColumnWidth must hold the marker");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new MarkerContentItem(spec, 0, 12, 14, 4, 16, 100, List.of()))
                .withMessageContaining("markerColumnWidth");
    }

    // --- on the page -------------------------------------------------------------

    @Test
    void theTextOfItemNineAndItemTenIsDrawnAtOneX() throws Exception {
        byte[] pdf;
        try (DocumentSession session = GraphCompose.document()
                .pageSize(300, 600)
                .margin(DocumentInsets.of(12))
                .create()) {
            session.pageFlow().name("Root").addList(l -> numberedItems(l.name("L").hangingIndent(true).numbered(), 12))
                    .build();
            pdf = session.toPdfBytes();
        }
        List<TextPosition> glyphs = glyphs(pdf);
        // "Item" opens every item's text, and no marker holds an I.
        List<Double> textStarts = glyphs.stream()
                .filter(g -> g.getUnicode().equals("I"))
                .map(g -> (double) g.getXDirAdj())
                .toList();
        List<Double> markerStarts = glyphs.stream()
                .filter(g -> Character.isDigit(g.getUnicode().charAt(0)))
                .filter(g -> g.getXDirAdj() < 13)
                .map(g -> (double) g.getXDirAdj())
                .toList();

        assertThat(textStarts).hasSize(12);
        assertThat(textStarts).allSatisfy(x -> assertThat(x).isEqualTo(textStarts.get(9), within(0.01)));
        assertThat(markerStarts).as("every number drawn from the list's left edge")
                .hasSize(12).allSatisfy(x -> assertThat(x).isEqualTo(12.0, within(0.01)));
    }

    @Test
    void aColumnSetByANumberOnALaterPageHoldsOnTheFirstPage() throws Exception {
        byte[] pdf;
        try (DocumentSession session = GraphCompose.document()
                .pageSize(300, 120)
                .margin(DocumentInsets.of(12))
                .create()) {
            session.pageFlow().name("Root").addList(l -> numberedItems(l.name("L").hangingIndent(true).numbered(), 12))
                    .build();
            pdf = session.toPdfBytes();
        }
        List<List<TextPosition>> pages = glyphsByPage(pdf);
        assertThat(pages).as("the list splits across pages").hasSizeGreaterThan(1);
        List<TextPosition> first = pages.get(0);
        List<TextPosition> last = pages.get(pages.size() - 1);
        assertThat(text(first)).as("the first page holds no two-digit number").doesNotContain("10.");
        assertThat(text(last)).contains("12.");

        // "Item" opens every item's text, and no marker holds an I.
        List<Double> firstPageStarts = textStarts(first);
        List<Double> lastPageStarts = textStarts(last);
        double column = lastPageStarts.get(lastPageStarts.size() - 1);
        assertThat(firstPageStarts).as("items on the first page start where 12. does, a page later")
                .isNotEmpty().allSatisfy(x -> assertThat(x).isEqualTo(column, within(0.01)));
        assertThat(lastPageStarts).allSatisfy(x -> assertThat(x).isEqualTo(column, within(0.01)));
    }

    private static List<Double> textStarts(List<TextPosition> glyphs) {
        return glyphs.stream()
                .filter(g -> g.getUnicode().equals("I"))
                .map(g -> (double) g.getXDirAdj())
                .toList();
    }

    // ------------------------------------------------------------------

    private static String text(List<TextPosition> glyphs) {
        StringBuilder out = new StringBuilder();
        glyphs.forEach(g -> out.append(g.getUnicode()));
        return out.toString();
    }

    private static List<List<TextPosition>> glyphsByPage(byte[] pdf) throws IOException {
        List<List<TextPosition>> out = new ArrayList<>();
        try (PDDocument document = Loader.loadPDF(pdf)) {
            for (int page = 1; page <= document.getNumberOfPages(); page++) {
                List<TextPosition> onPage = new ArrayList<>();
                PDFTextStripper stripper = new PDFTextStripper() {
                    @Override
                    protected void processTextPosition(TextPosition text) {
                        if (!text.getUnicode().isBlank()) {
                            onPage.add(text);
                        }
                    }
                };
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                stripper.getText(document);
                out.add(onPage);
            }
        }
        return out;
    }

    private static ListBuilder numberedItems(ListBuilder list, int count) {
        for (int i = 1; i <= count; i++) {
            list.addItem("Item number " + i);
        }
        return list;
    }

    private static List<String> numerals(ListNumberFormat format, String prefix, String suffix, int count) {
        List<String> out = new ArrayList<>(count);
        for (int i = 1; i <= count; i++) {
            out.add(prefix + format.format(i) + suffix);
        }
        return out;
    }

    private static double maxWidth(Measurer measurer, List<String> texts) {
        return texts.stream().mapToDouble(measurer::width).max().orElseThrow();
    }

    private static List<TextPosition> glyphs(byte[] pdf) throws IOException {
        List<TextPosition> out = new ArrayList<>();
        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDFTextStripper stripper = new PDFTextStripper() {
                @Override
                protected void processTextPosition(TextPosition text) {
                    if (!text.getUnicode().isBlank()) {
                        out.add(text);
                    }
                }
            };
            stripper.getText(document);
        }
        return out;
    }

    /** Resolves list geometry through the real prepare pass and measures text the way it does. */
    private static final class Measurer implements AutoCloseable {
        private final PDDocument document = new PDDocument();
        private final FontLibrary fonts;
        private final TextMeasurementSystem measurement;

        private Measurer() throws Exception {
            this.fonts = PdfFontLibraryFactory.library(document);
            this.measurement = new FontLibraryTextMeasurementSystem(fonts, PdfFont.class);
        }

        private List<MarkerContentItem> all(Consumer<ListBuilder> spec) {
            ListBuilder builder = new ListBuilder().name("L").hangingIndent(true);
            spec.accept(builder);
            ListNode node = builder.build();
            return TextFlowSupport.prepareList(node, context(), new BoxConstraints(AVAILABLE, 2000.0))
                    .requirePreparedLayout(PreparedListLayout.class)
                    .markerContentItems();
        }

        private double width(String text) {
            return measurement.textWidth(toTextStyle(DocumentTextStyle.DEFAULT), text);
        }

        private PrepareContext context() {
            return new PrepareContext() {
                @Override
                public <E extends com.demcha.compose.document.node.DocumentNode> PreparedNode<E> prepare(
                        E node, BoxConstraints constraints) {
                    throw new UnsupportedOperationException("a list leaf prepares no children");
                }

                @Override
                public FontLibrary fonts() {
                    return fonts;
                }

                @Override
                public TextMeasurementSystem textMeasurement() {
                    return measurement;
                }

                @Override
                public LayoutCanvas canvas() {
                    return LayoutCanvas.from(320, 2040, new Margin(12, 12, 12, 12));
                }
            };
        }

        @Override
        public void close() throws Exception {
            document.close();
        }
    }
}
