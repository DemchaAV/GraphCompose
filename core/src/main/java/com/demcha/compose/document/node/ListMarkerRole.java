package com.demcha.compose.document.node;

import java.util.Objects;

/**
 * What a list marker means, beside what it draws.
 *
 * <p>A {@link ListMarker} is drawn from its {@code value} or its {@code runs},
 * and that is all a backend that lays the page out itself needs. A backend that
 * writes a list its own application owns — a Word list that renumbers when an
 * item is added — needs to know what the marker <em>is</em>: the seventh item of
 * a decimal list, or a ticked task box. The role says so, and the marker's own
 * value stays the text it draws, so the two cannot be read apart from each
 * other.</p>
 *
 * <p>A marker without a role — every marker built before roles existed, and
 * every bullet, dash or custom marker — is a plain marker, drawn as it is.</p>
 *
 * @author Artem Demchyshyn
 * @since 2.6.0
 */
public sealed interface ListMarkerRole permits ListMarkerRole.Number, ListMarkerRole.Checkbox {

    /**
     * An automatically numbered marker: {@code prefix}, the ordinal written in
     * {@code format}, then {@code suffix} — {@code "7."} is {@code ("", 7, ".")}
     * in {@link ListNumberFormat#DECIMAL}, {@code "(c)"} is {@code ("(", 3, ")")}
     * in {@link ListNumberFormat#LOWER_ALPHA}.
     *
     * @param format  the numeral style; never {@code null}
     * @param ordinal the item's number, zero or more
     * @param prefix  text before the numeral; {@code null} reads as none
     * @param suffix  text after the numeral; {@code null} reads as none
     * @since 2.6.0
     */
    record Number(ListNumberFormat format, int ordinal, String prefix, String suffix)
            implements ListMarkerRole {
        /**
         * Validates the numeral and normalizes absent affixes to empty text.
         *
         * @throws NullPointerException     when {@code format} is null
         * @throws IllegalArgumentException when {@code ordinal} is negative
         */
        public Number {
            Objects.requireNonNull(format, "format");
            if (ordinal < 0) {
                throw new IllegalArgumentException("ordinal must be non-negative: " + ordinal);
            }
            prefix = prefix == null ? "" : prefix;
            suffix = suffix == null ? "" : suffix;
        }
    }

    /**
     * A task-list box, ticked or not. It is a drawing, never an interactive
     * form field.
     *
     * @param checked whether the box is ticked
     * @since 2.6.0
     */
    record Checkbox(boolean checked) implements ListMarkerRole {
    }
}
