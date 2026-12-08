package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.document.layout.FallbackLineMetrics;
import com.demcha.compose.engine.components.content.text.TextStyle;
import com.demcha.compose.engine.components.geometry.ContentSize;
import com.demcha.compose.engine.measurement.TextMeasurementSystem;
import com.demcha.compose.font.FontFace;
import com.demcha.compose.font.FontFallbackResolver;
import com.demcha.compose.font.FontFallbackResolver.Segment;
import com.demcha.compose.font.FontLibrary;
import com.demcha.compose.font.FontName;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Measures text through the document's font fallback chains.
 *
 * <p>Text set in a family that has a chain is cut by the {@link FontFallbackResolver} into
 * runs that are each drawn in one family, and its width is the sum of each run's width
 * measured in its own family, so an Arabic word in a Helvetica paragraph whose chain
 * names Amiri is as wide as Amiri draws it rather than as wide as a row of {@code '?'}.
 * The text arrives as layout measures it, Arabic already shaped, so the runs are cut on
 * the code points that are drawn. The runs' faces are also what
 * {@link #fallbackLineMetrics(TextStyle, String)} answers with, so a line grows to the
 * tallest face it is drawn in.</p>
 *
 * <p>Text in a family with no chain goes straight to the wrapped measurement, uncut and
 * uncached here; text in a family with a chain that resolves to that family alone is
 * measured as one piece in the original style, so it measures exactly as it would
 * without the chain. Results for a family with a chain are cached per style and text,
 * like the wrapped measurement's own widths. One instance serves one layout session and
 * is not safe to share between threads.</p>
 */
final class PdfFallbackTextMeasurement implements TextMeasurementSystem, FallbackLineMetrics {

    private static final int SESSION_TEXT_CACHE_LIMIT = 10_000;

    private final TextMeasurementSystem delegate;
    private final FontFallbackResolver resolver;
    private final Map<TextStyle, Map<String, Measured>> measuredByStyle = new HashMap<>();

    /**
     * Wraps {@code delegate}, cutting text by {@code resolver}.
     *
     * @param delegate the measurement each run is measured with, in its own family
     * @param resolver the document's fallback chains over the backend's glyph coverage
     */
    PdfFallbackTextMeasurement(TextMeasurementSystem delegate, FontFallbackResolver resolver) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.resolver = Objects.requireNonNull(resolver, "resolver");
    }

    @Override
    public ContentSize measure(TextStyle style, String text) {
        TextStyle safeStyle = style == null ? TextStyle.DEFAULT_STYLE : style;
        LineMetrics metrics = FallbackLineMetrics.grow(delegate.lineMetrics(safeStyle), this, safeStyle, text);
        return new ContentSize(textWidth(safeStyle, text), metrics.lineHeight());
    }

    @Override
    public double textWidth(TextStyle style, String text) {
        TextStyle safeStyle = style == null ? TextStyle.DEFAULT_STYLE : style;
        if (text == null || text.isEmpty() || !resolver.hasFallbacks(safeStyle.fontName())) {
            return delegate.textWidth(safeStyle, text);
        }
        return measured(safeStyle, text).width();
    }

    @Override
    public LineMetrics lineMetrics(TextStyle style) {
        return delegate.lineMetrics(style);
    }

    @Override
    public LineMetrics fallbackLineMetrics(TextStyle style, String text) {
        TextStyle safeStyle = style == null ? TextStyle.DEFAULT_STYLE : style;
        if (text == null || text.isEmpty() || !resolver.hasFallbacks(safeStyle.fontName())) {
            return null;
        }
        return measured(safeStyle, text).fallbackMetrics();
    }

    @Override
    public void clearCaches() {
        measuredByStyle.clear();
        delegate.clearCaches();
    }

    private Measured measured(TextStyle style, String text) {
        Map<String, Measured> byText = measuredByStyle.computeIfAbsent(style, key -> new HashMap<>());
        Measured cached = byText.get(text);
        if (cached != null) {
            return cached;
        }
        Measured measured = measure(style, text, resolver.split(style.fontName(), faceOf(style), text));
        if (byText.size() >= SESSION_TEXT_CACHE_LIMIT) {
            byText.clear();
        }
        byText.put(text, measured);
        return measured;
    }

    private Measured measure(TextStyle style, String text, List<Segment> segments) {
        FontName own = FontLibrary.resolveFamily(style.fontName());
        if (segments.size() == 1 && segments.get(0).family().equals(own)) {
            return new Measured(delegate.textWidth(style, text), null);
        }
        double width = 0.0;
        LineMetrics fallbackMetrics = null;
        for (Segment segment : segments) {
            String piece = text.substring(segment.start(), segment.end());
            if (segment.family().equals(own)) {
                width += delegate.textWidth(style, piece);
                continue;
            }
            TextStyle fallbackStyle = withFamily(style, segment.family());
            width += delegate.textWidth(fallbackStyle, piece);
            fallbackMetrics = larger(fallbackMetrics, delegate.lineMetrics(fallbackStyle));
        }
        return new Measured(width, fallbackMetrics);
    }

    private static LineMetrics larger(LineMetrics current, LineMetrics next) {
        if (current == null) {
            return next;
        }
        return new LineMetrics(
                Math.max(current.ascent(), next.ascent()),
                Math.max(current.descent(), next.descent()),
                Math.max(current.leading(), next.leading()));
    }

    private static TextStyle withFamily(TextStyle style, FontName family) {
        return new TextStyle(family, style.size(), style.decoration(), style.color(), style.letterSpacing());
    }

    /**
     * The face a style's decoration selects: underlined and struck-through text is set in
     * the regular face, as the PDF font draws it.
     */
    static FontFace faceOf(TextStyle style) {
        if (style.decoration() == null) {
            return FontFace.REGULAR;
        }
        return switch (style.decoration()) {
            case BOLD -> FontFace.BOLD;
            case ITALIC -> FontFace.ITALIC;
            case BOLD_ITALIC -> FontFace.BOLD_ITALIC;
            case DEFAULT, UNDERLINE, STRIKETHROUGH -> FontFace.REGULAR;
        };
    }

    /**
     * A measured piece of text.
     *
     * @param width the sum of its runs' widths
     * @param fallbackMetrics the largest metrics among its fallback runs' faces; {@code null}
     *                        when its own family draws all of it
     */
    private record Measured(double width, LineMetrics fallbackMetrics) {
    }
}
