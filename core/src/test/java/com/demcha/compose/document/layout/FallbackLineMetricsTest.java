package com.demcha.compose.document.layout;

import com.demcha.compose.document.layout.payloads.ParagraphLine;
import com.demcha.compose.document.layout.payloads.ParagraphSpan;
import com.demcha.compose.document.layout.payloads.ParagraphTextSpan;
import com.demcha.compose.document.node.InlineTextRun;
import com.demcha.compose.engine.components.content.text.TextIndentStrategy;
import com.demcha.compose.engine.components.content.text.TextStyle;
import com.demcha.compose.engine.components.geometry.ContentSize;
import com.demcha.compose.engine.measurement.TextMeasurementSystem;
import com.demcha.compose.engine.measurement.TextMeasurementSystem.LineMetrics;
import com.demcha.compose.engine.text.bidi.BidiParagraphResolver.BaseDirection;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins that a paragraph line grows to the tallest face its text is drawn in, on each of
 * the three wrap paths (plain, markdown, inline runs) and on a line that changes
 * direction, and that a line whose text falls back to nothing — or a measurement that
 * does not measure fallbacks — keeps its style's metrics as the same object.
 */
class FallbackLineMetricsTest {

    private static final TextStyle STYLE = TextStyle.DEFAULT_STYLE;
    private static final LineMetrics OWN = new LineMetrics(10.0, 2.0, 0.0);
    private static final LineMetrics TALL = new LineMetrics(16.0, 5.0, 1.0);
    /** A fallback face that reaches higher than the style's own but not as low. */
    private static final LineMetrics HIGH_ONLY = new LineMetrics(14.0, 1.0, 0.0);

    /** Each char is one unit wide; text holding {@code '#'} falls back to {@link #TALL}. */
    private static final TextMeasurementSystem FALLBACKS = new MarkedFallbacks(TALL);

    @Test
    void growReturnsTheBaseItselfWhenNothingFallsBack() {
        assertThat(FallbackLineMetrics.grow(OWN, FALLBACKS, STYLE, "no mark")).isSameAs(OWN);
        assertThat(FallbackLineMetrics.grow(OWN, FALLBACKS, STYLE, "")).isSameAs(OWN);
        assertThat(FallbackLineMetrics.grow(OWN, FALLBACKS, STYLE, null)).isSameAs(OWN);
        assertThat(FallbackLineMetrics.grow(OWN, new FixedWidthMeasurement(1.0), STYLE, "has # mark"))
                .as("a measurement that does not measure fallbacks")
                .isSameAs(OWN);
        assertThat(FallbackLineMetrics.grow(TALL, FALLBACKS, STYLE, "has # mark"))
                .as("a fallback face no taller than the base")
                .isSameAs(TALL);
    }

    @Test
    void growTakesTheLargerOfEachMetric() {
        assertThat(FallbackLineMetrics.grow(OWN, FALLBACKS, STYLE, "has # mark")).isEqualTo(TALL);
        assertThat(FallbackLineMetrics.grow(OWN, new MarkedFallbacks(HIGH_ONLY), STYLE, "#"))
                .isEqualTo(new LineMetrics(14.0, 2.0, 0.0));
    }

    @Test
    void aPlainLineGrowsToItsFallbackFace() {
        List<ParagraphLine> lines = ParagraphWrapping.toParagraphLines(
                List.of("plain words", "has # mark"), STYLE, OWN, FALLBACKS);

        assertMetrics(lines.get(0), OWN);
        assertMetrics(lines.get(1), TALL);
    }

    @Test
    void aLineThatChangesDirectionGrowsToItsFallbackFace() {
        String hebrew = "שלום";
        List<ParagraphLine> lines = ParagraphWrapping.toParagraphLines(
                List.of("abc " + hebrew, "abc # " + hebrew), STYLE, OWN, FALLBACKS, BaseDirection.LEFT_TO_RIGHT);

        assertThat(lines.get(1).spans()).as("the directional path, one span per run").hasSize(2);
        assertMetrics(lines.get(0), OWN);
        assertMetrics(lines.get(1), TALL);
    }

    @Test
    void aMarkdownLineGrowsToItsFallbackFace() {
        List<ParagraphLine> plain = ParagraphWrapping.wrapMarkdownParagraph(
                List.of("**bold** plain"), STYLE, OWN, 1000.0, "", TextIndentStrategy.NONE, FALLBACKS);
        List<ParagraphLine> marked = ParagraphWrapping.wrapMarkdownParagraph(
                List.of("**bold #** plain"), STYLE, OWN, 1000.0, "", TextIndentStrategy.NONE, FALLBACKS);

        assertMetrics(plain.get(0), OWN);
        assertMetrics(marked.get(0), TALL);
    }

    @Test
    void anInlineLineGrowsToItsFallbackFace() {
        List<ParagraphLine> plain = ParagraphWrapping.wrapInlineParagraph(
                List.of(new InlineTextRun("plain "), new InlineTextRun("words")),
                STYLE, OWN, 1000.0, "", TextIndentStrategy.NONE, FALLBACKS);
        List<ParagraphLine> marked = ParagraphWrapping.wrapInlineParagraph(
                List.of(new InlineTextRun("plain "), new InlineTextRun("# mark")),
                STYLE, OWN, 1000.0, "", TextIndentStrategy.NONE, FALLBACKS);

        assertThat(plain.get(0).lineHeight()).isEqualTo(OWN.lineHeight());
        assertThat(plain.get(0).textAscent()).isEqualTo(OWN.ascent());
        assertThat(plain.get(0).baselineOffsetFromBottom()).isEqualTo(OWN.baselineOffsetFromBottom());
        assertThat(marked.get(0).lineHeight()).isEqualTo(TALL.lineHeight());
        assertThat(marked.get(0).textAscent()).isEqualTo(TALL.ascent());
        assertThat(marked.get(0).baselineOffsetFromBottom()).isEqualTo(TALL.baselineOffsetFromBottom());
    }

    private static void assertMetrics(ParagraphLine line, LineMetrics metrics) {
        assertThat(line.lineHeight()).as(line.text()).isEqualTo(metrics.lineHeight());
        assertThat(line.textLineHeight()).as(line.text()).isEqualTo(metrics.lineHeight());
        assertThat(line.textAscent()).as(line.text()).isEqualTo(metrics.ascent());
        assertThat(line.baselineOffsetFromBottom()).as(line.text()).isEqualTo(metrics.baselineOffsetFromBottom());
        for (ParagraphSpan span : line.spans()) {
            assertThat(((ParagraphTextSpan) span).height()).as(line.text()).isEqualTo(metrics.lineHeight());
        }
    }

    /** One unit per char; the style's own face is {@link #OWN}; text with '#' falls back. */
    private record MarkedFallbacks(LineMetrics fallback) implements TextMeasurementSystem, FallbackLineMetrics {

        @Override
        public ContentSize measure(TextStyle style, String text) {
            return new ContentSize(text.length(), OWN.lineHeight());
        }

        @Override
        public LineMetrics lineMetrics(TextStyle style) {
            return OWN;
        }

        @Override
        public LineMetrics fallbackLineMetrics(TextStyle style, String text) {
            return text.indexOf('#') >= 0 ? fallback : null;
        }
    }
}
