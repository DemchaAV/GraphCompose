package com.demcha.compose.document.layout;

import com.demcha.compose.document.layout.payloads.ParagraphLine;
import com.demcha.compose.document.layout.payloads.ParagraphShapeSpan;
import com.demcha.compose.document.layout.payloads.ParagraphSpan;
import com.demcha.compose.document.layout.payloads.ParagraphTextSpan;
import com.demcha.compose.document.node.DocumentLinkTarget;
import com.demcha.compose.document.node.InlineHighlightRun;
import com.demcha.compose.document.node.InlineRun;
import com.demcha.compose.document.node.InlineShapeRun;
import com.demcha.compose.document.node.InlineTextRun;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextDecoration;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.document.style.InlineBackground;
import com.demcha.compose.engine.components.content.text.TextIndentStrategy;
import com.demcha.compose.engine.components.content.text.TextStyle;
import com.demcha.compose.engine.components.geometry.ContentSize;
import com.demcha.compose.engine.measurement.TextMeasurementSystem;
import com.demcha.compose.engine.text.bidi.BidiParagraphResolver.BaseDirection;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins how the inline-run and markdown wrap paths hand a line to the backends: a run of
 * words that differ in nothing but their text is one span, not one span per word and
 * one per space.
 *
 * <p>The measurement here is deliberately not additive — every request costs a fixed
 * extra — so a joined span whose width came from measuring the joined text again would
 * be caught: its width would differ from the sum of the words the line was built
 * from.</p>
 */
class ParagraphWrappingSpanCoalescingTest {

    private static final String FIFTEEN_WORDS =
            "one two three four five six seven eight nine ten eleven twelve thirteen fourteen fifteen";

    private static final TextStyle STYLE = TextStyle.builder().size(10).build();

    /** One point per character plus a quarter point per request: not additive across a join. */
    private static final TextMeasurementSystem MEASUREMENT = new TextMeasurementSystem() {
        @Override
        public ContentSize measure(TextStyle style, String text) {
            return new ContentSize(text.isEmpty() ? 0.0 : text.length() + 0.25, 1.0);
        }

        @Override
        public LineMetrics lineMetrics(TextStyle style) {
            return new LineMetrics(1.0, 0.0, 0.0);
        }
    };

    private static final TextMeasurementSystem.LineMetrics METRICS = MEASUREMENT.lineMetrics(STYLE);

    @Test
    void aSingleStyleLineOfFifteenWordsIsOneSpan() {
        ParagraphLine line = only(wrap(List.of(run(FIFTEEN_WORDS)), 1000.0));

        assertThat(line.spans()).hasSize(1);
        ParagraphTextSpan span = (ParagraphTextSpan) line.spans().get(0);
        assertThat(span.text()).isEqualTo(FIFTEEN_WORDS).isEqualTo(line.text());
        assertThat(span.background()).isNull();
        assertThat(span.rightToLeft()).isFalse();
        assertThat(line.visualOrder()).isEmpty();
    }

    @Test
    void theJoinedWidthIsTheSumOfTheWordsNotAFreshMeasurement() {
        ParagraphLine line = only(wrap(List.of(run(FIFTEEN_WORDS)), 1000.0));

        // 15 words and 14 spaces, each measured once as its own token.
        double tokens = FIFTEEN_WORDS.length() + 29 * 0.25;
        ParagraphTextSpan span = (ParagraphTextSpan) line.spans().get(0);
        assertThat(span.width())
                .describedAs("the width the line was wrapped with, so the next span starts where it did")
                .isEqualTo(tokens)
                .isEqualTo(line.width())
                .isNotEqualTo(MEASUREMENT.textWidth(STYLE, FIFTEEN_WORDS));
    }

    @Test
    void everyWrappedLineIsOneSpanWithItsOwnText() {
        List<ParagraphLine> lines = wrap(List.of(run(FIFTEEN_WORDS)), 30.0);

        assertThat(lines).hasSizeGreaterThan(2);
        for (ParagraphLine line : lines) {
            assertThat(line.spans()).hasSize(1);
            ParagraphTextSpan span = (ParagraphTextSpan) line.spans().get(0);
            assertThat(span.text()).isEqualTo(line.text());
            assertThat(span.width()).isEqualTo(line.width());
        }
    }

    @Test
    void aStyleChangeEndsTheSpan() {
        DocumentTextStyle bold = DocumentTextStyle.builder().size(10)
                .decoration(DocumentTextDecoration.BOLD).build();
        ParagraphLine line = only(wrap(List.of(
                run("plain words "),
                new InlineTextRun("bold words", bold),
                run(" plain again")), 1000.0));

        assertThat(texts(line)).containsExactly("plain words ", "bold words", " plain again");
    }

    @Test
    void aOneWordRunBetweenJoinedRunsKeepsItsPlace() {
        DocumentTextStyle bold = DocumentTextStyle.builder().size(10)
                .decoration(DocumentTextDecoration.BOLD).build();
        ParagraphLine line = only(wrap(List.of(
                run("plain words "),
                new InlineTextRun("x", bold),
                run(" more"),
                new InlineTextRun("y", bold)), 1000.0));

        assertThat(texts(line)).containsExactly("plain words ", "x", " more", "y");
    }

    @Test
    void runsOfOneStyleJoinAcrossTheRunBoundary() {
        DocumentTextStyle style = DocumentTextStyle.builder().size(10).build();
        ParagraphLine line = only(wrap(List.of(
                new InlineTextRun("first run ", style),
                new InlineTextRun("second run", style)), 1000.0));

        assertThat(texts(line)).containsExactly("first run second run");
    }

    @Test
    void aLinkJoinsOnlyWithinItsOwnRun() {
        DocumentLinkTarget first = DocumentLinkTarget.external("https://example.com");
        DocumentLinkTarget second = DocumentLinkTarget.external("https://example.com");
        ParagraphLine line = only(wrap(List.of(
                run("see "),
                new InlineTextRun("the first link", null, first),
                new InlineTextRun(" and the second", null, second)), 1000.0));

        assertThat(texts(line)).containsExactly("see ", "the first link", " and the second");
        assertThat(((ParagraphTextSpan) line.spans().get(1)).linkTarget()).isSameAs(first);
        assertThat(((ParagraphTextSpan) line.spans().get(2)).linkTarget())
                .describedAs("an equal target authored as another run stays another link")
                .isSameAs(second);
    }

    @Test
    void oneLinkTargetGivenToTwoRunsIsOneLink() {
        DocumentLinkTarget shared = DocumentLinkTarget.external("https://example.com");
        ParagraphLine line = only(wrap(List.of(
                run("see "),
                new InlineTextRun("the first half", null, shared),
                new InlineTextRun(" and the second", null, shared)), 1000.0));

        assertThat(texts(line)).containsExactly("see ", "the first half and the second");
        assertThat(((ParagraphTextSpan) line.spans().get(1)).linkTarget()).isSameAs(shared);
    }

    @Test
    void aTrackedLineKeepsOneSpanPerWord() {
        // The PDF backend decides per span whether its letter-spaced face can carry the
        // text; a joined span would put a whole line behind one word's answer.
        TextStyle tracked = TextStyle.builder().size(10).letterSpacing(0.5).build();
        List<ParagraphSpan> spans = List.of(
                new ParagraphTextSpan("a", tracked, 1.0, 1.0),
                new ParagraphTextSpan(" ", tracked, 1.0, 1.0),
                new ParagraphTextSpan("b", tracked, 1.0, 1.0));
        ParagraphWrapping.ResolvedDirection direction = new ParagraphWrapping.ResolvedDirection(spans, List.of());

        assertThat(ParagraphWrapping.joinTextSpans(direction)).isSameAs(direction);
    }

    @Test
    void aLineHoldingAChipKeepsOneSpanPerWord() {
        // A backend that cannot flow a line with a chip places every span by itself, at
        // the position the layout measured; a joined span would let the words inside it
        // drift by that backend's own advances.
        InlineBackground fill = new InlineBackground(DocumentColor.rgb(230, 230, 230), 2.0,
                DocumentInsets.zero());
        ParagraphLine line = only(wrap(List.of(
                run("text before "),
                new InlineHighlightRun("chip text", null, fill),
                run(" text after")), 1000.0));

        assertThat(texts(line)).containsExactly("text", " ", "before", " ", "chip text", " ", "text", " ", "after");
        assertThat(((ParagraphTextSpan) line.spans().get(4)).background()).isNotNull();
    }

    @Test
    void aLineHoldingAnInlineGraphicKeepsOneSpanPerWord() {
        ParagraphLine line = only(wrap(List.of(
                run("text before "),
                InlineShapeRun.checkbox(6.0, false, DocumentColor.rgb(0, 0, 0), DocumentColor.rgb(0, 0, 0)),
                run(" text after")), 1000.0));

        assertThat(line.spans()).hasSize(9);
        assertThat(line.spans().get(4)).isInstanceOf(ParagraphShapeSpan.class);
    }

    @Test
    void aLineInTwoFontSizesKeepsOneSpanPerWord() {
        DocumentTextStyle larger = DocumentTextStyle.builder().size(14).build();
        ParagraphLine line = only(wrap(List.of(
                run("small words "),
                new InlineTextRun("large words", larger)), 1000.0));

        assertThat(texts(line)).containsExactly("small", " ", "words", " ", "large", " ", "words");
    }

    @Test
    void aReorderedLineKeepsItsSpans() {
        ParagraphLine line = only(ParagraphWrapping.wrapInlineParagraph(
                List.of(run("שלום עולם")), STYLE, METRICS, 1000.0, "",
                TextIndentStrategy.NONE, MEASUREMENT, BaseDirection.RIGHT_TO_LEFT));

        assertThat(line.visualOrder())
                .describedAs("its spans are permuted by this order, so none may be joined")
                .isNotEmpty()
                .hasSameSizeAs(line.spans());
        assertThat(line.spans()).hasSize(3);
    }

    @Test
    void aLineWithADrawingOrderIsNeverJoined() {
        // The order indexes the spans; joining two of them would leave it pointing at
        // spans that no longer exist. The wrap paths only give an order to a line that
        // also holds right-to-left spans, so the order is tried here on its own.
        List<ParagraphSpan> spans = List.of(
                new ParagraphTextSpan("a", STYLE, 1.0, 1.0),
                new ParagraphTextSpan("b", STYLE, 1.0, 1.0));
        ParagraphWrapping.ResolvedDirection direction =
                new ParagraphWrapping.ResolvedDirection(spans, List.of(1, 0));

        assertThat(ParagraphWrapping.joinTextSpans(direction)).isSameAs(direction);
    }

    @Test
    void markdownBodiesOfOneStyleJoinAndEmphasisEndsThem() {
        List<ParagraphLine> lines = ParagraphWrapping.wrapMarkdownParagraph(
                List.of("plain words then **bold words** then plain"),
                STYLE, METRICS, 1000.0, "", TextIndentStrategy.NONE, MEASUREMENT);

        ParagraphLine line = only(lines);
        assertThat(texts(line)).containsExactly("plain words then ", "bold words", " then plain");
    }

    @Test
    void joinTextSpansLeavesALineWithNothingToJoinAsItIs() {
        List<ParagraphSpan> spans = List.of(
                new ParagraphTextSpan("a", STYLE, 1.0, 1.0),
                new ParagraphTextSpan("b", TextStyle.builder().size(11).build(), 1.0, 1.0));
        ParagraphWrapping.ResolvedDirection direction = new ParagraphWrapping.ResolvedDirection(spans, List.of());

        assertThat(ParagraphWrapping.joinTextSpans(direction)).isSameAs(direction);
    }

    @Test
    void rightToLeftSpansAreNeverJoinedEvenWithoutADrawingOrder() {
        // The wrap paths give every line with a right-to-left span a drawing order, so
        // this shape only arrives by hand; it is refused on its own account all the same.
        List<ParagraphSpan> spans = List.of(
                new ParagraphTextSpan("a", STYLE, 1.0, 1.0, null, null, true),
                new ParagraphTextSpan("b", STYLE, 1.0, 1.0, null, null, true));

        assertThat(ParagraphWrapping.joinTextSpans(
                new ParagraphWrapping.ResolvedDirection(spans, List.of())).spans()).hasSize(2);
    }

    @Test
    void aDifferentLineHeightContributionEndsTheSpan() {
        List<ParagraphSpan> spans = List.of(
                new ParagraphTextSpan("a", STYLE, 1.0, 1.0),
                new ParagraphTextSpan("b", STYLE, 1.0, 2.0),
                new ParagraphTextSpan("c", STYLE, 1.0, 2.0));

        List<ParagraphSpan> joined = ParagraphWrapping.joinTextSpans(
                new ParagraphWrapping.ResolvedDirection(spans, List.of())).spans();
        assertThat(joined).hasSize(2);
        assertThat(((ParagraphTextSpan) joined.get(1)).text()).isEqualTo("bc");
        assertThat(joined.get(1).width()).isEqualTo(2.0);
    }

    private static InlineTextRun run(String text) {
        return new InlineTextRun(text, (DocumentTextStyle) null, (DocumentLinkTarget) null);
    }

    private static List<ParagraphLine> wrap(List<InlineRun> runs, double maxWidth) {
        return ParagraphWrapping.wrapInlineParagraph(runs, STYLE, METRICS, maxWidth, "",
                TextIndentStrategy.NONE, MEASUREMENT);
    }

    private static ParagraphLine only(List<ParagraphLine> lines) {
        assertThat(lines).hasSize(1);
        return lines.get(0);
    }

    private static List<String> texts(ParagraphLine line) {
        return line.spans().stream()
                .map(span -> ((ParagraphTextSpan) span).text())
                .toList();
    }
}
