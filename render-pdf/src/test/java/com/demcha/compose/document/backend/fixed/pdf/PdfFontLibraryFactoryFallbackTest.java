package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.font.DefaultFonts;
import com.demcha.compose.font.FontFamilyDefinition;
import com.demcha.compose.font.FontLibrary;
import com.demcha.compose.font.FontName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pins how the PDF font libraries carry the fallback chains of the families they are
 * built from: both the render and the measurement library register every chain, a later
 * definition of a family replaces an earlier one's chain, and a chain naming a family the
 * document does not hold is refused when the render library is built, naming both. The
 * measurement library keeps such a chain: a session rebuilds it on every family it
 * registers, and checks the chains when it lays the document out.
 */
class PdfFontLibraryFactoryFallbackTest {

    private static final FontName BRAND = FontName.of("FallbackTestBrand");
    private static final FontName SECOND_BRAND = FontName.of("FallbackTestSecondBrand");
    private static final FontName MISSING = FontName.of("FallbackTestMissing");

    @Test
    void bothLibrariesRegisterTheChainOfACustomFamily() throws Exception {
        List<FontFamilyDefinition> families = List.of(helvetica().withFallbacks(List.of(FontName.AMIRI, FontName.GOTHIC_A1)));

        try (PDDocument document = new PDDocument()) {
            for (FontLibrary library : List.of(
                    PdfFontLibraryFactory.library(document, families),
                    PdfFontLibraryFactory.measurementLibrary(families))) {
                assertThat(library.fallbacksOf(FontName.HELVETICA))
                        .containsExactly(FontName.AMIRI, FontName.GOTHIC_A1);
                assertThat(library.fallbacksOf(FontName.HELVETICA_BOLD))
                        .as("a standard-14 face means its family")
                        .containsExactly(FontName.AMIRI, FontName.GOTHIC_A1);
                assertThat(library.fallbacksOf(FontName.TIMES_ROMAN)).isEmpty();
            }
        }
    }

    @Test
    void aLibraryBuiltWithoutChainsHasNone() throws Exception {
        try (PDDocument document = new PDDocument()) {
            for (FontLibrary library : List.of(
                    PdfFontLibraryFactory.standardLibrary(),
                    PdfFontLibraryFactory.library(document),
                    PdfFontLibraryFactory.measurementLibrary(List.of()))) {
                for (FontName family : library.availableFonts()) {
                    assertThat(library.fallbacksOf(family)).as(family.name()).isEmpty();
                }
            }
        }
    }

    @Test
    void aLaterDefinitionOfTheSameFamilyReplacesTheChain() {
        FontFamilyDefinition withChain = helvetica().withFallbacks(List.of(FontName.AMIRI));
        FontFamilyDefinition withoutChain = helvetica();

        assertThat(PdfFontLibraryFactory.measurementLibrary(List.of(withChain, withoutChain))
                .fallbacksOf(FontName.HELVETICA)).isEmpty();
        assertThat(PdfFontLibraryFactory.measurementLibrary(List.of(withoutChain, withChain))
                .fallbacksOf(FontName.HELVETICA)).containsExactly(FontName.AMIRI);
    }

    @Test
    void aChainMayNameACustomFamilyRegisteredAfterIt() {
        FontFamilyDefinition brand = lato(BRAND).fallback(SECOND_BRAND).build();
        FontFamilyDefinition secondBrand = lato(SECOND_BRAND).build();

        FontLibrary library = PdfFontLibraryFactory.measurementLibrary(List.of(brand, secondBrand));

        assertThat(library.fallbacksOf(BRAND)).containsExactly(SECOND_BRAND);
    }

    @Test
    void theMeasurementLibraryKeepsAChainNamingAFamilyNotRegisteredYet() {
        List<FontFamilyDefinition> families = List.of(lato(BRAND).fallback(FontName.AMIRI).fallback(MISSING).build());

        FontLibrary library = PdfFontLibraryFactory.measurementLibrary(families);

        assertThat(library.fallbacksOf(BRAND)).containsExactly(FontName.AMIRI, MISSING);
        assertThat(library.availableFonts()).doesNotContain(MISSING);
    }

    @Test
    void theRenderLibraryRefusesAChainNamingAnUnregisteredFamily() throws Exception {
        List<FontFamilyDefinition> families = List.of(helvetica().withFallbacks(List.of(MISSING)));

        try (PDDocument document = new PDDocument()) {
            assertThatThrownBy(() -> PdfFontLibraryFactory.library(document, families))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining(FontName.HELVETICA.name())
                    .hasMessageContaining(MISSING.name());
        }
    }

    private static FontFamilyDefinition helvetica() {
        return bundled(DefaultFonts.standardFamilies(), FontName.HELVETICA);
    }

    private static FontFamilyDefinition bundled(Collection<FontFamilyDefinition> families, FontName name) {
        return families.stream()
                .filter(definition -> definition.name().equals(name))
                .findFirst()
                .orElseThrow();
    }

    private static FontFamilyDefinition.Builder lato(FontName name) {
        return FontFamilyDefinition.classpath(name, "fonts/google/lato/Lato-Regular.ttf");
    }
}
