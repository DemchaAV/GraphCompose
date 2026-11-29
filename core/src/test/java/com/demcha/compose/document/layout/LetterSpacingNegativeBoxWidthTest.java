package com.demcha.compose.document.layout;

import com.demcha.compose.document.dsl.ListBuilder;
import com.demcha.compose.document.dsl.ParagraphBuilder;
import com.demcha.compose.document.layout.definitions.PageFieldDefinition;
import com.demcha.compose.document.layout.definitions.PageReferenceDefinition;
import com.demcha.compose.document.layout.payloads.ParagraphLine;
import com.demcha.compose.document.layout.payloads.PreparedListItemLayout;
import com.demcha.compose.document.layout.payloads.PreparedListLayout;
import com.demcha.compose.document.layout.payloads.PreparedParagraphLayout;
import com.demcha.compose.document.node.ListNode;
import com.demcha.compose.document.node.PageFieldKind;
import com.demcha.compose.document.node.PageFieldNode;
import com.demcha.compose.document.node.PageReferenceNode;
import com.demcha.compose.document.node.ParagraphNode;
import com.demcha.compose.document.node.TextAlign;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentLetterSpacing;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.engine.components.content.text.TextStyle;
import com.demcha.compose.engine.components.geometry.ContentSize;
import com.demcha.compose.engine.measurement.TextMeasurementSystem;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.OptionalInt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The box a block of text is measured into when its tracking is negative enough to
 * make a line narrower than nothing.
 *
 * <p>The measurement here makes every character half its font size wide plus the
 * style's tracking, so at 10pt with -6pt of tracking each character is -1pt and "abc"
 * is -3pt. A block that sizes itself to its text counts such a line as nothing; the
 * line keeps its own width.</p>
 */
class LetterSpacingNegativeBoxWidthTest {

    private static final double EPS = 1e-6;
    private static final double COLUMN = 200.0;
    private static final DocumentTextStyle TIGHT = DocumentTextStyle.builder()
            .size(10)
            .letterSpacing(DocumentLetterSpacing.points(-6.0))
            .build();

    @Test
    void aLeftAlignedParagraphIsAsWideAsItsPadding() {
        PreparedNode<ParagraphNode> bare = prepareParagraph(new ParagraphBuilder()
                .text("abc")
                .textStyle(TIGHT)
                .build());
        PreparedNode<ParagraphNode> padded = prepareParagraph(new ParagraphBuilder()
                .text("abc")
                .textStyle(TIGHT)
                .padding(new DocumentInsets(0, 6, 0, 4))
                .build());

        assertThat(widestLine(bare)).as("the line keeps its measured width").isCloseTo(-3.0, within(EPS));
        assertThat(bare.measureResult().width()).isCloseTo(0.0, within(EPS));
        assertThat(padded.measureResult().width()).isCloseTo(10.0, within(EPS));
    }

    @Test
    void aRightAlignedParagraphFillsTheColumn() {
        PreparedNode<ParagraphNode> prepared = prepareParagraph(new ParagraphBuilder()
                .text("abc")
                .textStyle(TIGHT)
                .align(TextAlign.RIGHT)
                .build());

        assertThat(prepared.measureResult().width()).isCloseTo(COLUMN, within(EPS));
    }

    @Test
    void bothPiecesOfASplitLeftAlignedParagraphAreAsWideAsTheirPadding() {
        PreparedNode<ParagraphNode> prepared = prepareParagraph(new ParagraphBuilder()
                .text("abc\nabc\nabc")
                .textStyle(TIGHT)
                .padding(new DocumentInsets(0, 6, 0, 4))
                .build());
        PreparedParagraphLayout layout = prepared.requirePreparedLayout(PreparedParagraphLayout.class);
        assertThat(layout.visualLines()).hasSize(3);

        PreparedSplitResult<ParagraphNode> split = TextFlowSupport.splitParagraph(
                prepared, request(layout.visualLines().get(0).lineHeight() + 0.5));

        assertThat(split.head()).isNotNull();
        assertThat(split.tail()).isNotNull();
        assertThat(split.head().measureResult().width()).isCloseTo(10.0, within(EPS));
        assertThat(split.tail().measureResult().width()).isCloseTo(10.0, within(EPS));
    }

    @Test
    void aMarkerlessLegacyListAndBothPiecesOfItAreAsWideAsTheirPadding() {
        ListNode node = new ListBuilder()
                .textStyle(TIGHT)
                .noMarker()
                .padding(new DocumentInsets(0, 6, 0, 4))
                .items("abc", "abc", "abc")
                .build();
        PreparedNode<ListNode> prepared = TextFlowSupport.prepareList(
                node, context(), new BoxConstraints(COLUMN, BoxConstraints.UNBOUNDED_HEIGHT));
        assertThat(prepared.measureResult().width()).isCloseTo(10.0, within(EPS));

        PreparedSplitResult<ListNode> split = TextFlowSupport.splitList(prepared, request(10.5));

        assertThat(split.head()).isNotNull();
        assertThat(split.tail()).isNotNull();
        assertThat(split.head().measureResult().width()).isCloseTo(10.0, within(EPS));
        assertThat(split.tail().measureResult().width()).isCloseTo(10.0, within(EPS));
    }

    /**
     * The bullet is one code point, so it measures -1pt. With a 2pt marker gap the
     * text starts at 2pt and its -3pt line ends before the item does, so the widest
     * point of the row is nothing and the list is as wide as its padding.
     */
    @Test
    void aHangingIndentListCountsAMarkerNarrowerThanNothingAsNothing() {
        ListNode node = new ListBuilder()
                .textStyle(TIGHT)
                .hangingIndent(true)
                .markerGap(2.0)
                .padding(new DocumentInsets(0, 6, 0, 4))
                .items("abc", "abc")
                .build();

        PreparedNode<ListNode> prepared = TextFlowSupport.prepareList(
                node, context(), new BoxConstraints(COLUMN, BoxConstraints.UNBOUNDED_HEIGHT));

        List<PreparedListItemLayout> items = prepared.requirePreparedLayout(PreparedListLayout.class).items();
        assertThat(items).hasSize(2).allSatisfy(item -> {
            assertThat(item.geometry().measuredMarkerWidth()).isCloseTo(0.0, within(EPS));
            assertThat(item.geometry().contentX()).isCloseTo(2.0, within(EPS));
        });
        assertThat(prepared.measureResult().width()).isCloseTo(10.0, within(EPS));
    }

    /**
     * Page 12 at -6pt tracking measures -2pt, and the 1pt the box adds against
     * float rounding used to leave an unpadded reference -1pt wide. The box counts
     * the number as nothing, so it is as wide as its padding.
     */
    @Test
    void aPageReferenceNarrowerThanNothingIsAsWideAsItsPadding() {
        PrepareContext ctx = context();
        when(ctx.resolvedPage("target")).thenReturn(OptionalInt.of(12));
        PageReferenceDefinition definition = new PageReferenceDefinition();
        BoxConstraints column = new BoxConstraints(COLUMN, BoxConstraints.UNBOUNDED_HEIGHT);

        PreparedNode<PageReferenceNode> bare = definition.prepare(
                new PageReferenceNode("target", TIGHT, TextAlign.LEFT), ctx, column);
        PreparedNode<PageReferenceNode> padded = definition.prepare(
                new PageReferenceNode("", "target", TIGHT, TextAlign.LEFT, "",
                        new DocumentInsets(0, 6, 0, 4), DocumentInsets.zero()), ctx, column);

        assertThat(bare.measureResult().width()).isCloseTo(0.0, within(EPS));
        assertThat(padded.measureResult().width()).isCloseTo(10.0, within(EPS));
    }

    @Test
    void aPageFieldNarrowerThanNothingIsAsWideAsItsPadding() {
        PrepareContext ctx = context();
        when(ctx.resolvedPage(PageFieldDefinition.NUMBER_KEY)).thenReturn(OptionalInt.of(12));
        PageFieldDefinition definition = new PageFieldDefinition();
        BoxConstraints column = new BoxConstraints(COLUMN, BoxConstraints.UNBOUNDED_HEIGHT);

        PreparedNode<PageFieldNode> bare = definition.prepare(
                new PageFieldNode(PageFieldKind.NUMBER, TIGHT), ctx, column);
        PreparedNode<PageFieldNode> padded = definition.prepare(
                new PageFieldNode("", PageFieldKind.NUMBER, TIGHT, TextAlign.LEFT,
                        new DocumentInsets(0, 6, 0, 4), DocumentInsets.zero()), ctx, column);

        assertThat(bare.measureResult().width()).isCloseTo(0.0, within(EPS));
        assertThat(padded.measureResult().width()).isCloseTo(10.0, within(EPS));
    }

    private static PreparedNode<ParagraphNode> prepareParagraph(ParagraphNode node) {
        return TextFlowSupport.prepareParagraph(
                node, context(), new BoxConstraints(COLUMN, BoxConstraints.UNBOUNDED_HEIGHT));
    }

    private static SplitRequest request(double remainingHeight) {
        return new SplitRequest(new BoxConstraints(COLUMN, remainingHeight), remainingHeight, 1000.0, context());
    }

    private static double widestLine(PreparedNode<ParagraphNode> prepared) {
        return prepared.requirePreparedLayout(PreparedParagraphLayout.class).visualLines().stream()
                .mapToDouble(ParagraphLine::width)
                .max()
                .orElseThrow();
    }

    private static PrepareContext context() {
        PrepareContext ctx = mock(PrepareContext.class);
        when(ctx.textMeasurement()).thenReturn(new TrackedMeasurement());
        return ctx;
    }

    /**
     * Every code point half its font size wide plus the style's tracking, every line
     * its font size tall.
     */
    private record TrackedMeasurement() implements TextMeasurementSystem {

        @Override
        public ContentSize measure(TextStyle style, String text) {
            int codePoints = text.codePointCount(0, text.length());
            return new ContentSize(codePoints * (style.size() * 0.5 + style.letterSpacing()), style.size());
        }

        @Override
        public LineMetrics lineMetrics(TextStyle style) {
            return new LineMetrics(style.size() * 0.8, style.size() * 0.2, 0.0);
        }
    }
}
