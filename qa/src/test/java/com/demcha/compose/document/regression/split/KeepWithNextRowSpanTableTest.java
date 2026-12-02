package com.demcha.compose.document.regression.split;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.PageMarginRule;
import com.demcha.compose.document.dsl.AbstractFlowBuilder;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.dsl.SpacerBuilder;
import com.demcha.compose.document.dsl.TableBuilder;
import com.demcha.compose.document.layout.BoxConstraints;
import com.demcha.compose.document.layout.FragmentContext;
import com.demcha.compose.document.layout.FragmentPlacement;
import com.demcha.compose.document.layout.LayoutFragment;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.NodeDefinition;
import com.demcha.compose.document.layout.NodeDefinitionSupport;
import com.demcha.compose.document.layout.PaginationPolicy;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.PlacedNode;
import com.demcha.compose.document.layout.PrepareContext;
import com.demcha.compose.document.layout.PreparedNode;
import com.demcha.compose.document.layout.PreparedSplitResult;
import com.demcha.compose.document.layout.SplitRequest;
import com.demcha.compose.document.layout.payloads.TableRowFragmentPayload;
import com.demcha.compose.document.node.TableNode;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.table.DocumentTableCell;
import com.demcha.compose.document.table.DocumentTableColumn;
import com.demcha.compose.engine.components.content.table.TableResolvedCell;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * A {@code keepWithNext} heading stays with a table that opens with a group of rows
 * held together by {@code rowSpan} cells.
 *
 * <p>Where every page has the same margin, the table's split moves such a group whole to
 * the next page. The heading then needs the whole group below it, and the table's bottom
 * margin and padding, which the split counts too. When the heading and the group do not
 * fit one page together, the group is cut under the heading instead, after the last row
 * that fits: the heading moves to a fresh page when something stands above it, and the
 * cut spanning cell can run past the bottom margin. Later groups in the table still move
 * whole.</p>
 *
 * <p>Where page margins differ, the split cuts the group after the last row that fits,
 * and the heading needs only the header rows and the first body row below it, as in
 * 2.5.3.</p>
 *
 * <p>Pages are A4 with 40pt margins, so a page holds 762pt. The heading is a 20pt box
 * below a spacer, and every table row is one 20.95pt line, the first {@code n} of them
 * covered by one spanning cell. Positions marked as 2.5.3's were read from 2.5.3's
 * output.</p>
 */
class KeepWithNextRowSpanTableTest {

    private static final double EPS = 0.01;

    /** A group of 754.2pt fits a page by itself but not under the heading: 2.5.3's layout. */
    @Test
    void aHeadingAboveAGroupItCannotShareAPageWithMovesAndTheGroupIsCutUnderIt() {
        LayoutGraph graph = layout(Doc.of(740, 20, 36));

        assertPlaced(graph, "Heading", 2, 2, 782);
        assertRowPages(graph, 2, 35, 3, 1);
        assertFirstRows(graph, 761.05, 781.05);
        assertSpanBottom(graph, 27.80);
    }

    /**
     * The same group under an 80pt heading with 102pt left: the heading moves although its
     * first row would fit here, so that as much of the group as possible stays under it.
     */
    @Test
    void theHeadingMovesEvenWhereItsFirstRowWouldFitTheSpaceLeft() {
        LayoutGraph graph = layout(Doc.of(660, 80, 36));

        assertPlaced(graph, "Heading", 2, 2, 722);
        assertRowPages(graph, 2, 32, 3, 4);
        assertFirstRows(graph, 701.05, 781.05);
        assertSpanBottom(graph, -32.20);
    }

    /** The table's 24pt bottom margin keeps the group off the heading's page: 2.5.3's layout. */
    @Test
    void theTablesBottomMarginCountsWithTheGroup() {
        LayoutGraph graph = layout(Doc.of(740, 20, 35).bottomMargin(24));

        assertPlaced(graph, "Heading", 2, 2, 782);
        assertRowPages(graph, 2, 34, 3, 1);
        assertFirstRows(graph, 761.05, 781.05);
        assertSpanBottom(graph, 48.75);
    }

    /** A group of 838pt is cut wherever it starts, so 2.5.3's rule holds: its layout. */
    @Test
    void aGroupTallerThanAPageKeepsTheHeadingWithItsFirstRow() {
        LayoutGraph graph = layout(Doc.of(740, 20, 40));

        assertPlaced(graph, "Heading", 2, 2, 782);
        assertRowPages(graph, 2, 35, 3, 5);
        assertFirstRows(graph, 761.05, 781.05);
        assertSpanBottom(graph, -56.00);
    }

    /** With room for its first rows, the heading stays above that group: 2.5.3's layout. */
    @Test
    void aGroupTallerThanAPageStaysUnderAHeadingThatHasRoomForItsFirstRows() {
        LayoutGraph graph = layout(Doc.of(600, 20, 40));

        assertPlaced(graph, "Heading", 1, 1, 182);
        assertRowPages(graph, 1, 6, 2, 34);
        assertFirstRows(graph, 161.05, 781.05);
        assertSpanBottom(graph, -656.00);
    }

    /** A section between the heading and the table stays with them: 2.5.3's layout. */
    @Test
    void aBoxAroundTheTableDoesNotMoveAwayFromTheHeading() {
        LayoutGraph graph = layout(Doc.of(740, 20, 36).inABox(0));

        assertPlaced(graph, "Heading", 2, 2, 782);
        assertPlaced(graph, "Box", 2, 3, 27.80);
        assertRowPages(graph, 2, 35, 3, 1);
        assertSpanBottom(graph, 27.80);
    }

    /**
     * Under a 700pt heading at the top of the page, a section with 20pt of top padding
     * leaves room for two rows: the group is cut there and the section stays with the
     * heading: 2.5.3's layout.
     */
    @Test
    void aPaddedBoxStaysUnderAHeadingAtTheTopWhereItsFirstRowsFit() {
        LayoutGraph graph = layout(Doc.of(0, 700, 36).inABox(20));

        assertPlaced(graph, "Heading", 1, 1, 102);
        assertPlaced(graph, "Box", 1, 2, -672.20);
        assertRowPages(graph, 1, 2, 2, 34);
        assertFirstRows(graph, 61.05, 781.05);
        assertSpanBottom(graph, -672.20);
    }

    /**
     * Under a 740pt heading the same section's padding leaves no room for a row, so the
     * group cannot be cut there: the section moves with its table: 2.5.3's layout.
     */
    @Test
    void aBoxWhoseTableCannotStartUnderTheHeadingStillMoves() {
        LayoutGraph graph = layout(Doc.of(0, 740, 35).inABox(20));

        assertPlaced(graph, "Heading", 1, 1, 62);
        assertPlaced(graph, "Box", 2, 2, 48.75);
        assertRowPages(graph, 2, 35);
        assertFirstRows(graph, 761.05);
        assertSpanBottom(graph, 48.75);
    }

    /**
     * Heading and group fit 230pt, but not with the table's 24pt bottom margin: both move
     * to the next page together, and the group is not cut.
     */
    @Test
    void aHeadingMovesWithAGroupThatOnlyTheTablesBottomMarginKeepsOffThePage() {
        LayoutGraph graph = layout(Doc.of(532, 20, 10).bottomMargin(24));

        assertPlaced(graph, "Heading", 2, 2, 782);
        assertRowPages(graph, 2, 10);
        assertFirstRows(graph, 761.05);
        assertSpanBottom(graph, 572.50);
    }

    /** Without the bottom margin the two fit where they stand: 2.5.3's layout. */
    @Test
    void aHeadingAndAGroupThatFitTheSpaceLeftStay() {
        LayoutGraph graph = layout(Doc.of(532, 20, 10));

        assertPlaced(graph, "Heading", 1, 1, 250);
        assertRowPages(graph, 1, 10);
        assertSpanBottom(graph, 40.50);
    }

    /** A plain first row counts without the table's bottom margin, as before: 2.5.3's layout. */
    @Test
    void aTableThatOpensWithAPlainRowIsCheckedAsBefore() {
        LayoutGraph graph = layout(Doc.of(721, 20, 1).bottomMargin(24));

        assertPlaced(graph, "Heading", 1, 1, 61);
        assertRowPages(graph, 2, 1);
        assertFirstRows(graph, 781.05);
    }

    /**
     * A 745pt heading leaves no room under it for even the first row on a fresh page, so
     * moving it gains nothing and it stays: 2.5.3's layout.
     */
    @Test
    void aHeadingTooTallForTheFirstRowBelowItOnAnyPageStays() {
        LayoutGraph graph = layout(Doc.of(10, 745, 36));

        assertPlaced(graph, "Heading", 1, 1, 47);
        assertRowPages(graph, 2, 36);
        assertSpanBottom(graph, 47.80);
    }

    /**
     * A heading at the top of a padded section has only the section's padding above it.
     * It stays, and the group is cut under it: 2.5.3's layout.
     */
    @Test
    void aHeadingWithOnlyItsSectionsPaddingAboveItKeepsTheCutGroup() {
        LayoutGraph graph = layout(Doc.of(0, 20, 36).inPaddedSection(10));

        assertPlaced(graph, "Heading", 1, 1, 772);
        assertRowPages(graph, 1, 34, 2, 2);
        assertFirstRows(graph, 751.05, 781.05);
        assertSpanBottom(graph, 17.80);
    }

    /** Without keepWithNext the same group moves whole, and the heading stays behind. */
    @Test
    void withoutKeepWithNextTheGroupStillMovesWhole() {
        LayoutGraph graph = layout(Doc.of(0, 20, 36).inPaddedSection(10).withoutKeepWithNext());

        assertPlaced(graph, "Heading", 1, 1, 772);
        assertRowPages(graph, 2, 36);
        assertSpanBottom(graph, 47.80);
    }

    /** Where page margins differ the split cuts the group, and so does the heading check. */
    @Test
    void whereMarginsDifferTheHeadingNeedsOnlyTheFirstRow() {
        LayoutGraph moved = layout(Doc.of(740, 20, 36).withMarginsThatDiffer());
        assertPlaced(moved, "Heading", 2, 2, 782);
        assertRowPages(moved, 2, 35, 3, 1);
        assertFirstRows(moved, 761.05, 781.05);
        assertSpanBottom(moved, 27.80);

        LayoutGraph stays = layout(Doc.of(532, 20, 10).bottomMargin(24).withMarginsThatDiffer());
        assertPlaced(stays, "Heading", 1, 1, 250);
        assertRowPages(stays, 1, 8, 2, 2);
        assertFirstRows(stays, 229.05, 781.05);
        assertSpanBottom(stays, 40.50);
    }

    /**
     * After a page break the flow's 10pt spacing opens page 2. Blank space does not count
     * as something above the heading, so the heading is not moved on to a page of its
     * own: the group is cut under it on page 2, 2.5.3's layout.
     */
    @Test
    void spacingAtTheTopOfAPageIsNotSomethingAboveTheHeading() {
        LayoutGraph graph = layout(flow -> {
            flow.spacing(10).addSpacer(s -> s.width(5).height(100)).addPageBreak(b -> { });
            heading(flow, 20);
            flow.addTable(table -> table(table, 0, 36, 0));
        });

        assertThat(graph.totalPages()).isEqualTo(3);
        assertPlaced(graph, "Heading", 2, 2, 772);
        assertRowPages(graph, 2, 34, 3, 2);
        assertFirstRows(graph, 741.05, 781.05);
        assertSpanBottom(graph, 7.80);
    }

    /**
     * The flow's 30pt spacing does not fit the 20pt left on page 1 and opens page 2
     * itself. It is blank space too, so the heading stays at the top of page 2 and the
     * group is cut under it: 2.5.3's layout.
     */
    @Test
    void spacingThatOpensAPageIsNotSomethingAboveTheHeading() {
        LayoutGraph graph = layout(flow -> {
            flow.spacing(30).addSpacer(s -> s.width(5).height(742));
            heading(flow, 20);
            flow.addTable(table -> table(table, 0, 36, 0));
        });

        assertThat(graph.totalPages()).isEqualTo(3);
        assertPlaced(graph, "Heading", 2, 2, 752);
        assertRowPages(graph, 2, 32, 3, 4);
        assertFirstRows(graph, 701.05, 781.05);
        assertSpanBottom(graph, -32.20);
    }

    /**
     * A 700pt heading under a section's 60pt padding has no room for the first row below
     * it, but would on a fresh page: it moves there, as in 2.5.3, and the group is cut
     * under it. The rows are where 2.5.3 puts them.
     */
    @Test
    void aHeadingWithOnlyPaddingAboveItMovesWhenTheFirstRowDoesNotFitBelowIt() {
        LayoutGraph graph = layout(flow -> flow.addSection("Box", box -> {
            box.padding(DocumentInsets.of(60));
            heading(box, 700);
            box.addTable(table -> table(table, 0, 36, 0));
        }));

        assertPlaced(graph, "Heading", 2, 2, 102);
        assertRowPages(graph, 2, 2, 3, 34);
        assertFirstRows(graph, 81.05, 781.05);
        assertSpanBottom(graph, -652.20);
    }

    /**
     * A 754.2pt group fits a page by itself, though not with the 15pt top padding of the
     * section around it. The table's split compares the group with its own insets only,
     * and moves it whole, so the heading check does too: the heading moves to a fresh
     * page and the group is cut under it, with the section, where the whole-group check left the
     * heading and the section's padding on page 1.
     */
    @Test
    void aGroupIsMeasuredWithoutTheInsetsOfTheBoxAroundTheTable() {
        LayoutGraph graph = layout(flow -> {
            flow.addSpacer(s -> s.width(5).height(100));
            heading(flow, 20);
            flow.addSection("Box", box -> box
                    .padding(new DocumentInsets(15, 0, 0, 0))
                    .addTable(table -> table(table, 0, 36, 0)));
        });

        assertPlaced(graph, "Heading", 2, 2, 782);
        assertPlaced(graph, "Box", 2, 3, 12.80);
        assertRowPages(graph, 2, 34, 3, 2);
        assertFirstRows(graph, 746.05, 781.05);
        assertSpanBottom(graph, 12.80);
    }

    /**
     * A group taller than a page, 52pt left under a 20pt heading: the first row fits,
     * but not with the table's 24pt bottom margin, which the split counts. The heading
     * moves with the table's first rows, where 2.5.3 left it alone on page 1.
     */
    @Test
    void aGroupTallerThanAPageCountsTheTablesBottomMarginUnderTheHeading() {
        LayoutGraph graph = layout(flow -> {
            flow.addSpacer(s -> s.width(5).height(710));
            heading(flow, 20);
            flow.addTable(table -> table(table, 0, 40, 24));
        });

        assertPlaced(graph, "Heading", 2, 2, 782);
        assertRowPages(graph, 2, 34, 3, 6);
        assertFirstRows(graph, 761.05, 781.05);
        assertSpanBottom(graph, -56.00);
    }

    /** A repeated header row above the group: 2.5.3's layout, the header repeated on page 3. */
    @Test
    void aRepeatedHeaderStaysWithTheGroupUnderTheHeading() {
        LayoutGraph graph = layout(flow -> {
            flow.addSpacer(s -> s.width(5).height(740));
            heading(flow, 20);
            flow.addTable(table -> table(table, 1, 35, 0));
        });

        assertPlaced(graph, "Heading", 2, 2, 782);
        assertRowPages(graph, 2, 35, 3, 2);
        assertFirstRows(graph, 761.05, 781.05);
        assertSpanBottom(graph, 27.80);
    }

    /** Two sections between the heading and the table stay with the heading: 2.5.3's layout. */
    @Test
    void nestedBoxesAroundTheTableDoNotMoveAwayFromTheHeading() {
        LayoutGraph graph = layout(flow -> {
            flow.addSpacer(s -> s.width(5).height(740));
            heading(flow, 20);
            flow.addSection("Box", box -> box.addSection("Inner", inner -> inner.addTable(table -> table(table, 0, 36, 0))));
        });

        assertPlaced(graph, "Heading", 2, 2, 782);
        assertPlaced(graph, "Box", 2, 3, 27.80);
        assertPlaced(graph, "Inner", 2, 3, 27.80);
        assertRowPages(graph, 2, 35, 3, 1);
        assertSpanBottom(graph, 27.80);
    }

    /**
     * A table definition registered in place of the built-in one is asked as before:
     * its first slice, and one split for each piece, never a second split with a copy of
     * its prepared table. Its first group moves whole, and the heading stays behind,
     * as with the whole-group check, whether something stands above the heading or it opens the page.
     */
    @Test
    void aCustomTableDefinitionIsNotAskedToSplitTwice() {
        for (double fill : new double[]{740, 0}) {
            CountingTableDefinition definition = new CountingTableDefinition();
            LayoutGraph graph;
            try (DocumentSession session = GraphCompose.document()
                    .pageSize(595, 842)
                    .margin(DocumentInsets.of(40))
                    .create()) {
                session.registerNodeDefinition(definition);
                session.pageFlow(flow -> {
                    if (fill > 0) {
                        flow.addSpacer(s -> s.width(5).height(fill));
                    }
                    heading(flow, 20);
                    flow.addTable(table -> table(table, 0, 36, 0));
                });
                graph = session.layoutGraph();
            }

            assertPlaced(graph, "Heading", 1, 1, fill > 0 ? 42 : 782);
            assertRowPages(graph, 2, 36);
            assertThat(definition.splits).as("splits, %s above the heading", fill).isNotEmpty();
            assertThat(definition.splits).as("splits, %s above the heading", fill).allSatisfy(prepared ->
                    assertThat(definition.produced).anySatisfy(own -> assertThat(own).isSameAs(prepared)));
        }
    }

    /**
     * Where margins differ the check is 2.5.3's: heading and first row fit the 41pt
     * left, and the table's 24pt bottom margin is not counted, so the heading stays and
     * the table opens the next page: 2.5.3's layout. With one margin everywhere the
     * heading moves with the group.
     */
    @Test
    void whereMarginsDifferTheTablesBottomMarginIsNotCounted() {
        LayoutGraph differ = layout(Doc.of(721, 20, 10).bottomMargin(24).withMarginsThatDiffer());
        assertPlaced(differ, "Heading", 1, 1, 61);
        assertRowPages(differ, 2, 10);
        assertFirstRows(differ, 781.05);

        LayoutGraph same = layout(Doc.of(721, 20, 10).bottomMargin(24));
        assertPlaced(same, "Heading", 2, 2, 782);
        assertRowPages(same, 2, 10);
        assertFirstRows(same, 761.05);
    }

    /**
     * Pages 2 and on hold 100pt and a 180pt spacer stands above. The 120pt row and its
     * 60pt neighbour stay under the heading on page 1, as in 2.5.3: the group could not
     * move to a later page. Page 2 holding 200pt gives the same cut.
     */
    @Test
    void whereMarginsDifferAHeadingKeepsTheFirstRowOfAGroupNoLaterPageHolds() {
        for (double later : new double[]{100, 200}) {
            double margin = (400 - later) / 2;
            try (DocumentSession session = GraphCompose.document()
                    .pageSize(400, 400)
                    .margin(DocumentInsets.of(20))
                    .create()) {
                session.pageMargins(List.of(PageMarginRule.from(2, new DocumentInsets(margin, 20, margin, 20))));
                session.pageFlow(flow -> flow
                        .addSpacer(s -> s.width(5).height(180))
                        .addSection("Heading", h -> h.keepWithNext().addParagraph(p -> p.text("Heading")))
                        .addTable(table -> table.name("T")
                                .columns(DocumentTableColumn.fixed(50), DocumentTableColumn.fixed(45))
                                .rowCells(DocumentTableCell.text("Span").rowSpan(2), spacer(112))
                                .rowCells(spacer(52))));
                LayoutGraph graph = session.layoutGraph();

                assertThat(graph.totalPages()).as("pages, later pages %s", later).isEqualTo(2);
                assertPlaced(graph, "Heading", 1, 1, 187.05);
                assertRowPages(graph, 1, 1, 2, 1);
                assertFirstRows(graph, 67.05, later == 100 ? 190.00 : 240.00);
                assertSpanBottom(graph, 7.05);
            }
        }
    }

    /**
     * A 100pt top margin does not stop the group from being cut under a heading at the top
     * of the page, and the rest of the table moves its next group whole again: the second
     * group would straddle page 2's bottom, and opens page 3.
     */
    @Test
    void aTopMarginDoesNotStopTheCutAndLaterGroupsStillMoveWhole() {
        LayoutGraph graph = layout(Doc.of(0, 20, 31, 36).topMargin(100));

        assertPlaced(graph, "Heading", 1, 1, 782);
        assertRowPages(graph, 1, 30, 2, 1, 3, 36);
        assertFirstRows(graph, 661.05, 781.05, 781.05);
        assertSpanBottom(graph, 32.55);
    }

    private static LayoutGraph layout(Doc doc) {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(595, 842)
                .margin(DocumentInsets.of(40))
                .create()) {
            if (doc.marginsDiffer()) {
                // A page the document never reaches still counts.
                session.pageMargins(List.of(PageMarginRule.from(9, new DocumentInsets(60, 40, 60, 40))));
            }
            session.pageFlow(flow -> {
                if (doc.sectionPadding() > 0) {
                    flow.addSection("Box", box -> {
                        box.padding(DocumentInsets.of(doc.sectionPadding()));
                        heading(box, doc);
                        box.addTable(table -> table(table, doc));
                    });
                    return;
                }
                if (doc.fill() > 0) {
                    flow.addSpacer(s -> s.name("Fill").width(5).height(doc.fill()));
                }
                heading(flow, doc);
                if (doc.boxTopPadding() >= 0) {
                    flow.addSection("Box", box -> box
                            .padding(new DocumentInsets(doc.boxTopPadding(), 0, 0, 0))
                            .addTable(table -> table(table, doc)));
                } else {
                    flow.addTable(table -> table(table, doc));
                }
            });
            return session.layoutGraph();
        }
    }

    private static LayoutGraph layout(Consumer<PageFlowBuilder> content) {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(595, 842)
                .margin(DocumentInsets.of(40))
                .create()) {
            session.pageFlow(content::accept);
            return session.layoutGraph();
        }
    }

    private static void heading(AbstractFlowBuilder<?, ?> flow, double height) {
        flow.addSection("Heading", heading -> heading.keepWithNext().addSpacer(s -> s.width(5).height(height)));
    }

    /** {@code headers} repeated header rows, then one spanning cell over {@code rows} one-line rows. */
    private static void table(TableBuilder table, int headers, int rows, double bottomMargin) {
        table.name("T")
                .margin(new DocumentInsets(0, 0, bottomMargin, 0))
                .columns(DocumentTableColumn.fixed(120), DocumentTableColumn.fixed(180));
        for (int header = 0; header < headers; header++) {
            table.rowCells(DocumentTableCell.text("H"), DocumentTableCell.text("h"));
        }
        if (headers > 0) {
            table.repeatHeader(headers);
        }
        table.rowCells(DocumentTableCell.text("Span").rowSpan(rows), DocumentTableCell.text("1"));
        for (int row = 2; row <= rows; row++) {
            table.rowCells(DocumentTableCell.text(String.valueOf(row)));
        }
    }

    private static void heading(AbstractFlowBuilder<?, ?> flow, Doc doc) {
        flow.addSection("Heading", heading -> {
            if (doc.keepWithNext()) {
                heading.keepWithNext();
            }
            heading.addSpacer(s -> s.width(5).height(doc.heading()));
        });
    }

    /** One spanning cell per group, over that many one-line rows. */
    private static void table(TableBuilder table, Doc doc) {
        table.name("T")
                .margin(new DocumentInsets(doc.topMargin(), 0, doc.bottomMargin(), 0))
                .columns(DocumentTableColumn.fixed(120), DocumentTableColumn.fixed(180));
        for (int group = 0; group < doc.groups().length; group++) {
            String name = group == 0 ? "Span" : "Span" + (group + 1);
            table.rowCells(DocumentTableCell.text(name).rowSpan(doc.groups()[group]), DocumentTableCell.text("1"));
            for (int row = 2; row <= doc.groups()[group]; row++) {
                table.rowCells(DocumentTableCell.text(String.valueOf(row)));
            }
        }
    }

    /** A cell that makes its row 8pt taller than {@code height}, by the cell's own padding. */
    private static DocumentTableCell spacer(double height) {
        return DocumentTableCell.node(new SpacerBuilder().width(10).height(height).build());
    }

    /**
     * The page of every table row, in order, given as pairs: a page (from 1) and how many
     * consecutive rows are on it.
     */
    private static void assertRowPages(LayoutGraph graph, int... pagesAndCounts) {
        List<Integer> expected = new ArrayList<>();
        for (int i = 0; i < pagesAndCounts.length; i += 2) {
            for (int k = 0; k < pagesAndCounts[i + 1]; k++) {
                expected.add(pagesAndCounts[i]);
            }
        }
        assertThat(rows(graph).stream().map(f -> f.pageIndex() + 1).toList())
                .as("the page of every row").isEqualTo(expected);
    }

    /** The y of the first row on each page the table touches, in page order. */
    private static void assertFirstRows(LayoutGraph graph, double... ys) {
        List<PlacedFragment> rows = rows(graph);
        List<Double> firsts = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            if (i == 0 || rows.get(i).pageIndex() != rows.get(i - 1).pageIndex()) {
                firsts.add(rows.get(i).y());
            }
        }
        assertThat(firsts).hasSize(ys.length);
        for (int i = 0; i < ys.length; i++) {
            assertThat(firsts.get(i)).as("first row on the table's page %d", i + 1).isCloseTo(ys[i], within(EPS));
        }
    }

    /** The bottom of the first group's spanning cell. */
    private static void assertSpanBottom(LayoutGraph graph, double bottom) {
        Double found = null;
        for (PlacedFragment fragment : rows(graph)) {
            for (TableResolvedCell cell : ((TableRowFragmentPayload) fragment.payload()).cells()) {
                if (cell.lines().equals(List.of("Span"))) {
                    found = fragment.y() + cell.yOffset();
                }
            }
        }
        assertThat(found).as("the spanning cell").isNotNull();
        assertThat(found).as("the spanning cell's bottom").isCloseTo(bottom, within(EPS));
    }

    private static List<PlacedFragment> rows(LayoutGraph graph) {
        return graph.fragments().stream()
                .filter(f -> f.payload() instanceof TableRowFragmentPayload)
                .toList();
    }

    private static void assertPlaced(LayoutGraph graph, String name, int startPage, int endPage, double y) {
        PlacedNode node = graph.nodes().stream()
                .filter(n -> name.equals(n.semanticName()))
                .findFirst()
                .orElseThrow();
        assertThat(node.startPage()).as("%s start page", name).isEqualTo(startPage - 1);
        assertThat(node.endPage()).as("%s end page", name).isEqualTo(endPage - 1);
        assertThat(node.placementY()).as("%s y", name).isCloseTo(y, within(EPS));
    }

    /**
     * One document: a spacer of {@code fill} above a {@code heading}-tall heading, then a
     * table of {@code groups}. {@code boxTopPadding} puts the table in a section with that
     * top padding (none when negative); {@code sectionPadding} puts the heading and the
     * table together in a section padded on every side (none when zero).
     */
    private record Doc(double fill, double heading, int[] groups, double topMargin, double bottomMargin,
                       double boxTopPadding, double sectionPadding, boolean marginsDiffer, boolean keepWithNext) {

        static Doc of(double fill, double heading, int... groups) {
            return new Doc(fill, heading, groups, 0, 0, -1, 0, false, true);
        }

        Doc bottomMargin(double value) {
            return new Doc(fill, heading, groups, topMargin, value, boxTopPadding, sectionPadding, marginsDiffer, keepWithNext);
        }

        Doc topMargin(double value) {
            return new Doc(fill, heading, groups, value, bottomMargin, boxTopPadding, sectionPadding, marginsDiffer, keepWithNext);
        }

        Doc inABox(double topPadding) {
            return new Doc(fill, heading, groups, topMargin, bottomMargin, topPadding, sectionPadding, marginsDiffer, keepWithNext);
        }

        Doc inPaddedSection(double padding) {
            return new Doc(fill, heading, groups, topMargin, bottomMargin, boxTopPadding, padding, marginsDiffer, keepWithNext);
        }

        Doc withMarginsThatDiffer() {
            return new Doc(fill, heading, groups, topMargin, bottomMargin, boxTopPadding, sectionPadding, true, keepWithNext);
        }

        Doc withoutKeepWithNext() {
            return new Doc(fill, heading, groups, topMargin, bottomMargin, boxTopPadding, sectionPadding, marginsDiffer, false);
        }
    }

    /**
     * A table definition of its own that lays tables out as the built-in one does, and
     * keeps every prepared node it gave out and every one it was asked to split.
     */
    private static final class CountingTableDefinition implements NodeDefinition<TableNode> {
        private final List<PreparedNode<TableNode>> produced = new ArrayList<>();
        private final List<PreparedNode<TableNode>> splits = new ArrayList<>();

        @Override
        public Class<TableNode> nodeType() {
            return TableNode.class;
        }

        @Override
        public PreparedNode<TableNode> prepare(TableNode node, PrepareContext ctx, BoxConstraints constraints) {
            PreparedNode<TableNode> prepared = NodeDefinitionSupport.prepareTable(node, ctx, constraints);
            produced.add(prepared);
            return prepared;
        }

        @Override
        public PaginationPolicy paginationPolicy(TableNode node) {
            return PaginationPolicy.SPLITTABLE;
        }

        @Override
        public PreparedSplitResult<TableNode> split(PreparedNode<TableNode> prepared, SplitRequest request) {
            splits.add(prepared);
            PreparedSplitResult<TableNode> result = NodeDefinitionSupport.splitTable(prepared, request);
            if (result.head() != null) {
                produced.add(result.head());
            }
            if (result.tail() != null) {
                produced.add(result.tail());
            }
            return result;
        }

        @Override
        public List<LayoutFragment> emitFragments(PreparedNode<TableNode> prepared, FragmentContext ctx,
                                                  FragmentPlacement placement) {
            return NodeDefinitionSupport.emitTableFragments(prepared, ctx, placement);
        }

        @Override
        public double firstSliceHeight(PreparedNode<TableNode> prepared) {
            return NodeDefinitionSupport.tableFirstSliceHeight(prepared);
        }
    }
}
