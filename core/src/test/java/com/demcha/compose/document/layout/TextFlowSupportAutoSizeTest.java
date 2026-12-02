package com.demcha.compose.document.layout;

import com.demcha.compose.document.dsl.ParagraphBuilder;
import com.demcha.compose.document.layout.payloads.ParagraphLine;
import com.demcha.compose.document.layout.payloads.PreparedParagraphLayout;
import com.demcha.compose.document.node.ParagraphNode;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.engine.components.content.text.TextStyle;
import com.demcha.compose.engine.components.geometry.ContentSize;
import com.demcha.compose.engine.measurement.TextMeasurementSystem;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The size auto-size picks for a paragraph that holds a line break.
 *
 * <p>Auto-size looks for the largest size at which the paragraph is one line. A
 * line break makes it two lines at every size, so the search finds none and the
 * paragraph takes the smallest size — in plain text and in inline runs alike. The
 * measurement here makes every character half its font size wide and every line
 * exactly its font size tall, so a line's height is the size the search chose.</p>
 */
class TextFlowSupportAutoSizeTest {

    private static final double EPS = 1e-6;
    /** {@code "Short"} is 60pt wide at 24pt here: it fits the column at the largest size. */
    private static final double COLUMN = 100.0;
    private static final DocumentTextStyle TEN = DocumentTextStyle.builder().size(10).build();

    @Test
    void aLineBreakInARunTakesTheSmallestSizeLikePlainText() {
        assertThat(lineHeights(p -> p.text("Short\nShort"))).as("plain text").containsExactly(8.0, 8.0);
        assertThat(lineHeights(p -> p.rich(r -> r.plain("Short\nShort")))).as("inside a run").containsExactly(8.0, 8.0);
        assertThat(lineHeights(p -> p.rich(r -> r.plain("Short").plain("\n").plain("Short"))))
                .as("in a run of its own").containsExactly(8.0, 8.0);
        assertThat(lineHeights(p -> p.rich(r -> r.plain("Short\r\nShort")))).as("\\r\\n").containsExactly(8.0, 8.0);
        assertThat(lineHeights(p -> p.rich(r -> r.plain("Short\rShort")))).as("\\r").containsExactly(8.0, 8.0);
    }

    @Test
    void runsWithoutALineBreakStillGrowToTheLargestSizeThatFits() {
        assertThat(lineHeights(p -> p.rich(r -> r.plain("Short").bold("Sh")))).containsExactly(24.0);
        assertThat(lineHeights(p -> p.text("ShortSh"))).containsExactly(24.0);
    }

    @Test
    void aChipWithALineBreakIsSizedAsTheChipWithASpace() {
        // A chip stays on one line, its break drawn as a space, so the break does not
        // send the paragraph to the smallest size.
        DocumentColor ink = DocumentColor.rgb(28, 32, 44);
        DocumentColor paper = DocumentColor.rgb(230, 232, 240);
        List<Double> withBreak = lineHeights(p -> p.rich(r -> r.plain("St ").chip("in\nrev", ink, paper)));
        List<Double> withSpace = lineHeights(p -> p.rich(r -> r.plain("St ").chip("in rev", ink, paper)));

        assertThat(withBreak).hasSize(1).isEqualTo(withSpace);
        assertThat(withBreak.get(0)).as("larger than the smallest size").isGreaterThan(8.0);
    }

    private static List<Double> lineHeights(Consumer<ParagraphBuilder> content) {
        ParagraphBuilder builder = new ParagraphBuilder().textStyle(TEN).autoSize(24, 8);
        content.accept(builder);
        ParagraphNode node = builder.build();
        PreparedNode<ParagraphNode> prepared = TextFlowSupport.prepareParagraph(
                node, context(), new BoxConstraints(COLUMN, BoxConstraints.UNBOUNDED_HEIGHT));
        PreparedParagraphLayout layout = prepared.requirePreparedLayout(PreparedParagraphLayout.class);
        assertThat(layout.lineHeight()).isCloseTo(layout.visualLines().get(0).lineHeight(), within(EPS));
        // Ascent plus descent (0.8 + 0.2 of the size) sums with a floating-point remainder.
        return layout.visualLines().stream()
                .map(ParagraphLine::lineHeight)
                .map(height -> Math.round(height * 1e6) / 1e6)
                .toList();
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
