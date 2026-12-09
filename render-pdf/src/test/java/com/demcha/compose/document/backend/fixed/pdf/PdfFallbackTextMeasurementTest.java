package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.layout.FallbackLineMetrics;
import com.demcha.compose.document.layout.payloads.ParagraphFragmentPayload;
import com.demcha.compose.document.layout.payloads.ParagraphLine;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.engine.components.content.text.TextDecoration;
import com.demcha.compose.engine.components.content.text.TextStyle;
import com.demcha.compose.engine.measurement.FontLibraryTextMeasurementSystem;
import com.demcha.compose.engine.measurement.TextMeasurementSystem;
import com.demcha.compose.engine.measurement.TextMeasurementSystem.LineMetrics;
import com.demcha.compose.engine.text.bidi.ArabicShaper;
import com.demcha.compose.font.DefaultFonts;
import com.demcha.compose.font.FontFamilyDefinition;
import com.demcha.compose.font.FontName;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Pins how the PDF backend measures text through a family's fallback chain: a run is as
 * wide as the family that draws it draws it, text the family draws itself measures exactly
 * as it does without a chain, a document without any chain keeps the plain measurement
 * object, and a line holding fallback text grows to its tallest face.
 */
class PdfFallbackTextMeasurementTest {

    private static final String ARABIC_LOGICAL = "العربية";
    /** Layout shapes Arabic before it measures it; the measurement sees these code points. */
    private static final String ARABIC = ArabicShaper.shape(ARABIC_LOGICAL);
    private static final String KANA = "あい";

    private static final double SIZE = 12;

    private PdfMeasurementResources plain;
    private PdfMeasurementResources chained;

    @BeforeEach
    void open() {
        plain = PdfMeasurementResources.open(List.of());
        chained = PdfMeasurementResources.open(List.of(helveticaFallingBackTo(FontName.AMIRI, FontName.GOTHIC_A1)));
    }

    @AfterEach
    void close() throws Exception {
        plain.close();
        chained.close();
    }

    @Test
    void aDocumentWithoutAChainKeepsThePlainMeasurement() throws Exception {
        assertThat(plain.textMeasurementSystem())
                .isExactlyInstanceOf(FontLibraryTextMeasurementSystem.class)
                .isNotInstanceOf(FallbackLineMetrics.class);
        try (PdfMeasurementResources customWithoutChain =
                     PdfMeasurementResources.open(List.of(helveticaFallingBackTo()))) {
            assertThat(customWithoutChain.textMeasurementSystem())
                    .isExactlyInstanceOf(FontLibraryTextMeasurementSystem.class);
        }
    }

    @Test
    void aDocumentWithAChainMeasuresThroughIt() {
        assertThat(chained.textMeasurementSystem()).isInstanceOf(PdfFallbackTextMeasurement.class);
    }

    @Test
    void mixedTextIsAsWideAsEachRunInTheFamilyThatDrawsIt() {
        String text = "Latin " + ARABIC + " kana " + KANA + " end";
        TextMeasurementSystem measured = plain.textMeasurementSystem();
        // Each word and each space is cut on its own: a space between words is set in
        // the text's own family, which draws it.
        double expected = 0.0;
        expected += measured.textWidth(style(FontName.HELVETICA), "Latin ");
        expected += measured.textWidth(style(FontName.AMIRI), ARABIC);
        expected += measured.textWidth(style(FontName.HELVETICA), " kana ");
        expected += measured.textWidth(style(FontName.GOTHIC_A1), KANA);
        expected += measured.textWidth(style(FontName.HELVETICA), " end");

        double width = chained.textMeasurementSystem().textWidth(style(FontName.HELVETICA), text);

        assertThat(width).isCloseTo(expected, within(1e-9));
        assertThat(width)
                .as("without the chain every Arabic and kana letter measures as a '?'")
                .isNotCloseTo(measured.textWidth(style(FontName.HELVETICA), text), within(1.0));
    }

    @Test
    void textIsAsWideAsItsWordsAndSpacesMeasuredApart() {
        // Layout measures a line of several spans word by word and draws the words of one
        // style as one span, so the whole must measure as the sum of its parts.
        TextMeasurementSystem measurement = chained.textMeasurementSystem();
        List<String> parts = List.of(KANA, " ", KANA, "  ", ARABIC, " ", ARABIC, " ", "end", " ", KANA);
        double sum = 0.0;
        for (String part : parts) {
            sum += measurement.textWidth(style(FontName.HELVETICA), part);
        }

        assertThat(measurement.textWidth(style(FontName.HELVETICA), String.join("", parts)))
                .isCloseTo(sum, within(1e-9));
    }

    @Test
    void eachRunIsMeasuredInTheFaceTheStyleSelects() {
        TextStyle bold = style(FontName.HELVETICA, TextDecoration.BOLD);
        TextMeasurementSystem measured = plain.textMeasurementSystem();
        double expected = measured.textWidth(bold, "Bold ")
                + measured.textWidth(style(FontName.AMIRI, TextDecoration.BOLD), ARABIC);

        assertThat(chained.textMeasurementSystem().textWidth(bold, "Bold " + ARABIC)).isCloseTo(expected, within(1e-9));
        assertThat(fallbacks().fallbackLineMetrics(bold, "Bold " + ARABIC))
                .isEqualTo(measured.lineMetrics(style(FontName.AMIRI, TextDecoration.BOLD)));
    }

    @Test
    void textIsCutByTheCoverageOfTheFaceTheStyleSelects() throws Exception {
        // A family whose regular face is Amiri and whose italic face is Lato: only its
        // regular face draws Arabic, so italic Arabic falls through it to Amiri.
        FontName mixedFaces = FontName.of("FallbackMeasurementMixedFaces");
        FontFamilyDefinition mixed = FontFamilyDefinition
                .classpath(mixedFaces, "fonts/google/amiri/Amiri-Regular.ttf")
                .italicResource("fonts/google/lato/Lato-Italic.ttf")
                .build();
        TextStyle italic = style(FontName.HELVETICA, TextDecoration.ITALIC);
        try (PdfMeasurementResources resources = PdfMeasurementResources.open(
                List.of(mixed, helveticaFallingBackTo(mixedFaces, FontName.AMIRI)))) {
            double expected = plain.textMeasurementSystem().textWidth(italic, "Italic ")
                    + plain.textMeasurementSystem().textWidth(style(FontName.AMIRI, TextDecoration.ITALIC), ARABIC);

            assertThat(resources.textMeasurementSystem().textWidth(italic, "Italic " + ARABIC))
                    .isCloseTo(expected, within(1e-9));
        }
    }

    @Test
    void textTheFamilyDrawsItselfMeasuresExactlyAsWithoutAChain() {
        String text = "Plain Latin text, café — and digits 0123";

        assertThat(chained.textMeasurementSystem().textWidth(style(FontName.HELVETICA), text))
                .isEqualTo(plain.textMeasurementSystem().textWidth(style(FontName.HELVETICA), text));
        assertThat(fallbacks().fallbackLineMetrics(style(FontName.HELVETICA), text)).isNull();
        assertThat(chained.textMeasurementSystem().lineMetrics(style(FontName.HELVETICA)))
                .isEqualTo(plain.textMeasurementSystem().lineMetrics(style(FontName.HELVETICA)));
    }

    @Test
    void aFamilyWithoutAChainIsMeasuredAsIfNoFamilyHadOne() {
        TextStyle times = style(FontName.TIMES_ROMAN);
        String text = "Times " + ARABIC;

        assertThat(chained.textMeasurementSystem().textWidth(times, text))
                .isEqualTo(plain.textMeasurementSystem().textWidth(times, text));
        assertThat(fallbacks().fallbackLineMetrics(times, text)).isNull();
    }

    @Test
    void textMeasuredAgainGivesTheSameWidthAfterTheCachesAreCleared() {
        String text = "Latin " + ARABIC;
        TextMeasurementSystem measurement = chained.textMeasurementSystem();
        double first = measurement.textWidth(style(FontName.HELVETICA), text);

        assertThat(measurement.textWidth(style(FontName.HELVETICA), text)).isEqualTo(first);
        measurement.clearCaches();
        assertThat(measurement.textWidth(style(FontName.HELVETICA), text)).isEqualTo(first);
    }

    @Test
    void theFallbackMetricsAreTheTallestFaceTheTextIsDrawnIn() {
        TextMeasurementSystem measured = plain.textMeasurementSystem();
        LineMetrics amiri = measured.lineMetrics(style(FontName.AMIRI));
        LineMetrics gothic = measured.lineMetrics(style(FontName.GOTHIC_A1));
        LineMetrics helvetica = measured.lineMetrics(style(FontName.HELVETICA));
        // The premise: each fallback face reaches higher than Helvetica, and Amiri highest.
        assertThat(amiri.ascent()).isGreaterThan(gothic.ascent()).isGreaterThan(helvetica.ascent());

        // Amiri, the tallest, comes first: the answer is the largest, not the last.
        LineMetrics both = fallbacks().fallbackLineMetrics(style(FontName.HELVETICA), "a " + ARABIC + " b " + KANA);

        assertThat(both).isEqualTo(new LineMetrics(
                Math.max(amiri.ascent(), gothic.ascent()),
                Math.max(amiri.descent(), gothic.descent()),
                Math.max(amiri.leading(), gothic.leading())));
        assertThat(fallbacks().fallbackLineMetrics(style(FontName.HELVETICA), "a " + KANA)).isEqualTo(gothic);
        assertThat(chained.textMeasurementSystem().measure(style(FontName.HELVETICA), "a " + ARABIC).height())
                .isEqualTo(FallbackLineMetrics.grow(helvetica, chained.textMeasurementSystem(),
                        style(FontName.HELVETICA), "a " + ARABIC).lineHeight())
                .isGreaterThan(helvetica.lineHeight());
    }

    @Test
    void keycapAndEmojiPresentationSequencesStayInOneRunWhenNoChainMemberCoversTheirMarks() {
        // No member of this chain has a glyph for U+FE0F or U+20E3, so each mark stays in
        // the run of the character before it: the sequence is measured whole, in Helvetica,
        // exactly as without a chain.
        for (String sequence : List.of("1️⃣", "❤️", "I ❤️ you", "#️⃣ 9")) {
            assertThat(chained.textMeasurementSystem().textWidth(style(FontName.HELVETICA), sequence))
                    .as(sequence)
                    .isEqualTo(plain.textMeasurementSystem().textWidth(style(FontName.HELVETICA), sequence));
            assertThat(fallbacks().fallbackLineMetrics(style(FontName.HELVETICA), sequence)).as(sequence).isNull();
        }
    }

    @Test
    void aLineHoldingFallbackTextGrowsToItsTallestFace() throws Exception {
        ParagraphLine latin;
        ParagraphLine mixed;
        try (DocumentSession document = session(helveticaFallingBackTo(FontName.AMIRI))) {
            List<ParagraphLine> lines = firstLines(document, "Latin only", "Latin " + ARABIC_LOGICAL);
            latin = lines.get(0);
            mixed = lines.get(1);
        }
        LineMetrics helvetica = plain.textMeasurementSystem().lineMetrics(style(FontName.HELVETICA));
        LineMetrics amiri = plain.textMeasurementSystem().lineMetrics(style(FontName.AMIRI));

        assertThat(latin.lineHeight()).isEqualTo(helvetica.lineHeight());
        assertThat(latin.textAscent()).isEqualTo(helvetica.ascent());
        assertThat(mixed.lineHeight()).isGreaterThan(latin.lineHeight());
        assertThat(mixed.textAscent()).isEqualTo(Math.max(helvetica.ascent(), amiri.ascent()));
        assertThat(mixed.baselineOffsetFromBottom()).isEqualTo(Math.max(helvetica.descent(), amiri.descent()));
        assertThat(mixed.lineHeight()).isCloseTo(
                Math.max(helvetica.ascent(), amiri.ascent())
                        + Math.max(helvetica.descent(), amiri.descent())
                        + Math.max(helvetica.leading(), amiri.leading()),
                within(1e-9));
    }

    @Test
    void withoutAChainALineHoldingTheSameTextKeepsItsStyleHeight() throws Exception {
        try (DocumentSession document = session()) {
            List<ParagraphLine> lines = firstLines(document, "Latin only", "Latin " + ARABIC_LOGICAL);

            assertThat(lines.get(1).lineHeight()).isEqualTo(lines.get(0).lineHeight());
            assertThat(lines.get(1).textAscent()).isEqualTo(lines.get(0).textAscent());
            assertThat(lines.get(1).baselineOffsetFromBottom()).isEqualTo(lines.get(0).baselineOffsetFromBottom());
        }
    }

    private FallbackLineMetrics fallbacks() {
        return (FallbackLineMetrics) chained.textMeasurementSystem();
    }

    private static DocumentSession session(FontFamilyDefinition... families) {
        var builder = GraphCompose.document()
                .pageSize(400, 300)
                .margin(DocumentInsets.of(20));
        for (FontFamilyDefinition family : families) {
            builder.registerFontFamily(family);
        }
        return builder.create();
    }

    /** The first line of each paragraph, one paragraph per text. */
    private static List<ParagraphLine> firstLines(DocumentSession document, String... texts) throws Exception {
        for (String text : texts) {
            document.pageFlow(flow -> flow.addParagraph(paragraph -> paragraph.text(text)
                    .textStyle(DocumentTextStyle.builder().fontName(FontName.HELVETICA).size(SIZE).build())));
        }
        List<ParagraphLine> lines = document.layoutGraph().fragments().stream()
                .map(fragment -> fragment.payload())
                .filter(ParagraphFragmentPayload.class::isInstance)
                .map(ParagraphFragmentPayload.class::cast)
                .map(payload -> payload.lines().get(0))
                .toList();
        assertThat(lines).hasSize(texts.length);
        return lines;
    }

    private static FontFamilyDefinition helveticaFallingBackTo(FontName... chain) {
        return DefaultFonts.standardFamilies().stream()
                .filter(definition -> definition.name().equals(FontName.HELVETICA))
                .findFirst()
                .orElseThrow()
                .withFallbacks(List.of(chain));
    }

    private static TextStyle style(FontName family) {
        return style(family, TextDecoration.DEFAULT);
    }

    private static TextStyle style(FontName family, TextDecoration decoration) {
        return new TextStyle(family, SIZE, decoration, Color.BLACK);
    }
}
