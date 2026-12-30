package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.engine.render.pdf.PdfFont;
import com.demcha.compose.engine.render.word.WordFont;
import com.demcha.compose.font.DefaultFonts;
import com.demcha.compose.font.FontFamilyDefinition;
import com.demcha.compose.font.FontLibrary;
import com.demcha.compose.font.FontName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Materializes public font descriptors into PDF-backed font library entries.
 *
 * <p>This class keeps PDFBox and engine font types behind the PDF backend
 * boundary while the public font package remains a backend-neutral descriptor
 * catalog.</p>
 *
 * @author Artem Demchyshyn
 */
public final class PdfFontLibraryFactory {

    private PdfFontLibraryFactory() {
    }

    /**
     * Creates a font library containing the standard 14 font families.
     *
     * @return PDF-backed font library
     */
    public static FontLibrary standardLibrary() {
        FontLibrary fontLibrary = new FontLibrary();
        DefaultFonts.standardFamilies().forEach(definition -> register(fontLibrary, null, definition, false));
        return fontLibrary;
    }

    /**
     * Creates a font library containing bundled font families.
     *
     * @param document PDF document that owns loaded fonts
     * @return PDF-backed font library
     */
    public static FontLibrary library(PDDocument document) {
        return library(document, List.of());
    }

    /**
     * Creates a font library containing bundled and custom font families.
     *
     * <p>Each family's fallback chain ({@link FontFamilyDefinition#fallbacks()}) is
     * registered with it; a later definition of a family replaces an earlier one's
     * chain, as it replaces its fonts.</p>
     *
     * @param document       PDF document that owns loaded fonts
     * @param customFamilies document-local custom font families
     * @return PDF-backed font library
     * @throws IllegalArgumentException if a fallback chain names a family that is
     *         neither bundled nor among {@code customFamilies}
     */
    public static FontLibrary library(PDDocument document, Collection<FontFamilyDefinition> customFamilies) {
        return buildLibrary(document, customFamilies, false);
    }

    /**
     * Creates a measurement-only font library.
     *
     * <p>Binary families resolve to per-thread cached measurement fonts instead of
     * embedding a fresh subset into a throwaway {@link PDDocument} on every session
     * (the measurement document is discarded, so an embed there is pure waste).
     * Standard-14 families are unaffected — they never embed. The resolved
     * font metrics are byte-identical to the render library, so layout geometry is
     * unchanged. Fallback chains are registered as {@link #library(PDDocument, Collection)}
     * registers them, but not checked: a document session rebuilds this library on every
     * family it registers, so a chain may name a family the session has yet to register.
     * The session checks the chains once it lays the document out; a chain member never
     * registered is drawn by no family, as {@link PdfGlyphCoverage} answers for a family
     * the library does not know.</p>
     *
     * @param customFamilies document-local custom font families
     * @return measurement-backed font library that needs no owning document
     */
    public static FontLibrary measurementLibrary(Collection<FontFamilyDefinition> customFamilies) {
        return buildLibrary(null, customFamilies, true);
    }

    private static FontLibrary buildLibrary(PDDocument document,
                                            Collection<FontFamilyDefinition> customFamilies,
                                            boolean measurement) {
        FontLibrary fontLibrary = new FontLibrary();
        PdfDocumentFonts documentFonts = document == null ? null : new PdfDocumentFonts(document);

        for (FontFamilyDefinition definition : DefaultFonts.bundledFamilies()) {
            register(fontLibrary, documentFonts, definition, measurement);
        }
        for (FontFamilyDefinition definition : customFamilies) {
            register(fontLibrary, documentFonts, definition, measurement);
        }
        if (!measurement) {
            requireRegisteredFallbacks(fontLibrary, customFamilies);
        }

        return fontLibrary;
    }

    /**
     * Refuses a fallback chain that names a family the library does not hold.
     *
     * <p>Checked once every family is registered, so a chain may name a family registered
     * after its own. Only the custom families can name one: a bundled family's chain is
     * empty, and a custom definition that gives it one is in {@code customFamilies}. A
     * misspelt or forgotten fallback would otherwise draw the same {@code '?'} as no
     * fallback at all, and say nothing.</p>
     */
    private static void requireRegisteredFallbacks(FontLibrary library,
                                                   Collection<FontFamilyDefinition> customFamilies) {
        Set<FontName> registered = library.availableFonts();
        for (FontFamilyDefinition definition : customFamilies) {
            for (FontName member : library.fallbacksOf(definition.name())) {
                if (!registered.contains(member)) {
                    throw new IllegalArgumentException("Font family " + definition.name().name()
                            + " falls back to " + member.name()
                            + ", which is not registered with the document. Register "
                            + member.name() + " or remove it from the chain.");
                }
            }
        }
    }

    private static void register(FontLibrary library,
                                 PdfDocumentFonts documentFonts,
                                 FontFamilyDefinition definition,
                                 boolean measurement) {
        Objects.requireNonNull(library, "library");
        Objects.requireNonNull(definition, "definition");

        definition.standard14Family().ifPresent(family ->
                library.addFontFactory(definition.name(), PdfFont.class, () -> new PdfFont(
                        new PDType1Font(standardFont(family.regular())),
                        new PDType1Font(standardFont(family.bold())),
                        new PDType1Font(standardFont(family.italic())),
                        new PDType1Font(standardFont(family.boldItalic())))));

        // The regular face loads with the family; the others on the first style
        // that selects them, so a document never drawn in bold or italic loads
        // neither into the document.
        definition.fontSourceSet().ifPresent(sources ->
                library.addFontFactory(definition.name(), PdfFont.class, () -> new LazyFacePdfFont(
                        loadBinaryFace(measurement, documentFonts, definition, sources.regular()),
                        () -> loadBinaryFace(measurement, documentFonts, definition, sources.bold()),
                        () -> loadBinaryFace(measurement, documentFonts, definition, sources.italic()),
                        () -> loadBinaryFace(measurement, documentFonts, definition, sources.boldItalic()))));

        library.addFontFactory(definition.name(), WordFont.class, () -> new WordFont(definition.wordFamily()));
        // Registered for every definition, empty or not: a later definition of the same
        // family replaces the earlier one's fonts, and so its chain too.
        library.registerFallbacks(definition.name(), definition.fallbacks());
    }

    /**
     * Loads a single binary face for either the render path (one font per file, its
     * subset embedded into the document) or the measurement path (per-thread cached,
     * doc-independent metrics). Both observe the same parsed font program, so metrics
     * match.
     */
    private static PDType0Font loadBinaryFace(boolean measurement,
                                              PdfDocumentFonts documentFonts,
                                              FontFamilyDefinition definition,
                                              FontFamilyDefinition.FontBinarySource source) {
        try {
            if (measurement) {
                return PdfFontLoader.loadMeasurementFont(source);
            }
            PdfDocumentFonts owner = Objects.requireNonNull(
                    documentFonts,
                    "A PDF document is required to load binary font family " + definition.name());
            return owner.load(source);
        } catch (IOException e) {
            throw new IllegalStateException("Unable to register PDF font family " + definition.name(), e);
        }
    }

    private static Standard14Fonts.FontName standardFont(String name) {
        return Standard14Fonts.FontName.valueOf(name);
    }
}
