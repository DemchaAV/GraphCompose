package com.demcha.compose.document.backend.semantic.docx;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.layout.PlacedNode;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.node.ListItem;
import com.demcha.compose.document.node.ListMarker;
import com.demcha.compose.document.node.ListNode;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.table.DocumentTableColumn;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTLvl;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A list whose items hold blocks exports each item's blocks after its paragraph and before the
 * items under it, as the page lays them out: each block as its kind is written anywhere, in the
 * column Word sets the item's text in, and with no list numbering of its own, so Word reads it as
 * the item's own paragraph — Enter after the item goes on with the list, and the item after the
 * blocks takes the next number.
 *
 * <p>Before, the export wrote the items alone and dropped their blocks without a word, and the
 * layout's lines of such a list, laid out in pieces between the blocks, were not found: its items
 * were written as if no layout stood behind them.</p>
 */
class DocxListItemBlocksTest {

    /** A numbered list nesting a level: an item with a paragraph, a table and a list of its own. */
    private static final Consumer<PageFlowBuilder> STEPS = page -> page.addList(list -> list
            .name("Steps").hangingIndent(true).numbered().start(7)
            .item(item -> item.text("Install").blocks(b -> b
                    .addParagraph("Run the installer.")
                    .addTable(t -> t.columns(DocumentTableColumn.fixed(80), DocumentTableColumn.fixed(80))
                            .row("a", "b"))
                    .addList(inner -> inner.hangingIndent(true).numbered().start(3).items("inner one", "inner two"))))
            .item(item -> item.text("Restart").blocks(b -> b.addParagraph("Save first."))
                    .subItems(sub -> sub.item(wait -> wait.text("Wait")
                    .blocks(b -> b.addParagraph("Until it settles.")))))
            .addItem("Done"));

    @Test
    void blocksFollowTheirItemAndComeBeforeItsChildren() throws Exception {
        try (XWPFDocument document = DocxExports.withLayout(400, 600, 20, STEPS)) {
            assertThat(texts(document)).containsExactly("Install", "Run the installer.", "[table a|b]", "inner one",
                    "inner two", "Restart", "Save first.", "Wait", "Until it settles.", "Done");
        }
    }

    @Test
    void blocksTakeNoNumberAndTheItemsKeepTheirs() throws Exception {
        try (XWPFDocument document = DocxExports.withLayout(400, 600, 20, STEPS)) {
            List<XWPFParagraph> items = paragraphs(document, "Install", "Restart", "Wait", "Done");
            BigInteger steps = items.get(0).getNumID();

            assertThat(items).extracting(XWPFParagraph::getNumID).containsOnly(steps);
            assertThat(items).extracting(item -> item.getNumIlvl().intValue()).containsExactly(0, 0, 1, 0);
            assertThat(level(document, steps, 0).getStart().getVal()).isEqualTo(BigInteger.valueOf(7));
            for (XWPFParagraph block : paragraphs(document, "Run the installer.", "Save first.", "Until it settles.")) {
                assertThat(block.getCTP().getPPr().isSetNumPr()).as("%s is no item", block.getText()).isFalse();
            }
            XWPFTable table = document.getTables().get(0);
            table.getRows().forEach(row -> row.getTableCells().forEach(cell -> cell.getParagraphs()
                    .forEach(p -> assertThat(p.getNumID()).as("a cell of a block table").isNull())));
        }
    }

    @Test
    void aListAmongTheBlocksIsNumberedOnItsOwn() throws Exception {
        try (XWPFDocument document = DocxExports.withLayout(400, 600, 20, STEPS)) {
            List<XWPFParagraph> inner = paragraphs(document, "inner one", "inner two");
            BigInteger steps = paragraphs(document, "Install").get(0).getNumID();

            assertThat(inner).extracting(XWPFParagraph::getNumID).doesNotContainNull()
                    .containsOnly(inner.get(0).getNumID()).doesNotContain(steps);
            assertThat(inner).extracting(item -> item.getNumIlvl().intValue()).containsOnly(0);
            assertThat(level(document, inner.get(0).getNumID(), 0).getStart().getVal()).isEqualTo(BigInteger.valueOf(3));
            // Under the item: past the column its blocks stand in.
            assertThat(left(inner.get(0))).isGreaterThan(levelLeft(document, steps, 0));
        }
    }

    @Test
    void aBlockStandsWhereWordSetsItsItemsText() throws Exception {
        try (XWPFDocument document = DocxExports.withLayout(400, 600, 20, STEPS)) {
            BigInteger steps = paragraphs(document, "Install").get(0).getNumID();

            assertThat(left(paragraphs(document, "Run the installer.").get(0)))
                    .isEqualTo(levelLeft(document, steps, 0));
            assertThat(left(paragraphs(document, "Until it settles.").get(0)))
                    .as("an item a level in").isEqualTo(levelLeft(document, steps, 1));
            XWPFTable table = document.getTables().get(0);
            long cellMargin = table.getRow(0).getCell(0).getCTTc().getTcPr().getTcMar().getLeft().getW() instanceof
                    BigInteger margin ? margin.longValue() : -1;
            assertThat(table.getCTTbl().getTblPr().getTblInd().getW())
                    .as("its first cell's text at the column").isEqualTo(BigInteger.valueOf(
                            levelLeft(document, steps, 0) + cellMargin));
        }
    }

    @Test
    void aFlatListsBlocksStandAtThePagesColumn() throws Exception {
        // A list that does not nest sets its level at the column the page measured: its blocks too.
        Consumer<PageFlowBuilder> flat = page -> page.addList(list -> list.hangingIndent(true).numbered()
                .addItem("one").item(item -> item.text("two").blocks(b -> b.addParagraph("a block"))));
        try (XWPFDocument document = DocxExports.withLayout(400, 600, 20, flat);
             DocumentSession session = session(flat)) {
            BigInteger numId = paragraphs(document, "one").get(0).getNumID();
            DocxLayoutMetrics layout = DocxLayoutMetrics.of(session.documentGraph(), session.layoutGraph());
            ListNode list = (ListNode) session.documentGraph().roots().get(0).children().get(0);
            DocumentNode block = list.nestedItems().get(1).blocks().get(0);
            double column = layout.placement(block).placementX() - layout.placement(list).placementX();

            assertThat(levelLeft(document, numId, 0)).as("the page's column").isEqualTo(Math.round(column * 20));
            assertThat(left(paragraphs(document, "a block").get(0))).isEqualTo(levelLeft(document, numId, 0));
        }
    }

    @Test
    void aPaddedListsBlocksStandAtItsItemsTextToo() throws Exception {
        // The item's paragraph states its indent, the list's padding in it: the blocks take that
        // column once, not the padding again on top of it.
        Consumer<PageFlowBuilder> padded = page -> page.addList(list -> list.padding(0, 0, 0, 30)
                .hangingIndent(true).numbered()
                .item(item -> item.text("one").blocks(b -> b.addParagraph("a block")
                        .addTable(t -> t.columns(DocumentTableColumn.fixed(80)).row("x"))))
                .addItem("two"));
        try (XWPFDocument document = DocxExports.withLayout(400, 600, 20, padded)) {
            long column = left(paragraphs(document, "one").get(0));
            XWPFTable table = document.getTables().get(0);
            long cellMargin = ((BigInteger) table.getRow(0).getCell(0).getCTTc().getTcPr().getTcMar().getLeft()
                    .getW()).longValue();

            assertThat(column).as("padding and the level's column").isGreaterThan(30 * 20);
            assertThat(left(paragraphs(document, "a block").get(0))).isEqualTo(column);
            assertThat(table.getCTTbl().getTblPr().getTblInd().getW()).isEqualTo(BigInteger.valueOf(column + cellMargin));
        }
    }

    @Test
    void anItemOfAListAmongTheBlocksHasItsOwnBlocksAtItsText() throws Exception {
        Consumer<PageFlowBuilder> deeper = page -> page.addList(list -> list.hangingIndent(true).numbered()
                .item(item -> item.text("outer").blocks(b -> b.addList(inner -> inner.hangingIndent(true).numbered()
                        .item(i -> i.text("inner a").blocks(ib -> ib.addParagraph("inner block")))
                        .addItem("inner b"))))
                .addItem("outer two"));
        try (XWPFDocument document = DocxExports.withLayout(400, 600, 20, deeper);
             DocumentSession session = session(deeper)) {
            assertThat(texts(document)).containsExactly("outer", "inner a", "inner block", "inner b", "outer two");
            assertThat(left(paragraphs(document, "inner block").get(0)))
                    .isEqualTo(left(paragraphs(document, "inner a").get(0))).isGreaterThan(0);
            assertThat(paragraphs(document, "inner block").get(0).getNumID()).isNull();

            DocxLayoutMetrics layout = DocxLayoutMetrics.of(session.documentGraph(), session.layoutGraph());
            ListNode outer = (ListNode) session.documentGraph().roots().get(0).children().get(0);
            ListNode inner = (ListNode) outer.nestedItems().get(0).blocks().get(0);
            assertThat(layout.itemLines(inner)).extracting(line -> line.lines().get(0).text().strip())
                    .containsExactly("inner a", "inner b");
            assertThat(layout.placement(inner.nestedItems().get(0).blocks().get(0))).isNotNull();
        }
    }

    @Test
    void aListHoldingBlocksInATableCellKeepsItsOrderAndWhatFollowsItsLines() throws Exception {
        // Not matched to its table's lines, the list writes its items at the stated column; its
        // blocks still follow their item, and the paragraph after it in the cell keeps its line.
        Consumer<PageFlowBuilder> inACell = page -> page.addTable(t -> t.columns(DocumentTableColumn.fixed(200))
                .rowCells(com.demcha.compose.document.table.DocumentTableCell.node(
                        new com.demcha.compose.document.dsl.SectionBuilder()
                                .addList(l -> l.hangingIndent(true).numbered()
                                        .item(item -> item.text("cell one").blocks(b -> b.addParagraph("cell block")))
                                        .addItem("cell two"))
                                .addParagraph("after the list").build())));
        try (XWPFDocument document = DocxExports.withLayout(400, 600, 20, inACell)) {
            List<XWPFParagraph> cell = document.getTables().get(0).getRow(0).getCell(0).getParagraphs();
            assertThat(cell).extracting(XWPFParagraph::getText)
                    .containsExactly("cell one", "cell block", "cell two", "after the list");
            BigInteger numId = cell.get(0).getNumID();
            assertThat(cell.get(1).getNumID()).isNull();
            assertThat(cell.get(2).getNumID()).isEqualTo(numId);
            assertThat(left(cell.get(1))).isEqualTo(levelLeft(document, numId, 0));
            assertThat(lineOf(cell.get(3))).startsWith("exact ");
        }
    }

    @Test
    void anItemWhoseMarkerIsItsLettersHasItsBlocksWhereThePageSetsThem() throws Exception {
        // Items of one depth with markers of their own are no Word list: each marker is its letters,
        // before the item's text, and the blocks stand where the layout set them, past those letters.
        ListNode mixed = new ListNode("Mixed", List.of(), List.of(
                new ListItem("first", List.of(), ListMarker.custom("-"), List.of(),
                        List.of(new com.demcha.compose.document.dsl.ParagraphBuilder().text("a block").build())),
                new ListItem("second", ListMarker.custom("+"), List.of())),
                ListMarker.bullet(), com.demcha.compose.document.style.DocumentTextStyle.DEFAULT,
                com.demcha.compose.document.node.TextAlign.LEFT, 0, 0, "", true, DocumentInsets.zero(),
                DocumentInsets.zero(), false, 4);
        Consumer<PageFlowBuilder> author = page -> page.add(mixed);
        try (XWPFDocument document = DocxExports.withLayout(400, 600, 20, author);
             DocumentSession session = session(author)) {
            DocxLayoutMetrics layout = DocxLayoutMetrics.of(session.documentGraph(), session.layoutGraph());
            DocumentNode block = mixed.nestedItems().get(0).blocks().get(0);
            double column = layout.placement(block).placementX() - layout.placement(mixed).placementX();
            XWPFParagraph first = paragraphs(document, "- first").get(0);

            assertThat(first.getNumID()).as("its marker is its letters").isNull();
            assertThat(column).as("past the letters").isGreaterThan(1);
            assertThat(left(paragraphs(document, "a block").get(0))).isEqualTo(Math.round(column * 20));
        }
    }

    @Test
    void theItemsOfAListHoldingBlocksAreTheLayoutsLines() throws Exception {
        try (DocumentSession session = session(STEPS)) {
            DocxLayoutMetrics layout = DocxLayoutMetrics.of(session.documentGraph(), session.layoutGraph());
            ListNode list = (ListNode) session.documentGraph().roots().get(0).children().get(0);
            List<DocumentNode> blocks = new ArrayList<>(list.nestedItems().get(0).blocks());
            blocks.addAll(list.nestedItems().get(1).blocks());
            blocks.addAll(list.nestedItems().get(1).children().get(0).blocks());

            assertThat(layout.itemLines(list)).as("one per item, in order")
                    .extracting(item -> item.lines().get(0).text().strip())
                    .containsExactly("Install", "Restart", "Wait", "Done");
            assertThat(blocks).allSatisfy(block -> {
                PlacedNode placed = layout.placement(block);
                assertThat(placed).as("%s placed", layout.pathOf(block)).isNotNull();
                assertThat(layout.pathOf(block)).contains("/ListItemBlocks[");
            });
            assertThat(layout.itemLines((ListNode) blocks.get(2))).as("the list among the blocks, its own")
                    .hasSize(2);
        }
    }

    @Test
    void aWrappedItemOfAListHoldingBlocksTakesTheLayoutsLineGap() throws Exception {
        // The list's gap is written between a wrapped item's lines only where its items are the
        // layout's; with blocks they were not found, and the report said the gap was lost.
        Consumer<PageFlowBuilder> wrapped = page -> page.addList(list -> list.hangingIndent(true).numbered()
                .lineSpacing(4)
                .item(item -> item.text("an item long enough to wrap onto a second line of the page")
                        .blocks(b -> b.addParagraph("a block")))
                .addItem("two"));
        Consumer<PageFlowBuilder> without = page -> page.addList(list -> list.hangingIndent(true).numbered()
                .lineSpacing(4)
                .addItem("an item long enough to wrap onto a second line of the page")
                .addItem("two"));
        DocxExportReport report = DocxExports.report(260, 400, 20, wrapped);

        assertThat(report.notes()).noneSatisfy(note -> assertThat(note.detail()).contains("lineSpacing"));
        String item = "an item long enough to wrap onto a second line of the page";
        try (XWPFDocument document = DocxExports.withLayout(260, 400, 20, wrapped);
             XWPFDocument plain = DocxExports.withLayout(260, 400, 20, without)) {
            String written = lineOf(paragraphs(document, item).get(0));
            assertThat(written).as("the item's lines and the gap").isEqualTo(lineOf(paragraphs(plain, item).get(0)))
                    .startsWith("exact ");
        }
    }

    /** A paragraph's line rule and line, in twips, as Word reads them. */
    private static String lineOf(XWPFParagraph paragraph) {
        var spacing = paragraph.getCTP().getPPr().getSpacing();
        return spacing.getLineRule() + " " + spacing.getLine();
    }

    @Test
    void aListHoldingBlocksRunsOnOverPagesAsTheLayoutBreaksIt() throws Exception {
        Consumer<PageFlowBuilder> long_ = page -> page.addList(list -> {
            list.hangingIndent(true).numbered();
            for (int index = 1; index <= 12; index++) {
                int number = index;
                list.item(item -> item.text("item " + number).blocks(b -> b.addParagraph("block " + number)));
            }
        });
        try (DocumentSession session = session(300, 200, long_)) {
            assertThat(session.layoutGraph().totalPages()).as("the list runs over pages").isGreaterThan(1);
        }
        try (XWPFDocument document = DocxExports.withLayout(300, 200, 20, long_)) {
            List<String> expected = new ArrayList<>();
            for (int index = 1; index <= 12; index++) {
                expected.add("item " + index);
                expected.add("block " + index);
            }
            assertThat(texts(document)).containsExactlyElementsOf(expected);
            List<XWPFParagraph> items = document.getParagraphs().stream()
                    .filter(p -> p.getText().startsWith("item ")).toList();
            assertThat(items).extracting(XWPFParagraph::getNumID).doesNotContainNull()
                    .containsOnly(items.get(0).getNumID());
            assertThat(document.getParagraphs().stream().filter(p -> p.getText().startsWith("block ")))
                    .allSatisfy(block -> assertThat(block.getNumID()).isNull());
        }
        DocxExportReport report = DocxExports.report(300, 200, 20, long_);
        assertThat(report.notes()).noneSatisfy(note -> assertThat(note.detail()).contains("not measured"));
    }

    /** Twelve items of one line, each with a block of one line: item 5 opens the second page, its block under it. */
    private static final Consumer<PageFlowBuilder> ONE_BLOCK_EACH = page -> page.addList(list -> {
        list.hangingIndent(true).numbered().itemSpacing(6);
        for (int index = 1; index <= 12; index++) {
            int number = index;
            list.item(item -> item.text("item " + number).blocks(b -> b.addParagraph("block " + number)));
        }
    });

    /**
     * Eight items of one line, each with two blocks of a line: item 6 ends the second page and its
     * blocks open the third, item 7 under them.
     */
    private static final Consumer<PageFlowBuilder> TWO_BLOCKS_EACH = page -> page.addList(list -> {
        list.hangingIndent(true).numbered().itemSpacing(6);
        for (int index = 1; index <= 8; index++) {
            int number = index;
            list.item(item -> item.text("item " + number)
                    .blocks(b -> b.addParagraph("block " + number + "a").addParagraph("block " + number + "b")));
        }
    });

    @Test
    void aBlockOnItsItemsPageDoesNotOpenIt() throws Exception {
        // A block the layout sets on the page its item opens is no block opening the page: taken for
        // one, it held its top edge on a line of its own, an empty paragraph between it and its item.
        try (DocumentSession session = session(300, 200, ONE_BLOCK_EACH)) {
            DocxLayoutMetrics layout = DocxLayoutMetrics.of(session.documentGraph(), session.layoutGraph());
            ListNode list = (ListNode) session.documentGraph().roots().get(0).children().get(0);
            assertThat(layout.placement(list.nestedItems().get(4).blocks().get(0)).startPage()).isEqualTo(1);
            assertThat(layout.itemLines(list).get(4).page()).as("item 5 opens the page").isEqualTo(1);
            assertThat(layout.itemLines(list).get(3).page()).isEqualTo(0);
        }
        try (XWPFDocument document = DocxExports.withLayout(300, 200, 20, ONE_BLOCK_EACH)) {
            assertThat(document.getParagraphs()).extracting(XWPFParagraph::getText).doesNotContain("");
        }
    }

    @Test
    void theSpaceAboveEachBlockIsTheListsItemSpacing() throws Exception {
        try (XWPFDocument document = DocxExports.withLayout(300, 200, 20, TWO_BLOCKS_EACH)) {
            for (String block : List.of("block 2a", "block 2b", "block 5a", "block 5b", "block 8a", "block 8b")) {
                assertThat(spacingBefore(paragraphs(document, block).get(0))).as(block).isEqualTo(120);
            }
        }
    }

    @Test
    void anItemAfterBlocksOpensItsPageOnlyWhereTheLayoutDoes() throws Exception {
        // Item 7 stands under item 6's blocks on the page they open: it is spaced as any item, not
        // as one opening its page, which gives back what the items above it were lowered by.
        try (DocumentSession session = session(300, 200, TWO_BLOCKS_EACH)) {
            DocxLayoutMetrics layout = DocxLayoutMetrics.of(session.documentGraph(), session.layoutGraph());
            ListNode list = (ListNode) session.documentGraph().roots().get(0).children().get(0);
            assertThat(layout.itemLines(list).get(5).page()).as("item 6").isEqualTo(1);
            assertThat(layout.placement(list.nestedItems().get(5).blocks().get(0)).startPage()).isEqualTo(2);
            assertThat(layout.itemLines(list).get(6).page()).as("item 7").isEqualTo(2);
        }
        try (XWPFDocument document = DocxExports.withLayout(300, 200, 20, TWO_BLOCKS_EACH)) {
            assertThat(spacingBefore(paragraphs(document, "item 7").get(0))).isEqualTo(120);
        }
    }

    private static long spacingBefore(XWPFParagraph paragraph) {
        var spacing = paragraph.getCTP().getPPr().getSpacing();
        return spacing == null || !spacing.isSetBefore() ? 0 : ((BigInteger) spacing.getBefore()).longValue();
    }

    @Test
    void aListHoldingBlocksExportsWithoutLayoutToo() throws Exception {
        try (XWPFDocument document = DocxExports.withoutLayout(400, 600, 20, STEPS)) {
            assertThat(texts(document)).containsExactly("Install", "Run the installer.", "[table a|b]", "inner one",
                    "inner two", "Restart", "Save first.", "Wait", "Until it settles.", "Done");
            BigInteger steps = paragraphs(document, "Install").get(0).getNumID();
            assertThat(left(paragraphs(document, "Run the installer.").get(0))).isEqualTo(levelLeft(document, steps, 0));
        }
    }

    // --- helpers ---

    private static DocumentSession session(Consumer<PageFlowBuilder> content) {
        return session(400, 600, content);
    }

    private static DocumentSession session(double width, double height, Consumer<PageFlowBuilder> content) {
        DocumentSession session = GraphCompose.document().pageSize(width, height).margin(DocumentInsets.of(20)).create();
        session.pageFlow(content::accept);
        session.layoutGraph();
        return session;
    }

    /** The body in order: a paragraph's text, a table as its cells; blank paragraphs left out. */
    private static List<String> texts(XWPFDocument document) {
        List<String> texts = new ArrayList<>();
        for (IBodyElement element : document.getBodyElements()) {
            if (element instanceof XWPFParagraph paragraph && !paragraph.getText().isBlank()) {
                texts.add(paragraph.getText());
            } else if (element instanceof XWPFTable table) {
                List<String> cells = new ArrayList<>();
                table.getRows().forEach(row -> row.getTableCells().forEach(cell -> cells.add(cell.getText())));
                texts.add("[table " + String.join("|", cells) + "]");
            }
        }
        return texts;
    }

    private static List<XWPFParagraph> paragraphs(XWPFDocument document, String... texts) {
        List<XWPFParagraph> found = new ArrayList<>();
        for (String text : texts) {
            List<XWPFParagraph> matches = document.getParagraphs().stream()
                    .filter(p -> p.getText().equals(text)).toList();
            assertThat(matches).as("one paragraph %s", text).hasSize(1);
            found.add(matches.get(0));
        }
        return found;
    }

    /** A paragraph's own left indent, in twips, 0 where it states none. */
    private static long left(XWPFParagraph paragraph) {
        var properties = paragraph.getCTP().getPPr();
        if (properties != null && properties.isSetInd() && properties.getInd().isSetLeft()) {
            return ((BigInteger) properties.getInd().getLeft()).longValue();
        }
        return 0;
    }

    private static long levelLeft(XWPFDocument document, BigInteger numId, int ilvl) {
        return ((BigInteger) level(document, numId, ilvl).getPPr().getInd().getLeft()).longValue();
    }

    private static CTLvl level(XWPFDocument document, BigInteger numId, int ilvl) {
        BigInteger abstractId = document.getNumbering().getNum(numId).getCTNum().getAbstractNumId().getVal();
        return document.getNumbering().getAbstractNum(abstractId).getAbstractNum().getLvlList().get(ilvl);
    }
}
