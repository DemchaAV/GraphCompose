package com.demcha.compose.document.regression.boxmodel;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.dsl.ShapeContainerBuilder;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.PlacedNode;
import com.demcha.compose.document.layout.payloads.EllipseFragmentPayload;
import com.demcha.compose.document.layout.payloads.ShapeClipBeginPayload;
import com.demcha.compose.document.layout.payloads.ShapeClipEndPayload;
import com.demcha.compose.document.layout.payloads.ShapeFragmentPayload;
import com.demcha.compose.document.node.ShapeContainerNode;
import com.demcha.compose.document.node.SpacerNode;
import com.demcha.compose.document.style.ClipPolicy;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentInsets;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * A composite's fill, outline and clip cover its own box; its bottom margin is space
 * below the box. Every place that builds the decoration band of a box that does not
 * split — a row band, a layer stack or shape container in the flow, and a stack or a
 * vertical box inside a fixed slot — must end the band at the box's bottom edge. Ending
 * it a margin higher shrinks the fill by the margin, shifts the outline and clip up, and
 * drops the decoration entirely once the margin reaches the box's height.
 */
class DecorationBandBottomMarginTest {

    private static final double TOLERANCE = 1e-6;
    private static final DocumentInsets BOTTOM_16 = new DocumentInsets(0, 0, 16, 0);

    private static DocumentSession session() {
        return GraphCompose.document()
                .pageSize(400, 600)
                .margin(DocumentInsets.of(20))
                .create();
    }

    @Test
    void rowFillCoversTheWholeRowAboveItsBottomMargin() {
        try (DocumentSession session = session()) {
            session.pageFlow(flow -> flow.addRow(row -> row
                    .name("DecoratedRow")
                    .fillColor(DocumentColor.rgb(220, 230, 245))
                    .margin(BOTTOM_16)
                    .addSpacer(s -> s.width(80).height(40))));

            LayoutGraph graph = session.layoutGraph();
            PlacedNode row = node(graph, "DecoratedRow");
            PlacedFragment fill = single(graph, "DecoratedRow", ShapeFragmentPayload.class);

            assertThat(row.placementHeight()).isCloseTo(40, within(TOLERANCE));
            assertThat(fill.height()).isCloseTo(row.placementHeight(), within(TOLERANCE));
            assertThat(fill.y()).isCloseTo(row.placementY(), within(TOLERANCE));
        }
    }

    @Test
    void shapeContainerOutlineAndClipSitOnItsBoxNotOnItsBottomMargin() {
        try (DocumentSession session = session()) {
            session.add(clippedCircle("CircleWithMargin", 60, BOTTOM_16));

            LayoutGraph graph = session.layoutGraph();
            PlacedNode circle = node(graph, "CircleWithMargin");
            PlacedFragment outline = single(graph, "CircleWithMargin", EllipseFragmentPayload.class);
            PlacedFragment clip = single(graph, "CircleWithMargin", ShapeClipBeginPayload.class);

            assertThat(outline.y()).isCloseTo(circle.placementY(), within(TOLERANCE));
            assertThat(outline.height()).isCloseTo(60, within(TOLERANCE));
            assertThat(clip.y()).isCloseTo(circle.placementY(), within(TOLERANCE));
        }
    }

    @Test
    void shapeContainerWhoseBottomMarginExceedsItsHeightStillDrawsItsOutline() {
        try (DocumentSession session = session()) {
            session.add(clippedCircle("SmallBadge", 20, new DocumentInsets(0, 0, 25, 0)));

            LayoutGraph graph = session.layoutGraph();

            assertThat(fragments(graph, "SmallBadge", EllipseFragmentPayload.class)).hasSize(1);
            assertThat(fragments(graph, "SmallBadge", ShapeClipBeginPayload.class)).hasSize(1);
        }
    }

    @Test
    void shapeContainerInARowColumnKeepsItsOutlineAndClipOnItsBox() {
        try (DocumentSession session = session()) {
            session.pageFlow(flow -> flow.addRow(row -> row
                    .name("HostRow")
                    .add(clippedCircle("ColumnCircle", 60, BOTTOM_16))));

            LayoutGraph graph = session.layoutGraph();
            PlacedNode circle = node(graph, "ColumnCircle");
            PlacedFragment outline = single(graph, "ColumnCircle", EllipseFragmentPayload.class);
            PlacedFragment clip = single(graph, "ColumnCircle", ShapeClipBeginPayload.class);

            assertThat(outline.y()).isCloseTo(circle.placementY(), within(TOLERANCE));
            assertThat(outline.height()).isCloseTo(60, within(TOLERANCE));
            assertThat(clip.y()).isCloseTo(circle.placementY(), within(TOLERANCE));
        }
    }

    @Test
    void shapeContainerInARowColumnWhoseBottomMarginExceedsItsHeightKeepsBalancedClipMarkers() {
        try (DocumentSession session = session()) {
            session.pageFlow(flow -> flow.addRow(row -> row
                    .name("HostRow")
                    .add(clippedCircle("ColumnBadge", 20, new DocumentInsets(0, 0, 25, 0)))));

            LayoutGraph graph = session.layoutGraph();

            assertThat(fragments(graph, "ColumnBadge", EllipseFragmentPayload.class)).hasSize(1);
            assertThat(fragments(graph, "ColumnBadge", ShapeClipBeginPayload.class)).hasSize(1);
            assertThat(fragments(graph, "ColumnBadge", ShapeClipEndPayload.class))
                    .as("the clip opened by the fill band is closed by the overlay band")
                    .hasSize(1);
        }
    }

    @Test
    void sectionFillInARowColumnCoversTheWholeSection() {
        try (DocumentSession session = session()) {
            session.pageFlow(flow -> flow.addRow(row -> row
                    .name("HostRow")
                    .addSection("ColumnBox", section -> section
                            .fillColor(DocumentColor.rgb(235, 240, 248))
                            .margin(BOTTOM_16)
                            .addSpacer(s -> s.width(80).height(40)))));

            LayoutGraph graph = session.layoutGraph();
            PlacedNode section = node(graph, "ColumnBox");
            PlacedFragment fill = single(graph, "ColumnBox", ShapeFragmentPayload.class);

            assertThat(section.placementHeight()).isCloseTo(40, within(TOLERANCE));
            assertThat(fill.height()).isCloseTo(section.placementHeight(), within(TOLERANCE));
            assertThat(fill.y()).isCloseTo(section.placementY(), within(TOLERANCE));
        }
    }

    @Test
    void negativeBottomMarginLeavesTheRowFillOnTheRowBox() {
        try (DocumentSession session = session()) {
            session.pageFlow(flow -> flow.addRow(row -> row
                    .name("PulledRow")
                    .fillColor(DocumentColor.rgb(220, 230, 245))
                    .margin(new DocumentInsets(0, 0, -8, 0))
                    .addSpacer(s -> s.width(80).height(40))));

            LayoutGraph graph = session.layoutGraph();
            PlacedNode row = node(graph, "PulledRow");
            PlacedFragment fill = single(graph, "PulledRow", ShapeFragmentPayload.class);

            assertThat(fill.y()).isCloseTo(row.placementY(), within(TOLERANCE));
            assertThat(fill.height()).isCloseTo(40, within(TOLERANCE));
        }
    }

    @Test
    void negativeBottomMarginLeavesTheShapeContainerOutlineAndClipOnItsBox() {
        try (DocumentSession session = session()) {
            session.add(clippedCircle("PulledCircle", 60, new DocumentInsets(0, 0, -8, 0)));

            LayoutGraph graph = session.layoutGraph();
            PlacedNode circle = node(graph, "PulledCircle");
            PlacedFragment outline = single(graph, "PulledCircle", EllipseFragmentPayload.class);
            PlacedFragment clip = single(graph, "PulledCircle", ShapeClipBeginPayload.class);

            assertThat(outline.y()).isCloseTo(circle.placementY(), within(TOLERANCE));
            assertThat(outline.height()).isCloseTo(60, within(TOLERANCE));
            assertThat(clip.y()).isCloseTo(circle.placementY(), within(TOLERANCE));
        }
    }

    private static ShapeContainerNode clippedCircle(String name, double diameter, DocumentInsets margin) {
        return new ShapeContainerBuilder()
                .name(name)
                .circle(diameter)
                .fillColor(DocumentColor.rgb(40, 100, 200))
                .clipPolicy(ClipPolicy.CLIP_PATH)
                .margin(margin)
                .center(new SpacerNode(name + "Dot", 6, 6, DocumentInsets.zero(), DocumentInsets.zero()))
                .build();
    }

    private static PlacedNode node(LayoutGraph graph, String name) {
        return graph.nodes().stream()
                .filter(n -> name.equals(n.semanticName()))
                .findFirst()
                .orElseThrow();
    }

    private static List<PlacedFragment> fragments(LayoutGraph graph, String name, Class<?> payloadType) {
        return graph.fragments().stream()
                .filter(f -> f.path().contains(name) && payloadType.isInstance(f.payload()))
                .toList();
    }

    private static PlacedFragment single(LayoutGraph graph, String name, Class<?> payloadType) {
        List<PlacedFragment> matches = fragments(graph, name, payloadType);
        assertThat(matches).as("%s fragments of %s", payloadType.getSimpleName(), name).hasSize(1);
        return matches.get(0);
    }
}
