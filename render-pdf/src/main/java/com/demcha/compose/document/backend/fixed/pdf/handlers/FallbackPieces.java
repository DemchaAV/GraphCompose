package com.demcha.compose.document.backend.fixed.pdf.handlers;

import com.demcha.compose.engine.components.content.text.TextStyle;
import com.demcha.compose.engine.render.pdf.PdfFont;
import com.demcha.compose.engine.text.bidi.BidiMirroring;
import com.demcha.compose.engine.text.bidi.BidiParagraphResolver;
import com.demcha.compose.engine.text.bidi.BidiText;
import com.demcha.compose.font.FontFallbackResolver.Segment;
import com.demcha.compose.font.FontLibrary;
import org.apache.pdfbox.pdmodel.font.PDFont;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Text cut into the pieces a font fallback chain draws, in the order they are drawn.
 *
 * <p>Each piece is the part of one fallback run ({@link Segment}) that one bidi level
 * holds, sanitized by its own family's font and put in drawing order: a right-to-left
 * piece is mirrored and reversed by grapheme cluster, in the order the single-font path
 * for the same kind of text does it, and the pieces of a right-to-left level are drawn
 * last to first. Sanitizing before reversing keeps a ligature the glyph seam degrades
 * into its letters in reading order, as the single-font paths do. The runs are cut on the logical text, which is what layout
 * measured, so the widths of the pieces add up to the width layout gave the text.</p>
 */
final class FallbackPieces {

    private FallbackPieces() {
    }

    /**
     * One piece of text drawn in one family.
     *
     * @param text  what the page draws, sanitized and in drawing order
     * @param font  the family's font
     * @param style the text's style with the family in place of its own
     */
    record Piece(String text, PdfFont font, TextStyle style) {

        /**
         * The face this piece is drawn with.
         *
         * @return the style's face of the family's font
         */
        PDFont face() {
            return font.fontType(style.decoration());
        }

        /**
         * The piece's advance: its glyphs' widths and the style's tracking.
         *
         * @return the width in points
         */
        double width() {
            return font.getTextWidth(style, text);
        }
    }

    /**
     * Cuts a run whose characters all go one way.
     *
     * @param fonts       the document's fonts
     * @param style       the run's style
     * @param logical     the run's text in reading order, as layout measured it
     * @param runs        the fallback runs of {@code logical}
     * @param rightToLeft whether the run is drawn right to left; its paired punctuation is
     *                    then mirrored, as the single-font path mirrors it
     * @return the pieces in drawing order
     */
    static List<Piece> ofDirectionalRun(FontLibrary fonts,
                                        TextStyle style,
                                        String logical,
                                        List<Segment> runs,
                                        boolean rightToLeft) {
        List<Piece> pieces = new ArrayList<>(runs.size());
        for (Segment run : runs) {
            String text = logical.substring(run.start(), run.end());
            pieces.add(piece(fonts, style, run, rightToLeft ? BidiMirroring.mirror(text) : text, rightToLeft, false));
        }
        if (rightToLeft) {
            Collections.reverse(pieces);
        }
        return List.copyOf(pieces);
    }

    /**
     * Cuts text that may hold both directions, placing its bidi levels by the rule
     * {@link com.demcha.compose.engine.text.bidi.BidiVisualOrder#visualize(String, boolean)}
     * places them by.
     *
     * <p>The levels are resolved on the logical text, before any piece is sanitized, so a
     * bidi control the text holds still orders it. The single-font chip path resolves them
     * on text sanitizing has already dropped such controls from, so a chip that holds
     * explicit bidi controls can be ordered differently with and without fallback text.</p>
     *
     * @param fonts           the document's fonts
     * @param style           the text's style
     * @param logical         the text in reading order, as layout measured it
     * @param runs            the fallback runs of {@code logical}
     * @param rightToLeftBase the text's own base direction
     * @return the pieces in drawing order
     */
    static List<Piece> ofMixedText(FontLibrary fonts,
                                   TextStyle style,
                                   String logical,
                                   List<Segment> runs,
                                   boolean rightToLeftBase) {
        int[] levels = BidiParagraphResolver.levelsFor(logical, rightToLeftBase
                ? BidiParagraphResolver.BaseDirection.RIGHT_TO_LEFT
                : BidiParagraphResolver.BaseDirection.LEFT_TO_RIGHT);
        if (levels.length == 0) {
            return ofDirectionalRun(fonts, style, logical, runs, false);
        }
        List<int[]> levelRuns = new ArrayList<>();
        int from = 0;
        while (from < logical.length()) {
            int to = from + 1;
            while (to < logical.length() && levels[to] == levels[from]) {
                to++;
            }
            levelRuns.add(new int[]{from, to, levels[from]});
            from = to;
        }
        int[] runLevels = new int[levelRuns.size()];
        for (int index = 0; index < runLevels.length; index++) {
            runLevels[index] = levelRuns.get(index)[2];
        }
        int[] order = BidiParagraphResolver.visualOrder(runLevels);
        List<Piece> pieces = new ArrayList<>();
        for (int position = 0; position < levelRuns.size(); position++) {
            int[] levelRun = levelRuns.get(order.length == 0 ? position : order[position]);
            boolean rightToLeft = BidiParagraphResolver.isRightToLeftLevel(levelRun[2]);
            List<Piece> inLevel = new ArrayList<>();
            for (Segment run : runs) {
                int start = Math.max(run.start(), levelRun[0]);
                int end = Math.min(run.end(), levelRun[1]);
                if (start < end) {
                    inLevel.add(piece(fonts, style, run, logical.substring(start, end), rightToLeft, true));
                }
            }
            if (rightToLeft) {
                Collections.reverse(inLevel);
            }
            pieces.addAll(inLevel);
        }
        return List.copyOf(pieces);
    }

    /**
     * Sums the pieces' advances.
     *
     * @param pieces the pieces
     * @return their width in points
     */
    static double width(List<Piece> pieces) {
        double width = 0.0;
        for (Piece piece : pieces) {
            width += piece.width();
        }
        return width;
    }

    private static Piece piece(FontLibrary fonts,
                               TextStyle style,
                               Segment run,
                               String text,
                               boolean rightToLeft,
                               boolean mirrorAfterReversing) {
        PdfFont font = fonts.getFont(run.family(), PdfFont.class).orElseThrow();
        TextStyle runStyle = new TextStyle(run.family(), style.size(), style.decoration(),
                style.color(), style.letterSpacing());
        String sanitized = font.sanitizeForRender(runStyle, text);
        String drawn = sanitized;
        if (rightToLeft) {
            drawn = BidiText.reverseForDisplay(sanitized);
            if (mirrorAfterReversing) {
                drawn = BidiMirroring.mirror(drawn);
            }
        }
        return new Piece(drawn, font, runStyle);
    }
}
