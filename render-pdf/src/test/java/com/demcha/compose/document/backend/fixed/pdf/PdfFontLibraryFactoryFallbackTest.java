package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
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
 * document does not hold is refused when the library is built, naming both.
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
    void theMeasurementLibraryRefusesAChainNamingAnUnregisteredFamily() {
        List<FontFamilyDefinition> families = List.of(lato(BRAND).fallback(FontName.AMIRI).fallback(MISSING).build());

        assertThatThrownBy(() -> PdfFontLibraryFactory.measurementLibrary(families))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(BRAND.name())
                .hasMessageContaining(MISSING.name());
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

    @Test
    void aDocumentWithAnUnregisteredFallbackFailsWhenItIsCreated() {
        FontFamilyDefinition broken = helvetica().withFallbacks(List.of(MISSING));

        assertThatThrownBy(() -> GraphCompose.document().registerFontFamily(broken).create())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(FontName.HELVETICA.name())
                .hasMessageContaining(MISSING.name());
    }

    @Test
    void aSessionRefusesTheFamilyWhoseChainNamesAFamilyItDoesNotHoldYet() throws Exception {
        try (DocumentSession document = GraphCompose.document().create()) {
            assertThatThrownBy(() -> document.registerFontFamily(lato(BRAND).fallback(SECOND_BRAND).build()))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining(BRAND.name())
                    .hasMessageContaining(SECOND_BRAND.name());
        }
    }

    @Test
    void aDocumentLaysOutWithAChainNamingAFamilyRegisteredAfterIt() throws Exception {
        try (DocumentSession document = GraphCompose.document()
                .registerFontFamily(lato(BRAND).fallback(SECOND_BRAND).build())
                .registerFontFamily(lato(SECOND_BRAND).build())
                .create()) {
            document.pageFlow(flow -> flow.addParagraph(paragraph -> paragraph.text("Text")));

            assertThat(document.layoutGraph().fragments()).isNotEmpty();
            assertThat(document.toPdfBytes()).isNotEmpty();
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
