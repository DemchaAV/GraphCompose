package com.demcha.compose.document.backend.semantic.docx;

import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.font.FontFallbackResolver;
import com.demcha.compose.font.FontLibrary;
import com.demcha.compose.font.FontName;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTRPr;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Writes a run's text in the families that draw it: one Word run for each stretch a family's
 * font fallback chain cuts the text into, the way the page measures and draws it.
 *
 * <p>A run names one family, and Word sets every character of it in that family, or in what it
 * substitutes for a character the family lacks. The page sets a character its family does not
 * draw in the first family of the chain that does ({@link FontFallbackResolver}), so a run of
 * Latin and Arabic written as one Word run is set in Word in a face the page did not measure.
 * Cut here as the page cuts it, each stretch a fallback family draws is a run of its own, its
 * properties the run's with all four of {@code w:rFonts}' slots naming that family's Word name;
 * the stretches the text's own family draws keep the run's properties as they are.</p>
 *
 * <p>The cut is the page's ({@link Cut}), never one worked out here: a second reading of which
 * family draws a character could disagree with the one the layout measured with. Where it cuts
 * nothing — a family with no chain, or text its own family draws all of — the run is written
 * exactly as without a chain.</p>
 *
 * @author Artem Demchyshyn
 */
final class DocxFallbackRuns {

    /**
     * How the fonts the layout measured with cut a text into the families that draw it.
     */
    @FunctionalInterface
    interface Cut {

        /** Cuts nothing: every text is one run in its own family. */
        Cut NONE = (style, text) -> List.of();

        /**
         * The stretches a text is drawn in, in order.
         *
         * @param style the style the text is set in
         * @param text  the text, not empty
         * @return the stretches, covering the text from its first character to its last, each
         *         naming the family that draws it; empty where the style's own family draws all
         *         of it
         */
        List<FontFallbackResolver.Segment> runs(DocumentTextStyle style, String text);
    }

    /**
     * One Word run written, and the text written in it.
     *
     * @param run      the run
     * @param text     its text
     * @param fallback whether a fallback family draws it, its run naming that family
     */
    record Written(XWPFRun run, String text, boolean fallback) {
    }

    private final Cut cut;
    private final Function<FontName, String> wordFamilyOf;

    /**
     * @param cut          how the layout's fonts cut a text
     * @param wordFamilyOf the Word name a family is written under, the one a run of the family's
     *                     own text carries
     */
    DocxFallbackRuns(Cut cut, Function<FontName, String> wordFamilyOf) {
        this.cut = cut;
        this.wordFamilyOf = wordFamilyOf;
    }

    /**
     * Writes a run's text, cut into the families that draw it.
     *
     * <p>The first stretch goes in {@code run}; each one after it in a new run straight after the
     * last, inside the same link where that is in one, carrying {@code run}'s properties as they
     * stood before any stretch was written. A stretch a fallback family draws names that family
     * in all four slots of {@code w:rFonts}, whatever the run named there before: Word reads Latin
     * from {@code w:ascii} and {@code w:hAnsi}, Arabic and Hebrew from {@code w:cs} and CJK from
     * {@code w:eastAsia}. A first stretch a fallback family draws goes in a new run too where
     * {@code run} holds text or a break already — a table cell's earlier lines — which would
     * otherwise be set in that family with it. Where the cut is empty, {@code text} goes in
     * {@code run} as it is.</p>
     *
     * @param para   the paragraph the run is in
     * @param run    the run, its properties written
     * @param style  the style the run is set in, or null where it has none, which is not cut
     * @param text   the run's text
     * @param writer how the text goes in a run: as it is, or broken at its lines
     * @return the runs written, in order, each with its text; {@code run} alone where nothing is
     *         cut
     * @throws IllegalStateException if the cut's stretches do not cover the text in order, or one
     *                               starts inside a character or a line break
     */
    List<Written> write(XWPFParagraph para, XWPFRun run, DocumentTextStyle style, String text,
                        BiConsumer<XWPFRun, String> writer) {
        if (style == null || text == null || text.isEmpty()) {
            writer.accept(run, text);
            return List.of(new Written(run, text, false));
        }
        List<FontFallbackResolver.Segment> segments = cut.runs(style, text);
        if (segments.isEmpty()) {
            writer.accept(run, text);
            return List.of(new Written(run, text, false));
        }
        coverTheText(segments, text);
        FontName own = FontLibrary.resolveFamily(style.fontName());
        // As they stood before any stretch: the first stretch may be a fallback family's.
        CTRPr properties = run.getCTR().isSetRPr() ? (CTRPr) run.getCTR().getRPr().copy() : null;
        boolean holdsText = run.getCTR().sizeOfTArray() > 0 || run.getCTR().sizeOfBrArray() > 0;
        List<Written> written = new ArrayList<>(segments.size());
        XWPFRun target = run;
        for (int index = 0; index < segments.size(); index++) {
            FontFallbackResolver.Segment segment = segments.get(index);
            boolean fallback = !segment.family().equals(own);
            if (index > 0 || fallback && holdsText) {
                target = DocxSemanticBackend.runAfter(para, target);
                if (properties != null) {
                    target.getCTR().setRPr(properties);
                }
            }
            if (fallback) {
                nameInEverySlot(target, wordFamilyOf.apply(segment.family()));
            }
            String piece = text.substring(segment.start(), segment.end());
            writer.accept(target, piece);
            written.add(new Written(target, piece, fallback));
        }
        return written;
    }

    /**
     * Names a family in all four of a run's {@code w:rFonts} slots. Not {@link XWPFRun#setFontFamily}:
     * it sets {@code w:ascii} and leaves the other three as the run had them, so a run copied from
     * one in a family other than the document's would read its Arabic and CJK from that family.
     */
    private static void nameInEverySlot(XWPFRun run, String family) {
        CTRPr properties = run.getCTR().isSetRPr() ? run.getCTR().getRPr() : run.getCTR().addNewRPr();
        org.openxmlformats.schemas.wordprocessingml.x2006.main.CTFonts fonts =
                properties.sizeOfRFontsArray() > 0 ? properties.getRFontsArray(0) : properties.addNewRFonts();
        fonts.setAscii(family);
        fonts.setHAnsi(family);
        fonts.setCs(family);
        fonts.setEastAsia(family);
    }

    /**
     * Refuses stretches that leave a character out, take one twice or run out of order, and a
     * boundary inside a character of two chars or between the two of a {@code \r\n} line break:
     * written apart, one is two unpaired halves and the other two breaks.
     */
    private static void coverTheText(List<FontFallbackResolver.Segment> segments, String text) {
        int next = 0;
        for (FontFallbackResolver.Segment segment : segments) {
            int start = segment.start();
            if (start != next || start > 0 && (Character.isLowSurrogate(text.charAt(start))
                                                || text.charAt(start) == '\n' && text.charAt(start - 1) == '\r')) {
                next = -1;
                break;
            }
            next = segment.end();
        }
        if (next != text.length()) {
            throw new IllegalStateException("a font fallback cut of " + text.length()
                    + " characters does not cover them in order, whole characters and line breaks each in one: "
                    + segments);
        }
    }
}
