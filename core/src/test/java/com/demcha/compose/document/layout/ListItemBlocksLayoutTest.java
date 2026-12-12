package com.demcha.compose.document.layout;

import com.demcha.compose.document.dsl.AbstractFlowBuilder;
import com.demcha.compose.document.dsl.ListBuilder;
import com.demcha.compose.document.dsl.SectionBuilder;
import com.demcha.compose.document.image.DocumentImageData;
import com.demcha.compose.document.layout.payloads.ImageFragmentPayload;
import com.demcha.compose.document.layout.payloads.ParagraphFragmentPayload;
import com.demcha.compose.document.layout.payloads.ParagraphLine;
import com.demcha.compose.document.layout.payloads.PreparedListLayout;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.layout.payloads.TableRowFragmentPayload;
import com.demcha.compose.document.node.ListMarker;
import com.demcha.compose.document.node.ListNode;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.table.DocumentTableCell;
import com.demcha.compose.document.table.DocumentTableColumn;
import com.demcha.compose.engine.components.style.Margin;
import com.demcha.compose.font.FontLibrary;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.mock;

/**
 * A list item's blocks are laid out in the item's text column: after its lead content
 * and before its sub-items, at the x its text starts at, and split across pages as the
 * blocks split.
 *
 * <p>The canvas is 400×400 with 20pt margins: a 360pt square of content. Every character
 * measures 10pt and every line 10pt, so a one-character marker is 10pt wide, the default
 * gap after it is 4pt, and a hanging-indent item's text starts 14pt in.</p>
 */
class ListItemBlocksLayoutTest {

    private static final LayoutCanvas CANVAS = LayoutCanvas.from(400, 400, Margin.of(20));
    private static final double LEFT = 20;
    private static final double TOP = 380;
    private static final double BOTTOM = 20;
    private static final double GAP = ListNode.DEFAULT_MARKER_GAP;
    private static final double EPS = 1e-6;

    // --- where a block sits -------------------------------------------------

    @Test
    void aBlockStartsAtTheItemsTextAndIsAsWideAsTheRowLessThatIndent() {
        LayoutGraph graph = compile(flow -> flow.addList(list -> list.name("L").hangingIndent(true)
                .item(item -> item.text("Lead").blocks(b -> b.addParagraph(p -> p.name("P").text("Block"))))));

        double contentX = 10 + GAP;
        assertThat(text(graph, "Lead").x()).isCloseTo(LEFT + contentX, within(EPS));
        assertThat(text(graph, "Block").x()).isCloseTo(LEFT + contentX, within(EPS));
        assertThat(node(graph, "ListItemBlocks").placementX()).isCloseTo(LEFT, within(EPS));
        assertThat(node(graph, "ListItemBlocks").padding().left()).isCloseTo(contentX, within(EPS));
        // The block's column is the row less the indent, 346pt: a 360pt line fits the page and
        // wraps in the block, a 340pt one fits both.
        String fullRow = "x".repeat(34) + " y";
        assertThat(texts(compile(flow -> flow.addParagraph(fullRow)))).containsExactly(fullRow);
        assertThat(texts(compile(flow -> flow.addList(list -> list.hangingIndent(true)
                .item(item -> item.text("Lead").blocks(b -> b.addParagraph(fullRow)))))))
                .containsExactly("•", "Lead", "x".repeat(34) + "|y");
        assertThat(texts(compile(flow -> flow.addList(list -> list.hangingIndent(true)
                .item(item -> item.text("Lead").blocks(b -> b.addParagraph("x".repeat(34))))))))
                .containsExactly("•", "Lead", "x".repeat(34));
    }

    @Test
    void theListsPaddingAndMarginMoveTheBlockWithTheText() {
        LayoutGraph graph = compile(flow -> flow.addList(list -> list.hangingIndent(true)
                .padding(DocumentInsets.of(6)).margin(new DocumentInsets(0, 0, 0, 5))
                .item(item -> item.text("Lead").blocks(b -> b.addParagraph("Block")))));

        assertThat(text(graph, "Lead").x()).isCloseTo(LEFT + 5 + 6 + 10 + GAP, within(EPS));
        assertThat(text(graph, "Block").x()).isCloseTo(text(graph, "Lead").x(), within(EPS));
    }

    @Test
    void aNumberedItemsBlockStartsInTheSharedNumberColumn() {
        LayoutGraph graph = compile(flow -> flow.addList(list -> {
            list.hangingIndent(true).numbered();
            for (int i = 1; i <= 10; i++) {
                int n = i;
                list.item(item -> item.text("Item " + n).blocks(b -> b.addParagraph("Block " + n)));
            }
        }));

        // "10." is three characters wide, and "1." through "9." share its column.
        double contentX = 30 + GAP;
        for (int i = 1; i <= 10; i++) {
            assertThat(text(graph, "Item " + i).x()).as("item %d", i).isCloseTo(LEFT + contentX, within(EPS));
            assertThat(text(graph, "Block " + i).x()).as("block %d", i).isCloseTo(LEFT + contentX, within(EPS));
        }
    }

    @Test
    void aNestedItemsBlockStartsAtItsOwnDepthsText() {
        LayoutGraph graph = compile(flow -> flow.addList(list -> list.hangingIndent(true)
                .item(item -> item.text("Top").blocks(b -> b.addParagraph("Top block"))
                        .subItems(sub -> sub.item(child -> child.text("Child")
                                .blocks(b -> b.addParagraph("Child block")))))));

        double topX = 10 + GAP;
        double childX = topX + 10 + GAP;
        assertThat(text(graph, "Top block").x()).isCloseTo(LEFT + topX, within(EPS));
        assertThat(text(graph, "◦").x()).isCloseTo(LEFT + topX, within(EPS));
        assertThat(text(graph, "Child").x()).isCloseTo(LEFT + childX, within(EPS));
        assertThat(text(graph, "Child block").x()).isCloseTo(LEFT + childX, within(EPS));
    }

    @Test
    void aLegacyListsBlockStartsWhereTheItemsTextStartsOnItsFirstLine() {
        LayoutGraph graph = compile(flow -> flow.addList(list -> list
                .item(item -> item.text("Top").blocks(b -> b.addParagraph("Top block"))
                        .subItems(sub -> sub.item(child -> child.text("Child")
                                .blocks(b -> b.addParagraph("Child block")))))));

        // "• Top" and "  ◦ Child", indented by two no-break spaces: the text follows two and
        // four characters of prefix.
        assertThat(texts(graph)).containsExactly("• Top", "Top block", "  ◦ Child", "Child block");
        assertThat(text(graph, "• Top").x()).isCloseTo(LEFT, within(EPS));
        assertThat(text(graph, "Top block").x()).isCloseTo(LEFT + 20, within(EPS));
        assertThat(text(graph, "Child block").x()).isCloseTo(LEFT + 40, within(EPS));
    }

    @Test
    void tableImageAndStyledParagraphBlocksAllStartAtTheText() throws Exception {
        DocumentImageData image = DocumentImageData.fromBytes(onePixelPng());
        LayoutGraph graph = compile(flow -> flow.addList(list -> list.name("L").hangingIndent(true)
                .item(item -> item.text("Lead").blocks(b -> b
                        .addParagraph(p -> p.name("Code").text("code()").padding(DocumentInsets.of(2)))
                        .addTable(t -> t.name("T").columns(DocumentTableColumn.fixed(80), DocumentTableColumn.fixed(80))
                                .row("a", "b"))
                        .addImage(image, 40, 20)))));

        double x = LEFT + 10 + GAP;
        assertThat(node(graph, "ParagraphNode").placementX()).isCloseTo(x, within(EPS));
        assertThat(text(graph, "code()").x()).isCloseTo(x, within(EPS));
        assertThat(node(graph, "TableNode").placementX()).isCloseTo(x, within(EPS));
        assertThat(graph.fragments()).filteredOn(f -> f.payload() instanceof TableRowFragmentPayload)
                .singleElement().satisfies(row -> assertThat(row.x()).isCloseTo(x, within(EPS)));
        assertThat(graph.fragments()).filteredOn(f -> f.payload() instanceof ImageFragmentPayload)
                .singleElement().satisfies(img -> assertThat(img.x()).isCloseTo(x, within(EPS)));
    }

    @Test
    void aListInATableCellPlacesItsBlocksInsideTheCell() {
        LayoutGraph graph = compile(flow -> flow.addTable(table -> table.name("T")
                .columns(DocumentTableColumn.fixed(100), DocumentTableColumn.fixed(200))
                .rowCells(DocumentTableCell.text("left"), DocumentTableCell.node(new ListBuilder().hangingIndent(true)
                        .item(item -> item.text("Lead").blocks(b -> b.addParagraph("Block")))
                        .addItem("Next")
                        .build()))));

        Box lead = text(graph, "Lead");
        assertThat(lead.x()).isGreaterThan(LEFT + 100 + 10);
        assertThat(text(graph, "•", 0).x()).isCloseTo(lead.x() - 10 - GAP, within(EPS));
        assertThat(text(graph, "Block").x()).isCloseTo(lead.x(), within(EPS));
        assertThat(text(graph, "Block").top()).isCloseTo(lead.bottom(), within(EPS));
        assertThat(text(graph, "Next").top()).isCloseTo(text(graph, "Block").bottom(), within(EPS));
    }

    // --- order and spacing --------------------------------------------------

    @Test
    void anItemsLeadComesFirstThenItsBlocksThenItsSubItemsThenTheNextItem() {
        LayoutGraph graph = compile(flow -> flow.addList(list -> list.hangingIndent(true)
                .item(item -> item.text("Lead")
                        .blocks(b -> b.addParagraph("First block").addParagraph("Second block"))
                        .subItems(sub -> sub.addItem("Sub one").addItem("Sub two")))
                .addItem("Next")));

        assertThat(texts(graph)).containsExactly(
                "•", "Lead", "First block", "Second block", "◦", "Sub one", "◦", "Sub two", "•", "Next");
        assertThat(topsOf(graph, "Lead", "First block", "Second block", "Sub one", "Sub two", "Next"))
                .containsExactly(TOP, TOP - 10, TOP - 20, TOP - 30, TOP - 40, TOP - 50);
    }

    @Test
    void itemSpacingSeparatesEveryPieceAndABlocksOwnMarginAddsToIt() {
        LayoutGraph graph = compile(flow -> flow.addList(list -> list.hangingIndent(true).itemSpacing(3)
                .item(item -> item.text("Lead")
                        .blocks(b -> b.addParagraph("First").addParagraph(p -> p.text("Second")
                                .margin(new DocumentInsets(5, 0, 0, 0)))))
                .addItem("Next")
                .addItem("Last")));

        assertThat(topsOf(graph, "Lead", "First", "Second", "Next", "Last"))
                .containsExactly(TOP, TOP - 13, TOP - 13 - 18, TOP - 13 - 18 - 13, TOP - 13 - 18 - 13 - 13);
    }

    @Test
    void aMarkerOnlyItemStandsOnItsOwnRowAboveItsBlocks() {
        LayoutGraph graph = compile(flow -> flow.addList(list -> list.hangingIndent(true)
                .item(item -> item.text("").blocks(b -> b.addParagraph("Block")))));

        assertThat(text(graph, "•").top()).isCloseTo(TOP, within(EPS));
        assertThat(text(graph, "Block").top()).isCloseTo(TOP - 10, within(EPS));
        assertThat(text(graph, "Block").x()).isCloseTo(LEFT + 10 + GAP, within(EPS));
    }

    @Test
    void anItemThatDrawsNothingStillPlacesItsBlocks() {
        LayoutGraph graph = compile(flow -> flow.addList(list -> list.hangingIndent(true).noMarker()
                .addItem("Before")
                .item(item -> item.text("").blocks(b -> b.addParagraph("Kept")))));

        assertThat(texts(graph)).contains("Kept");
        assertThat(text(graph, "Kept").x()).isCloseTo(LEFT, within(EPS));
        // The item keeps its row, empty, and its blocks follow it.
        assertThat(text(graph, "Kept").top()).isCloseTo(text(graph, "Before").bottom() - 10, within(EPS));
    }

    @Test
    void aLegacyItemThatDrawsNothingHasItsBlocksFollowTheRowAbove() {
        LayoutGraph graph = compile(flow -> flow.addList(list -> list.noMarker()
                .addItem("Before")
                .item(item -> item.text("").blocks(b -> b.addParagraph("Kept")))));

        assertThat(texts(graph)).containsExactly("Before", "Kept");
        assertThat(text(graph, "Kept").x()).isCloseTo(LEFT, within(EPS));
        assertThat(text(graph, "Kept").top()).isCloseTo(text(graph, "Before").bottom(), within(EPS));
    }

    /** A table of fixed columns wider than the item's column is refused, as in a padded section. */
    @Test
    void aFixedTableWiderThanTheItemsColumnIsRefusedAsInAPaddedSection() {
        // 355pt of columns: the page's 360 hold it, the item's 346 do not.
        assertThat(named(compile(flow -> flow.addTable(t -> t.name("T").columns(DocumentTableColumn.fixed(355))
                .row("Cell"))), "T").startPage()).isZero();
        assertThatThrownBy(() -> compile(flow -> flow.addSection("S", s -> s.padding(new DocumentInsets(0, 0, 0, 14))
                .addTable(t -> t.columns(DocumentTableColumn.fixed(355)).row("Cell")))))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> compile(flow -> flow.addList(list -> list.hangingIndent(true)
                .item(item -> item.text("Lead").blocks(b -> b.addTable(t -> t
                        .columns(DocumentTableColumn.fixed(355)).row("Cell")))))))
                .isInstanceOf(IllegalStateException.class);
    }

    // --- a list among the blocks --------------------------------------------

    @Test
    void aListAmongTheBlocksIsNumberedFromItsOwnStart() {
        LayoutGraph graph = compile(flow -> flow.addList(list -> list.hangingIndent(true).numbered().start(7)
                .item(item -> item.text("Seventh").blocks(b -> b.addList(inner -> inner.hangingIndent(true)
                        .numbered().items("Inner one", "Inner two"))))
                .addItem("Eighth")));

        assertThat(texts(graph)).containsExactly(
                "7.", "Seventh", "1.", "Inner one", "2.", "Inner two", "8.", "Eighth");
        double outerText = LEFT + 20 + GAP;
        assertThat(text(graph, "1.").x()).isCloseTo(outerText, within(EPS));
        assertThat(text(graph, "Inner one").x()).isCloseTo(outerText + 20 + GAP, within(EPS));
    }

    // --- pagination ---------------------------------------------------------

    @Test
    void aListWithBlocksSplitsAcrossPagesBetweenAndInsideItsPieces() {
        String longParagraph = "lorem ipsum dolor ".repeat(60).trim();
        LayoutGraph graph = compile(flow -> {
            flow.addList(list -> list.name("L").hangingIndent(true).padding(new DocumentInsets(5, 0, 7, 0))
                    .item(item -> item.text("Alpha")
                            .blocks(b -> b.addParagraph(p -> p.name("Long").text(longParagraph))
                                    .addTable(t -> t.name("T").columns(DocumentTableColumn.fixed(100))
                                            .rows(rows(40))))
                            .subItems(sub -> sub.addItem("Child one").addItem("Child two")))
                    .addItem("Bravo"));
            flow.addParagraph(p -> p.name("After").text("After"));
        });

        PlacedNode list = named(graph, "L");
        assertThat(list.startPage()).isZero();
        assertThat(list.endPage()).isGreaterThanOrEqualTo(2);
        assertThat(named(graph, "Long").endPage()).isGreaterThan(named(graph, "Long").startPage());
        assertThat(named(graph, "T").endPage()).isGreaterThan(named(graph, "T").startPage());

        List<Box> boxes = listBoxes(graph, list.path());
        // Nothing of the list overlaps anything else of it on any page.
        for (int page = 0; page <= list.endPage(); page++) {
            int p = page;
            List<Box> onPage = boxes.stream().filter(b -> b.page() == p)
                    .sorted(Comparator.comparingDouble(Box::top).reversed()).toList();
            assertThat(onPage).as("page %d holds part of the list", page).isNotEmpty();
            for (int i = 1; i < onPage.size(); i++) {
                Box above = onPage.get(i - 1);
                Box below = onPage.get(i);
                boolean sameRow = Math.abs(above.top() - below.top()) < EPS
                                  && Math.abs(above.bottom() - below.bottom()) < EPS;
                assertThat(sameRow || below.top() <= above.bottom() + EPS)
                        .as("page %d: %s overlaps %s", page, below, above).isTrue();
                assertThat(below.bottom()).as("page %d: %s inside the page", page, below)
                        .isGreaterThanOrEqualTo(BOTTOM - EPS);
            }
        }
        // Every piece is there once, in order: the lead, the paragraph, all 40 rows, the sub-items, the next item.
        List<String> order = boxes.stream().map(Box::text).filter(t -> !t.isEmpty()).toList();
        assertThat(order.get(0)).isEqualTo("•");
        assertThat(order.get(1)).isEqualTo("Alpha");
        assertThat(order.subList(order.size() - 6, order.size()))
                .containsExactly("◦", "Child one", "◦", "Child two", "•", "Bravo");
        String paragraph = order.stream().filter(t -> t.startsWith("lorem") || t.startsWith("ipsum")
                                                      || t.startsWith("dolor")).collect(Collectors.joining("|"));
        assertThat(paragraph.replace('|', ' ')).isEqualTo(longParagraph);
        assertThat(boxes).filteredOn(Box::tableRow).hasSize(40);
        assertThat(boxes.indexOf(boxes.stream().filter(Box::tableRow).findFirst().orElseThrow()))
                .isGreaterThan(order.indexOf("Alpha"));

        // The top padding opens the first page; the bottom padding closes the last one only.
        assertThat(boxes.get(0).top()).isCloseTo(TOP - 5, within(EPS));
        Box last = boxes.get(boxes.size() - 1);
        assertThat(last.page()).isEqualTo(list.endPage());
        Box after = text(graph, "After");
        assertThat(after.page()).isEqualTo(list.endPage());
        assertThat(after.top()).isCloseTo(last.bottom() - 7, within(EPS));
        // On a page the list goes on from, its content runs to the foot of the page, short of it by
        // less than the next unit, which did not fit: no bottom padding is held back there.
        for (int page = 0; page < list.endPage(); page++) {
            int p = page;
            double lowest = boxes.stream().filter(b -> b.page() == p).mapToDouble(Box::bottom).min().orElseThrow();
            double nextUnit = boxes.stream().filter(b -> b.page() == p + 1)
                    .max(Comparator.comparingDouble(Box::top)).map(b -> b.top() - b.bottom()).orElseThrow();
            assertThat(lowest - BOTTOM).as("page %d", page).isLessThan(nextUnit);
        }
    }

    @Test
    void aKeepWithNextHeadingStaysWithTheListsFirstRow() {
        String longBlock = "lorem ipsum dolor ".repeat(80).trim();
        LayoutGraph graph = compile(flow -> {
            flow.addSpacer(s -> s.name("Filler").width(5).height(335));
            flow.addSection("H", heading -> heading.keepWithNext().addParagraph("Heading"));
            flow.addList(list -> list.name("L").hangingIndent(true)
                    .item(item -> item.text("Lead").blocks(b -> b.addParagraph(longBlock))));
        });

        // 25pt are left: the heading and the list's first row fit there, the whole list, taller
        // than a page, does not. The heading stays, with the lead under it.
        assertThat(named(graph, "H").startPage()).isZero();
        assertThat(named(graph, "L").startPage()).isZero();
        assertThat(text(graph, "Lead").page()).isZero();
        assertThat(text(graph, "Lead").top()).isCloseTo(text(graph, "Heading").bottom(), within(EPS));
    }

    /** A run of rows split between two of its rows goes on with the rows' geometry on the next page. */
    @Test
    void aRunOfRowsSplitBetweenRowsKeepsItsGeometryOnTheNextPage() {
        LayoutGraph graph = compile(flow -> flow.addList(list -> list.hangingIndent(true)
                .item(item -> item.text("Top").subItems(sub -> {
                    for (int i = 1; i <= 40; i++) {
                        sub.addItem("Child " + i);
                    }
                }))
                .item(item -> item.text("Last").blocks(b -> b.addParagraph("Block")))));

        List<Box> children = boxes(graph).stream().filter(b -> b.text().startsWith("Child ")).toList();
        assertThat(children).hasSize(40);
        assertThat(children).extracting(Box::page).contains(0, 1);
        double childX = children.get(0).x();
        assertThat(childX).isGreaterThan(text(graph, "Top").x());
        assertThat(children).allSatisfy(child -> assertThat(child.x()).isCloseTo(childX, within(EPS)));
        assertThat(text(graph, "Block").x()).isCloseTo(text(graph, "Last").x(), within(EPS));
        assertThat(text(graph, "Block").page()).isEqualTo(text(graph, "Last").page());
    }

    /**
     * A section that opens with the list opens where the list's first line fits, as it does
     * for a list without blocks: the lead's first lines stay on this page and the rest of it
     * runs onto the next.
     */
    @Test
    void aSectionOpeningWithTheListStaysWhereTheLeadsFirstLineFits() {
        String longLead = "lorem ipsum dolor ".repeat(8).trim();
        LayoutGraph graph = compile(flow -> {
            flow.addSpacer(s -> s.name("Filler").width(5).height(330));
            flow.addSection("S", section -> section.addList(list -> list.name("L").hangingIndent(true)
                    .item(item -> item.text(longLead).blocks(b -> b.addParagraph("Block")))));
        });

        assertThat(named(graph, "S").startPage()).isZero();
        assertThat(named(graph, "L").startPage()).isZero();
        assertThat(boxes(graph)).filteredOn(b -> b.text().startsWith("lorem"))
                .extracting(Box::page).containsExactly(0, 1);
        assertThat(text(graph, "Block").page()).isEqualTo(1);
    }

    /** A run of rows takes its content width from the width it is prepared at. */
    @Test
    void aRunOfRowsWrapsInTheWidthItIsPreparedAt() {
        ListNode node = new ListBuilder().hangingIndent(true)
                .item(item -> item.text("Lead").blocks(b -> b.addParagraph("Block")))
                .build();
        DocumentLayoutPassContext pass = new DocumentLayoutPassContext(
                BuiltInNodeDefinitions.registerDefaults(new NodeRegistry()), CANVAS,
                mock(FontLibrary.class), new FixedWidthMeasurement(10.0), false,
                Map.of(), null, Map.of());
        PreparedNode<ListNode> prepared = ListItemBlocks.prepare(node, pass, BoxConstraints.natural(360));
        DocumentNode rows = prepared.requirePreparedLayout(PreparedChildren.class).children().get(0);

        assertThat(pass.prepare(rows, BoxConstraints.natural(200)).requirePreparedLayout(PreparedListLayout.class)
                .items().get(0).geometry().contentWidth()).isCloseTo(200 - 10 - GAP, within(EPS));
        assertThat(pass.prepare(rows, BoxConstraints.natural(360)).requirePreparedLayout(PreparedListLayout.class)
                .items().get(0).geometry().contentWidth()).isCloseTo(360 - 10 - GAP, within(EPS));
    }

    // --- a list without blocks ----------------------------------------------

    @Test
    void aListWithoutBlocksIsStillOneLeaf() {
        LayoutGraph graph = compile(flow -> flow.addList(list -> list.name("L").hangingIndent(true)
                .addItem("One", sub -> sub.addItem("Child"))
                .addItem("Two")));

        assertThat(graph.nodes()).extracting(PlacedNode::nodeKind).containsExactly("SectionNode", "ListNode");
        assertThat(graph.fragments()).allSatisfy(f -> assertThat(f.path()).isEqualTo(named(graph, "L").path()));
        assertThat(ListItemBlocks.holdsBlocks(new ListBuilder().addItem("One", sub -> sub.addItem("Child")).build()))
                .isFalse();
        assertThat(ListItemBlocks.holdsBlocks(new ListBuilder().addItem("One", sub -> sub
                .item(item -> item.text("Deep").blocks(b -> b.addParagraph("Block")))).build()))
                .isTrue();
    }

    // --- helpers ------------------------------------------------------------

    private static String[][] rows(int count) {
        String[][] rows = new String[count][];
        for (int i = 0; i < count; i++) {
            rows[i] = new String[]{"row " + i};
        }
        return rows;
    }

    /** One placed fragment: its path, page and box, and the text of its lines joined by "|". */
    private record Box(String path, int page, double x, double top, double bottom, String text, boolean tableRow) {
    }

    private static List<Box> boxes(LayoutGraph graph) {
        List<Box> out = new ArrayList<>();
        for (PlacedFragment f : graph.fragments()) {
            String text = "";
            if (f.payload() instanceof ParagraphFragmentPayload p) {
                text = p.lines().stream().map(ParagraphLine::text).collect(Collectors.joining("|"));
            }
            out.add(new Box(f.path(), f.pageIndex(), f.x(), f.y() + f.height(), f.y(), text,
                    f.payload() instanceof TableRowFragmentPayload));
        }
        return out;
    }

    private static List<Box> listBoxes(LayoutGraph graph, String listPath) {
        return boxes(graph).stream()
                .filter(b -> b.path().equals(listPath) || b.path().startsWith(listPath + "/")).toList();
    }

    private static List<String> texts(LayoutGraph graph) {
        return boxes(graph).stream().map(Box::text).filter(t -> !t.isEmpty()).toList();
    }

    private static Box text(LayoutGraph graph, String text) {
        List<Box> matches = boxes(graph).stream().filter(b -> b.text().equals(text)).toList();
        assertThat(matches).as("fragments reading \"%s\"", text).hasSize(1);
        return matches.get(0);
    }

    private static Box text(LayoutGraph graph, String text, int index) {
        return boxes(graph).stream().filter(b -> b.text().equals(text)).toList().get(index);
    }

    private static List<Double> topsOf(LayoutGraph graph, String... texts) {
        List<Double> tops = new ArrayList<>();
        for (String t : texts) {
            tops.add(text(graph, t).top());
        }
        return tops;
    }

    private static PlacedNode node(LayoutGraph graph, String kind) {
        List<PlacedNode> matches = graph.nodes().stream().filter(n -> n.nodeKind().equals(kind)).toList();
        assertThat(matches).as("nodes of kind %s", kind).hasSize(1);
        return matches.get(0);
    }

    private static PlacedNode named(LayoutGraph graph, String name) {
        return graph.nodes().stream().filter(n -> name.equals(n.semanticName())).findFirst().orElseThrow();
    }

    private static LayoutGraph compile(Consumer<AbstractFlowBuilder<?, ?>> content) {
        SectionBuilder flow = new SectionBuilder().name("Flow");
        content.accept(flow);
        DocumentLayoutPassContext pass = new DocumentLayoutPassContext(
                BuiltInNodeDefinitions.registerDefaults(new NodeRegistry()), CANVAS,
                mock(FontLibrary.class), new FixedWidthMeasurement(10.0), false,
                Map.of(), null, Map.of());
        return new LayoutCompiler(BuiltInNodeDefinitions.registerDefaults(new NodeRegistry()))
                .compile(new DocumentGraph(List.of(flow.build())), pass, pass, CapacityRefusals.strict());
    }

    private static byte[] onePixelPng() throws Exception {
        BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
    }
}
