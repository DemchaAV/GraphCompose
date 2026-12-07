package com.demcha.compose.font;

import com.demcha.compose.document.api.Beta;

/**
 * One of the four faces a {@link FontFamilyDefinition} describes.
 *
 * <p>Glyph coverage is a property of a face, not of a family: a family's italic face
 * may lack a script its regular face carries. A {@link GlyphCoverage} is therefore
 * asked about a family <em>and</em> a face, and a {@link FontFallbackResolver} walks a
 * fallback chain in the face the text asked for, never in another one.</p>
 *
 * <p><b>Experimental</b> — introduced with the fallback chain and may change in a
 * minor release while that contract settles; see {@code docs/api-stability.md}.</p>
 *
 * @since 2.6.0
 */
@Beta
public enum FontFace {
    /** Upright, regular weight. */
    REGULAR,
    /** Upright, bold weight. */
    BOLD,
    /** Italic, regular weight. */
    ITALIC,
    /** Italic, bold weight. */
    BOLD_ITALIC
}
