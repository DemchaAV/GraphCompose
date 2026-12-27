package com.demcha.compose.document.backend.semantic.docx;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.MultiSectionDocument;
import com.demcha.compose.document.dsl.CanvasLayerBuilder;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.dsl.ParagraphBuilder;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentInsets;
import org.apache.poi.xwpf.usermodel.BreakType;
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
 * A page break alone in its paragraph is written on a line a tenth of a point tall, so it fits
 * under whatever fills its page; on a line of text's height it went to the next page and added
 * one. A break whose paragraph holds anything else, and the breaks a document or a section ends
 * with, keep the line they had.
 */
class DocxPageBreakLineTest {

    private static final DocumentColor INK = DocumentColor.rgb(26, 86, 148);
    private static final DocumentColor SURFACE = DocumentColor.rgb(238, 242, 247);

    @Test
    void aBreakAfterTextIsAHairline() throws Exception {
        try (XWPFDocument document = export(page -> page.addParagraph("Before").addPageBreak(b -> { })
                .addParagraph("After"))) {
            assertThat(breaksOf(document)).singleElement().satisfies(DocxPageBreakLineTest::isAHairline);
        }
    }

    @Test
    void aBreakIsAHairlineWithNoLayoutToo() throws Exception {
        try (XWPFDocument document = DocxExports.withoutLayout(400, 600, 20, page -> breaks(
                breaks(page.addParagraph("Before"), 1).addParagraph("After"), 1))) {
            List<XWPFParagraph> breaks = breaksOf(document);
            assertThat(breaks).hasSize(2);
            isAHairline(breaks.get(0));
            hasNoProperties(breaks.get(1));
        }
    }

    @Test
    void aBreakAfterATableIsAHairline() throws Exception {
        try (XWPFDocument document = export(page -> page.addTable(table -> table.autoColumns(2).row("Item", "Amount"))
                .addPageBreak(b -> { }).addParagraph("After"))) {
            assertThat(breaksOf(document)).singleElement().satisfies(DocxPageBreakLineTest::isAHairline);
        }
    }

    @Test
    void theBreakBetweenTheTwoPiecesOfACutPanelIsAHairline() throws Exception {
        try (XWPFDocument document = export(page -> page.addSection("Card", card -> card.fillColor(SURFACE)
                .addParagraph("Before").addPageBreak(b -> { }).addParagraph("After")))) {
            assertThat(document.getTables()).as("the premise: the panel is cut in two").hasSize(2);
            assertThat(breaksOf(document)).singleElement().satisfies(DocxPageBreakLineTest::isAHairline);
        }
    }

    @Test
    void eachOfTwoBreaksInARowIsAHairline() throws Exception {
        try (XWPFDocument document = export(page -> page.addParagraph("Before").addPageBreak(b -> { })
                .addPageBreak(b -> { }).addParagraph("After"))) {
            assertThat(breaksOf(document)).hasSize(2).allSatisfy(DocxPageBreakLineTest::isAHairline);
        }
    }

    @Test
    void aBreakBeforeAnEmptyParagraphOfTheAuthorsIsAHairline() throws Exception {
        // The author's empty paragraph is content: it stands on the page the break opens and keeps it.
        try (XWPFDocument document = export(page -> page.addParagraph("Before").addPageBreak(b -> { })
                .addParagraph(""))) {
            assertThat(breaksOf(document)).singleElement().satisfies(DocxPageBreakLineTest::isAHairline);
        }
    }

    @Test
    void theLastBreakOfADocumentKeepsItsLine() throws Exception {
        // The page the layout ends with is empty, and the document has it only when the break's own
        // line runs onto it.
        try (XWPFDocument afterText = export(page -> page.addParagraph("Before").addPageBreak(b -> { }));
             XWPFDocument afterATable = export(page -> page
                     .addTable(table -> table.autoColumns(2).row("Item", "Amount")).addPageBreak(b -> { }))) {
            assertThat(breaksOf(afterText)).singleElement().satisfies(DocxPageBreakLineTest::hasNoProperties);
            assertThat(breaksOf(afterATable)).singleElement().satisfies(DocxPageBreakLineTest::hasNoProperties);
        }
    }

    @Test
    void eachOfSeveralBreaksAtTheEndOfADocumentKeepsItsLine() throws Exception {
        // With the first of them a hairline, the last stood on an empty page with room for its line,
        // and the page after it was gone.
        try (XWPFDocument two = export(page -> breaks(page.addParagraph("Before"), 2));
             XWPFDocument three = export(page -> breaks(page.addParagraph("Before"), 3))) {
            assertThat(breaksOf(two)).hasSize(2).allSatisfy(DocxPageBreakLineTest::hasNoProperties);
            assertThat(breaksOf(three)).hasSize(3).allSatisfy(DocxPageBreakLineTest::hasNoProperties);
        }
    }

    @Test
    void aBreakBeforeALastOneHoldingABookmarkKeepsItsLine() throws Exception {
        // The section's bookmark ends in the last break's paragraph, which shows nothing all the same.
        try (XWPFDocument document = export(page -> page.addSection(part -> part.anchor("part")
                .addParagraph("Before").addPageBreak(b -> { }).addPageBreak(b -> { })))) {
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
    void eachOfTwoBreaksBeforeTheLastTextOfASectionIsAHairline() throws Exception {
        try (XWPFDocument document = exportBeforeAnotherSection(page -> breaks(page.addParagraph("Before"), 2)
                .addParagraph("After"))) {
            assertThat(breaksOf(document)).hasSize(2).allSatisfy(DocxPageBreakLineTest::isAHairline);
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
    void aBreakInACanvassRoomLineLeavesThatLineAsTallAsTheCanvas() throws Exception {
        try (XWPFDocument document = export(page -> page
                .add(new CanvasLayerBuilder(360, 200).name("Board")
                        .position(new ParagraphBuilder().text("West").build(), 0, 10)
                        .position(new ParagraphBuilder().text("East").build(), 150, 18).build())
                .addPageBreak(b -> { }).addParagraph("After"))) {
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
        try (XWPFDocument document = export(page -> page.addCircle(120, INK).addPageBreak(b -> { })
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
        try (XWPFDocument document = export(page -> page
                .addSection(part -> part.anchor("part").addParagraph("Before").addPageBreak(b -> { }))
                .addParagraph("After"))) {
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
        try (XWPFDocument document = export(page -> page.addParagraph("Before")
                .addSection(part -> part.anchor("part").addPageBreak(b -> { }).addParagraph("After")))) {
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
        try (XWPFDocument document = export(page -> page.addParagraph("Before").addPageBreak(b -> { })
                .addCircle(120, INK).addPageBreak(b -> { }))) {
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
        Consumer<PageFlowBuilder> rules = page -> page.addDivider(rule -> rule.width(100)).addPageBreak(b -> { })
                .addDivider(rule -> rule.width(100));
        try (XWPFDocument document = export(rules)) {
            assertThat(breaksOf(document)).singleElement().satisfies(DocxPageBreakLineTest::isAHairline);
        }
        assertThat(DocxExports.report(400, 600, 20, rules).bySubject()).doesNotContainKey(DocxExports.EXACT_LINES);
    }

    /** A paragraph of a break alone, as the export writes one. */
    private static XWPFParagraph breaking(XWPFDocument document) {
        XWPFParagraph paragraph = document.createParagraph();
        paragraph.createRun().addBreak(BreakType.PAGE);
        return paragraph;
    }

    private static XWPFDocument export(Consumer<PageFlowBuilder> content) throws Exception {
        return DocxExports.withLayout(400, 600, 20, content);
    }

    /** The content as a document's first section, another section after it. */
    private static XWPFDocument exportBeforeAnotherSection(Consumer<PageFlowBuilder> content) throws Exception {
        try (MultiSectionDocument document = GraphCompose.documents()
                .section(section(content))
                .section(section(page -> page.addParagraph("In the next section")))
                .create()) {
            return new XWPFDocument(new ByteArrayInputStream(document.export(new DocxSemanticBackend())));
        }
    }

    private static PageFlowBuilder breaks(PageFlowBuilder page, int count) {
        for (int index = 0; index < count; index++) {
            page.addPageBreak(b -> { });
        }
        return page;
    }

    private static DocumentSession section(Consumer<PageFlowBuilder> content) {
        DocumentSession session = GraphCompose.document().pageSize(400, 600).margin(DocumentInsets.of(20)).create();
        session.pageFlow(content::accept);
        return session;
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
