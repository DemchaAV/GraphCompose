package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.data.PrintedLetters.Letter;
import com.demcha.compose.document.templates.data.TextPlaces.Block;
import com.demcha.compose.document.templates.data.TextPlaces.Line;
import com.demcha.compose.document.templates.data.TextPlaces.Text;

import java.awt.geom.Area;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * Whether a reader can see every letter of a document, whatever the document is.
 *
 * <p>The letters are read off the PDF as it is drawn, but for the spaces, and the layout says which text each belongs
 * to and where that has to stand. Of every letter it is asked:</p>
 * <ul>
 *   <li>is it a letter of the layout's text, in the text's order ({@link Fault#NOT_IN_THE_LAYOUT});</li>
 *   <li>is all its ink on the page ({@link Fault#OFF_THE_PAGE});</li>
 *   <li>does it stand in its place: in its text's own box, its cell and the blocks round it
 *       ({@link Fault#OUT_OF_ITS_BLOCK}), inside the clip in force ({@link Fault#CUT_BY_A_FRAME}) and clear of
 *       the letters of every other line ({@link Fault#OVER_ANOTHER_TEXT});</li>
 *   <li>is it really there: the page is drawn with its letters and without them, and has to look different where the
 *       letter's ink is ({@link Fault#NOT_SEEN}). This finds a text under a picture or a shape, one in the colour of
 *       its ground, and one that is cut, whatever cut it;</li>
 *   <li>is its font as large as the smallest that a preset prints today, or nearly ({@link Fault#TOO_SMALL}).</li>
 * </ul>
 *
 * <p>What this does not see:</p>
 * <ul>
 *   <li>a text that is hard to read. How far its colour is from its ground's is not asked, and one step is enough. There
 *       is one case of it today, the header of ClassicInvoice's table: dark ink on a dark band at a contrast of less than
 *       1.3 to 1, which counts as seen. A small text is one too: {@link #TOO_SMALL} is no size to aim at;</li>
 *   <li>a page that is empty, or a body that has moved to the next page as a whole and left the first with a masthead and
 *       nothing under it;</li>
 *   <li>a text under a shape that lets a little of it through. The two pictures differ there, and it is only asked whether
 *       a pixel is another one and not by how much, so a white panel that covers 97 parts of a hundred hides
 *       nothing;</li>
 *   <li>by the two pictures, a letter hidden under a shape that has another letter on top of it, since the page does
 *       look different there. The two letters cross, and that is found;</li>
 *   <li>letters of one line that run into each other;</li>
 *   <li>a line or a shape over a letter that covers less than a tenth of it, and a letter that is drawn over a picture,
 *       an icon or a line;</li>
 *   <li>a letter whose font draws another shape for it, an empty box for one;</li>
 *   <li>a text that is whole, clear of the others and in a place nobody would expect, where the layout put its box
 *       there;</li>
 *   <li>a text that leaves a ground drawn beside it and not round it, a strip in one layer and the text in another: only
 *       what the text is part of is a block ({@link TextPlaces});</li>
 *   <li>the place of a page's header and footer, and whether they are drawn at all. The layout does not know them, so
 *       only the page's edge, the clip, the other letters and the two pictures say anything of those. What a page draws
 *       after the layout's last line is taken for them, whatever it is.</li>
 * </ul>
 *
 * <p>A text that is turned is no text these checks are made for. Its letters go along the page's height, and what is
 * measured is their way from side to side, so one turned by 90 or 180 degrees is out of its block although it is drawn
 * right. No shipped preset turns a text; the first that does is reported, and the checks have to learn it then.</p>
 *
 * <p>A letter that its font does not draw as an outline cannot be read, and the reading fails with the font's name. It
 * fails with the text's path where the layout does not say which blocks the text is in, as of a page zone.</p>
 *
 * <p>The limits below stand between what was measured of letters that are right, in the documents of the shipped presets
 * and in {@link PlantedDocument} without its faults, and of letters that are not.</p>
 */
final class VisibleText {

    enum Fault {
        NOT_IN_THE_LAYOUT("not where the layout has it"),
        OFF_THE_PAGE("off the page"),
        OUT_OF_ITS_BLOCK("out of its block"),
        CUT_BY_A_FRAME("cut by a frame"),
        OVER_ANOTHER_TEXT("over another text"),
        NOT_SEEN("not seen"),
        TOO_SMALL("too small");

        private final String words;

        Fault(String words) {
            this.words = words;
        }

        @Override
        public String toString() {
            return words;
        }
    }

    /**
     * How far a letter may be past the edge of a block, as a share of its font's size. Right letters are up to 0.065
     * past it, since a font's letters may be higher than its lines. In fields that are wrong in another way single letters
     * come nearer to the limit from below, up to 0.096 in LumaStudioInvoice's {@code supplier.website}, and it is by their
     * neighbours or by another check that the field is found. In the planted documents it is 0.27 at least.
     */
    static final double PAST_ITS_BLOCK = 0.1;

    /**
     * How far a letter's ink may be past the page's edge, as a share of its font's size. None of a right letter's is, but
     * for 0.010 where the machine draws Helvetica with another font: an O in the first line of a page without a margin.
     * On every page of a preset where texts are found past it, one of their letters is by 0.1 at least.
     */
    static final double PAST_THE_PAGE = 0.03;

    /**
     * How much of a letter's ink may be cut off. None is cut off a right letter, but for 0.011 where the machine draws
     * Helvetica with another font. Of the letters of a planted text that is cut in half at least 0.15 is.
     */
    static final double CUT = 0.03;

    /**
     * How much of its ink a letter may share with one of another line. Right letters share up to 0.006, where a
     * descender meets the next line's capital. The least that is found in a preset is 0.017, two lines of a name that are
     * set too close, and in the planted documents 0.036.
     */
    static final double SHARED = 0.01;

    /**
     * How much of a letter's ink has to be seen. Of a right letter all of it is, but for up to 0.083 of a g that the line
     * under a link goes through. Of the letters of the planted documents that are cut, under a picture or white on
     * white, 0.85 is at most. Between the two are letters that a rule or another letter covers a part of: with a tenth
     * covered or less this does not report them.
     */
    static final double SEEN = 0.9;

    /**
     * The smallest font size a letter may have, in points on the page after every scaling. It is below all that the
     * presets print today, of which a page number of 5.65 points is the smallest, so a text that is shrunk to make it fit
     * is noticed. It says nothing of 5 points being a good size, nor that a text of 5.65 is easy to read. The letters of
     * the planted documents that are too small have 4.5 points at most.
     */
    static final double TOO_SMALL = 5;

    /** The name of a text that is drawn after the layout's own. */
    static final String HEADER_OR_FOOTER = "the page's header or footer";

    /**
     * A letter and where it belongs.
     *
     * @param letter the letter
     * @param line   the line it is in
     * @param at     how many letters of its text stand before it
     */
    record Placed(Letter letter, Line line, int at) {
    }

    /**
     * What is wrong with a letter.
     *
     * @param fault what is wrong
     * @param text  the letter's text
     * @param at    how many letters of the text stand before it
     */
    record Finding(Fault fault, Text text, int at) {
    }

    /**
     * What a document shows.
     *
     * @param pages    how many pages it has
     * @param letters  its letters, but for spaces
     * @param findings what is wrong with them
     */
    record Reading(int pages, List<Placed> letters, List<Finding> findings) {
    }

    private VisibleText() {
    }

    /** Looks at every letter of the document. */
    static Reading of(DrawnDocument document) {
        List<Finding> findings = new ArrayList<>();
        List<Placed> letters = placed(document, findings);
        for (Placed each : letters) {
            for (Fault fault : faults(each.letter(), each.line().text().blocks())) {
                findings.add(new Finding(fault, each.line().text(), each.at()));
            }
        }
        for (Placed each : overAnother(letters)) {
            findings.add(new Finding(Fault.OVER_ANOTHER_TEXT, each.line().text(), each.at()));
        }
        return new Reading(document.layout().totalPages(), letters, findings);
    }

    /** What is wrong with a letter that has to stay in these blocks, whatever the other letters are. */
    static List<Fault> faults(Letter letter, List<Block> blocks) {
        List<Fault> faults = new ArrayList<>();
        if (letter.ink() == null) {
            return List.of(Fault.NOT_SEEN);
        }
        if (pastThePage(letter) > PAST_THE_PAGE) {
            faults.add(Fault.OFF_THE_PAGE);
        } else if (letter.cut() > CUT) {
            faults.add(Fault.CUT_BY_A_FRAME);
        }
        if (blocks.stream().anyMatch(block -> past(block, letter) > PAST_ITS_BLOCK)) {
            faults.add(Fault.OUT_OF_ITS_BLOCK);
        }
        if (letter.seen() < SEEN) {
            faults.add(Fault.NOT_SEEN);
        }
        if (letter.size() < TOO_SMALL) {
            faults.add(Fault.TOO_SMALL);
        }
        return faults;
    }

    /** How far a letter's ink is past the page's edge, as a share of its font's size. It is negative inside the page. */
    private static double pastThePage(Letter letter) {
        Rectangle2D sheet = letter.sheet();
        Rectangle2D ink = letter.ink().getBounds2D();
        double sides = Math.max(sheet.getMinX() - ink.getMinX(), ink.getMaxX() - sheet.getMaxX());
        double ends = Math.max(sheet.getMinY() - ink.getMinY(), ink.getMaxY() - sheet.getMaxY());
        return Math.max(sides, ends) / letter.size();
    }

    /** How far a letter is past the block's edge, as a share of its font's size. */
    static double past(Block block, Letter letter) {
        Rectangle2D box = block.box();
        Rectangle2D ink = letter.ink().getBounds2D();
        double sides = Math.max(box.getMinX() - letter.pen(), letter.next() - box.getMaxX());
        double ends = Math.max(box.getMinY() - ink.getMinY(), ink.getMaxY() - box.getMaxY());
        return (block.tall() ? Math.max(sides, ends) : sides) / letter.size();
    }

    /**
     * Finds the line of each letter: the PDF draws the layout's lines in the layout's order. What it draws on a page
     * after them is the page's header and footer, which the layout does not know, a run for each text.
     */
    private static List<Placed> placed(DrawnDocument document, List<Finding> findings) {
        List<Letter> letters = PrintedLetters.of(document.pdf()).stream().filter(letter -> !letter.blank()).toList();
        List<Line> lines = TextPlaces.of(document.layout());
        List<Placed> placed = new ArrayList<>();
        int next = 0;
        for (int page = 0; page < document.layout().totalPages(); page++) {
            for (Line line : lines) {
                int at = 0;
                while (line.text().page() == page && at < line.says().length()) {
                    if (next == letters.size() || letters.get(next).page() != page
                            || !line.says().startsWith(letters.get(next).text(), at)) {
                        findings.add(new Finding(Fault.NOT_IN_THE_LAYOUT, line.text(), line.from() + at));
                        break;
                    }
                    placed.add(new Placed(letters.get(next), line, line.from() + at));
                    at += letters.get(next++).text().length();
                }
            }
            while (next < letters.size() && letters.get(next).page() == page) {
                int from = next;
                StringBuilder says = new StringBuilder();
                while (next < letters.size() && letters.get(next).page() == page
                        && letters.get(next).run() == letters.get(from).run()) {
                    says.append(letters.get(next++).text());
                }
                Text text = new Text(page, HEADER_OR_FOOTER, says.toString(), List.of());
                Line line = new Line(text, 0, text.says());
                int at = 0;
                for (Letter letter : letters.subList(from, next)) {
                    placed.add(new Placed(letter, line, at));
                    at += letter.text().length();
                }
            }
        }
        if (next < letters.size()) {
            throw new IllegalStateException("the PDF has more pages than its layout");
        }
        return placed;
    }

    /** The letters whose ink crosses a letter's of another line. One that is cut off or not seen at all is over nothing. */
    private static List<Placed> overAnother(List<Placed> letters) {
        List<Placed> upwards = letters.stream()
                .filter(each -> each.letter().shown() != null && each.letter().seen() > 0)
                .sorted(Comparator.comparingInt((Placed each) -> each.letter().page())
                        .thenComparingDouble(each -> each.letter().shown().getBounds2D().getMinY())).toList();
        Set<Placed> over = Collections.newSetFromMap(new IdentityHashMap<>());
        for (int i = 0; i < upwards.size(); i++) {
            Placed lower = upwards.get(i);
            Rectangle2D box = lower.letter().shown().getBounds2D();
            for (Placed upper : upwards.subList(i + 1, upwards.size())) {
                Rectangle2D other = upper.letter().shown().getBounds2D();
                if (upper.letter().page() != lower.letter().page() || other.getMinY() >= box.getMaxY()) {
                    break;
                }
                if (upper.line() != lower.line() && !(over.contains(upper) && over.contains(lower))
                        && box.intersects(other) && shared(lower.letter(), upper.letter()) > SHARED) {
                    over.add(lower);
                    over.add(upper);
                }
            }
        }
        return letters.stream().filter(over::contains).toList();
    }

    /** How much of the smaller of two letters both have, of the ink that is not cut off. */
    static double shared(Letter one, Letter other) {
        Area first = new Area(one.shown());
        Area second = new Area(other.shown());
        double smaller = Math.min(PrintedLetters.size(first), PrintedLetters.size(second));
        first.intersect(second);
        return PrintedLetters.size(first) / smaller;
    }
}
