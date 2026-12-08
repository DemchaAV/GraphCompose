package com.demcha.compose.document.layout;

import com.demcha.compose.document.dsl.AbstractFlowBuilder;
import com.demcha.compose.document.dsl.ParagraphBuilder;
import com.demcha.compose.document.dsl.SectionBuilder;
import com.demcha.compose.document.image.DocumentImageData;
import com.demcha.compose.document.image.DocumentImageFitMode;
import com.demcha.compose.document.layout.payloads.ImageFragmentPayload;
import com.demcha.compose.document.layout.payloads.ParagraphFragmentPayload;
import com.demcha.compose.document.layout.payloads.ParagraphImageSpan;
import com.demcha.compose.document.node.InlineImageAlignment;
import com.demcha.compose.document.node.InternalLinkTarget;
import com.demcha.compose.document.table.DocumentTableCell;
import com.demcha.compose.document.table.DocumentTableColumn;
import com.demcha.compose.engine.components.content.ImageData;
import com.demcha.compose.engine.components.style.Margin;
import com.demcha.compose.font.FontLibrary;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.RecordComponent;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * An image's text description reaches the layout fragments the fixed-layout backends draw
 * from: a block image's {@link ImageFragmentPayload} and an inline image's
 * {@link ParagraphImageSpan}. The fragments carry the value the node holds — the node has
 * already stripped it, or made a blank one {@code null} — and change nothing else.
 *
 * @author Artem Demchyshyn
 */
class ImageAltTextLayoutCarryTest {

    private static final LayoutCanvas CANVAS = LayoutCanvas.from(400, 400, Margin.of(20));
    private static final DocumentImageData DATA = DocumentImageData.fromBytes(onePixelPng());
    private static final ImageData ENGINE_DATA = ImageData.create(onePixelPng());

    @Test
    void aBlockImageFragmentCarriesTheNodesDescription() {
        LayoutGraph graph = compile(flow -> flow.addImage(image -> image.name("Logo").source(DATA)
                .size(40, 20).altText("  Company logo ")));

        assertThat(only(imagePayloads(graph)).altText()).isEqualTo("Company logo");
    }

    @Test
    void aBlockImageWithoutADescriptionCarriesNone() {
        LayoutGraph graph = compile(flow -> flow.addImage(image -> image.name("Logo").source(DATA).size(40, 20)));

        assertThat(only(imagePayloads(graph)).altText()).isNull();
    }

    @Test
    void aBlankBlockImageDescriptionReachesTheFragmentAsNone() {
        LayoutGraph graph = compile(flow -> flow.addImage(image -> image.name("Logo").source(DATA)
                .size(40, 20).altText("   ")));

        assertThat(only(imagePayloads(graph)).altText()).isNull();
    }

    @Test
    void theDescriptionLeavesTheBlockImageFragmentOtherwiseUnchanged() {
        LayoutGraph described = compile(flow -> flow.addImage(image -> image.name("Logo").source(DATA)
                .size(40, 20).fitMode(DocumentImageFitMode.CONTAIN).altText("Company logo")));
        LayoutGraph plain = compile(flow -> flow.addImage(image -> image.name("Logo").source(DATA)
                .size(40, 20).fitMode(DocumentImageFitMode.CONTAIN)));

        ImageFragmentPayload withText = only(imagePayloads(described));
        ImageFragmentPayload without = only(imagePayloads(plain));
        assertThat(withText.fitMode()).isEqualTo(without.fitMode()).isEqualTo(DocumentImageFitMode.CONTAIN);
        assertThat(new ImageFragmentPayload(withText.imageData(), withText.fitMode(), withText.linkTarget(),
                withText.bookmarkOptions()))
                .as("the same payload without its description")
                .isEqualTo(new ImageFragmentPayload(without.imageData(), without.fitMode(), without.linkTarget(),
                        without.bookmarkOptions()));
        assertThat(placements(described)).isEqualTo(placements(plain));
    }

    @Test
    void anInlineImageSpanCarriesTheRunsDescription() {
        LayoutGraph graph = compile(flow -> flow.addParagraph(paragraph -> paragraph.name("P")
                .inlineText("Call ").inlineImage(DATA, 8, 8, InlineImageAlignment.CENTER, 0.0, null, " Phone ")));

        assertThat(only(imageSpans(graph)).altText()).isEqualTo("Phone");
    }

    @Test
    void anInlineImageWithoutADescriptionCarriesNone() {
        LayoutGraph graph = compile(flow -> flow.addParagraph(paragraph -> paragraph.name("P")
                .inlineText("Call ").inlineImage(DATA, 8, 8)));

        assertThat(only(imageSpans(graph)).altText()).isNull();
    }

    @Test
    void aBlankInlineImageDescriptionReachesTheSpanAsNone() {
        LayoutGraph graph = compile(flow -> flow.addParagraph(paragraph -> paragraph.name("P")
                .inlineText("Call ").inlineImage(DATA, 8, 8, InlineImageAlignment.CENTER, 0.0, null, "   ")));

        assertThat(only(imageSpans(graph)).altText()).isNull();
    }

    @Test
    void eachInlineImageCarriesItsOwnDescription() {
        LayoutGraph graph = compile(flow -> flow.addParagraph(paragraph -> paragraph.name("P")
                .inlineImage(DATA, 8, 8, InlineImageAlignment.CENTER, 0.0, null, "Phone")
                .inlineText(" or ")
                .inlineImage(DATA, 8, 8)
                .inlineText(" or ")
                .inlineImage(DATA, 8, 8, InlineImageAlignment.BASELINE, 1.0, null, "Mail")));

        assertThat(imageSpans(graph)).extracting(ParagraphImageSpan::altText)
                .containsExactly("Phone", null, "Mail");
    }

    @Test
    void anInlineImageInAComposedTableCellCarriesItsDescription() {
        LayoutGraph graph = compile(flow -> flow.addTable(table -> table.name("T")
                .columns(DocumentTableColumn.fixed(150), DocumentTableColumn.fixed(150))
                .rowCells(DocumentTableCell.node(new ParagraphBuilder().name("CellP").inlineText("Call ")
                                .inlineImage(DATA, 8, 8, InlineImageAlignment.CENTER, 0.0, null, "Phone").build()),
                        DocumentTableCell.text("v"))));

        assertThat(only(imageSpans(graph)).altText()).isEqualTo("Phone");
    }

    @Test
    void theDescriptionLeavesTheInlineImageSpanOtherwiseUnchanged() {
        LayoutGraph describedGraph = compile(flow -> flow.addParagraph(paragraph -> paragraph
                .name("P").inlineText("Call ").inlineImage(DATA, 8, 6, InlineImageAlignment.BASELINE, 1.5, null, "Phone")));
        LayoutGraph plainGraph = compile(flow -> flow.addParagraph(paragraph -> paragraph
                .name("P").inlineText("Call ").inlineImage(DATA, 8, 6, InlineImageAlignment.BASELINE, 1.5, null)));
        ParagraphImageSpan described = only(imageSpans(describedGraph));
        ParagraphImageSpan plain = only(imageSpans(plainGraph));

        assertThat(placements(describedGraph)).isEqualTo(placements(plainGraph));
        assertThat(described.width()).isEqualTo(plain.width()).isEqualTo(8.0);
        assertThat(described.height()).isEqualTo(plain.height()).isEqualTo(6.0);
        assertThat(described.alignment()).isEqualTo(plain.alignment()).isEqualTo(InlineImageAlignment.BASELINE);
        assertThat(described.baselineOffset()).isEqualTo(plain.baselineOffset()).isEqualTo(1.5);
        assertThat(described.linkTarget()).isEqualTo(plain.linkTarget()).isNull();
        assertThat(new ParagraphImageSpan(described.imageData(), described.width(), described.height(),
                described.alignment(), described.baselineOffset(), described.linkTarget()))
                .as("the same span without its description")
                .isEqualTo(new ParagraphImageSpan(plain.imageData(), plain.width(), plain.height(),
                        plain.alignment(), plain.baselineOffset(), plain.linkTarget()));
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", "   ", "  Logo ", "Logo"})
    void thePayloadsKeepTheDescriptionExactlyAsGiven(String altText) {
        assertThat(new ImageFragmentPayload(ENGINE_DATA, null, null, null, altText).altText()).isEqualTo(altText);
        assertThat(new ParagraphImageSpan(ENGINE_DATA, 8, 8, null, 0.0, null, altText).altText())
                .isEqualTo(altText);
    }

    @Test
    void theConstructorsFromBeforeCarryNoDescriptionAndKeepTheirDefaults() {
        InternalLinkTarget link = new InternalLinkTarget("there");
        ImageFragmentPayload payload = new ImageFragmentPayload(ENGINE_DATA, null, link, null);
        ParagraphImageSpan span = new ParagraphImageSpan(ENGINE_DATA, 8, 6, null, 1.0, link);

        assertThat(payload.altText()).isNull();
        assertThat(payload.fitMode()).isEqualTo(DocumentImageFitMode.STRETCH);
        assertThat(payload.linkTarget()).isEqualTo(link);
        assertThat(payload).isEqualTo(new ImageFragmentPayload(ENGINE_DATA, null, link, null, null));
        assertThat(span.altText()).isNull();
        assertThat(span.alignment()).isEqualTo(InlineImageAlignment.CENTER);
        assertThat(span.linkTarget()).isEqualTo(link);
        assertThat(span).isEqualTo(new ParagraphImageSpan(ENGINE_DATA, 8, 6, null, 1.0, link, null));
    }

    @Test
    void theDescriptionIsTheLastComponentOfBothPayloads() {
        assertThat(lastComponent(ImageFragmentPayload.class)).isEqualTo("altText");
        assertThat(lastComponent(ParagraphImageSpan.class)).isEqualTo("altText");
    }

    private static LayoutGraph compile(Consumer<AbstractFlowBuilder<?, ?>> content) {
        SectionBuilder flow = new SectionBuilder().name("Flow");
        content.accept(flow);
        DocumentLayoutPassContext pass = new DocumentLayoutPassContext(
                BuiltInNodeDefinitions.registerDefaults(new NodeRegistry()), CANVAS,
                mock(FontLibrary.class), new FixedWidthMeasurement(5.0), false,
                Map.of(), null, Map.of());
        return new LayoutCompiler(BuiltInNodeDefinitions.registerDefaults(new NodeRegistry()))
                .compile(new DocumentGraph(List.of(flow.build())), pass, pass, CapacityRefusals.forDocument());
    }

    private static List<ImageFragmentPayload> imagePayloads(LayoutGraph graph) {
        return graph.fragments().stream()
                .map(PlacedFragment::payload)
                .filter(ImageFragmentPayload.class::isInstance)
                .map(ImageFragmentPayload.class::cast)
                .toList();
    }

    private static List<ParagraphImageSpan> imageSpans(LayoutGraph graph) {
        return graph.fragments().stream()
                .map(PlacedFragment::payload)
                .filter(ParagraphFragmentPayload.class::isInstance)
                .map(ParagraphFragmentPayload.class::cast)
                .flatMap(payload -> payload.lines().stream())
                .flatMap(line -> line.spans().stream())
                .filter(ParagraphImageSpan.class::isInstance)
                .map(ParagraphImageSpan.class::cast)
                .toList();
    }

    /** Every fragment's place and size, without its payload. */
    private static List<List<Object>> placements(LayoutGraph graph) {
        return graph.fragments().stream()
                .map(fragment -> List.<Object>of(fragment.path(), fragment.pageIndex(),
                        fragment.x(), fragment.y(), fragment.width(), fragment.height()))
                .toList();
    }

    private static <T> T only(List<T> items) {
        assertThat(items).hasSize(1);
        return items.get(0);
    }

    private static String lastComponent(Class<?> record) {
        RecordComponent[] components = record.getRecordComponents();
        return components[components.length - 1].getName();
    }

    private static byte[] onePixelPng() {
        try {
            BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            ImageIO.write(image, "png", output);
            return output.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
