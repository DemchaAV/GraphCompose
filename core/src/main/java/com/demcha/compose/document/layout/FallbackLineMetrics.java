package com.demcha.compose.document.layout;

import com.demcha.compose.engine.components.content.text.TextStyle;
import com.demcha.compose.engine.measurement.TextMeasurementSystem;
import com.demcha.compose.engine.measurement.TextMeasurementSystem.LineMetrics;

/**
 * A text measurement that can say how tall the faces a piece of text falls back to are.
 *
 * <p>{@link TextMeasurementSystem#lineMetrics(TextStyle)} answers for a style, so for the
 * style's own family. When a family has a fallback chain, part of a line can be drawn in
 * another family, whose face may reach higher or lower; the line grows to its tallest
 * face. A backend that measures through fallback chains implements this beside
 * {@link TextMeasurementSystem}, and paragraph layout asks it for each line's text. A
 * measurement that does not implement it leaves every line at its style's metrics.</p>
 *
 * @since 2.6.0
 */
public interface FallbackLineMetrics {

    /**
     * Returns the metrics of the fallback faces {@code text} is drawn in.
     *
     * @param style the style the text is set in
     * @param text the text, as it is measured and drawn
     * @return the largest ascent, descent and leading among the faces of the families
     *         other than the style's own that draw part of {@code text}, at the style's
     *         size and decoration; {@code null} when the style's own family draws all of it
     */
    LineMetrics fallbackLineMetrics(TextStyle style, String text);

    /**
     * Returns {@code base} grown to the fallback faces {@code text} is drawn in.
     *
     * @param base the line's metrics before its text is looked at
     * @param measurement the layout's measurement
     * @param style the style the text is set in
     * @param text the text, as it is measured and drawn
     * @return {@code base} itself when {@code measurement} does not measure fallbacks or
     *         no fallback face is taller; otherwise the larger of each metric
     */
    static LineMetrics grow(LineMetrics base, TextMeasurementSystem measurement, TextStyle style, String text) {
        if (!(measurement instanceof FallbackLineMetrics fallbacks) || text == null || text.isEmpty()) {
            return base;
        }
        LineMetrics fallback = fallbacks.fallbackLineMetrics(style, text);
        if (fallback == null
                || (fallback.ascent() <= base.ascent()
                && fallback.descent() <= base.descent()
                && fallback.leading() <= base.leading())) {
            return base;
        }
        return new LineMetrics(
                Math.max(base.ascent(), fallback.ascent()),
                Math.max(base.descent(), fallback.descent()),
                Math.max(base.leading(), fallback.leading()));
    }
}
