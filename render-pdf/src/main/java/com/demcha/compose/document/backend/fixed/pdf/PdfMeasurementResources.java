package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.document.backend.fixed.MeasurementResources;
import com.demcha.compose.engine.measurement.FontLibraryTextMeasurementSystem;
import com.demcha.compose.engine.measurement.TextMeasurementSystem;
import com.demcha.compose.engine.render.pdf.PdfFont;
import com.demcha.compose.font.FontFamilyDefinition;
import com.demcha.compose.font.FontLibrary;
import com.demcha.compose.font.FontName;

import java.util.Collection;

/**
 * PDF-backed text measurement resources used by the canonical layout pipeline.
 *
 * <p>The public session depends on this lifecycle wrapper instead of importing
 * PDFBox classes directly. The implementation remains in the PDF backend layer
 * until GraphCompose has a backend-neutral font measurement implementation.</p>
 */
public final class PdfMeasurementResources implements MeasurementResources {
    private final FontLibrary fontLibrary;
    private final TextMeasurementSystem textMeasurementSystem;

    private PdfMeasurementResources(FontLibrary fontLibrary,
                                    TextMeasurementSystem textMeasurementSystem) {
        this.fontLibrary = fontLibrary;
        this.textMeasurementSystem = textMeasurementSystem;
    }

    /**
     * Resolves built-in plus custom fonts for the measurement pipeline.
     *
     * <p>Binary families resolve to per-thread cached measurement fonts rather than
     * embedding a subset into a throwaway PDF document, so opening these
     * resources owns no {@link org.apache.pdfbox.pdmodel.PDDocument}. Measured
     * metrics are byte-identical to the render font library.</p>
     *
     * <p>When a family has a fallback chain, text is measured through it: each run is
     * measured in the family that draws it, and a paragraph line grows to the tallest face
     * it is drawn in. A document whose families have no chain is measured exactly as before,
     * by the same measurement with nothing in front of it.</p>
     *
     * @param customFontFamilies document-local font families
     * @return owned measurement resources
     * @throws IllegalArgumentException if a fallback chain names a family that is
     *         neither bundled nor among {@code customFontFamilies}
     */
    public static PdfMeasurementResources open(Collection<FontFamilyDefinition> customFontFamilies) {
        FontLibrary fontLibrary = PdfFontLibraryFactory.measurementLibrary(customFontFamilies);
        TextMeasurementSystem measurement = new FontLibraryTextMeasurementSystem(fontLibrary, PdfFont.class);
        if (hasFallbackChain(fontLibrary)) {
            measurement = new PdfFallbackTextMeasurement(
                    measurement, fontLibrary.fallbackResolver(new PdfGlyphCoverage(fontLibrary)));
        }
        return new PdfMeasurementResources(fontLibrary, measurement);
    }

    private static boolean hasFallbackChain(FontLibrary fontLibrary) {
        for (FontName family : fontLibrary.availableFonts()) {
            if (!fontLibrary.fallbacksOf(family).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the resolved document font library.
     *
     * @return document-scoped fonts
     */
    @Override
    public FontLibrary fontLibrary() {
        return fontLibrary;
    }

    /**
     * Returns the text measurement service backed by the PDF font metrics.
     *
     * @return text measurement service
     */
    @Override
    public TextMeasurementSystem textMeasurementSystem() {
        return textMeasurementSystem;
    }

    @Override
    public void close() throws Exception {
        textMeasurementSystem.clearCaches();
    }
}
