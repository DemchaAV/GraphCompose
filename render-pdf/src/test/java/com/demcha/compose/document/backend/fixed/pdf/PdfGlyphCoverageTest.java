package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.engine.render.pdf.GlyphFallbackLogger;
import com.demcha.compose.font.DefaultFonts;
import com.demcha.compose.font.FontFace;
import com.demcha.compose.font.FontFallbackResolver;
import com.demcha.compose.font.FontFallbackResolver.Segment;
import com.demcha.compose.font.FontFamilyDefinition;
import com.demcha.compose.font.FontLibrary;
import com.demcha.compose.font.FontName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the PDF backend's glyph coverage: a standard-14 face answers from its encoding, an
 * embedded face from its own glyphs, each face of a family for itself, a family the
 * library does not hold for nothing, and a character no face draws for every family the
 * library holds — so the fallback resolver picks the family that draws a character, and
 * leaves the controls in the run they sit in.
 */
class PdfGlyphCoverageTest {

    private static final int LATIN_A = 'A';
    private static final int E_ACUTE = 0x00E9;
    private static final int CYRILLIC_ZHE = 0x0436;
    private static final int ARABIC_BEH = 0x0628;
    private static final int HIRAGANA_A = 0x3042;
    private static final int ZERO_WIDTH_JOINER = 0x200D;
    private static final int RIGHT_TO_LEFT_MARK = 0x200F;

    private static final FontName MIXED_FACES = FontName.of("CoverageTestMixedFaces");

    private static final FontLibrary BUNDLED = PdfFontLibraryFactory.measurementLibrary(List.of());

    @Test
    void aStandardFourteenFaceCoversWhatItsEncodingHolds() {
        PdfGlyphCoverage coverage = new PdfGlyphCoverage(BUNDLED);

        assertThat(coverage.covers(FontName.HELVETICA, FontFace.REGULAR, LATIN_A)).isTrue();
        assertThat(coverage.covers(FontName.HELVETICA, FontFace.BOLD, E_ACUTE)).isTrue();
        assertThat(coverage.covers(FontName.HELVETICA, FontFace.REGULAR, CYRILLIC_ZHE)).isFalse();
        assertThat(coverage.covers(FontName.HELVETICA, FontFace.REGULAR, ARABIC_BEH)).isFalse();
    }

    @Test
    void anEmbeddedFaceCoversTheGlyphsItHas() {
        PdfGlyphCoverage coverage = new PdfGlyphCoverage(BUNDLED);

        assertThat(coverage.covers(FontName.AMIRI, FontFace.REGULAR, ARABIC_BEH)).isTrue();
        assertThat(coverage.covers(FontName.AMIRI, FontFace.REGULAR, HIRAGANA_A)).isFalse();
        assertThat(coverage.covers(FontName.GOTHIC_A1, FontFace.REGULAR, HIRAGANA_A)).isTrue();
        assertThat(coverage.covers(FontName.GOTHIC_A1, FontFace.REGULAR, ARABIC_BEH)).isFalse();
    }

    @Test
    void eachFaceOfAFamilyAnswersForItself() {
        FontFamilyDefinition mixed = FontFamilyDefinition
                .classpath(MIXED_FACES, "fonts/google/amiri/Amiri-Regular.ttf")
                .italicResource("fonts/google/lato/Lato-Italic.ttf")
                .build();
        PdfGlyphCoverage coverage = new PdfGlyphCoverage(PdfFontLibraryFactory.measurementLibrary(List.of(mixed)));

        assertThat(coverage.covers(MIXED_FACES, FontFace.REGULAR, ARABIC_BEH)).isTrue();
        assertThat(coverage.covers(MIXED_FACES, FontFace.ITALIC, ARABIC_BEH)).isFalse();
        assertThat(coverage.covers(MIXED_FACES, FontFace.ITALIC, LATIN_A)).isTrue();
    }

    @Test
    void aFamilyTheLibraryDoesNotHoldCoversNothing() {
        PdfGlyphCoverage coverage = new PdfGlyphCoverage(BUNDLED);
        FontName unknown = FontName.of("CoverageTestUnknown");

        assertThat(coverage.covers(unknown, FontFace.REGULAR, LATIN_A)).isFalse();
        assertThat(coverage.covers(unknown, FontFace.REGULAR, ZERO_WIDTH_JOINER)).isFalse();
        assertThat(coverage.covers(null, FontFace.REGULAR, LATIN_A)).isFalse();
    }

    @Test
    void aCharacterNoFaceDrawsIsCoveredByEveryFamilyTheLibraryHolds() {
        PdfGlyphCoverage coverage = new PdfGlyphCoverage(BUNDLED);

        for (FontName family : List.of(FontName.HELVETICA, FontName.AMIRI, FontName.GOTHIC_A1)) {
            assertThat(coverage.covers(family, FontFace.REGULAR, ZERO_WIDTH_JOINER)).as(family.name()).isTrue();
            assertThat(coverage.covers(family, FontFace.REGULAR, RIGHT_TO_LEFT_MARK)).as(family.name()).isTrue();
            assertThat(coverage.covers(family, FontFace.REGULAR, '\n')).as(family.name()).isTrue();
        }
    }

    @Test
    void coverageAgreesWithWhatTheSanitizerKeeps() {
        PdfGlyphCoverage coverage = new PdfGlyphCoverage(BUNDLED);
        int[] codePoints = {LATIN_A, E_ACUTE, 0x20AC, CYRILLIC_ZHE, ARABIC_BEH, HIRAGANA_A, 0x2603};

        for (FontName family : List.of(FontName.HELVETICA, FontName.AMIRI, FontName.GOTHIC_A1)) {
            PDFont face = coverage.face(family, FontFace.REGULAR);
            for (int codePoint : codePoints) {
                boolean kept = !GlyphFallbackLogger.sanitize(face, Character.toString(codePoint)).equals("?");
                assertThat(coverage.covers(family, FontFace.REGULAR, codePoint))
                        .as("%s U+%04X", family.name(), codePoint)
                        .isEqualTo(kept);
            }
        }
    }

    @Test
    void theResolverSplitsMixedTextByTheFamilyThatDrawsEachRun() throws Exception {
        FontFamilyDefinition helvetica = DefaultFonts.standardFamilies().stream()
                .filter(definition -> definition.name().equals(FontName.HELVETICA))
                .findFirst()
                .orElseThrow()
                .withFallbacks(List.of(FontName.AMIRI, FontName.GOTHIC_A1));
        String text = "Latin العربية かな";

        try (PDDocument document = new PDDocument()) {
            for (FontLibrary library : List.of(
                    PdfFontLibraryFactory.measurementLibrary(List.of(helvetica)),
                    PdfFontLibraryFactory.library(document, List.of(helvetica)))) {
                FontFallbackResolver resolver = library.fallbackResolver(new PdfGlyphCoverage(library));

                assertThat(resolver.split(FontName.HELVETICA, FontFace.REGULAR, text)).containsExactly(
                        new Segment(0, 6, FontName.HELVETICA),
                        new Segment(6, 14, FontName.AMIRI),
                        new Segment(14, 16, FontName.GOTHIC_A1));
            }
        }
    }
}
