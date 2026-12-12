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

import java.util.ArrayList;
import java.util.Collections;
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
 * uncached here. Text in a family with a chain whose own face draws every character of
 * it ({@link OwnFaceCoverage}) is measured in one piece by the wrapped measurement, so it
 * measures exactly as it would without the chain; other text is cut. Either result is
 * cached per style and text, like the wrapped measurement's own widths. One instance
 * serves one layout session and is not safe to share between threads.</p>
 */
final class PdfFallbackTextMeasurement implements TextMeasurementSystem, FallbackLineMetrics {

    private static final int SESSION_TEXT_CACHE_LIMIT = 10_000;

    /** Marks a style whose family has no chain: its text goes to the wrapped measurement. */
    private static final Map<String, Measured> NO_CHAIN = Collections.unmodifiableMap(new HashMap<>());

    private final TextMeasurementSystem delegate;
    private final FontFallbackResolver resolver;
    private final OwnFaceCoverage ownFace;
    private final Map<TextStyle, Map<String, Measured>> measuredByStyle = new HashMap<>();

    /**
     * Wraps {@code delegate}, cutting text by {@code resolver}.
     *
     * @param delegate the measurement each run is measured with, in its own family
     * @param resolver the document's fallback chains over the backend's glyph coverage
     * @param ownFace  the same coverage, asked whether a text's own face draws all of it
     */
    PdfFallbackTextMeasurement(TextMeasurementSystem delegate, FontFallbackResolver resolver,
                               OwnFaceCoverage ownFace) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.ownFace = Objects.requireNonNull(ownFace, "ownFace");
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
        Map<String, Measured> byText = text == null || text.isEmpty() ? NO_CHAIN : measuredFor(safeStyle);
        if (byText == NO_CHAIN) {
            return delegate.textWidth(safeStyle, text);
        }
        return measured(byText, safeStyle, text).width();
    }

    @Override
    public LineMetrics lineMetrics(TextStyle style) {
        return delegate.lineMetrics(style);
    }

    @Override
    public LineMetrics fallbackLineMetrics(TextStyle style, String text) {
        TextStyle safeStyle = style == null ? TextStyle.DEFAULT_STYLE : style;
        Map<String, Measured> byText = text == null || text.isEmpty() ? NO_CHAIN : measuredFor(safeStyle);
        if (byText == NO_CHAIN) {
            return null;
        }
        return measured(byText, safeStyle, text).fallbackMetrics();
    }

    @Override
    public void clearCaches() {
        measuredByStyle.clear();
        delegate.clearCaches();
    }

    /** The style's cache, or {@link #NO_CHAIN} when its family has no chain. */
    private Map<String, Measured> measuredFor(TextStyle style) {
        Map<String, Measured> byText = measuredByStyle.get(style);
        if (byText == null) {
            byText = resolver.hasFallbacks(style.fontName()) ? new HashMap<>() : NO_CHAIN;
            measuredByStyle.put(style, byText);
        }
        return byText;
    }

    private Measured measured(Map<String, Measured> byText, TextStyle style, String text) {
        Measured cached = byText.get(text);
        if (cached != null) {
            return cached;
        }
        FontFace face = faceOf(style);
        Measured measured = ownFace.drawsAll(style.fontName(), face, text)
                ? new Measured(delegate.textWidth(style, text), null)
                : measure(style, text, cut(resolver, style.fontName(), face, text));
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
     * Cuts {@code text} into the runs it is measured and drawn in: each stretch of
     * whitespace and each stretch between them is cut by the resolver on its own, and
     * neighbouring runs in one family are merged.
     *
     * <p>Layout measures a line of several spans word by word and space by space, then
     * draws the words of one style as one span; a chip is measured the same way. Cutting
     * each stretch on its own makes the cut of the joined text the cut of its words, so the
     * joined text is drawn exactly as wide as its words were measured. The price is the
     * resolver's rule that a space stays in the run before it: a space between two words
     * a fallback family draws is drawn in the text's own family when that family has it,
     * as it is when it is measured alone.</p>
     *
     * @param resolver the document's fallback chains
     * @param family the text's family
     * @param face the face the text is set in
     * @param text the text
     * @return the runs in text order
     */
    static List<Segment> cut(FontFallbackResolver resolver, FontName family, FontFace face, String text) {
        List<Segment> segments = new ArrayList<>();
        int start = 0;
        while (start < text.length()) {
            boolean whitespace = Character.isWhitespace(text.charAt(start));
            int end = start + 1;
            while (end < text.length() && Character.isWhitespace(text.charAt(end)) == whitespace) {
                end++;
            }
            for (Segment segment : resolver.split(family, face, text.substring(start, end))) {
                int segmentStart = start + segment.start();
                int segmentEnd = start + segment.end();
                int last = segments.size() - 1;
                if (last >= 0 && segments.get(last).family().equals(segment.family())) {
                    segments.set(last, new Segment(segments.get(last).start(), segmentEnd, segment.family()));
                } else {
                    segments.add(new Segment(segmentStart, segmentEnd, segment.family()));
                }
            }
            start = end;
        }
        return segments;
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
