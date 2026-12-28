package com.demcha.compose.document.backend.semantic.docx;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.MultiSectionDocument;
import com.demcha.compose.document.api.PageMarginRule;
import com.demcha.compose.document.dsl.AbstractFlowBuilder;
import com.demcha.compose.document.dsl.CanvasLayerBuilder;
import com.demcha.compose.document.dsl.ListBuilder;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.dsl.ParagraphBuilder;
import com.demcha.compose.document.dsl.SectionBuilder;
import com.demcha.compose.document.dsl.ShapeBuilder;
import com.demcha.compose.document.dsl.TimelineMarker;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.PlacedNode;
import com.demcha.compose.document.node.LayerAlign;
import com.demcha.compose.document.node.PageBreakNode;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextStyle;
import org.apache.poi.xwpf.usermodel.BreakType;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSpacing;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STBrType;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STLineSpacingRule;

import java.io.ByteArrayInputStream;
import java.math.BigInteger;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A page break alone in its paragraph is written on a line a tenth of a point tall where its page
 * has less room left than two lines of the document's text: on a line of text's height it went to
 * the next page there and added one. With more room, and where the paragraph holds anything else
 * or the break ends a document or a section, it keeps the line it had.
 */
class DocxPageBreakLineTest {

    private static final DocumentColor INK = DocumentColor.rgb(26, 86, 148);
    private static final DocumentColor SURFACE = DocumentColor.rgb(238, 242, 247);
    private static final double WIDTH = 400;
    private static final double MARGIN = 20;
    /** Two lines of the default text, 14pt: 2 x 14 x 1.25. */
    private static final double TWO_LINES = 35;
    /** Too little room for a line, in points. */
    private static final double LITTLE = 10;
    private static final PageMarginRule OTHER_MARGINS_FROM_PAGE_THREE =
            PageMarginRule.from(3, new DocumentInsets(12, 20, 8, 20));

    // How much room is little.

    @Test
    void aBreakIsAHairlineUpToTwoLinesOfRoomAndKeepsItsLineFromThere() throws Exception {
        Consumer<PageFlowBuilder> text = page -> breaks(page.addParagraph("Before"), 1).addParagraph("After");
        Consumer<PageFlowBuilder> table = page -> breaks(page.addTable(rows -> rows.autoColumns(2)
                .row("Item", "Amount")), 1).addParagraph("After");
        for (Consumer<PageFlowBuilder> content : List.of(text, table)) {
            theOnlyBreakIsAHairline(content, 0);
            theOnlyBreakIsAHairline(content, TWO_LINES - 0.5);
            theOnlyBreakKeepsItsLine(content, TWO_LINES + 0.5);
            theOnlyBreakKeepsItsLine(content, 300);
        }
    }

    @Test
    void largerTextInTheDocumentNeedsMoreRoom() throws Exception {
        DocumentTextStyle large = DocumentTextStyle.builder().size(28).build();
        Consumer<PageFlowBuilder> content = page -> breaks(page.addParagraph("Before", large), 1)
                .addParagraph("After", large);
        theOnlyBreakIsAHairline(content, 2 * TWO_LINES - 0.5);
        theOnlyBreakKeepsItsLine(content, 2 * TWO_LINES + 0.5);
    }

    @Test
    void aSpacerTakesRoomThoughItPaintsNothing() throws Exception {
        Consumer<PageFlowBuilder> content = page -> breaks(page.addParagraph("Before").spacer(10, 150), 1)
                .addParagraph("After");
        theOnlyBreakIsAHairline(content, LITTLE);
        theOnlyBreakKeepsItsLine(content, TWO_LINES + 0.5);
    }

    @Test
    void aSectionsPaddingTakesRoomThoughItPaintsNothing() throws Exception {
        Consumer<PageFlowBuilder> text = page -> breaks(page.addSection(part -> part.padding(DocumentInsets.bottom(150))
                .addParagraph("Before")), 1).addParagraph("After");
        Consumer<PageFlowBuilder> table = page -> breaks(page.addSection(part -> part.padding(DocumentInsets.bottom(150))
                .addTable(rows -> rows.autoColumns(2).row("Item", "Amount"))), 1).addParagraph("After");
        for (Consumer<PageFlowBuilder> content : List.of(text, table)) {
            theOnlyBreakIsAHairline(content, LITTLE);
            theOnlyBreakKeepsItsLine(content, TWO_LINES + 0.5);
        }
    }

    @Test
    void thePaddingOfASectionFromThePageBeforeTakesRoom() throws Exception {
        // The section stands on two pages, so its box does not say where it ends on the second.
        Consumer<PageFlowBuilder> content = page -> breaks(page.addSection(part -> {
            part.padding(DocumentInsets.bottom(60));
            for (int line = 1; line <= 10; line++) {
                part.addParagraph("Line " + line);
            }
        }), 1).addParagraph("After");
        double line;
        try (DocumentSession session = session(2400, content)) {
            line = session.layoutGraph().nodes().stream().filter(node -> node.nodeKind().equals("ParagraphNode"))
                    .mapToDouble(PlacedNode::placementHeight).findFirst().orElseThrow();
        }
        // Seven lines on the first page, three and the padding on the second.
        double height = 2 * MARGIN + 7.5 * line;
        assertThat(4.5 * line - 60).as("the premise: no room is left under the padding").isLessThan(TWO_LINES);
        assertThat(4.5 * line).as("the premise: there would be under the text").isGreaterThan(TWO_LINES);
        try (XWPFDocument document = export(height, content)) {
            assertThat(breaksOf(document)).singleElement().satisfies(DocxPageBreakLineTest::isAHairline);
        }
    }

    @Test
    void thePaddingUnderASpacerThatEndsSuchASectionTakesRoom() throws Exception {
        // Under its last text the section has spacing, a spacer and padding; or it has the spacer
        // alone on its second page, which then paints nothing, and padding and a margin under it.
        Consumer<PageFlowBuilder> underText = page -> breaks(page.addSection(part -> {
            part.spacing(40).padding(DocumentInsets.bottom(85));
            for (int line = 1; line <= 7; line++) {
                part.addParagraph("Line " + line);
            }
            part.spacer(10, 100);
        }), 1).addParagraph("After");
        Consumer<PageFlowBuilder> alone = page -> breaks(page.addSection(part -> part.padding(DocumentInsets.bottom(40))
                .margin(DocumentInsets.bottom(30)).spacer(10, 200).spacer(10, 210)), 1).addParagraph("After");
        // A page 300pt tall inside its margins holds six of the lines, and one of the two spacers.
        for (Consumer<PageFlowBuilder> content : List.of(underText, alone)) {
            double under = content == alone ? 40 + 30 : 85;
            try (DocumentSession session = session(300 + 2 * MARGIN, content);
                 XWPFDocument document = export(300 + 2 * MARGIN, content)) {
                double spacer = session.layoutGraph().nodes().stream()
                        .filter(node -> node.nodeKind().equals("SpacerNode") && node.startPage() == 1)
                        .mapToDouble(PlacedNode::placementY).findFirst().orElseThrow() - MARGIN;
                assertThat(spacer).as("the premise: the spacer alone leaves room").isGreaterThan(TWO_LINES);
                assertThat(spacer - under).as("the premise: what is under it leaves little").isBetween(0.0, TWO_LINES);
                assertThat(breaksOf(document)).singleElement().satisfies(DocxPageBreakLineTest::isAHairline);
            }
        }
    }

    @Test
    void thePaddingUnderAParagraphFromThePageBeforeTakesRoom() throws Exception {
        // One paragraph on both pages: no box that stands on the second page alone, only its paint.
        Consumer<PageFlowBuilder> content = page -> breaks(page.addSection(part -> part
                .padding(DocumentInsets.bottom(60)).addParagraph("word ".repeat(400))), 1).addParagraph("After");
        int seen = 0;
        for (double height = 300; height < 420; height += 5) {
            try (DocumentSession session = session(height, content);
                 XWPFDocument document = export(height, content)) {
                int last = session.layoutGraph().totalPages() - 2;
                double text = session.layoutGraph().fragments().stream().filter(drawn -> drawn.pageIndex() == last)
                        .mapToDouble(PlacedFragment::y).min().orElseThrow() - MARGIN;
                assertThat(session.layoutGraph().nodes()).as("the premise: the paragraph stands on two pages or more")
                        .noneMatch(node -> node.nodeKind().equals("ParagraphNode") && node.startPage() == last);
                if (text > TWO_LINES && text - 60 < TWO_LINES) {
                    seen++;
                    assertThat(breaksOf(document)).as("on pages of %spt", height).singleElement()
                            .satisfies(DocxPageBreakLineTest::isAHairline);
                }
            }
        }
        assertThat(seen).as("the premise: the text ends so on some page").isPositive();
    }

    @Test
    void aSectionsMarginAboveABreakTakesRoom() throws Exception {
        // Under a spacer or a table the section's box does not say how far down the margin reaches.
        Consumer<PageFlowBuilder> spacer = page -> breaks(page.addSection(part -> part.spacing(40)
                .margin(DocumentInsets.bottom(40)).addParagraph("Before").spacer(10, 100)), 1).addParagraph("After");
        Consumer<PageFlowBuilder> table = page -> breaks(page.addSection(part -> part
                .margin(DocumentInsets.bottom(40)).addTable(rows -> rows.autoColumns(2).row("Item", "Amount"))), 1)
                .addParagraph("After");
        for (Consumer<PageFlowBuilder> content : List.of(spacer, table)) {
            theOnlyBreakIsAHairline(content, 40 + LITTLE);
            theOnlyBreakKeepsItsLine(content, 40 + TWO_LINES + 0.5);
        }
    }

    @Test
    void theSpacingOfABreaksContainerTakesNoRoom() throws Exception {
        // The document has none between the last text or rule and the break. What stands above that
        // text or rule is above it on the page too.
        Consumer<PageFlowBuilder> text = page -> breaks(page.spacing(12).addParagraph("Before").addParagraph("Last"), 1)
                .addParagraph("After");
        Consumer<PageFlowBuilder> rule = page -> breaks(page.spacing(12).addParagraph("Before")
                .addDivider(line -> line.width(200)), 1).addParagraph("After");
        for (Consumer<PageFlowBuilder> content : List.of(text, rule)) {
            theOnlyBreakIsAHairline(content, TWO_LINES - 0.5);
            theOnlyBreakKeepsItsLine(content, TWO_LINES + 0.5);
        }
    }

    @Test
    void aDrawnShapeAboveABreakTakesItsHeightOnce() throws Exception {
        // It writes no paragraph: its height is the space written below the text above it.
        Consumer<PageFlowBuilder> one = page -> breaks(page.addParagraph("Before").addShape(100, 150, SURFACE), 1)
                .addParagraph("After");
        Consumer<PageFlowBuilder> two = page -> breaks(page.addParagraph("Before").addShape(100, 60, SURFACE)
                .addShape(100, 60, INK), 1).addParagraph("After");
        Consumer<PageFlowBuilder> withText = page -> breaks(page.addParagraph("Before").addCircle(80, SURFACE,
                circle -> circle.center(new ParagraphBuilder().text("In").build())), 1).addParagraph("After");
        for (Consumer<PageFlowBuilder> content : List.of(one, two, withText)) {
            theOnlyBreakIsAHairline(content, TWO_LINES - 0.5);
            theOnlyBreakKeepsItsLine(content, TWO_LINES + 0.5);
        }
    }

    @Test
    void aParagraphsOwnPaddingAboveABreakTakesRoomOnce() throws Exception {
        Consumer<PageFlowBuilder> content = page -> breaks(page.addParagraph(text -> text.text("Before")
                .padding(DocumentInsets.bottom(40))), 1).addParagraph("After");
        theOnlyBreakIsAHairline(content, TWO_LINES - 0.5);
        theOnlyBreakKeepsItsLine(content, TWO_LINES + 0.5);
    }

    @Test
    void aLayerStackOfAShapeAboveABreakTakesItsHeightOnce() throws Exception {
        Consumer<PageFlowBuilder> content = page -> breaks(page.addParagraph("Before").addLayerStack(stack -> stack
                .back(new ShapeBuilder().size(200, 100).fillColor(SURFACE).build())), 1).addParagraph("After");
        theOnlyBreakIsAHairline(content, TWO_LINES - 0.5);
        theOnlyBreakKeepsItsLine(content, TWO_LINES + 0.5);
    }

    @Test
    void whatStandsUnderHangingTextTakesRoomBelowThatText() throws Exception {
        // The page draws the shape beside the text, the document writes its height under it: with the
        // text 47pt or so below its block, the shape ends that much lower than its box.
        ParagraphBuilder low = new ParagraphBuilder().text("Low");
        List<Consumer<PageFlowBuilder>> hanging = List.of(
                page -> page.addCanvas(360, 26, canvas -> canvas.position(low.build(), 0, 60)),
                page -> page.addCanvas(360, 26, canvas -> canvas.position(new ListBuilder().items("Low").build(), 0, 60)),
                page -> page.addCanvas(360, 26, canvas -> canvas.position(new SectionBuilder().addParagraph("Low").build(),
                        0, 60)),
                page -> page.addLayerStack(stack -> stack.back(new ShapeBuilder().size(200, 26).fillColor(SURFACE).build())
                        .position(low.build(), 0, 47, LayerAlign.BOTTOM_LEFT)));
        for (Consumer<PageFlowBuilder> block : hanging) {
            Consumer<PageFlowBuilder> shapeUnderIt = page -> {
                block.accept(page.addParagraph("Before"));
                breaks(page.addShape(100, 60, SURFACE), 1).addParagraph("After");
            };
            theOnlyBreakIsAHairline(shapeUnderIt, 60);
            theOnlyBreakKeepsItsLine(shapeUnderIt, 100);
            Consumer<PageFlowBuilder> nothingUnderIt = page -> {
                block.accept(page.addParagraph("Before"));
                breaks(page, 1).addParagraph("After");
            };
            theOnlyBreakIsAHairline(nothingUnderIt, TWO_LINES - 0.5);
            theOnlyBreakKeepsItsLine(nothingUnderIt, TWO_LINES + 0.5);
        }
        // A shape that hangs so is no text in the flow, and moves nothing down.
        Consumer<PageFlowBuilder> hangingShape = page -> breaks(page.addParagraph("Before")
                .addCanvas(360, 26, canvas -> canvas.position(new ShapeBuilder().size(40, 40).fillColor(INK).build(), 0, 35))
                .addShape(100, 60, SURFACE), 1).addParagraph("After");
        theOnlyBreakIsAHairline(hangingShape, TWO_LINES - 0.5);
        theOnlyBreakKeepsItsLine(hangingShape, TWO_LINES + 0.5);
    }

    @Test
    void aShapeInATimelineEntryFromThePageBeforeTakesItsHeightOnce() throws Exception {
        double free;
        try (DocumentSession session = session(300 + 2 * MARGIN, entryEndingIn(100))) {
            free = session.layoutGraph().nodes().stream()
                    .filter(node -> node.startPage() == 1 && node.endPage() == 1 && node.placementHeight() > 0)
                    .mapToDouble(PlacedNode::placementY).min().orElseThrow() - MARGIN;
        }
        assertThat(free).as("the premise: the entry ends on the second page").isBetween(TWO_LINES, 200.0);
        try (XWPFDocument little = export(300 + 2 * MARGIN, entryEndingIn(100 + free - TWO_LINES + 0.5));
             XWPFDocument enough = export(300 + 2 * MARGIN, entryEndingIn(100 + free - TWO_LINES - 0.5))) {
            assertThat(breaksOf(little)).singleElement().satisfies(DocxPageBreakLineTest::isAHairline);
            assertThat(breaksOf(enough)).singleElement().satisfies(DocxPageBreakLineTest::hasNoProperties);
        }
    }

    @Test
    void aBlockAloneOnItsPageTakesItsRoomAndThePaddingUnderIt() throws Exception {
        List<Consumer<AbstractFlowBuilder<?, ?>>> blocks = List.of(
                flow -> flow.addDivider(rule -> rule.width(200).thickness(12)),
                flow -> flow.addBarcode(code -> code.qrCode().data("abc").size(100, 100)),
                flow -> flow.addCanvas(360, 60, canvas -> canvas.position(new ParagraphBuilder().text("West").build(),
                        0, 10)),
                flow -> flow.spacer(10, 50),
                flow -> flow.addParagraph(""));
        for (Consumer<AbstractFlowBuilder<?, ?>> block : blocks) {
            // Alone on its page.
            Consumer<PageFlowBuilder> alone = page -> {
                block.accept(page);
                breaks(page, 1).addParagraph("After");
            };
            theOnlyBreakIsAHairline(alone, TWO_LINES - 0.5);
            theOnlyBreakKeepsItsLine(alone, TWO_LINES + 0.5);
            // Alone on the second page of a section with padding, whose first page a spacer fills.
            double free;
            try (DocumentSession session = session(300 + 2 * MARGIN, underASpacer(block, 0))) {
                free = session.layoutGraph().nodes().stream()
                        .filter(node -> node.startPage() == 1 && node.endPage() == 1 && node.placementHeight() > 0)
                        .mapToDouble(PlacedNode::placementY).min().orElseThrow() - MARGIN;
            }
            try (XWPFDocument little = export(300 + 2 * MARGIN, underASpacer(block, free - TWO_LINES + 0.5));
                 XWPFDocument enough = export(300 + 2 * MARGIN, underASpacer(block, free - TWO_LINES - 0.5))) {
                assertThat(breaksOf(little)).singleElement().satisfies(DocxPageBreakLineTest::isAHairline);
                assertThat(breaksOf(enough)).singleElement().satisfies(DocxPageBreakLineTest::hasNoProperties);
            }
        }
    }

    @Test
    void aBreakWithNothingAboveItOnItsPageKeepsItsLine() throws Exception {
        // The pages are 23pt tall inside their margins, less than two lines: an empty one has room.
        Consumer<PageFlowBuilder> content = page -> breaks(page.addParagraph("Before"), 2).addParagraph("After");
        try (XWPFDocument document = exportWithRoom(LITTLE, content);
             XWPFDocument first = export(600, page -> breaks(page, 1).addParagraph("After"))) {
            List<XWPFParagraph> breaks = breaksOf(document);
            assertThat(breaks).hasSize(2);
            isAHairline(breaks.get(0));
            hasNoProperties(breaks.get(1));
            assertThat(breaksOf(first)).singleElement().satisfies(DocxPageBreakLineTest::hasNoProperties);
        }
    }

    @Test
    void theRoomIsReadInTheBreaksOwnSection() throws Exception {
        Consumer<PageFlowBuilder> content = page -> breaks(page.addParagraph("Before"), 1).addParagraph("After");
        double little = heightLeaving(LITTLE, 0, content);
        double enough = heightLeaving(TWO_LINES + 0.5, 0, content);
        for (boolean littleFirst : List.of(true, false)) {
            try (MultiSectionDocument document = GraphCompose.documents()
                    .section(session(littleFirst ? little : enough, content))
                    .section(session(littleFirst ? enough : little, content)).create();
                 XWPFDocument written = read(document.export(new DocxSemanticBackend()))) {
                List<XWPFParagraph> breaks = breaksOf(written);
                assertThat(breaks).hasSize(2);
                isAHairline(breaks.get(littleFirst ? 0 : 1));
                hasNoProperties(breaks.get(littleFirst ? 1 : 0));
            }
        }
    }

    @Test
    void theRoomIsCountedToTheBottomMarginOfTheBreaksPage() throws Exception {
        // Page 2's bottom margin is 60pt, not the document's 20. The first break is taken out where
        // the margins change.
        PageMarginRule rule = PageMarginRule.from(2, new DocumentInsets(20, 20, 60, 20));
        Consumer<PageFlowBuilder> content = page -> {
            breaks(page.addParagraph("Before"), 1);
            for (int line = 1; line <= 6; line++) {
                page.addParagraph("Line " + line);
            }
            breaks(page, 1).addParagraph("After");
        };
        try (XWPFDocument little = export(heightLeaving(LITTLE, 1, content, rule), content, rule);
             XWPFDocument enough = export(heightLeaving(TWO_LINES + 0.5, 1, content, rule), content, rule)) {
            assertThat(breaksOf(little)).singleElement().satisfies(DocxPageBreakLineTest::isAHairline);
            assertThat(breaksOf(enough)).singleElement().satisfies(DocxPageBreakLineTest::hasNoProperties);
        }
    }

    @Test
    void aCutPanelTakesTheRoomOfWhatItHoldsAndItsBottomPadding() throws Exception {
        // The page draws the card down to its foot; the document's table ends under its padding.
        Consumer<PageFlowBuilder> card = page -> page.addSection("Card", part -> part.fillColor(SURFACE)
                .padding(DocumentInsets.of(40)).addParagraph("Before").addPageBreak(b -> { }).addParagraph("After"));
        Consumer<PageFlowBuilder> nested = page -> page.addSection("Card", part -> part.fillColor(SURFACE)
                .padding(DocumentInsets.of(15)).addSection(inner -> inner.padding(DocumentInsets.of(25))
                        .addParagraph("Before").addPageBreak(b -> { }).addParagraph("After")));
        for (Consumer<PageFlowBuilder> content : List.of(card, nested)) {
            try (XWPFDocument document = exportWithRoom(40 + LITTLE, content)) {
                assertThat(document.getTables()).as("the premise: the panel is cut in two").hasSize(2);
            }
            theOnlyBreakIsAHairline(content, 40 + LITTLE);
            theOnlyBreakKeepsItsLine(content, 40 + TWO_LINES + 0.5);
        }
    }

    @Test
    void aCutPanelsBreakIsReadOnThePageItEnds() throws Exception {
        // The pages before and after the first break of the card have room, the one it ends has little.
        Consumer<PageFlowBuilder> content = page -> breaks(page.addParagraph("Before"), 1)
                .addSection("Card", card -> {
                    card.fillColor(SURFACE);
                    for (int line = 1; line <= 10; line++) {
                        card.addParagraph("Line " + line);
                    }
                    breaks(breaks(card, 1).addParagraph("Two"), 1).addParagraph("Three");
                });
        try (XWPFDocument document = export(heightLeaving(LITTLE, 1, content), content)) {
            assertThat(document.getTables()).as("the premise: the panel is cut in three").hasSize(3);
            List<XWPFParagraph> breaks = breaksOf(document);
            assertThat(breaks).hasSize(3);
            hasNoProperties(breaks.get(0));
            isAHairline(breaks.get(1));
            hasNoProperties(breaks.get(2));
        }
    }

    @Test
    void aBreakIsAHairlineWithNoLayoutToSayWhatRoomThereIs() throws Exception {
        try (XWPFDocument document = DocxExports.withoutLayout(WIDTH, 600, MARGIN, page -> breaks(
                breaks(page.addParagraph("Before"), 1).addParagraph("After"), 1))) {
            List<XWPFParagraph> breaks = breaksOf(document);
            assertThat(breaks).hasSize(2);
            isAHairline(breaks.get(0));
            hasNoProperties(breaks.get(1));
        }
    }

    @Test
    void oneBreakAddedAtTwoPlacesIsAHairlineAtBoth() throws Exception {
        // The layout is read by the node, and finds one of its places alone.
        PageBreakNode shared = new PageBreakNode("Shared", DocumentInsets.zero());
        try (XWPFDocument document = export(600, page -> page.addParagraph("One").add(shared)
                .addParagraph("Two").add(shared).addParagraph("Three"))) {
            assertThat(breaksOf(document)).hasSize(2).allSatisfy(DocxPageBreakLineTest::isAHairline);
        }
    }

    // With little room: what else decides.

    @Test
    void aBreakBeforeAnEmptyParagraphOfTheAuthorsIsAHairline() throws Exception {
        // The author's empty paragraph is content: it stands on the page the break opens and keeps it.
        theOnlyBreakIsAHairline(page -> breaks(page.addParagraph("Before"), 1).addParagraph(""), LITTLE);
    }

    @Test
    void theLastBreakOfADocumentKeepsItsLine() throws Exception {
        // The page the layout ends with is empty, and the document has it only when the break's own
        // line runs onto it.
        theOnlyBreakKeepsItsLine(page -> breaks(page.addParagraph("Before"), 1), LITTLE);
        theOnlyBreakKeepsItsLine(page -> breaks(page.addTable(table -> table.autoColumns(2).row("Item", "Amount")), 1),
                LITTLE);
    }

    @Test
    void eachOfSeveralBreaksAtTheEndOfADocumentKeepsItsLine() throws Exception {
        // With the first of them a hairline, the last stood on an empty page with room for its line,
        // and the page after it was gone.
        try (XWPFDocument two = exportWithRoom(LITTLE, page -> breaks(page.addParagraph("Before"), 2));
             XWPFDocument three = exportWithRoom(LITTLE, page -> breaks(page.addParagraph("Before"), 3))) {
            assertThat(breaksOf(two)).hasSize(2).allSatisfy(DocxPageBreakLineTest::hasNoProperties);
            assertThat(breaksOf(three)).hasSize(3).allSatisfy(DocxPageBreakLineTest::hasNoProperties);
        }
    }

    @Test
    void aBreakBeforeALastOneHoldingABookmarkKeepsItsLine() throws Exception {
        // The section's bookmark ends in the last break's paragraph, which shows nothing all the same.
        try (XWPFDocument document = exportWithRoom(LITTLE, page -> page.addSection(part -> breaks(part.anchor("part")
                .addParagraph("Before"), 2)))) {
            List<XWPFParagraph> breaks = breaksOf(document);
            assertThat(breaks).hasSize(2).allSatisfy(DocxPageBreakLineTest::hasNoProperties);
            assertThat(breaks.get(1).getCTP().sizeOfBookmarkEndArray()).as("the premise: the bookmark ends there")
                    .isEqualTo(1);
        }
    }

    @Test
    void aBreakThatEndsASectionKeepsItsLine() throws Exception {
        try (XWPFDocument document = exportBeforeAnotherSection(page -> breaks(page.addParagraph("Before"), 1))) {
            assertThat(breaksOf(document)).singleElement().satisfies(DocxPageBreakLineTest::endsItsSectionOnItsOwnLine);
        }
    }

    @Test
    void eachOfSeveralBreaksAtTheEndOfASectionKeepsItsLine() throws Exception {
        try (XWPFDocument two = exportBeforeAnotherSection(page -> breaks(page.addParagraph("Before"), 2));
             XWPFDocument three = exportBeforeAnotherSection(page -> breaks(page.addParagraph("Before"), 3))) {
            List<XWPFParagraph> ofTwo = breaksOf(two);
            assertThat(ofTwo).hasSize(2);
            hasNoProperties(ofTwo.get(0));
            endsItsSectionOnItsOwnLine(ofTwo.get(1));
            List<XWPFParagraph> ofThree = breaksOf(three);
            assertThat(ofThree).hasSize(3);
            hasNoProperties(ofThree.get(0));
            hasNoProperties(ofThree.get(1));
            endsItsSectionOnItsOwnLine(ofThree.get(2));
        }
    }

    @Test
    void theBreaksOfASectionAreHairlinesUpToTheOneThatEndsIt() throws Exception {
        try (XWPFDocument document = exportBeforeAnotherSection(page -> breaks(
                breaks(page.addParagraph("Before"), 1).addParagraph("Between"), 1))) {
            List<XWPFParagraph> breaks = breaksOf(document);
            assertThat(breaks).hasSize(2);
            isAHairline(breaks.get(0));
            endsItsSectionOnItsOwnLine(breaks.get(1));
        }
    }

    @Test
    void aBreakBeforeTheOneAMarginChangeTakesKeepsItsLine() throws Exception {
        // Page 3 has other margins, so its section ends in the second break's paragraph, the break
        // taken out. With the first break a hairline, LibreOffice lost the empty page 2.
        try (XWPFDocument document = exportWithRoom(LITTLE, page -> breaks(page.addParagraph("Before"), 2)
                .addParagraph("After"), OTHER_MARGINS_FROM_PAGE_THREE)) {
            assertThat(breaksOf(document)).singleElement().satisfies(breaking -> {
                hasNoProperties(breaking);
                endsASectionInPlaceOfABreak(paragraphAfter(document, breaking));
            });
        }
    }

    @Test
    void aBreakBeforeTheOneAMarginChangeTakesAtTheDocumentsEndKeepsItsLine() throws Exception {
        try (XWPFDocument two = exportWithRoom(LITTLE, page -> breaks(page.addParagraph("Before"), 2),
                OTHER_MARGINS_FROM_PAGE_THREE);
             XWPFDocument three = exportWithRoom(LITTLE, page -> breaks(page.addParagraph("Before"), 3),
                     OTHER_MARGINS_FROM_PAGE_THREE)) {
            assertThat(breaksOf(two)).singleElement().satisfies(breaking -> {
                hasNoProperties(breaking);
                endsASectionInPlaceOfABreak(paragraphAfter(two, breaking));
            });
            List<XWPFParagraph> ofThree = breaksOf(three);
            assertThat(ofThree).hasSize(2).allSatisfy(DocxPageBreakLineTest::hasNoProperties);
            endsASectionInPlaceOfABreak(paragraphAfter(three, ofThree.get(0)));
        }
    }

    @Test
    void aBreakBeforeTheOneAMarginChangeTakesAtASectionsEndKeepsItsLine() throws Exception {
        // The section ends in one more empty paragraph here: the one the change took ends another.
        try (XWPFDocument document = exportBeforeAnotherSection(page -> breaks(page.addParagraph("Before"), 2),
                OTHER_MARGINS_FROM_PAGE_THREE)) {
            assertThat(breaksOf(document)).singleElement().satisfies(breaking -> {
                hasNoProperties(breaking);
                XWPFParagraph taken = paragraphAfter(document, breaking);
                endsASectionInPlaceOfABreak(taken);
                XWPFParagraph added = paragraphAfter(document, taken);
                assertThat(added.getCTP().getPPr().isSetSectPr()).as("the premise: it ends the section").isTrue();
                assertThat(added.getRuns()).isEmpty();
            });
        }
    }

    @Test
    void aBreakBeforeTheLastTextBeforeAMarginChangeIsAHairline() throws Exception {
        try (XWPFDocument document = exportWithRoom(LITTLE, page -> breaks(
                breaks(page.addParagraph("Before"), 1).addParagraph("Between"), 1).addParagraph("After"),
                OTHER_MARGINS_FROM_PAGE_THREE)) {
            assertThat(breaksOf(document)).singleElement().satisfies(breaking -> {
                isAHairline(breaking);
                endsASectionInPlaceOfABreak(paragraphAfter(document, paragraphAfter(document, breaking)));
            });
        }
    }

    @Test
    void whatTheAuthorEndsASectionWithIsSomethingAfterTheBreak() throws Exception {
        // Each writes one paragraph, which carries the section's properties and shows no text.
        List<Consumer<PageFlowBuilder>> endings = List.of(page -> page.addParagraph(""), page -> page.spacer(10, 15),
                page -> page.addDivider(rule -> rule.width(100)));
        for (Consumer<PageFlowBuilder> ending : endings) {
            try (XWPFDocument document = exportBeforeAnotherSection(
                    page -> ending.accept(breaks(page.addParagraph("Before"), 1)))) {
                assertThat(breaksOf(document)).singleElement().satisfies(breaking -> {
                    XWPFParagraph last = paragraphAfter(document, breaking);
                    assertThat(last.getCTP().getPPr().isSetSectPr()).as("the premise: it ends the section").isTrue();
                    assertThat(last.getText()).isEmpty();
                    isAHairline(breaking);
                });
            }
        }
    }

    @Test
    void aBreakInACanvassRoomLineLeavesThatLineAsTallAsTheCanvas() throws Exception {
        try (XWPFDocument document = exportWithRoom(LITTLE, page -> breaks(page
                .add(new CanvasLayerBuilder(360, 200).name("Board")
                        .position(new ParagraphBuilder().text("West").build(), 0, 10)
                        .position(new ParagraphBuilder().text("East").build(), 150, 18).build()), 1)
                .addParagraph("After"))) {
            XWPFParagraph line = breaksOf(document).get(0);
            assertThat(line.getCTP().xmlText()).as("the premise: the line carries the text boxes")
                    .contains("<w:txbxContent>");
            assertThat(DocxTwips.of(line.getCTP().getPPr().getSpacing().getLine())).isEqualTo(200 * 20L);
        }
    }

    @Test
    void aBreakCarryingADrawingKeepsItsLine() throws Exception {
        // Nothing else on the page can carry the circle. It is anchored at the section's end, after
        // the break is written.
        try (XWPFDocument document = exportWithRoom(LITTLE, page -> breaks(page.addCircle(120, INK), 1)
                .addParagraph("After"))) {
            assertThat(breaksOf(document)).singleElement().satisfies(breaking -> {
                assertThat(breaking.getCTP().xmlText()).as("the premise: it carries the circle").contains("<wp:anchor");
                hasNoProperties(breaking);
            });
        }
    }

    @Test
    void aBreakHoldingABookmarkKeepsItsLine() throws Exception {
        // The bookmark of a section's anchor ends in the last paragraph the section writes.
        try (XWPFDocument document = exportWithRoom(LITTLE, page -> page
                .addSection(part -> breaks(part.anchor("part").addParagraph("Before"), 1)).addParagraph("After"))) {
            assertThat(breaksOf(document)).singleElement().satisfies(breaking -> {
                assertThat(breaking.getCTP().sizeOfBookmarkEndArray()).as("the premise: the bookmark ends there")
                        .isEqualTo(1);
                hasNoProperties(breaking);
            });
        }
    }

    @Test
    void aBreakThatBeginsABlockWithAnAnchorKeepsItsLine() throws Exception {
        // The bookmark of a section's anchor begins in the first paragraph the section writes.
        try (XWPFDocument document = exportWithRoom(LITTLE, page -> page.addParagraph("Before")
                .addSection(part -> breaks(part.anchor("part"), 1).addParagraph("After")))) {
            assertThat(breaksOf(document)).singleElement().satisfies(breaking -> {
                assertThat(breaking.getCTP().sizeOfBookmarkStartArray()).as("the premise: the bookmark begins there")
                        .isEqualTo(1);
                hasNoProperties(breaking);
            });
        }
    }

    @Test
    void aDrawingInTheLastBreakIsSomethingAfterTheBreakBeforeIt() throws Exception {
        // The circle is all its page shows, and the break after it is the only paragraph there.
        try (XWPFDocument document = exportWithRoom(LITTLE, page -> breaks(breaks(page.addParagraph("Before")
                .spacer(10, 120), 1).addCircle(120, INK), 1))) {
            List<XWPFParagraph> breaks = breaksOf(document);
            assertThat(breaks).hasSize(2);
            isAHairline(breaks.get(0));
            assertThat(breaks.get(1).getCTP().xmlText()).as("the premise: it carries the circle").contains("<wp:anchor");
            hasNoProperties(breaks.get(1));
        }
    }

    @Test
    void anythingBesideTheBreakIsSomethingElse() throws Exception {
        // What the export writes in no break's paragraph today: a note's or a comment's mark, text,
        // a second break, properties that are not a section's.
        try (XWPFDocument document = new XWPFDocument()) {
            assertThat(DocxSemanticBackend.holdsAPageBreakAlone(breaking(document))).as("the break alone").isTrue();

            XWPFParagraph noted = breaking(document);
            noted.getRuns().get(0).getCTR().addNewFootnoteReference().setId(BigInteger.ONE);
            XWPFParagraph commented = breaking(document);
            commented.getCTP().addNewCommentRangeStart().setId(BigInteger.ONE);
            XWPFParagraph withText = breaking(document);
            withText.getRuns().get(0).setText("Text");
            XWPFParagraph withTextInARunOfItsOwn = breaking(document);
            withTextInARunOfItsOwn.createRun().setText("Text");
            XWPFParagraph twice = breaking(document);
            twice.getRuns().get(0).addBreak(BreakType.PAGE);
            XWPFParagraph withProperties = breaking(document);
            withProperties.getCTP().addNewPPr().addNewKeepNext();
            XWPFParagraph lineBreak = document.createParagraph();
            lineBreak.createRun().addBreak();
            assertThat(List.of(noted, commented, withText, withTextInARunOfItsOwn, twice, withProperties, lineBreak,
                    document.createParagraph())).noneMatch(DocxSemanticBackend::holdsAPageBreakAlone);
        }
    }

    @Test
    void aHairlineBreakIsNotNamedAmongTheLinesOfText() throws Exception {
        // The note counts text that an exact line would cut off when it grows. A document of rules
        // alone has none, and its break adds none.
        Consumer<PageFlowBuilder> rules = page -> breaks(page.addDivider(rule -> rule.width(100)), 1)
                .addDivider(rule -> rule.width(100));
        theOnlyBreakIsAHairline(rules, LITTLE);
        assertThat(DocxExports.report(WIDTH, heightLeaving(LITTLE, 0, rules), MARGIN, rules).bySubject())
                .doesNotContainKey(DocxExports.EXACT_LINES);
    }

    /** A paragraph of a break alone, as the export writes one. */
    private static XWPFParagraph breaking(XWPFDocument document) {
        XWPFParagraph paragraph = document.createParagraph();
        paragraph.createRun().addBreak(BreakType.PAGE);
        return paragraph;
    }

    private static void theOnlyBreakIsAHairline(Consumer<PageFlowBuilder> content, double room) throws Exception {
        try (XWPFDocument document = exportWithRoom(room, content)) {
            assertThat(breaksOf(document)).as("with %spt free", room).singleElement()
                    .satisfies(DocxPageBreakLineTest::isAHairline);
        }
    }

    private static void theOnlyBreakKeepsItsLine(Consumer<PageFlowBuilder> content, double room) throws Exception {
        try (XWPFDocument document = exportWithRoom(room, content)) {
            assertThat(breaksOf(document)).as("with %spt free", room).singleElement()
                    .satisfies(DocxPageBreakLineTest::hasNoProperties);
        }
    }

    /** A section on two pages, a spacer on the first and a block and the padding on the second; then a break. */
    private static Consumer<PageFlowBuilder> underASpacer(Consumer<AbstractFlowBuilder<?, ?>> block, double padding) {
        return page -> breaks(page.addSection(part -> {
            part.padding(DocumentInsets.bottom(padding)).spacer(10, 295);
            block.accept(part);
        }), 1).addParagraph("After");
    }

    /** A timeline of one entry that runs on to a second page and ends there in a shape; then a break. */
    private static Consumer<PageFlowBuilder> entryEndingIn(double shapeHeight) {
        return page -> breaks(page.addTimeline(timeline -> timeline.entry(TimelineMarker.dot(8, INK), entry -> entry
                .title("Start").add(more -> {
                    for (int line = 1; line <= 25; line++) {
                        more.addParagraph("Text " + line);
                    }
                    more.addShape(100, shapeHeight, SURFACE);
                }))), 1).addParagraph("After");
    }

    /** The content on pages as tall as leaves {@code room} points under the first one's. */
    private static XWPFDocument exportWithRoom(double room, Consumer<PageFlowBuilder> content,
                                               PageMarginRule... margins) throws Exception {
        return export(heightLeaving(room, 0, content, margins), content, margins);
    }

    /**
     * The height of a page that leaves {@code room} points between the lowest box standing on the
     * page alone, spacers and padding included, and the page's bottom margin.
     *
     * @param page the page measured, from 0
     */
    private static double heightLeaving(double room, int page, Consumer<PageFlowBuilder> content,
                                        PageMarginRule... margins) throws Exception {
        double bottom = MARGIN;
        for (PageMarginRule rule : margins) {
            bottom = rule.coversPage(page + 1) ? rule.insets().bottom() : bottom;
        }
        double tall = 2400;
        try (DocumentSession session = session(tall, content, margins)) {
            double foot = session.layoutGraph().nodes().stream()
                    .filter(node -> node.startPage() == page && node.endPage() == page && node.placementHeight() > 0)
                    .mapToDouble(PlacedNode::placementY).min().orElseThrow();
            return tall - (foot - bottom) + room;
        }
    }

    private static XWPFDocument export(double pageHeight, Consumer<PageFlowBuilder> content, PageMarginRule... margins)
            throws Exception {
        if (margins.length == 0) {
            return DocxExports.withLayout(WIDTH, pageHeight, MARGIN, content);
        }
        try (DocumentSession session = session(pageHeight, content, margins)) {
            return read(session.export(new DocxSemanticBackend()));
        }
    }

    /**
     * The content, little room under its first page's, as a document's first section, with another
     * section after it.
     */
    private static XWPFDocument exportBeforeAnotherSection(Consumer<PageFlowBuilder> content, PageMarginRule... margins)
            throws Exception {
        try (MultiSectionDocument document = GraphCompose.documents()
                .section(session(heightLeaving(LITTLE, 0, content, margins), content, margins))
                .section(session(600, page -> page.addParagraph("In the next section")))
                .create()) {
            return read(document.export(new DocxSemanticBackend()));
        }
    }

    private static XWPFDocument read(byte[] docx) throws Exception {
        return new XWPFDocument(new ByteArrayInputStream(docx));
    }

    private static <T extends AbstractFlowBuilder<T, ?>> T breaks(T flow, int count) {
        T last = flow;
        for (int index = 0; index < count; index++) {
            last = last.addPageBreak(b -> { });
        }
        return last;
    }

    private static DocumentSession session(double pageHeight, Consumer<PageFlowBuilder> content,
                                           PageMarginRule... margins) {
        DocumentSession session = GraphCompose.document().pageSize(WIDTH, pageHeight).margin(DocumentInsets.of(MARGIN))
                .create();
        if (margins.length > 0) {
            session.pageMargins(List.of(margins));
        }
        session.pageFlow(content::accept);
        return session;
    }

    private static XWPFParagraph paragraphAfter(XWPFDocument document, XWPFParagraph paragraph) {
        List<IBodyElement> body = document.getBodyElements();
        assertThat(body).hasSizeGreaterThan(body.indexOf(paragraph) + 1);
        assertThat(body.get(body.indexOf(paragraph) + 1)).isInstanceOf(XWPFParagraph.class);
        return (XWPFParagraph) body.get(body.indexOf(paragraph) + 1);
    }

    /** The paragraph of a break the export took out where the page margins change. */
    private static void endsASectionInPlaceOfABreak(XWPFParagraph paragraph) {
        assertThat(paragraph.getCTP().getPPr().isSetSectPr()).as("the premise: it ends a section").isTrue();
        assertThat(paragraph.getRuns()).as("the premise: its break was taken out").singleElement()
                .satisfies(run -> assertThat(run.getCTR().getDomNode().hasChildNodes()).isFalse());
    }

    /** The body's paragraphs holding a page break, in order. */
    private static List<XWPFParagraph> breaksOf(XWPFDocument document) {
        return document.getParagraphs().stream().filter(paragraph -> paragraph.getRuns().stream()
                .flatMap(run -> run.getCTR().getBrList().stream())
                .anyMatch(breaking -> breaking.getType() == STBrType.PAGE)).toList();
    }

    private static void isAHairline(XWPFParagraph paragraph) {
        assertThat(paragraph.getCTP().isSetPPr()).as("the break's line has a height").isTrue();
        CTSpacing spacing = paragraph.getCTP().getPPr().getSpacing();
        assertThat(spacing.getLineRule()).isEqualTo(STLineSpacingRule.EXACT);
        assertThat(DocxTwips.of(spacing.getLine())).as("a tenth of a point, in twips").isEqualTo(2);
    }

    /** A break's line as tall as the document's text, in the paragraph that ends its section. */
    private static void endsItsSectionOnItsOwnLine(XWPFParagraph paragraph) {
        assertThat(paragraph.getCTP().getPPr().isSetSectPr()).as("the premise: it ends the section").isTrue();
        assertThat(paragraph.getCTP().getPPr().isSetSpacing()).as("the break's line has no height of its own").isFalse();
    }

    /** As the break is written: a line as tall as the document's text. */
    private static void hasNoProperties(XWPFParagraph paragraph) {
        assertThat(paragraph.getCTP().isSetPPr()).as("the break's paragraph has no properties").isFalse();
    }
}
