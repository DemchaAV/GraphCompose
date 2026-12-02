package com.demcha.compose.document.layout;

import com.demcha.compose.document.layout.payloads.ParagraphLine;
import com.demcha.compose.document.layout.payloads.ParagraphTextSpan;
import com.demcha.compose.document.node.DocumentLinkTarget;
import com.demcha.compose.document.node.InlineHighlightRun;
import com.demcha.compose.document.node.InlineRun;
import com.demcha.compose.document.node.InlineTextRun;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextDecoration;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.document.style.InlineBackground;
import com.demcha.compose.engine.components.content.text.TextDecoration;
import com.demcha.compose.engine.components.content.text.TextIndentStrategy;
import com.demcha.compose.engine.components.content.text.TextStyle;
import com.demcha.compose.engine.components.geometry.ContentSize;
import com.demcha.compose.engine.measurement.TextMeasurementSystem;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Direct unit coverage for the greedy plain-text wrap and the markdown probe in
 * {@link ParagraphWrapping}, driven by a deterministic fixed-width measurement so
 * the assertions don't depend on real font metrics. The line breaks of the
 * inline-run path are pinned here too; the rest of that path, the markdown wrap
 * path and the full rendered output are guarded by the qa parity suites.
 */
class ParagraphWrappingTest {

    private static final TextStyle STYLE = TextStyle.DEFAULT_STYLE;
    /** Each character is exactly 1.0 wide, so a token's width equals its length. */
    private static final TextMeasurementSystem UNIT = new FixedWidthMeasurement(1.0);

    private static List<String> wrap(String line, double maxWidth) {
        return ParagraphWrapping.wrapParagraph(List.of(line), STYLE, maxWidth, "", TextIndentStrategy.NONE, UNIT);
    }

    @Test
    void greedilyPacksWordsUntilTheNextOneOverflows() {
        // "aa bb"=5 fits in 6; adding " cc" (→8) overflows, so it wraps.
        assertThat(wrap("aa bb cc dd", 6)).containsExactly("aa bb", "cc dd");
    }

    @Test
    void keepsAWholeLineWhenItFits() {
        assertThat(wrap("aa bb", 100)).containsExactly("aa bb");
    }

    @Test
    void placesEachWordOnItsOwnLineWhenNoTwoFitTogether() {
        assertThat(wrap("aaa bbb ccc", 3)).containsExactly("aaa", "bbb", "ccc");
    }

    @Test
    void containsMarkdownSyntaxDetectsEmphasisAndCodeMarkers() {
        assertThat(ParagraphWrapping.containsMarkdownSyntax("**bold**")).isTrue();
        assertThat(ParagraphWrapping.containsMarkdownSyntax("snake_case")).isTrue();
        assertThat(ParagraphWrapping.containsMarkdownSyntax("`code`")).isTrue();
    }

    @Test
    void containsMarkdownSyntaxIsFalseForPlainNullAndEmpty() {
        assertThat(ParagraphWrapping.containsMarkdownSyntax("plain text")).isFalse();
        assertThat(ParagraphWrapping.containsMarkdownSyntax("")).isFalse();
        assertThat(ParagraphWrapping.containsMarkdownSyntax(null)).isFalse();
    }

    // --- a line break inside an inline text run ------------------------------

    @Test
    void aLineBreakInARunOfItsOwnStartsANewLine() {
        assertThat(inlineLines(1000, run("First."), run("\n"), run("Second.")))
                .containsExactly("First.", "Second.");
    }

    @Test
    void aLineBreakBreaksTheLineWhereverItSitsInARun() {
        assertThat(inlineLines(1000, run("First.\nSecond.")))
                .as("inside a run").containsExactly("First.", "Second.");
        assertThat(inlineLines(1000, run("First."), run("\nSecond.")))
                .as("at the start of a run").containsExactly("First.", "Second.");
        assertThat(inlineLines(1000, run("First.\n"), run("Second.")))
                .as("at the end of a run").containsExactly("First.", "Second.");
    }

    @Test
    void twoLineBreaksLeaveAnEmptyLineBetween() {
        assertThat(inlineLines(1000, run("First.\n\nSecond.")))
                .containsExactly("First.", "", "Second.");
    }

    @Test
    void aRunHoldingOnlyALineBreakIsTwoEmptyLinesAsInPlainText() {
        // The same count the plain-text path gives for "\n": the text before the
        // break and the text after it, both empty.
        assertThat(inlineLines(1000, run("\n"))).containsExactly("", "");
    }

    @Test
    void aWindowsOrClassicMacLineEndingIsOneBreak() {
        assertThat(inlineLines(1000, run("First.\r\nSecond."))).containsExactly("First.", "Second.");
        assertThat(inlineLines(1000, run("First.\rSecond."))).containsExactly("First.", "Second.");
    }

    @Test
    void everyPartOfABrokenRunKeepsItsStyleAndItsLink() {
        DocumentTextStyle bold = DocumentTextStyle.builder().decoration(DocumentTextDecoration.BOLD).build();
        DocumentLinkTarget link = DocumentLinkTarget.external("https://example.com");

        List<ParagraphLine> lines = ParagraphWrapping.wrapInlineParagraph(
                List.of(new InlineTextRun("Bold\nlinked", bold, link)),
                STYLE, UNIT.lineMetrics(STYLE), 1000, "", TextIndentStrategy.NONE, UNIT);

        assertThat(lines).extracting(ParagraphLine::text).containsExactly("Bold", "linked");
        for (ParagraphLine line : lines) {
            assertThat(line.spans()).isNotEmpty().allSatisfy(span -> {
                ParagraphTextSpan text = (ParagraphTextSpan) span;
                assertThat(text.textStyle().decoration()).as(text.text()).isEqualTo(TextDecoration.BOLD);
                assertThat(text.linkTarget()).as(text.text()).isEqualTo(link);
            });
        }
    }

    @Test
    void aChipStillTurnsItsLineBreakIntoASpace() {
        InlineHighlightRun chip = new InlineHighlightRun("in\nreview", null,
                new InlineBackground(DocumentColor.rgb(230, 230, 230), 2.0, DocumentInsets.zero()));

        assertThat(inlineLines(1000, run("Status: "), chip)).containsExactly("Status: in review");
    }

    @Test
    void anotherControlCharacterIsStillRemoved() {
        assertThat(inlineLines(1000, run("Fir\u0007st.\nSec\u0000ond.")))
                .containsExactly("First.", "Second.");
    }

    @Test
    void aFormattingControlAfterABreakStillReachesTheShaper() {
        // U+200C (zero-width non-joiner) is a formatting control each part keeps: it
        // stops the two Arabic letters after the break from joining, exactly as it
        // does in a run with no break at all.
        String beh = "\u0628";
        String apart = beh + "\u200C" + beh;

        String afterBreak = inlineLines(1000, run("x\n" + apart)).get(1);

        assertThat(afterBreak).isEqualTo(inlineLines(1000, run(apart)).get(0));
        assertThat(afterBreak).as("the letters stay apart")
                .isNotEqualTo(inlineLines(1000, run(beh + beh)).get(0));
    }

    @Test
    void theLineAfterABreakWrapsOnItsOwn() {
        // Width 5: "Go." ends its own line, and after the break "aa bb cc" wraps at the
        // same width. Without the break "Go.aa" would fill the first line instead.
        assertThat(inlineLines(5, run("Go.\naa bb cc"))).containsExactly("Go.", "aa bb", "cc");
    }

    private static InlineTextRun run(String text) {
        return new InlineTextRun(text);
    }

    private static List<String> inlineLines(double maxWidth, InlineRun... runs) {
        return ParagraphWrapping.wrapInlineParagraph(List.of(runs), STYLE, UNIT.lineMetrics(STYLE), maxWidth,
                        "", TextIndentStrategy.NONE, UNIT).stream()
                .map(ParagraphLine::text)
                .toList();
    }

}
