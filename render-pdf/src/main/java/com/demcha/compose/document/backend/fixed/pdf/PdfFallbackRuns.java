package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.document.api.Internal;
import com.demcha.compose.engine.components.content.text.TextStyle;
import com.demcha.compose.font.FontFace;
import com.demcha.compose.font.FontFallbackResolver;
import com.demcha.compose.font.FontLibrary;

import java.util.List;
import java.util.Objects;

/**
 * Cuts text into the runs a {@link FontLibrary}'s font fallback chains draw it in, as the
 * PDF backend measures and draws it.
 *
 * <p>The cut is the one layout measured the text by: the same resolver rule over the same
 * glyph coverage of the PDF fonts, in the face the style's decoration selects, applied to
 * each word and each stretch of whitespace on its own, with neighbouring runs in one family
 * merged. A whitespace stretch is resolved on its own too, so a space the text's own family
 * covers is set in that family, also between two words a fallback family draws. A backend
 * that sets each run in its family, run after run, therefore advances as far as layout
 * placed the text. Text layout joined from spans that meet without whitespace between them
 * is the exception: a space-like or combining character opening the second span was
 * measured without the run before it.</p>
 *
 * <p>Built over the library layout measured with
 * ({@link PdfFontLibraryFactory#measurementLibrary}), it answers what the PDF backend draws
 * over its render library: both load each face from the same font bytes, parsed the same
 * way, and the glyph answers come from one memo keyed by the face's name. No
 * {@code PDDocument} is needed.</p>
 *
 * <p>Built-in backends only: a custom backend or handler should not rely on it. Nothing is
 * looked up until the first {@link #runs} call with text, and a family's font is loaded on
 * the first question about it. An instance keeps per-face answers and is not safe to share
 * between threads; create one per render or export pass, on the thread that uses its
 * library (a measurement library's embedded faces belong to the thread that loaded them).</p>
 *
 * @since 2.6.0
 */
@Internal
public final class PdfFallbackRuns {

    private final FontLibrary fonts;
    private FontFallbackResolver resolver;
    private OwnFaceCoverage ownFace;

    private PdfFallbackRuns(FontLibrary fonts) {
        this.fonts = fonts;
    }

    /**
     * Creates a cutter over the fallback chains and PDF fonts of {@code fonts}.
     *
     * @param fonts the library the text's families and their chains are looked up in
     * @return a cutter that has looked nothing up yet
     * @throws NullPointerException if {@code fonts} is {@code null}
     */
    public static PdfFallbackRuns of(FontLibrary fonts) {
        return new PdfFallbackRuns(Objects.requireNonNull(fonts, "fonts"));
    }

    /**
     * Cuts {@code text} set in {@code style} into the runs its family's fallback chain draws
     * it in.
     *
     * @param style the style the text is set in; {@code null} for the default style
     * @param text  the text as layout measured it (Arabic already shaped); {@code null} for none
     * @return the runs in text order, or an empty list when all of the text stays in the
     *         style's own family &mdash; its own face draws it, or no chain member draws what
     *         it lacks; always the case when that family has no chain, and for {@code null}
     *         or empty text
     */
    public List<FontFallbackResolver.Segment> runs(TextStyle style, String text) {
        TextStyle safeStyle = style == null ? TextStyle.DEFAULT_STYLE : style;
        if (text == null || text.isEmpty()) {
            return List.of();
        }
        if (resolver == null) {
            PdfGlyphCoverage coverage = new PdfGlyphCoverage(fonts);
            resolver = fonts.fallbackResolver(coverage);
            ownFace = new OwnFaceCoverage(coverage);
        }
        if (!resolver.hasFallbacks(safeStyle.fontName())) {
            return List.of();
        }
        FontFace face = PdfFallbackTextMeasurement.faceOf(safeStyle);
        if (ownFace.drawsAll(safeStyle.fontName(), face, text)) {
            return List.of();
        }
        List<FontFallbackResolver.Segment> runs =
                PdfFallbackTextMeasurement.cut(resolver, safeStyle.fontName(), face, text);
        if (runs.size() == 1 && runs.get(0).family().equals(FontLibrary.resolveFamily(safeStyle.fontName()))) {
            return List.of();
        }
        return runs;
    }
}
