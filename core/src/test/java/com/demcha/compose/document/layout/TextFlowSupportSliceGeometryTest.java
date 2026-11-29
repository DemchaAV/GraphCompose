package com.demcha.compose.document.layout;

import com.demcha.compose.document.dsl.ListBuilder;
import com.demcha.compose.document.dsl.ParagraphBuilder;
import com.demcha.compose.document.layout.payloads.ParagraphLine;
import com.demcha.compose.document.layout.payloads.PreparedListLayout;
import com.demcha.compose.document.layout.payloads.PreparedParagraphLayout;
import com.demcha.compose.document.node.ListNode;
import com.demcha.compose.document.node.ParagraphNode;
import com.demcha.compose.document.node.TextAlign;
import com.demcha.compose.document.node.TextDirection;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.engine.components.content.text.TextStyle;
import com.demcha.compose.engine.components.geometry.ContentSize;
import com.demcha.compose.engine.measurement.TextMeasurementSystem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The box each page's slice of a split paragraph or list item is measured into.
 *
 * <p>A slice of a paragraph that is not left-aligned keeps the width the whole
 * paragraph was measured with, so its lines stay aligned to the column on every page;
 * a left-aligned slice is as wide as its own widest line. A slice of a list item is as
 * tall as the lines it holds, each counted at its own height. The measurement here
 * makes every character half its font size wide and every line exactly its font size
 * tall, so a line holding a larger run is measurably taller than the rest.</p>
 */
class TextFlowSupportSliceGeometryTest {

    private static final double EPS = 1e-6;
    private static final double COLUMN = 200.0;
    private static final DocumentTextStyle TEN = DocumentTextStyle.builder().size(10).build();
    /** Nine-letter words at 10pt: 45pt each, three to a 190pt line, never four. */
    private static final String PROSE = ("abcdefghi ").repeat(12).trim();

    /**
     * Right-aligned and centred paragraphs fill the column, and so does every slice of
     * one — head and tail — even though no slice holds a line that wide.
     */
    @ParameterizedTest
    @EnumSource(value = TextAlign.class, names = {"RIGHT", "CENTER"})
    void aSliceOfANonLeftParagraphKeepsTheWholeParagraphWidth(TextAlign align) {
        PreparedNode<ParagraphNode> prepared = prepareParagraph(new ParagraphBuilder()
                .text(PROSE)
                .textStyle(TEN)
                .align(align)
                .padding(new DocumentInsets(0, 6, 0, 4))
                .build());
        assertThat(prepared.measureResult().width()).isCloseTo(COLUMN, within(EPS));

        PreparedSplitResult<ParagraphNode> split = splitAfterLines(prepared, 2);

        assertSplitInTwo(split);
        for (PreparedNode<ParagraphNode> slice : List.of(split.head(), split.tail())) {
            assertThat(widestLine(slice) + 10.0)
                    .as("no line of the slice is as wide as the column")
                    .isLessThan(COLUMN - 1.0);
            assertThat(slice.measureResult().width())
                    .as("%s slice width", align)
                    .isCloseTo(prepared.measureResult().width(), within(EPS));
        }
    }

    /**
     * An RTL paragraph whose caller chose no alignment is right-aligned by the builder,
     * and its slices keep the column like any right-aligned paragraph's.
     */
    @Test
    void aSliceOfAnRtlParagraphKeepsTheWholeParagraphWidth() {
        ParagraphNode node = new ParagraphBuilder()
                .text(("אבגדהוזחט ").repeat(12).trim())
                .textStyle(TEN)
                .direction(TextDirection.RTL)
                .build();
        assertThat(node.align()).isEqualTo(TextAlign.RIGHT);
        PreparedNode<ParagraphNode> prepared = prepareParagraph(node);

        PreparedSplitResult<ParagraphNode> split = splitAfterLines(prepared, 1);

        assertSplitInTwo(split);
        for (PreparedNode<ParagraphNode> slice : List.of(split.head(), split.tail())) {
            assertThat(widestLine(slice)).isLessThan(COLUMN - 1.0);
            assertThat(slice.measureResult().width()).isCloseTo(COLUMN, within(EPS));
        }
    }

    /**
     * A left-aligned paragraph is as wide as its text, and so is each slice of it: the
     * slice's own widest line plus the horizontal padding.
     */
    @Test
    void aSliceOfALeftParagraphIsAsWideAsItsOwnWidestLine() {
        PreparedNode<ParagraphNode> prepared = prepareParagraph(new ParagraphBuilder()
                .text(PROSE + " abcdefghi")
                .textStyle(TEN)
                .align(TextAlign.LEFT)
                .padding(new DocumentInsets(0, 6, 0, 4))
                .build());

        PreparedSplitResult<ParagraphNode> split = splitAfterLines(prepared, 4);

        assertSplitInTwo(split);
        for (PreparedNode<ParagraphNode> slice : List.of(split.head(), split.tail())) {
            assertThat(slice.measureResult().width())
                    .isCloseTo(widestLine(slice) + 10.0, within(EPS));
        }
        assertThat(split.tail().measureResult().width())
                .as("the tail is one short line, and its box with it")
                .isLessThan(prepared.measureResult().width() - 1.0);
    }

    /**
     * An item whose second line holds a run twice the list's size: the head slice that
     * carries that line is as tall as its lines added one by one, and the measured
     * list slice is that tall too; the tail, one plain line, is that line's height.
     */
    @Test
    void aListItemSliceIsAsTallAsTheLinesItHolds() {
        ListNode node = new ListBuilder()
                .hangingIndent(true)
                .textStyle(TEN)
                .addItem(rich -> rich
                        .plain("aaaa bbbb cccc dddd eeee ffff gggg hhhh ")
                        .size("BIG", 20)
                        .plain(" iiii jjjj kkkk llll mmmm nnnn oooo pppp qqqq rrrr ssss tttt"))
                .build();
        PreparedNode<ListNode> prepared = TextFlowSupport.prepareList(
                node, context(), new BoxConstraints(COLUMN, BoxConstraints.UNBOUNDED_HEIGHT));
        List<ParagraphLine> lines = itemLines(prepared);
        assertThat(lines).hasSize(3);
        assertThat(lines.stream().mapToDouble(ParagraphLine::lineHeight).distinct().count())
                .as("the item's lines are not all one height")
                .isGreaterThan(1);

        double twoLines = sumOfLines(lines.subList(0, 2), 0.0);
        assertThat(lines.get(1).lineHeight()).isGreaterThan(lines.get(0).lineHeight());
        PreparedSplitResult<ListNode> split = TextFlowSupport.splitList(prepared, request(twoLines + 0.5));

        assertThat(split.head()).isNotNull();
        assertThat(split.tail()).isNotNull();
        for (PreparedNode<ListNode> slice : List.of(split.head(), split.tail())) {
            PreparedParagraphLayout item = slice.requirePreparedLayout(PreparedListLayout.class)
                    .items().get(0).paragraphLayout();
            double expected = sumOfLines(item.visualLines(), item.lineGap());
            assertThat(item.totalHeight()).isCloseTo(expected, within(EPS));
            assertThat(slice.measureResult().height()).isCloseTo(expected, within(EPS));
        }
        PreparedParagraphLayout head = split.head().requirePreparedLayout(PreparedListLayout.class)
                .items().get(0).paragraphLayout();
        assertThat(head.visualLines()).hasSize(2);
        assertThat(head.totalHeight()).isCloseTo(twoLines, within(EPS));
    }

    private static PreparedNode<ParagraphNode> prepareParagraph(ParagraphNode node) {
        return TextFlowSupport.prepareParagraph(
                node, context(), new BoxConstraints(COLUMN, BoxConstraints.UNBOUNDED_HEIGHT));
    }

    private static PreparedSplitResult<ParagraphNode> splitAfterLines(PreparedNode<ParagraphNode> prepared,
                                                                    int lines) {
        PreparedParagraphLayout layout = prepared.requirePreparedLayout(PreparedParagraphLayout.class);
        assertThat(layout.visualLines()).hasSizeGreaterThan(lines);
        double height = sumOfLines(layout.visualLines().subList(0, lines), layout.lineGap());
        return TextFlowSupport.splitParagraph(prepared, request(height + 0.5));
    }

    private static SplitRequest request(double remainingHeight) {
        return new SplitRequest(new BoxConstraints(COLUMN, remainingHeight), remainingHeight, 1000.0, context());
    }

    private static void assertSplitInTwo(PreparedSplitResult<ParagraphNode> split) {
        assertThat(split.head()).as("split head").isNotNull();
        assertThat(split.tail()).as("split tail").isNotNull();
    }

    private static double widestLine(PreparedNode<ParagraphNode> slice) {
        return slice.requirePreparedLayout(PreparedParagraphLayout.class).visualLines().stream()
                .mapToDouble(ParagraphLine::width)
                .max()
                .orElseThrow();
    }

    private static List<ParagraphLine> itemLines(PreparedNode<ListNode> prepared) {
        return prepared.requirePreparedLayout(PreparedListLayout.class)
                .items().get(0).paragraphLayout().visualLines();
    }

    private static double sumOfLines(List<ParagraphLine> lines, double gap) {
        double sum = lines.stream().mapToDouble(ParagraphLine::lineHeight).sum();
        return sum + Math.max(0, lines.size() - 1) * gap;
    }

    private static PrepareContext context() {
        PrepareContext ctx = mock(PrepareContext.class);
        when(ctx.textMeasurement()).thenReturn(new SizeProportionalMeasurement());
        return ctx;
    }

    /**
     * Every character half its font size wide, every line its font size tall.
     */
    private record SizeProportionalMeasurement() implements TextMeasurementSystem {

        @Override
        public ContentSize measure(TextStyle style, String text) {
            return new ContentSize(text.length() * style.size() * 0.5, style.size());
        }

        @Override
        public LineMetrics lineMetrics(TextStyle style) {
            return new LineMetrics(style.size() * 0.8, style.size() * 0.2, 0.0);
        }
    }
}
