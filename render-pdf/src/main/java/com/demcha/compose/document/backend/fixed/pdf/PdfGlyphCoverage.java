package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.engine.components.content.text.TextDecoration;
import com.demcha.compose.engine.render.pdf.GlyphFallbackLogger;
import com.demcha.compose.engine.render.pdf.PdfFont;
import com.demcha.compose.engine.text.TextControlSanitizer;
import com.demcha.compose.font.FontFace;
import com.demcha.compose.font.FontFallbackResolver;
import com.demcha.compose.font.FontLibrary;
import com.demcha.compose.font.FontName;
import com.demcha.compose.font.GlyphCoverage;
import org.apache.pdfbox.pdmodel.font.PDFont;

import java.util.Objects;

/**
 * The PDF backend's {@link GlyphCoverage}: whether a face of a family in a
 * {@link FontLibrary} has a glyph for a code point.
 *
 * <p>The answer is the probe the glyph sanitizer keeps or replaces a code point by
 * ({@link GlyphFallbackLogger#encodable(PDFont, int)}), through the same memo, so a family
 * a {@link FontFallbackResolver} picks for a code point is one that draws it rather than a
 * {@code '?'}. An embedded face answers from its {@code cmap}; a standard-14 face from its
 * encoding, which is why Helvetica covers {@code é} and not {@code ж}.</p>
 *
 * <p>A code point the backend draws in no face &mdash; a line break, a bidi or joining
 * control &mdash; is covered by every family the library knows: the sanitizer drops it
 * whatever the face, so no family draws it better than the run it sits in, and the
 * resolver leaves it there.</p>
 *
 * <p>A family the library has no PDF font for is covered by nothing. A face is loaded on
 * the first question about it, as a style selecting it would load it. Meant for the one
 * layout or render pass that owns its library; it holds no state of its own beyond what
 * the library and the probe keep.</p>
 */
final class PdfGlyphCoverage implements GlyphCoverage {

    private final FontLibrary fonts;

    /**
     * Creates a coverage over the PDF fonts of {@code fonts}.
     *
     * @param fonts the library the families are looked up in
     */
    PdfGlyphCoverage(FontLibrary fonts) {
        this.fonts = Objects.requireNonNull(fonts, "fonts");
    }

    @Override
    public boolean covers(FontName family, FontFace face, int codePoint) {
        PDFont font = face(family, face);
        if (font == null) {
            return false;
        }
        if (neverDrawn(codePoint)) {
            return true;
        }
        return GlyphFallbackLogger.encodable(font, codePoint);
    }

    /**
     * Returns the loaded {@code face} of {@code family}.
     *
     * @param family the family; {@code null} for none
     * @param face the face
     * @return the face's font, or {@code null} when the library has no PDF font for the family
     */
    PDFont face(FontName family, FontFace face) {
        Objects.requireNonNull(face, "face");
        if (family == null) {
            return null;
        }
        return fonts.getFont(family, PdfFont.class)
                .map(font -> font.fontType(decorationOf(face)))
                .orElse(null);
    }

    private static TextDecoration decorationOf(FontFace face) {
        return switch (face) {
            case REGULAR -> TextDecoration.DEFAULT;
            case BOLD -> TextDecoration.BOLD;
            case ITALIC -> TextDecoration.ITALIC;
            case BOLD_ITALIC -> TextDecoration.BOLD_ITALIC;
        };
    }

    /** The code points the sanitizer removes before it asks any font. */
    private static boolean neverDrawn(int codePoint) {
        return codePoint == '\n' || codePoint == '\r' || TextControlSanitizer.isFormattingControl(codePoint);
    }
}
