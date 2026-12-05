package com.demcha.compose.document.node;

import com.demcha.compose.document.style.DocumentColor;

import java.util.List;

/**
 * Marker rendered before each item in a canonical list node.
 *
 * <p>The marker keeps the public list API small while still allowing custom
 * list prefixes for CVs, reports, and template-specific layouts.</p>
 *
 * <p>A marker is either a piece of text — {@code value}, which is all a marker
 * could be before it could be drawn — or a sequence of {@code runs}: the same
 * {@link InlineRun} sequence a paragraph and a list item are made of. Runs are
 * what let a marker be a coloured disc, an icon or a glyph in a face and colour
 * of its own, independent of the item beside it. When {@code runs} is non-empty
 * it is the marker, and {@code value} is its plain-text reading.</p>
 *
 * <p>A marker may also say what it means: its {@code role}. A numbered marker
 * ({@link #number(ListNumberFormat, int, String, String)}) and a task box
 * ({@link #checkbox(boolean, double, DocumentColor, DocumentColor)}) carry one,
 * so a backend that writes a list its application numbers can rebuild that list
 * rather than copy its text. The role never changes what is drawn: a numbered
 * marker is text — its {@code value} is its number, which is what the fixed
 * layout draws — and a task box reads as the ballot box of its state, and the
 * constructor refuses a role that disagrees with what the marker draws.</p>
 *
 * @param value visible marker prefix, or an empty string for markerless lists;
 *              the plain-text reading when {@code runs} is set
 * @param runs  inline runs the marker draws, empty when the marker is text
 * @param role  what the marker means — a number or a task box — or {@code null}
 *              for a plain marker drawn as it is
 * @author Artem Demchyshyn
 */
public record ListMarker(String value, List<InlineRun> runs, ListMarkerRole role) {
    /**
     * Normalizes the text form, copy-protects the runs and checks that the role
     * agrees with what the marker draws.
     *
     * @param value visible marker value, or {@code null} for no marker
     * @param runs  inline runs, or {@code null} for a text marker
     * @param role  marker role, or {@code null} for a plain marker
     * @throws IllegalArgumentException when a {@link ListMarkerRole.Number} role's
     *                                  marker has runs, or its value is not the
     *                                  numeral; or when a
     *                                  {@link ListMarkerRole.Checkbox} role's marker
     *                                  has no runs to draw the box, or does not
     *                                  read as {@code "☐"} / {@code "☑"} for
     *                                  its state
     * @since 2.6.0
     */
    public ListMarker {
        value = normalize(value);
        runs = runs == null ? List.of() : List.copyOf(runs);
        if (role instanceof ListMarkerRole.Number number) {
            if (!runs.isEmpty()) {
                throw new IllegalArgumentException("a numbered marker is text: it draws its value, not runs");
            }
            String expected = normalize(numeral(number));
            if (!expected.equals(value)) {
                throw new IllegalArgumentException("a numbered marker draws its own number: value '"
                        + value + "' is not '" + expected + "'");
            }
        } else if (role instanceof ListMarkerRole.Checkbox checkbox) {
            if (runs.isEmpty()) {
                throw new IllegalArgumentException("a checkbox marker needs the runs that draw its box");
            }
            String expected = normalize(ballotBox(checkbox.checked()));
            if (!expected.equals(value)) {
                throw new IllegalArgumentException("a checkbox marker reads as its state: value '"
                        + value + "' is not '" + expected + "'");
            }
        }
    }

    /**
     * Creates a plain marker — text, or drawn from runs — with no role, which is
     * every marker a list could have before markers carried one.
     *
     * <p>Kept as its own constructor rather than folded into the canonical one,
     * so code written against the two-argument shape still compiles and still
     * links.</p>
     *
     * @param value visible marker value, or {@code null} for no marker
     * @param runs  inline runs, or {@code null} for a text marker
     * @since 2.4.0
     */
    public ListMarker(String value, List<InlineRun> runs) {
        this(value, runs, null);
    }

    /**
     * Creates a marker that is a piece of text, which is all a marker could be
     * before it could be drawn.
     *
     * <p>Kept as its own constructor rather than folded into the canonical one,
     * so code written against the one-argument shape still compiles and still
     * links.</p>
     *
     * @param value visible marker value, or {@code null} for no marker
     */
    public ListMarker(String value) {
        this(value, List.of(), null);
    }

    /**
     * Creates an automatically numbered marker: {@code prefix}, the ordinal
     * written in {@code format}, then {@code suffix}.
     *
     * <p>The marker draws that text — {@code number(LOWER_ROMAN, 4, "(", ")")}
     * draws {@code "(iv)"} — and carries the number as its
     * {@link ListMarkerRole.Number role}. A list built with
     * {@code ListBuilder.numbered()} gets these markers with the ordinals worked
     * out for it; this factory is for building an item's marker by hand.</p>
     *
     * @param format  the numeral style
     * @param ordinal the item's number, zero or more
     * @param prefix  text before the numeral; {@code null} reads as none
     * @param suffix  text after the numeral; {@code null} reads as none
     * @return numbered marker
     * @throws NullPointerException     when {@code format} is null
     * @throws IllegalArgumentException when {@code ordinal} is negative
     * @since 2.6.0
     */
    public static ListMarker number(ListNumberFormat format, int ordinal, String prefix, String suffix) {
        ListMarkerRole.Number role = new ListMarkerRole.Number(format, ordinal, prefix, suffix);
        return new ListMarker(numeral(role), List.of(), role);
    }

    /**
     * Creates a decimal numbered marker followed by a full stop: {@code decimal(7)}
     * draws {@code "7."}.
     *
     * @param ordinal the item's number, zero or more
     * @return numbered marker
     * @throws IllegalArgumentException when {@code ordinal} is negative
     * @since 2.6.0
     */
    public static ListMarker decimal(int ordinal) {
        return number(ListNumberFormat.DECIMAL, ordinal, "", ".");
    }

    /**
     * Creates a task-list marker: a drawn box, ticked or not.
     *
     * <p>The box is {@link InlineShapeRun#checkbox(double, boolean, DocumentColor, DocumentColor)},
     * the same drawing a paragraph's inline checkbox is, so a task list and a
     * checkbox in running text look alike. Its plain-text reading is
     * {@code "☐"} or {@code "☑"}, which is what a surface that cannot draw shows.
     * Like every drawn marker it lays out on the measured marker column, so the
     * list needs {@code ListBuilder.hangingIndent(true)}.</p>
     *
     * @param checked    whether the box is ticked
     * @param size       box width and height in points
     * @param boxColor   frame colour; {@code null} draws black
     * @param checkColor tick colour; {@code null} draws it in the frame's colour
     * @return checkbox marker
     * @throws IllegalArgumentException when {@code size} is not a finite positive number
     * @since 2.6.0
     */
    public static ListMarker checkbox(boolean checked, double size,
                                      DocumentColor boxColor, DocumentColor checkColor) {
        if (!(size > 0) || Double.isInfinite(size)) {
            throw new IllegalArgumentException("checkbox size must be finite and positive: " + size);
        }
        DocumentColor frame = boxColor == null ? DocumentColor.BLACK : boxColor;
        DocumentColor tick = checkColor == null ? frame : checkColor;
        return new ListMarker(ballotBox(checked),
                List.of(InlineShapeRun.checkbox(size, checked, frame, tick)),
                new ListMarkerRole.Checkbox(checked));
    }

    /**
     * Returns whether this marker is an automatically numbered one.
     *
     * @return {@code true} when the role is a {@link ListMarkerRole.Number}
     * @since 2.6.0
     */
    public boolean isNumbered() {
        return role instanceof ListMarkerRole.Number;
    }

    /**
     * Returns whether this marker is a task-list box.
     *
     * @return {@code true} when the role is a {@link ListMarkerRole.Checkbox}
     * @since 2.6.0
     */
    public boolean isCheckbox() {
        return role instanceof ListMarkerRole.Checkbox;
    }

    /**
     * Creates a marker drawn from a sequence of inline runs.
     *
     * <p>Its plain-text reading is whatever text the runs carry, which for a
     * marker that draws only a disc or an icon is nothing — the reading is what
     * a surface that cannot draw falls back to, not the marker itself.</p>
     *
     * @param runs the runs the marker draws
     * @return drawn marker
     * @since 2.4.0
     */
    public static ListMarker ofRuns(List<InlineRun> runs) {
        return new ListMarker(InlineRun.plainText(runs), runs);
    }

    /**
     * Returns whether this marker is drawn from runs rather than being text.
     *
     * @return {@code true} when the marker carries inline runs
     * @since 2.4.0
     */
    public boolean isRich() {
        return !runs.isEmpty();
    }

    /**
     * Returns the standard bullet marker.
     *
     * @return bullet marker
     */
    public static ListMarker bullet() {
        return new ListMarker("\u2022");
    }

    /**
     * Returns a dash marker.
     *
     * @return dash marker
     */
    public static ListMarker dash() {
        return new ListMarker("-");
    }

    /**
     * Returns a markerless list marker.
     *
     * @return markerless marker
     */
    public static ListMarker none() {
        return new ListMarker("");
    }

    /**
     * Returns a caller-defined marker.
     *
     * @param marker marker text rendered before each item
     * @return custom marker
     */
    public static ListMarker custom(String marker) {
        return new ListMarker(marker);
    }

    /**
     * Returns the built-in marker for a nested-list depth, used when neither
     * the item itself nor {@code ListBuilder.markerFor(depth, ...)} supplied
     * one: {@code •} at depth 0, {@code ◦} at depth 1, {@code ▪} at depth 2,
     * and {@code ·} below that. Fixed-layout rendering and the semantic DOCX
     * export both resolve their fallback through this single cascade so the
     * two outputs of one session always agree.
     *
     * @param depth zero-based nesting depth
     * @return default marker for the depth
     * @since 1.8.0
     */
    public static ListMarker defaultForDepth(int depth) {
        return switch (depth) {
            case 0 -> bullet();                       // •
            case 1 -> new ListMarker("◦");  // ◦
            case 2 -> new ListMarker("▪");  // ▪
            default -> new ListMarker("·"); // ·
        };
    }

    /**
     * Normalizes an author-supplied flat list item before a marker prefix is
     * applied: trims the text and strips one leading author-typed marker
     * ({@code •}, {@code "- "}, {@code "+ "}, or {@code "* "} — but not a
     * {@code **bold} run) so the typed marker does not double up with the
     * rendered one. When {@code normalizeMarkers} is {@code false} the value
     * is returned unchanged apart from null-safety. A blank result means the
     * item carries no renderable content and should be skipped, matching
     * fixed-layout rendering.
     *
     * @param value            raw author-supplied item text; {@code null} is
     *                         treated as empty
     * @param normalizeMarkers whether author-typed markers are stripped
     * @return normalized item text, possibly blank
     * @since 1.8.0
     */
    public static String normalizeItemText(String value, boolean normalizeMarkers) {
        String safe = value == null ? "" : value;
        if (!normalizeMarkers) {
            // Preserve raw whitespace and any author-supplied marker
            // characters. Used by the nested-list flatten path so the
            // depth-based indent prefix survives layout.
            return safe;
        }
        String normalized = safe.trim();
        if (normalized.isEmpty()) {
            return normalized;
        }
        if (normalized.startsWith("•")) {
            return normalized.substring(1).trim();
        }
        if (normalized.startsWith("- ")) {
            return normalized.substring(2).trim();
        }
        if (normalized.startsWith("+ ")) {
            return normalized.substring(2).trim();
        }
        if (normalized.startsWith("* ") && !normalized.startsWith("**")) {
            return normalized.substring(2).trim();
        }
        return normalized;
    }

    /**
     * Returns {@code true} when this marker draws anything — non-whitespace
     * text, or any run at all.
     *
     * <p>A drawn marker is visible whatever its reading says, which is the whole
     * difference between a marker of a teal disc and a markerless item: both
     * read as nothing, and only one of them puts ink on the page.</p>
     *
     * @return whether the marker is visible
     */
    public boolean isVisible() {
        return isRich() || value.chars().anyMatch(ch -> !Character.isWhitespace(ch));
    }

    /**
     * Returns the ready-to-render paragraph prefix.
     *
     * @return marker prefix including a trailing space when visible
     */
    public String prefix() {
        return value;
    }

    private static String ballotBox(boolean checked) {
        return checked ? "\u2611" : "\u2610";
    }

    private static String numeral(ListMarkerRole.Number number) {
        return number.prefix() + number.format().format(number.ordinal()) + number.suffix();
    }

    private static String normalize(String raw) {
        String safe = raw == null ? "" : raw.strip();
        if (safe.isEmpty()) {
            return "";
        }
        char last = safe.charAt(safe.length() - 1);
        return Character.isWhitespace(last) ? safe : safe + " ";
    }
}
