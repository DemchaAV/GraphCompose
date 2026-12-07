package com.demcha.compose.document.node;

import java.util.Locale;

/**
 * The numeral style of an automatically numbered list level.
 *
 * <p>The five styles are the ones a Word list level calls {@code decimal},
 * {@code lowerLetter}, {@code upperLetter}, {@code lowerRoman} and
 * {@code upperRoman}, and {@link #format(int)} writes them the way Word does,
 * so a numbered list drawn by the fixed layout and the same list numbered by
 * Word show the same numbers. That matters past item 26: Word's letters repeat
 * ({@code y, z, aa, bb}) rather than count on like spreadsheet columns
 * ({@code y, z, aa, ab}).</p>
 *
 * @author Artem Demchyshyn
 * @since 2.6.0
 */
public enum ListNumberFormat {
    /** Arabic numerals: 1, 2, 3. */
    DECIMAL,
    /** Lowercase letters, repeated past z: a, b, … z, aa, bb. */
    LOWER_ALPHA,
    /** Uppercase letters, repeated past Z: A, B, … Z, AA, BB. */
    UPPER_ALPHA,
    /** Lowercase Roman numerals: i, ii, iii. */
    LOWER_ROMAN,
    /** Uppercase Roman numerals: I, II, III. */
    UPPER_ROMAN;

    private static final int[] ROMAN_VALUES = {1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1};
    private static final String[] ROMAN_SYMBOLS =
            {"M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I"};

    /**
     * Writes an ordinal in this style.
     *
     * <p>Letters repeat once the alphabet runs out: 27 is {@code aa}, 28 is
     * {@code bb}, 53 is {@code aaa}. Roman numerals cover 1 to 3999. An ordinal a
     * style cannot write — 0 in any style but {@link #DECIMAL}, or a Roman one
     * above 3999 — is written as a decimal number instead, so formatting never
     * fails on a value a list may legitimately start from.</p>
     *
     * @param ordinal the item's number, zero or more
     * @return the numeral, without any prefix or suffix
     * @throws IllegalArgumentException when {@code ordinal} is negative
     */
    public String format(int ordinal) {
        if (ordinal < 0) {
            throw new IllegalArgumentException("ordinal must be non-negative: " + ordinal);
        }
        return switch (this) {
            case DECIMAL -> Integer.toString(ordinal);
            case LOWER_ALPHA -> ordinal >= 1 ? letters(ordinal, 'a') : Integer.toString(ordinal);
            case UPPER_ALPHA -> ordinal >= 1 ? letters(ordinal, 'A') : Integer.toString(ordinal);
            case LOWER_ROMAN -> inRomanRange(ordinal)
                    ? roman(ordinal).toLowerCase(Locale.ROOT) : Integer.toString(ordinal);
            case UPPER_ROMAN -> inRomanRange(ordinal) ? roman(ordinal) : Integer.toString(ordinal);
        };
    }

    private static boolean inRomanRange(int n) {
        return n >= 1 && n <= 3999;
    }

    private static String roman(int n) {
        StringBuilder sb = new StringBuilder();
        int rest = n;
        for (int i = 0; i < ROMAN_VALUES.length; i++) {
            while (rest >= ROMAN_VALUES[i]) {
                sb.append(ROMAN_SYMBOLS[i]);
                rest -= ROMAN_VALUES[i];
            }
        }
        return sb.toString();
    }

    /** Word's repeating letters: the letter of {@code (n - 1) % 26}, written {@code (n - 1) / 26 + 1} times. */
    private static String letters(int n, char first) {
        char letter = (char) (first + (n - 1) % 26);
        return String.valueOf(letter).repeat((n - 1) / 26 + 1);
    }
}
