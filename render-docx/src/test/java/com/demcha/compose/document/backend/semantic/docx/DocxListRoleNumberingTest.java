package com.demcha.compose.document.backend.semantic.docx;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.dsl.ListBuilder;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.payloads.ParagraphFragmentPayload;
import com.demcha.compose.document.node.ListItem;
import com.demcha.compose.document.node.ListMarker;
import com.demcha.compose.document.node.ListNode;
import com.demcha.compose.document.node.ListNumberFormat;
import com.demcha.compose.document.node.TextAlign;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextStyle;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFHyperlinkRun;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTLvl;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STNumberFormat;

import java.io.ByteArrayInputStream;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A list whose markers carry a number or a task box exports as a list Word owns: Word numbers
 * it in the number's format from its first ordinal, and a task stands in it with the box the
 * page draws.
 *
 * <p>Before, a numbered list reached Word as the text of its numbers, a paragraph per item, and
 * an item of runs — bold, a link — as text after its marker even in a bulleted list: Enter gave a
 * plain paragraph, not the next item, and nothing renumbered. Measured in Word 16 on these
 * files: every item reads as a list item ({@code ListFormat.ListType} 4), its {@code ListString}
 * the number the page draws — {@code 7.} to {@code 10.}, {@code (y)} to {@code (bb)},
 * {@code MMMCMXCIX.}, {@code Step 1:}, {@code %1)} — and Enter after an item, a formatted one
 * included, numbered the new item next and the rest on.</p>
 */
class DocxListRoleNumberingTest {

    @Test
    void aNumberedListIsAWordListThatNumbersItselfFromItsFirstOrdinal() throws Exception {
        try (XWPFDocument document = export(flow -> flow.addList(list -> list.hangingIndent(true)
                .numbered().start(7).items("seven", "eight", "nine")))) {
            List<XWPFParagraph> items = items(document);

            assertThat(items).extracting(XWPFParagraph::getText).containsExactly("seven", "eight", "nine");
            assertThat(items).allSatisfy(item -> {
                assertThat(item.getNumID()).isNotNull();
                assertThat(item.getNumIlvl()).isEqualTo(BigInteger.ZERO);
            });
            CTLvl level = level(document, items.get(0));
            assertThat(level.getNumFmt().getVal()).isEqualTo(STNumberFormat.DECIMAL);
            assertThat(level.getLvlText().getVal()).isEqualTo("%1.");
            assertThat(level.getStart().getVal()).isEqualTo(BigInteger.valueOf(7));
        }
    }

    @Test
    void eachFormatIsWordsOwn() throws Exception {
        record Case(ListNumberFormat format, STNumberFormat.Enum word) {
        }
        for (Case each : List.of(new Case(ListNumberFormat.DECIMAL, STNumberFormat.DECIMAL),
                new Case(ListNumberFormat.LOWER_ALPHA, STNumberFormat.LOWER_LETTER),
                new Case(ListNumberFormat.UPPER_ALPHA, STNumberFormat.UPPER_LETTER),
                new Case(ListNumberFormat.LOWER_ROMAN, STNumberFormat.LOWER_ROMAN),
                new Case(ListNumberFormat.UPPER_ROMAN, STNumberFormat.UPPER_ROMAN))) {
            try (XWPFDocument document = export(flow -> flow.addList(list -> list.hangingIndent(true)
                    .numbered(each.format(), "(", ")").start(3).items("c", "d")))) {
                CTLvl level = level(document, items(document).get(0));

                assertThat(level.getNumFmt().getVal()).as("%s", each.format()).isEqualTo(each.word());
                assertThat(level.getLvlText().getVal()).isEqualTo("(%1)");
                assertThat(level.getStart().getVal()).isEqualTo(BigInteger.valueOf(3));
            }
        }
    }

    @Test
    void theLevelTextIsTheNumberAsThePageDrawsIt() throws Exception {
        // The page draws a marker's value stripped at both ends; Word's tab or space after the
        // number is the gap. "%" before Word's place for the number is a literal: Word showed
        // "%1)" and "%2)" for "%%1)" (measured).
        try (XWPFDocument spaced = export(flow -> flow.addList(list -> list.hangingIndent(true)
                     .numbered(ListNumberFormat.DECIMAL, "  Step ", ":  ").items("a")));
             XWPFDocument percent = export(flow -> flow.addList(list -> list.hangingIndent(true)
                     .numbered(ListNumberFormat.DECIMAL, "%", ")").items("a")))) {
            assertThat(level(spaced, items(spaced).get(0)).getLvlText().getVal()).isEqualTo("Step %1:");
            assertThat(level(percent, items(percent).get(0)).getLvlText().getVal()).isEqualTo("%%1)");
        }
    }

    @Test
    void anAffixWordWouldReadAsANumberStaysText() throws Exception {
        try (XWPFDocument document = export(flow -> flow.addList(list -> list.hangingIndent(true)
                .numbered(ListNumberFormat.DECIMAL, "%2-", ".").items("a")));
             XWPFDocument suffix = export(flow -> flow.addList(list -> list.hangingIndent(true)
                     .numbered(ListNumberFormat.DECIMAL, "", ".%3").items("a")))) {
            assertThat(document.getNumbering()).isNull();
            assertThat(items(document).get(0).getText()).startsWith("%2-1.");
            assertThat(suffix.getNumbering()).as("a suffix as well").isNull();
            assertThat(items(suffix).get(0).getText()).startsWith("1.%3");
        }
    }

    @Test
    void aFormattedItemKeepsItsRunsInTheWordList() throws Exception {
        try (XWPFDocument numbered = export(flow -> flow.addList(list -> list.hangingIndent(true).numbered()
                     .addItem("plain")
                     .addItem(rich -> rich.plain("see ").bold("bold").plain(" and ").link("link", "https://example.com"))));
             XWPFDocument bulleted = export(flow -> flow.addList(list -> list.hangingIndent(true)
                     .addItem(rich -> rich.bold("Label:").plain(" text")).addItem("plain")))) {
            XWPFParagraph rich = items(numbered).get(1);

            assertThat(rich.getNumID()).isEqualTo(items(numbered).get(0).getNumID());
            assertThat(rich.getText()).as("Word draws the number").isEqualTo("see bold and link");
            assertThat(rich.getRuns()).anySatisfy(run -> {
                assertThat(run.text()).isEqualTo("bold");
                assertThat(run.isBold()).isTrue();
            });
            assertThat(rich.getRuns()).anySatisfy(run -> assertThat(run).isInstanceOf(XWPFHyperlinkRun.class));
            XWPFParagraph label = items(bulleted).get(0);
            assertThat(label.getNumID()).as("a bullet item of runs is a Word list's too").isNotNull();
            assertThat(label.getText()).isEqualTo("Label: text");
            assertThat(level(bulleted, label).getLvlText().getVal()).isEqualTo("•");
        }
    }

    @Test
    void theMarkerBeforeAnItemOfRunsIsDrawnInTheListsStyle() throws Exception {
        // Word draws a marker in its paragraph mark's style unless the level states one; an item of
        // runs' mark takes its last run's style, so the level states the list's, as the page draws it.
        DocumentTextStyle large = DocumentTextStyle.builder().size(13).build();
        // A level a list nests is set at the stated column, which takes no measured style of its own.
        try (XWPFDocument document = export(flow -> flow.addList(list -> list.hangingIndent(true)
                .textStyle(DocumentTextStyle.builder().size(9).build())
                .addItem("parent", sub -> sub.addItem(rich -> rich.plain("small, then ").style("large", large)))))) {
            XWPFParagraph item = items(document).get(1);

            assertThat(item.getCTP().getPPr().getRPr().getSzArray(0).getVal()).as("its mark, the last run's")
                    .hasToString("26");
            CTLvl level = level(document, item);
            assertThat(level.isSetRPr()).as("the level states the marker's style").isTrue();
            assertThat(level.getRPr().getSzArray(0).getVal()).as("the list's 9pt").hasToString("18");
        }
    }

    @Test
    void aTaskStandsInAWordListWithTheBoxThePageDraws() throws Exception {
        try (XWPFDocument document = export(flow -> flow.addList(list -> list.hangingIndent(true)
                .addTask(false, rich -> rich.plain("open"))
                .addTask(true, rich -> rich.plain("done"))))) {
            List<XWPFParagraph> items = items(document);

            assertThat(items).hasSize(2);
            assertThat(items.get(0).getNumID()).isNotNull().isEqualTo(items.get(1).getNumID());
            CTLvl level = level(document, items.get(0));
            assertThat(level.getNumFmt().getVal()).isEqualTo(STNumberFormat.NONE);
            assertThat(level.getLvlText().getVal()).isEmpty();
            assertThat(suffix(level)).isEqualTo("nothing");
            for (XWPFParagraph item : items) {
                assertThat(item.getRuns().stream().filter(run -> !run.getEmbeddedPictures().isEmpty()).count())
                        .as("its box, drawn").isEqualTo(1);
            }
        }
    }

    @Test
    void aTaskAmongNumberedItemsTakesNoNumberInWordEither() throws Exception {
        try (XWPFDocument document = export(flow -> flow.addList(list -> list.hangingIndent(true).numbered()
                .addItem("one").addTask(false, rich -> rich.plain("task")).addItem("two")))) {
            List<XWPFParagraph> items = items(document);

            assertThat(items.get(0).getNumID()).isEqualTo(items.get(2).getNumID());
            assertThat(items.get(1).getNumID()).as("the tasks' own list").isNotNull()
                    .isNotEqualTo(items.get(0).getNumID());
            assertThat(level(document, items.get(0)).getStart().getVal()).isEqualTo(BigInteger.ONE);
        }
    }

    @Test
    void everyPlaceAListStandsNumbersOnItsOwn() throws Exception {
        ListNode once = new ListBuilder().hangingIndent(true).numbered().items("one", "two").build();
        try (XWPFDocument document = export(flow -> {
            flow.add(once);
            flow.addParagraph("between");
            flow.add(once);
            flow.addList(list -> list.hangingIndent(true).numbered().items("one", "two"));
            flow.addList(list -> list.hangingIndent(true).numbered().items("one", "two"));
        })) {
            List<BigInteger> lists = items(document).stream().map(XWPFParagraph::getNumID)
                    .filter(java.util.Objects::nonNull).distinct().toList();

            assertThat(lists).as("the same list twice, and two equal adjacent lists, four Word lists").hasSize(4);
            assertThat(lists).allSatisfy(numId -> assertThat(level(document, numId, 0).getStart().getVal())
                    .isEqualTo(BigInteger.ONE));
        }
    }

    @Test
    void numbersWordCannotCountStayText() throws Exception {
        // 1, 3: Word counts one after the other.
        ListNode gap = handBuilt(ListMarker.decimal(1), ListMarker.decimal(3));
        try (XWPFDocument document = export(flow -> flow.add(gap))) {
            assertThat(document.getNumbering()).isNull();
            assertThat(items(document)).extracting(XWPFParagraph::getText)
                    .allSatisfy(text -> assertThat(text).matches("[13]\\..*"));
        }
    }

    @Test
    void numbersAnEditorWritesOtherwiseStayText() throws Exception {
        // Measured in Word 16: letters start again from "a" past 780, Roman numerals past 3999
        // are "MMMM" where the page writes the decimal number, and 0 in either is drawn as nothing.
        // Measured in LibreOffice 24.2: decimals past 65535 count from 0 again, 99999 drawn "34463.".
        // Decimals are otherwise the page's, "0." included.
        record Case(ListNumberFormat format, int start, boolean word) {
        }
        for (Case each : List.of(new Case(ListNumberFormat.LOWER_ALPHA, 779, true),
                new Case(ListNumberFormat.LOWER_ALPHA, 780, false),
                new Case(ListNumberFormat.UPPER_ALPHA, 0, false),
                new Case(ListNumberFormat.UPPER_ROMAN, 3998, true),
                new Case(ListNumberFormat.UPPER_ROMAN, 3999, false),
                new Case(ListNumberFormat.LOWER_ROMAN, 0, false),
                new Case(ListNumberFormat.DECIMAL, 0, true),
                new Case(ListNumberFormat.DECIMAL, 65534, true),
                new Case(ListNumberFormat.DECIMAL, 65535, false),
                new Case(ListNumberFormat.DECIMAL, Integer.MAX_VALUE - 1, false))) {
            try (XWPFDocument document = export(flow -> flow.addList(list -> list.hangingIndent(true)
                    .numbered(each.format(), "", ".").start(each.start()).items("first", "second")))) {
                assertThat(items(document).get(0).getNumID() != null).as("%s from %s", each.format(), each.start())
                        .isEqualTo(each.word());
            }
        }
    }

    @Test
    void aSubListCountsFromItsStartUnderEachItem() throws Exception {
        try (XWPFDocument document = export(flow -> flow.addList(list -> list.hangingIndent(true).numbered()
                .numberedFor(1, ListNumberFormat.LOWER_ALPHA, "", ")")
                .addItem("one", sub -> sub.addItem("a").addItem("b"))
                .addItem("two", sub -> sub.addItem("a"))))) {
            List<XWPFParagraph> items = items(document);

            assertThat(items).extracting(XWPFParagraph::getNumID).as("one Word list")
                    .doesNotContainNull().containsOnly(items.get(0).getNumID());
            assertThat(items).extracting(item -> item.getNumIlvl().intValue()).containsExactly(0, 1, 1, 0, 1);
            CTLvl second = level(document, items.get(1));
            assertThat(second.getNumFmt().getVal()).isEqualTo(STNumberFormat.LOWER_LETTER);
            assertThat(second.getLvlText().getVal()).isEqualTo("%2)");
            assertThat(second.getStart().getVal()).isEqualTo(BigInteger.ONE);
        }
    }

    @Test
    void subListsStartingApartStayText() throws Exception {
        // One level has one w:start.
        try (XWPFDocument document = export(flow -> flow.addList(list -> list.hangingIndent(true)
                .addItem("one", sub -> sub.numbered().start(3).addItem("c"))
                .addItem("two", sub -> sub.numbered().addItem("a"))))) {
            assertThat(document.getNumbering()).isNull();
        }
    }

    @Test
    void numbersUnderATaskStayText() throws Exception {
        // A task stands in a Word list of its own, so nothing of the numbered list stands between
        // two groups under tasks, and Word would count on from the first.
        try (XWPFDocument document = export(flow -> flow.addList(list -> list.hangingIndent(true)
                .item(item -> item.checked(false).text("task").subItems(sub -> sub.numbered().addItem("a")))))) {
            assertThat(items(document).get(1).getNumID()).isNull();
        }
    }

    @Test
    void aNumberedDefinitionNamesNineLevelsSoTabKeepsAMarker() throws Exception {
        // Moved by Tab to a level its definition does not name, Word drew no marker and set the
        // item at the page's edge (measured in Word 16).
        try (XWPFDocument document = export(flow -> flow.addList(list -> list.hangingIndent(true)
                .numbered().items("one")))) {
            BigInteger numId = items(document).get(0).getNumID();
            List<CTLvl> levels = levels(document, numId);

            assertThat(levels).hasSize(9);
            assertThat(levels.get(1).getNumFmt().getVal()).isEqualTo(STNumberFormat.BULLET);
            assertThat(levels.get(1).getLvlText().getVal()).isEqualTo(ListMarker.defaultForDepth(1).value().strip());
        }
        // So does a list holding an item of runs, a bulleted one included; one of plain items keeps
        // the levels it was written with before.
        try (XWPFDocument runs = export(flow -> flow.addList(list -> list.hangingIndent(true)
                     .addItem(rich -> rich.bold("Label:").plain(" text"))));
             XWPFDocument plain = export(flow -> flow.addList(list -> list.hangingIndent(true).items("text")))) {
            assertThat(levels(runs, items(runs).get(0).getNumID())).hasSize(9);
            assertThat(levels(plain, items(plain).get(0).getNumID())).hasSize(1);
        }
    }

    @Test
    void aNumberAtTheStatedColumnIsFollowedByASpace() throws Exception {
        // A nested list keeps the stated 9pt column, narrower than "10." in most faces.
        try (XWPFDocument document = export(flow -> flow.addList(list -> list.hangingIndent(true).numbered()
                .addItem("one", sub -> sub.addItem("child"))))) {
            assertThat(suffix(level(document, items(document).get(0)))).isEqualTo("space");
        }
    }

    @Test
    void aNumberedListsColumnIsThePagesSharedOne() throws Exception {
        List<String> labels = new ArrayList<>();
        for (int n = 1; n <= 10; n++) {
            labels.add("item " + n);
        }
        Export export = exportWithLayout(flow -> flow.addList(list -> list.name("Ten").hangingIndent(true)
                .numbered().items(labels.toArray(String[]::new))));
        try (XWPFDocument document = export.document()) {
            double first = export.markerToText("1.");
            assertThat(export.markerToText("10.")).as("the page's column, shared").isEqualTo(first);
            CTLvl level = level(document, items(document).get(0));

            assertThat(DocxTwips.of(level.getPPr().getInd().getLeft())).isEqualTo(Math.round(first * 20));
            assertThat(DocxTwips.of(level.getPPr().getInd().getHanging())).isEqualTo(Math.round(first * 20));
            assertThat(suffix(level)).as("a tab to it").isNull();
        }
    }

    @Test
    void aTasksTextStandsAtThePagesColumn() throws Exception {
        Export export = exportWithLayout(flow -> flow.addList(list -> list.name("Tasks").hangingIndent(true)
                .addTask(false, rich -> rich.plain("open")).addTask(true, rich -> rich.plain("done"))));
        try (XWPFDocument document = export.document()) {
            double column = export.markerToText(null);
            for (XWPFParagraph item : items(document)) {
                assertThat(item.getCTP().getPPr().isSetInd()).as("an indent of its own").isTrue();
                assertThat(DocxTwips.of(item.getCTP().getPPr().getInd().getLeft()))
                        .as("its lines at the column").isEqualTo(Math.round(column * 20));
                assertThat(item.getCTP().getPPr().getTabs().getTabArray(0).getPos())
                        .as("its text tabbed there").isEqualTo(BigInteger.valueOf(Math.round(column * 20)));
            }
        }
    }

    @Test
    void aDocumentOfListsReadsAsWordListsItemByItem() throws Exception {
        // What a reader of the file checks: every item a paragraph with w:numPr at its level, the
        // definition's format, text and start, and two lists one after the other counted apart.
        try (XWPFDocument document = export(flow -> flow
                .addList(list -> list.hangingIndent(true)
                        .addItem("plain")
                        .addItem(rich -> rich.bold("bold").plain(" and ").link("a link", "https://example.com"))
                        .addItem("parent", sub -> sub.addItem("child")))
                .addList(list -> list.hangingIndent(true).numbered().start(7)
                        .addItem("seven")
                        .addItem(rich -> rich.plain("eight, ").bold("bold")))
                .addList(list -> list.hangingIndent(true).numbered().items("one", "two"))
                .addList(list -> list.hangingIndent(true)
                        .addTask(false, rich -> rich.plain("open"))
                        .addTask(true, rich -> rich.plain("done"))))) {
            List<XWPFParagraph> items = items(document);

            assertThat(items).extracting(XWPFParagraph::getText).containsExactly(
                    "plain", "bold and a link", "parent", "child", "seven", "eight, bold", "one", "two",
                    "\topen", "\tdone");
            assertThat(items).allSatisfy(item -> assertThat(item.getCTP().getPPr().isSetNumPr())
                    .as("a list item: %s", item.getText()).isTrue());
            assertThat(items).extracting(item -> item.getNumIlvl().intValue())
                    .containsExactly(0, 0, 0, 1, 0, 0, 0, 0, 0, 0);
            assertThat(level(document, items.get(0)).getNumFmt().getVal()).isEqualTo(STNumberFormat.BULLET);
            CTLvl seven = level(document, items.get(4));
            assertThat(seven.getNumFmt().getVal()).isEqualTo(STNumberFormat.DECIMAL);
            assertThat(seven.getLvlText().getVal()).isEqualTo("%1.");
            assertThat(seven.getStart().getVal()).isEqualTo(BigInteger.valueOf(7));
            assertThat(items.get(6).getNumID()).as("the next list, counted apart").isNotEqualTo(items.get(4).getNumID());
            assertThat(level(document, items.get(6)).getStart().getVal()).isEqualTo(BigInteger.ONE);
            assertThat(level(document, items.get(8)).getNumFmt().getVal()).isEqualTo(STNumberFormat.NONE);
        }
    }

    @Test
    void aNumberedItemHoldingBlocksExports() throws Exception {
        // The item's block follows it, with no number of its own (DocxListItemBlocksTest).
        try (XWPFDocument document = export(flow -> flow.addList(list -> list.hangingIndent(true).numbered()
                .addItem("one")
                .item(item -> item.text("two").blocks(body -> body.addParagraph("a block")))))) {
            List<XWPFParagraph> items = document.getParagraphs().stream()
                    .filter(p -> p.getText().equals("one") || p.getText().equals("two")).toList();

            assertThat(items).extracting(XWPFParagraph::getText).containsExactly("one", "two");
            assertThat(items).extracting(XWPFParagraph::getNumID).doesNotContainNull()
                    .containsOnly(items.get(0).getNumID());
            assertThat(document.getParagraphs()).filteredOn(p -> p.getText().equals("a block")).singleElement()
                    .satisfies(block -> assertThat(block.getNumID()).isNull());
        }
    }

    // --- helpers ---

    private static ListNode handBuilt(ListMarker... markers) {
        List<ListItem> items = new ArrayList<>();
        for (int index = 0; index < markers.length; index++) {
            items.add(new ListItem("item " + index, markers[index], List.of()));
        }
        return new ListNode("Hand", List.of(), items, ListMarker.bullet(), DocumentTextStyle.DEFAULT, TextAlign.LEFT,
                0, 0, "", true, DocumentInsets.zero(), DocumentInsets.zero(), true, 4);
    }

    private static String suffix(CTLvl level) {
        try (org.apache.xmlbeans.XmlCursor cursor = level.newCursor()) {
            if (!cursor.toFirstChild()) {
                return null;
            }
            do {
                if ("suff".equals(cursor.getName().getLocalPart())) {
                    return cursor.getAttributeText(new javax.xml.namespace.QName(
                            "http://schemas.openxmlformats.org/wordprocessingml/2006/main", "val"));
                }
            } while (cursor.toNextSibling());
            return null;
        }
    }

    private static CTLvl level(XWPFDocument document, XWPFParagraph item) {
        return level(document, item.getNumID(), item.getNumIlvl().intValue());
    }

    private static CTLvl level(XWPFDocument document, BigInteger numId, int ilvl) {
        return levels(document, numId).get(ilvl);
    }

    private static List<CTLvl> levels(XWPFDocument document, BigInteger numId) {
        BigInteger abstractId = document.getNumbering().getNum(numId).getCTNum().getAbstractNumId().getVal();
        return document.getNumbering().getAbstractNum(abstractId).getAbstractNum().getLvlList();
    }

    private static List<XWPFParagraph> items(XWPFDocument document) {
        return document.getParagraphs().stream().filter(p -> !p.getText().isBlank())
                .filter(p -> !p.getText().equals("between")).toList();
    }

    private static XWPFDocument export(Consumer<PageFlowBuilder> author) throws Exception {
        return exportWithLayout(author).document();
    }

    /** The export, and the layout's fragments it was written from. */
    private record Export(XWPFDocument document, List<PlacedFragment> fragments) {

        /**
         * How far right of a marker of these letters its item's text starts on the page; null for
         * a drawn one, whose line holds only the object it draws.
         */
        double markerToText(String letters) {
            for (int index = 0; index + 1 < fragments.size(); index++) {
                if (fragments.get(index).payload() instanceof ParagraphFragmentPayload marker
                    && fragments.get(index + 1).payload() instanceof ParagraphFragmentPayload
                    && (letters == null ? marker.lines().get(0).text().codePoints().noneMatch(Character::isLetterOrDigit)
                        : marker.lines().get(0).text().strip().equals(letters))) {
                    return fragments.get(index + 1).x() - fragments.get(index).x();
                }
            }
            throw new AssertionError("no marker " + letters);
        }
    }

    private static Export exportWithLayout(Consumer<PageFlowBuilder> author) throws Exception {
        byte[] docx;
        List<PlacedFragment> fragments;
        try (DocumentSession session = GraphCompose.document().pageSize(400, 600)
                .margin(DocumentInsets.of(20)).create()) {
            session.pageFlow(author::accept);
            fragments = session.layoutGraph().fragments();
            docx = session.export(new DocxSemanticBackend());
        }
        return new Export(new XWPFDocument(new ByteArrayInputStream(docx)), fragments);
    }
}
