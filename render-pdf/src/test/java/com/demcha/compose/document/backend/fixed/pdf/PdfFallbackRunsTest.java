package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.payloads.ParagraphFragmentPayload;
import com.demcha.compose.document.layout.payloads.ParagraphLine;
import com.demcha.compose.document.layout.payloads.ParagraphSpan;
import com.demcha.compose.document.layout.payloads.ParagraphTextSpan;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.engine.components.content.text.TextDecoration;
import com.demcha.compose.engine.components.content.text.TextStyle;
import com.demcha.compose.engine.measurement.FontLibraryTextMeasurementSystem;
import com.demcha.compose.engine.measurement.TextMeasurementSystem;
import com.demcha.compose.engine.render.pdf.PdfFont;
import com.demcha.compose.engine.text.bidi.ArabicShaper;
import com.demcha.compose.font.DefaultFonts;
import com.demcha.compose.font.FontFace;
import com.demcha.compose.font.FontFallbackResolver.Segment;
import com.demcha.compose.font.FontFamilyDefinition;
import com.demcha.compose.font.FontLibrary;
import com.demcha.compose.font.FontName;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.within;

/**
 * Pins the fallback-run cut a backend without a PDF document asks for: over the library
 * layout measured with, it gives the runs the PDF backend draws and the runs layout
 * measured, and nothing when the text's own family draws all of it.
 */
class PdfFallbackRunsTest {

    private static final String ARABIC = "العربية";
    private static final String KANA = "かな";
    /** Latin, Arabic (Amiri) and kana (Gothic A1), with a space between two kana words. */
    private static final String MIXED = "Latin " + ARABIC + " " + KANA + " " + KANA + " end";

    private static final List<FontFamilyDefinition> CHAINED =
            List.of(helveticaFallingBackTo(FontName.AMIRI, FontName.GOTHIC_A1));
    private static final TextStyle HELVETICA_12 =
            new TextStyle(FontName.HELVETICA, 12, TextDecoration.DEFAULT, Color.BLACK);

    @Test
    void overTheMeasurementLibraryTheRunsAreTheOnesThePdfDraws() throws Exception {
        Laid laid = layOutAndRender();
        PdfFallbackRuns measured = PdfFallbackRuns.of(PdfFontLibraryFactory.measurementLibrary(CHAINED));
        Map<String, Integer> expectedGlyphs = new TreeMap<>();

        try (PDDocument document = new PDDocument()) {
            PdfRenderEnvironment environment = new PdfRenderEnvironment(
                    document, PdfFontLibraryFactory.library(document, CHAINED), null, null, null);
            for (ParagraphTextSpan span : laid.spans()) {
                List<Segment> runs = measured.runs(span.textStyle(), span.text());

                assertThat(runs).as("'%s'", span.text())
                        .isEqualTo(environment.fallbackRuns(span.textStyle(), span.text()));
                count(expectedGlyphs, span, runs);
            }
        }

        assertThat(laid.spans()).anySatisfy(span ->
                assertThat(measured.runs(span.textStyle(), span.text())).isNotEmpty());
        assertThat(laid.drawnGlyphs()).as("glyphs drawn per font").isEqualTo(expectedGlyphs);
    }

    @Test
    void theRunsAreTheCutLayoutMeasuredTheTextBy() throws Exception {
        Laid laid = layOutAndRender();
        FontLibrary library = PdfFontLibraryFactory.measurementLibrary(CHAINED);
        PdfFallbackRuns cutter = PdfFallbackRuns.of(library);
        TextMeasurementSystem perFamily = new FontLibraryTextMeasurementSystem(library, PdfFont.class);
        boolean anyCut = false;

        try (PdfMeasurementResources measurement = PdfMeasurementResources.open(CHAINED)) {
            for (ParagraphTextSpan span : laid.spans()) {
                TextStyle style = span.textStyle();
                List<Segment> runs = cutter.runs(style, span.text());
                if (runs.isEmpty()) {
                    continue;
                }
                anyCut = true;
                List<Segment> measurementCut = PdfFallbackTextMeasurement.cut(
                        library.fallbackResolver(new PdfGlyphCoverage(library)),
                        style.fontName(), PdfFallbackTextMeasurement.faceOf(style), span.text());
                double width = 0.0;
                for (Segment run : runs) {
                    width += perFamily.textWidth(withFamily(style, run.family()),
                            span.text().substring(run.start(), run.end()));
                }

                assertThat(runs).as("'%s'", span.text()).isEqualTo(measurementCut);
                assertThat(width).as("'%s'", span.text())
                        .isCloseTo(measurement.textMeasurementSystem().textWidth(style, span.text()), within(1e-9))
                        .isCloseTo(span.width(), within(1e-6));
            }
        }
        assertThat(anyCut).as("a span was cut").isTrue();
    }

    @Test
    void theMeasurementAndRenderFacesEncodeTheSameCodePoints() throws Exception {
        // The coverage both libraries answer through shares one memo, so the run equality
        // above could not see two load paths disagree: ask each face's encoder directly.
        PdfGlyphCoverage measurement = new PdfGlyphCoverage(PdfFontLibraryFactory.measurementLibrary(CHAINED));
        String text = MIXED + ArabicShaper.shape(MIXED);
        int asked = 0;
        try (PDDocument document = new PDDocument()) {
            PdfGlyphCoverage render = new PdfGlyphCoverage(PdfFontLibraryFactory.library(document, CHAINED));
            for (FontName family : List.of(FontName.HELVETICA, FontName.AMIRI, FontName.GOTHIC_A1)) {
                for (FontFace face : FontFace.values()) {
                    PDFont measured = measurement.face(family, face);
                    PDFont rendered = render.face(family, face);
                    for (int codePoint : text.codePoints().distinct().toArray()) {
                        assertThat(encodes(measured, codePoint))
                                .as("%s %s U+%04X", family.name(), face, codePoint)
                                .isEqualTo(encodes(rendered, codePoint));
                        asked++;
                    }
                }
            }
        }
        assertThat(asked).isPositive();
    }

    @Test
    void aBoldStyleIsCutInTheBoldFacesAsThePdfCutsIt() throws Exception {
        TextStyle bold = new TextStyle(FontName.HELVETICA, 12, TextDecoration.BOLD, Color.BLACK);
        PdfFallbackRuns measured = PdfFallbackRuns.of(PdfFontLibraryFactory.measurementLibrary(CHAINED));

        try (PDDocument document = new PDDocument()) {
            PdfRenderEnvironment environment = new PdfRenderEnvironment(
                    document, PdfFontLibraryFactory.library(document, CHAINED), null, null, null);

            assertThat(measured.runs(bold, MIXED))
                    .isNotEmpty()
                    .isEqualTo(environment.fallbackRuns(bold, MIXED));
        }
    }

    @Test
    void aSpaceBetweenTwoFallbackWordsIsSetInTheOwnFamily() {
        PdfFallbackRuns cutter = PdfFallbackRuns.of(PdfFontLibraryFactory.measurementLibrary(CHAINED));

        assertThat(cutter.runs(HELVETICA_12, KANA + " " + KANA)).containsExactly(
                new Segment(0, 2, FontName.GOTHIC_A1),
                new Segment(2, 3, FontName.HELVETICA),
                new Segment(3, 5, FontName.GOTHIC_A1));
    }

    @Test
    void withoutAChainThereAreNoRuns() {
        PdfFallbackRuns cutter = PdfFallbackRuns.of(PdfFontLibraryFactory.measurementLibrary(List.of()));

        assertThat(cutter.runs(HELVETICA_12, MIXED)).isEmpty();
    }

    @Test
    void textItsOwnFamilyDrawsHasNoRuns() {
        PdfFallbackRuns cutter = PdfFallbackRuns.of(PdfFontLibraryFactory.measurementLibrary(CHAINED));

        assertThat(cutter.runs(HELVETICA_12, "Plain Latin, café.")).isEmpty();
        // No face of the chain draws the emoji, so it stays in the own family: one run in
        // Helvetica, the same as no cut at all.
        assertThat(cutter.runs(HELVETICA_12, "Latin 😀")).isEmpty();
    }

    @Test
    void aNullStyleIsTheDefaultStyle() {
        PdfFallbackRuns cutter = PdfFallbackRuns.of(PdfFontLibraryFactory.measurementLibrary(CHAINED));

        assertThat(cutter.runs(null, MIXED))
                .isNotEmpty()
                .isEqualTo(cutter.runs(TextStyle.DEFAULT_STYLE, MIXED));
    }

    @Test
    void nullOrEmptyTextHasNoRuns() {
        PdfFallbackRuns cutter = PdfFallbackRuns.of(PdfFontLibraryFactory.measurementLibrary(CHAINED));

        assertThat(cutter.runs(HELVETICA_12, null)).isEmpty();
        assertThat(cutter.runs(HELVETICA_12, "")).isEmpty();
    }

    @Test
    void aLibraryIsRequired() {
        assertThatNullPointerException().isThrownBy(() -> PdfFallbackRuns.of(null));
    }

    /** Adds the glyphs {@code span} is drawn with, per font: its runs, or all of it in its own family. */
    private static void count(Map<String, Integer> glyphs, ParagraphTextSpan span, List<Segment> runs) {
        String text = span.text();
        if (runs.isEmpty()) {
            glyphs.merge(fontOf(span.textStyle().fontName()), text.codePointCount(0, text.length()), Integer::sum);
            return;
        }
        for (Segment run : runs) {
            glyphs.merge(fontOf(run.family()), text.codePointCount(run.start(), run.end()), Integer::sum);
        }
    }

    private static boolean encodes(PDFont font, int codePoint) {
        try {
            font.encode(new String(Character.toChars(codePoint)));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static String fontOf(FontName family) {
        if (FontLibrary.resolveFamily(family).equals(FontName.HELVETICA)) {
            return "Helvetica";
        }
        if (family.equals(FontName.AMIRI)) {
            return "Amiri";
        }
        if (family.equals(FontName.GOTHIC_A1)) {
            return "Gothic";
        }
        throw new AssertionError("unexpected family " + family);
    }

    private static TextStyle withFamily(TextStyle style, FontName family) {
        return new TextStyle(family, style.size(), style.decoration(), style.color(), style.letterSpacing());
    }

    private static Laid layOutAndRender() throws Exception {
        List<ParagraphTextSpan> spans = new ArrayList<>();
        byte[] pdf;
        try (DocumentSession session = GraphCompose.document()
                .pageSize(600, 400)
                .margin(DocumentInsets.of(24))
                .registerFontFamily(CHAINED.get(0))
                .create()) {
            session.pageFlow(page -> page.addParagraph(p -> p.text(MIXED)
                    .textStyle(DocumentTextStyle.builder().fontName(FontName.HELVETICA).size(12).build())));
            for (PlacedFragment fragment : session.layoutGraph().fragments()) {
                if (fragment.payload() instanceof ParagraphFragmentPayload paragraph) {
                    for (ParagraphLine line : paragraph.lines()) {
                        for (ParagraphSpan span : line.spans()) {
                            if (span instanceof ParagraphTextSpan text) {
                                spans.add(text);
                            }
                        }
                    }
                }
            }
            pdf = session.toPdfBytes();
        }
        Map<String, Integer> drawn = new TreeMap<>();
        try (PDDocument document = Loader.loadPDF(pdf)) {
            new PDFTextStripper() {
                @Override
                protected void processTextPosition(TextPosition position) {
                    String name = position.getFont().getName();
                    String font = name.contains("Helvetica") ? "Helvetica"
                            : name.contains("Amiri") ? "Amiri"
                            : name.contains("Gothic") ? "Gothic" : name;
                    drawn.merge(font, 1, Integer::sum);
                }
            }.getText(document);
        }
        return new Laid(List.copyOf(spans), drawn);
    }

    private static FontFamilyDefinition helveticaFallingBackTo(FontName... chain) {
        return DefaultFonts.standardFamilies().stream()
                .filter(definition -> definition.name().equals(FontName.HELVETICA))
                .findFirst()
                .orElseThrow()
                .withFallbacks(List.of(chain));
    }

    private record Laid(List<ParagraphTextSpan> spans, Map<String, Integer> drawnGlyphs) {
    }
}
