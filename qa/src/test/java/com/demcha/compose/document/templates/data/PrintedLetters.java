package com.demcha.compose.document.templates.data;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDVectorFont;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.rendering.PageDrawer;
import org.apache.pdfbox.rendering.PageDrawerParameters;
import org.apache.pdfbox.util.Matrix;
import org.apache.pdfbox.util.Vector;

import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.GeneralPath;
import java.awt.geom.PathIterator;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * The letters a PDF draws, in the order it draws them, each with where its ink is and how much of
 * that ink a reader gets to see.
 */
final class PrintedLetters {

    /** Pixels to the point: a stroke of the smallest text is then about a pixel wide. */
    private static final int SCALE = 3;

    /**
     * A letter as the page draws it. Places are in points, from the page's left and bottom edge.
     *
     * @param page  the page, from 0
     * @param run   which piece of text of the page it belongs to, a piece being what stands between the
     *              PDF's operators that begin and end a text
     * @param text  what the letter says
     * @param size  its font's size on the page, with every scaling of the text in it: the smaller one where its height
     *              and its width are scaled otherwise
     * @param pen   where the pen stands before the letter
     * @param next  where the pen stands after it
     * @param ink   what the font draws, or null where it draws nothing
     * @param shown what of the ink is inside the clip that is in force, or null where nothing is
     * @param sheet the page's own box
     * @param cut   the share of the ink outside the clip, from 0 to 1
     * @param seen  the share of the ink where the page looks otherwise than it does without its letters. Where
     *              another letter covers this one, it is the other that is seen, and it counts all the same
     */
    record Letter(int page, int run, String text, double size, double pen, double next, Shape ink, Shape shown,
                  Rectangle2D sheet, double cut, double seen) {

        /** Whether it is a space, or another sign that has nothing to draw. */
        boolean blank() {
            return text.codePoints().allMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c));
        }
    }

    /** A letter while its page is being drawn: nobody has looked at the page yet. */
    private record Drawn(int run, String text, double size, double pen, double next, Shape ink, Shape shown) {
    }

    private PrintedLetters() {
    }

    /** Every letter of the PDF, its pages one after the other. */
    static List<Letter> of(byte[] pdf) {
        List<Letter> letters = new ArrayList<>();
        try (PDDocument document = Loader.loadPDF(pdf)) {
            for (int index = 0; index < document.getNumberOfPages(); index++) {
                read(document, index, letters);
            }
            return letters;
        } catch (IOException broken) {
            throw new UncheckedIOException(broken);
        }
    }

    private static void read(PDDocument document, int index, List<Letter> letters) throws IOException {
        PDPage page = document.getPage(index);
        PDRectangle crop = page.getCropBox();
        if (page.getRotation() != 0 || crop.getLowerLeftX() != 0 || crop.getLowerLeftY() != 0) {
            throw new IllegalStateException("page " + (index + 1) + " is turned or cropped, which is not read here");
        }
        List<Drawn> drawn = new ArrayList<>();
        List<Drawn> left = new ArrayList<>();
        BufferedImage with = new Renderer(document, drawn, true).renderImage(index, SCALE);
        BufferedImage without = new Renderer(document, left, false).renderImage(index, SCALE);
        if (drawn.size() != left.size()) {
            throw new IllegalStateException("page " + (index + 1) + " has " + drawn.size() + " letters when they are drawn and "
                    + left.size() + " when they are left out");
        }
        Rectangle2D sheet = new Rectangle2D.Double(0, 0, crop.getWidth(), crop.getHeight());
        AffineTransform toPixels = new AffineTransform(SCALE, 0, 0, -SCALE, 0, SCALE * crop.getHeight());
        for (Drawn letter : drawn) {
            letters.add(new Letter(index, letter.run(), letter.text(), letter.size(), letter.pen(), letter.next(),
                    letter.ink(), letter.shown(), sheet, cut(letter),
                    letter.ink() == null ? 0 : seen(toPixels.createTransformedShape(letter.ink()), with, without)));
        }
    }

    private static double cut(Drawn letter) {
        if (letter.shown() == letter.ink()) {
            return 0;
        }
        return letter.shown() == null ? 1 : 1 - size(new Area(letter.shown())) / size(new Area(letter.ink()));
    }

    /** The share of the ink, pixel by pixel, where the two pictures of the page differ. */
    private static double seen(Shape ink, BufferedImage with, BufferedImage without) {
        Rectangle box = ink.getBounds();
        box.grow(1, 1);
        BufferedImage alone = new BufferedImage(box.width, box.height, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D pen = alone.createGraphics();
        pen.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        pen.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        pen.translate(-box.x, -box.y);
        pen.fill(ink);
        pen.dispose();
        int[] covered = alone.getRaster().getPixels(0, 0, box.width, box.height, (int[]) null);
        int most = 0;
        for (int cover : covered) {
            most = Math.max(most, cover);
        }
        double all = 0;
        double changed = 0;
        for (int i = 0; i < covered.length; i++) {
            // A pixel the letter only touches takes too little of its colour to tell anything.
            if (covered[i] * 2 < most || covered[i] == 0) {
                continue;
            }
            all += covered[i];
            int x = box.x + i % box.width;
            int y = box.y + i / box.width;
            if (x >= 0 && y >= 0 && x < with.getWidth() && y < with.getHeight() && with.getRGB(x, y) != without.getRGB(x, y)) {
                changed += covered[i];
            }
        }
        return all == 0 ? 0 : changed / all;
    }

    /** Draws the pages with their letters or without them, and notes each letter either way. */
    private static final class Renderer extends PDFRenderer {

        private final List<Drawn> letters;
        private final boolean draws;

        Renderer(PDDocument document, List<Drawn> letters, boolean draws) {
            super(document);
            this.letters = letters;
            this.draws = draws;
        }

        @Override
        protected PageDrawer createPageDrawer(PageDrawerParameters parameters) throws IOException {
            return new Drawer(parameters, letters, draws);
        }
    }

    private static final class Drawer extends PageDrawer {

        private final Map<PDFont, Map<Integer, GeneralPath>> outlines = new IdentityHashMap<>();
        private final List<Drawn> letters;
        private final boolean draws;
        private int run;

        Drawer(PageDrawerParameters parameters, List<Drawn> letters, boolean draws) throws IOException {
            super(parameters);
            this.letters = letters;
            this.draws = draws;
        }

        @Override
        public void beginText() throws IOException {
            run++;
            super.beginText();
        }

        @Override
        protected void showGlyph(Matrix place, PDFont font, int code, Vector advance) throws IOException {
            Shape ink = ink(place, font, code);
            String text = font.toUnicode(code);
            letters.add(new Drawn(run, text == null ? "\uFFFD" : text,
                    Math.min(place.getScalingFactorX(), place.getScalingFactorY()), place.getTranslateX(),
                    place.transformPoint(advance.getX(), 0).x, ink, ink == null ? null : shown(ink)));
            if (draws) {
                super.showGlyph(place, font, code, advance);
            }
        }

        /** What the font draws for the letter, as the page places it; null where it draws nothing. */
        private Shape ink(Matrix place, PDFont font, int code) throws IOException {
            if (!(font instanceof PDVectorFont drawn)) {
                throw new IllegalStateException("a letter of " + font.getName() + " is no outline, but a drawing of its own "
                        + "or the text behind one, and neither is read here");
            }
            if (!font.isEmbedded() && !font.isStandard14()) {
                throw new IllegalStateException(font.getName() + " is not in the file, so how it looks is not known");
            }
            Map<Integer, GeneralPath> known = outlines.computeIfAbsent(font, none -> new HashMap<>());
            GeneralPath outline = known.get(code);
            if (outline == null) {
                outline = drawn.getNormalizedPath(code);
                known.put(code, outline);
            }
            AffineTransform toPage = place.createAffineTransform();
            toPage.concatenate(font.getFontMatrix().createAffineTransform());
            Shape ink = toPage.createTransformedShape(outline);
            return ink.getBounds2D().isEmpty() ? null : ink;
        }

        private Shape shown(Shape ink) {
            Area clip = getGraphicsState().getCurrentClippingPath();
            if (clip.contains(ink.getBounds2D())) {
                return ink;
            }
            if (!clip.intersects(ink.getBounds2D())) {
                return null;
            }
            Area inside = new Area(ink);
            inside.intersect(clip);
            return inside.isEmpty() ? null : inside;
        }
    }

    /** The area of a shape, its holes taken off. */
    static double size(Area shape) {
        double twice = 0;
        double[] at = new double[6];
        double fromX = 0;
        double fromY = 0;
        double startX = 0;
        double startY = 0;
        for (PathIterator path = shape.getPathIterator(null, 0.01); !path.isDone(); path.next()) {
            int step = path.currentSegment(at);
            if (step == PathIterator.SEG_CLOSE) {
                twice += fromX * startY - startX * fromY;
            } else {
                if (step == PathIterator.SEG_MOVETO) {
                    startX = at[0];
                    startY = at[1];
                } else {
                    twice += fromX * at[1] - at[0] * fromY;
                }
                fromX = at[0];
                fromY = at[1];
            }
        }
        return Math.abs(twice) / 2;
    }
}
