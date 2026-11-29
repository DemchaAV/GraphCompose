package com.demcha.compose.document.regression.boxmodel;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.PlacedNode;
import com.demcha.compose.document.layout.payloads.ShapeFragmentPayload;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentInsets;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * A box's bottom padding and margin close it on the page its content ends on. When
 * that page has less room left than the two together, the close stops at the page
 * end: it does not open a page holding nothing but the inset, and the fill clamps to
 * the content area without cutting into the content.
 *
 * <p>Pages are 400×140 with 20pt margins: 100pt of content height, from y=120 down
 * to y=20.</p>
 */
class CompositeClosingInsetTest {

    private static final double TOLERANCE = 1e-6;
    private static final DocumentInsets BOTTOM_16 = new DocumentInsets(0, 0, 16, 0);

    private static DocumentSession session() {
        return GraphCompose.document()
                .pageSize(400, 140)
                .margin(DocumentInsets.of(20))
                .create();
    }

    @Test
    void closingInsetThatDoesNotFitTheLastPageDoesNotOpenAnEmptyPage() {
        try (DocumentSession session = session()) {
            session.pageFlow(flow -> flow.addSection("Box", section -> section
                    .fillColor(DocumentColor.rgb(235, 240, 248))
                    .padding(BOTTOM_16)
                    .margin(BOTTOM_16)
                    .addSpacer(s -> s.name("Content").width(100).height(90))));   // 10pt left, 32pt to close

            LayoutGraph graph = session.layoutGraph();

            assertThat(graph.totalPages()).isEqualTo(1);
            PlacedNode box = node(graph, "Box");
            assertThat(box.startPage()).isZero();
            assertThat(box.endPage()).isZero();

            PlacedFragment fill = single(graph, "Box", ShapeFragmentPayload.class);
            PlacedNode content = node(graph, "Content");
            assertThat(fill.pageIndex()).isZero();
            assertThat(fill.y()).as("the fill clamps to the content area").isCloseTo(20, within(TOLERANCE));
            assertThat(fill.y()).as("the fill still covers the content").isLessThanOrEqualTo(content.placementY());
            assertThat(fill.y() + fill.height()).isCloseTo(120, within(TOLERANCE));
            assertThat(box.placementY()).as("the box is recorded as drawn, not inside the bottom margin")
                    .isCloseTo(fill.y(), within(TOLERANCE));
            assertThat(box.placementHeight()).isCloseTo(fill.height(), within(TOLERANCE));
        }
    }

    @Test
    void boxHoldingContentAdmittedWithinTheToleranceStillHoldsAllOfIt() {
        // No inset to close: the box's record follows its content, which the capacity
        // tolerance lets end a hair below the content area.
        try (DocumentSession session = session()) {
            session.pageFlow(flow -> flow.addSection("Box", section -> section
                    .addRow(row -> row.name("NearlyFull").addSpacer(s -> s.width(100).height(100.3)))));

            LayoutGraph graph = session.layoutGraph();
            PlacedNode box = node(graph, "Box");
            PlacedNode row = node(graph, "NearlyFull");

            assertThat(graph.totalPages()).isEqualTo(1);
            assertThat(box.placementY()).as("the box still holds its row")
                    .isCloseTo(row.placementY(), within(TOLERANCE));
            assertThat(box.placementHeight()).isCloseTo(100.3, within(TOLERANCE));
        }
    }

    @Test
    void siblingAfterATruncatedCloseStartsAtTheTopOfTheNextPage() {
        try (DocumentSession session = session()) {
            session.pageFlow(flow -> flow
                    .addSection("Box", section -> section
                            .padding(BOTTOM_16)
                            .margin(BOTTOM_16)
                            .addSpacer(s -> s.width(100).height(90)))
                    .addSpacer(s -> s.name("After").width(100).height(10)));

            LayoutGraph graph = session.layoutGraph();
            PlacedNode after = node(graph, "After");

            assertThat(graph.totalPages()).isEqualTo(2);
            assertThat(after.startPage()).isEqualTo(1);
            assertThat(after.placementY() + after.placementHeight()).isCloseTo(120, within(TOLERANCE));
        }
    }

    @Test
    void nestedBoxesBothTruncateTheirCloseOnTheSamePage() {
        try (DocumentSession session = session()) {
            session.pageFlow(flow -> flow.addSection("Outer", outer -> outer
                    .fillColor(DocumentColor.rgb(245, 245, 245))
                    .padding(new DocumentInsets(0, 0, 8, 0))
                    .addSection("Inner", inner -> inner
                            .fillColor(DocumentColor.rgb(235, 240, 248))
                            .padding(BOTTOM_16)
                            .margin(BOTTOM_16)
                            .addSpacer(s -> s.name("Content").width(100).height(90)))));

            LayoutGraph graph = session.layoutGraph();
            PlacedNode content = node(graph, "Content");

            assertThat(graph.totalPages()).isEqualTo(1);
            for (String box : List.of("Outer", "Inner")) {
                PlacedFragment fill = single(graph, box, ShapeFragmentPayload.class);
                assertThat(fill.pageIndex()).as(box).isZero();
                assertThat(fill.y()).as(box + " clamps to the content area").isCloseTo(20, within(TOLERANCE));
                assertThat(fill.y()).as(box + " covers the content").isLessThanOrEqualTo(content.placementY());
                assertThat(fill.y() + fill.height()).as(box).isCloseTo(120, within(TOLERANCE));
                assertThat(node(graph, box).placementY()).as(box + " is recorded as drawn")
                        .isCloseTo(20, within(TOLERANCE));
            }
        }
    }

    @Test
    void boxSpanningTwoPagesTruncatesItsCloseOnTheLastPage() {
        try (DocumentSession session = session()) {
            session.pageFlow(flow -> flow.addSection("Box", section -> section
                    .fillColor(DocumentColor.rgb(235, 240, 248))
                    .padding(BOTTOM_16)
                    .margin(BOTTOM_16)
                    .addSpacer(s -> s.name("First").width(100).height(80))
                    .addSpacer(s -> s.name("Second").width(100).height(80))));   // page 2: 20pt left

            LayoutGraph graph = session.layoutGraph();
            PlacedNode box = node(graph, "Box");
            PlacedNode second = node(graph, "Second");
            List<PlacedFragment> fills = owned(graph, "Box", ShapeFragmentPayload.class);

            assertThat(graph.totalPages()).isEqualTo(2);
            assertThat(box.startPage()).isZero();
            assertThat(box.endPage()).isEqualTo(1);
            assertThat(second.startPage()).isEqualTo(1);
            assertThat(fills).extracting(PlacedFragment::pageIndex).containsExactly(0, 1);
            PlacedFragment last = fills.get(1);
            assertThat(last.y()).as("the padding below the content still fits")
                    .isCloseTo(second.placementY() - 16, within(TOLERANCE));
            assertThat(last.y() + last.height()).isCloseTo(120, within(TOLERANCE));
        }
    }

    @Test
    void closingInsetThatFitsIsUnchanged() {
        try (DocumentSession session = session()) {
            session.pageFlow(flow -> flow
                    .addSection("Box", section -> section
                            .fillColor(DocumentColor.rgb(235, 240, 248))
                            .padding(BOTTOM_16)
                            .margin(BOTTOM_16)
                            .addSpacer(s -> s.name("Content").width(100).height(50)))
                    .addSpacer(s -> s.name("After").width(100).height(10)));

            LayoutGraph graph = session.layoutGraph();
            PlacedNode box = node(graph, "Box");
            PlacedNode content = node(graph, "Content");
            PlacedNode after = node(graph, "After");
            PlacedFragment fill = single(graph, "Box", ShapeFragmentPayload.class);

            assertThat(graph.totalPages()).isEqualTo(1);
            assertThat(box.placementHeight()).isCloseTo(66, within(TOLERANCE));
            assertThat(fill.y()).isCloseTo(box.placementY(), within(TOLERANCE));
            assertThat(fill.y()).isCloseTo(content.placementY() - 16, within(TOLERANCE));
            assertThat(fill.height()).isCloseTo(66, within(TOLERANCE));
            assertThat(after.placementY() + after.placementHeight())
                    .as("the sibling starts below the bottom padding and margin")
                    .isCloseTo(content.placementY() - 32, within(TOLERANCE));
        }
    }

    @Test
    void negativeBottomMarginStillPullsTheNextSiblingUp() {
        try (DocumentSession session = session()) {
            session.pageFlow(flow -> flow
                    .addSection("Box", section -> section
                            .margin(new DocumentInsets(0, 0, -10, 0))
                            .addSpacer(s -> s.name("Content").width(100).height(40)))
                    .addSpacer(s -> s.name("After").width(100).height(10)));

            LayoutGraph graph = session.layoutGraph();
            PlacedNode content = node(graph, "Content");
            PlacedNode after = node(graph, "After");

            assertThat(after.placementY() + after.placementHeight())
                    .isCloseTo(content.placementY() + 10, within(TOLERANCE));
        }
    }

    private static PlacedNode node(LayoutGraph graph, String name) {
        return graph.nodes().stream()
                .filter(n -> name.equals(n.semanticName()))
                .findFirst()
                .orElseThrow();
    }

    private static PlacedFragment single(LayoutGraph graph, String name, Class<?> payloadType) {
        List<PlacedFragment> matches = owned(graph, name, payloadType);
        assertThat(matches).as("%s fragments of %s", payloadType.getSimpleName(), name).hasSize(1);
        return matches.get(0);
    }

    /** Fragments the named node emits itself, not those of its descendants. */
    private static List<PlacedFragment> owned(LayoutGraph graph, String name, Class<?> payloadType) {
        return graph.fragments().stream()
                .filter(f -> f.path().substring(f.path().lastIndexOf('/') + 1).startsWith(name + "[")
                             && payloadType.isInstance(f.payload()))
                .toList();
    }
}
