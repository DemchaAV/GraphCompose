package com.demcha.compose.font;

import com.demcha.compose.document.api.Beta;

/**
 * Answers whether one face of a font family can draw a code point.
 *
 * <p>The seam a {@link FontFallbackResolver} asks before it picks a family for a
 * character. A render backend implements it, because only a backend has the font
 * programs: the font catalog names families and never loads them, so this module stays
 * free of any font-parsing library.</p>
 *
 * <p>An implementation must answer {@code false} for a family it does not know rather
 * than throw: the resolver then moves on to the next family of the chain. It must be
 * safe to call from several threads, and should be cheap on repeated calls — the
 * resolver memoizes its answers, but only up to a cap.</p>
 *
 * <p><b>Extension SPI, experimental</b> — introduced with the fallback chain and may
 * change in a minor release while that contract settles; see
 * {@code docs/api-stability.md}.</p>
 *
 * @since 2.6.0
 */
@Beta
@FunctionalInterface
public interface GlyphCoverage {

    /**
     * Returns whether {@code face} of {@code family} has a glyph for {@code codePoint}.
     *
     * @param family the family, already resolved through {@link FontLibrary#resolveFamily(FontName)}
     * @param face the face the text is set in
     * @param codePoint a Unicode code point
     * @return {@code true} when the face draws the code point; {@code false} when it does
     *         not, or when the family is unknown
     * @since 2.6.0
     */
    boolean covers(FontName family, FontFace face, int codePoint);
}
