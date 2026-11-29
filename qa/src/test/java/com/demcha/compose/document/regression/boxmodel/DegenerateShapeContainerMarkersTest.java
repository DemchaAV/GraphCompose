package com.demcha.compose.document.regression.boxmodel;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.dsl.ShapeContainerBuilder;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.payloads.ShapeClipBeginPayload;
import com.demcha.compose.document.layout.payloads.ShapeClipEndPayload;
import com.demcha.compose.document.layout.payloads.TransformBeginPayload;
import com.demcha.compose.document.layout.payloads.TransformEndPayload;
import com.demcha.compose.document.node.ShapeContainerNode;
import com.demcha.compose.document.node.SpacerNode;
import com.demcha.compose.document.style.ClipPolicy;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentInsets;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.pdfparser.PDFStreamParser;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A shape container whose outline is positive but below the drawing threshold emits no
 * opening clip or transform marker, so it must emit no closing one either. An unpaired
 * close restores a graphics state nothing saved: the PDF gets a {@code Q} with no
 * {@code q}, and every later drawing on the page runs in the wrong state.
 */
class DegenerateShapeContainerMarkersTest {

    /** Accepted by the outline (positive) but at or below the definition's drawing threshold. */
    private static final double SUB_THRESHOLD_DIAMETER = 5e-7;

    private static ShapeContainerNode clippedRotatedTinyCircle() {
        // The padding keeps the decoration band above the threshold, so the band is not
        // dropped as empty and the definition itself decides what the outline emits.
        return new ShapeContainerBuilder()
                .name("TinyClipped")
                .circle(SUB_THRESHOLD_DIAMETER)
                .padding(DocumentInsets.of(4))
                .rotate(15)
                .clipPolicy(ClipPolicy.CLIP_PATH)
                .fillColor(DocumentColor.BLACK)
                .center(new SpacerNode("Dot", 1, 1, DocumentInsets.zero(), DocumentInsets.zero()))
                .build();
    }

    private static ShapeContainerNode visibleClippedCircle() {
        return new ShapeContainerBuilder()
                .name("VisibleClipped")
                .circle(40)
                .padding(DocumentInsets.of(4))
                .rotate(15)
                .clipPolicy(ClipPolicy.CLIP_PATH)
                .fillColor(DocumentColor.BLACK)
                .center(new SpacerNode("Dot", 1, 1, DocumentInsets.zero(), DocumentInsets.zero()))
                .build();
    }

    @Test
    void subThresholdOutlineEmitsBalancedClipAndTransformMarkers() {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(300, 300)
                .margin(DocumentInsets.of(20))
                .create()) {
            session.add(clippedRotatedTinyCircle());

            LayoutGraph graph = session.layoutGraph();
            long clipBegins = count(graph, ShapeClipBeginPayload.class);
            long clipEnds = count(graph, ShapeClipEndPayload.class);
            long transformBegins = count(graph, TransformBeginPayload.class);
            long transformEnds = count(graph, TransformEndPayload.class);

            assertThat(clipEnds).as("clip ends pair with clip begins").isEqualTo(clipBegins);
            assertThat(transformEnds).as("transform ends pair with transform begins").isEqualTo(transformBegins);
        }
    }

    @Test
    void visibleOutlineStillEmitsBothMarkerPairs() {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(300, 300)
                .margin(DocumentInsets.of(20))
                .create()) {
            session.add(visibleClippedCircle());

            LayoutGraph graph = session.layoutGraph();

            assertThat(count(graph, ShapeClipBeginPayload.class)).isEqualTo(1);
            assertThat(count(graph, ShapeClipEndPayload.class)).isEqualTo(1);
            assertThat(count(graph, TransformBeginPayload.class)).isEqualTo(1);
            assertThat(count(graph, TransformEndPayload.class)).isEqualTo(1);
        }
    }

    @Test
    void subThresholdOutlineRendersAPdfWhoseGraphicsStatesBalance() throws Exception {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(300, 300)
                .margin(DocumentInsets.of(20))
                .create()) {
            session.add(clippedRotatedTinyCircle());
            // A visible clipped sibling drawn after it: an unpaired restore from the tiny
            // one would unwind this one's saved state.
            session.add(visibleClippedCircle());

            byte[] pdf = session.toPdfBytes();

            assertThat(pdf).isNotEmpty();
            try (PDDocument document = Loader.loadPDF(pdf)) {
                for (PDPage page : document.getPages()) {
                    int depth = 0;
                    int saves = 0;
                    PDFStreamParser parser = new PDFStreamParser(page);
                    Object token;
                    while ((token = parser.parseNextToken()) != null) {
                        if (token instanceof Operator operator) {
                            if ("q".equals(operator.getName())) {
                                depth++;
                                saves++;
                            } else if ("Q".equals(operator.getName())) {
                                depth--;
                                assertThat(depth).as("a restore never precedes its save").isNotNegative();
                            }
                        }
                    }
                    assertThat(saves).as("the page draws something, so the parse saw its operators")
                            .isPositive();
                    assertThat(depth).as("every saved graphics state is restored").isZero();
                }
            }
        }
    }

    private static long count(LayoutGraph graph, Class<?> payloadType) {
        return graph.fragments().stream().filter(f -> payloadType.isInstance(f.payload())).count();
    }
}
