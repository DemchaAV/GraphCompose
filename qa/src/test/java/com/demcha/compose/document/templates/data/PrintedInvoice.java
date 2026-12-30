package com.demcha.compose.document.templates.data;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/**
 * A drawn invoice read as pieces of text and where they stand, to tell which figure is which.
 *
 * <p>The figures of a service line, or of a row of the totals, stand beside its label. The labels carry
 * marks, and a figure is found by the label it stands next to, never by its own value: the same number
 * elsewhere on the page is not taken for it. The order in which the pieces are drawn says nothing, for
 * some presets draw a line's figures before its title.</p>
 *
 * @param pieces the pieces of text in the order they are drawn
 */
record PrintedInvoice(List<Piece> pieces) {

    /** Stands between the lines of a cell that has more than one. */
    static final String NEXT_LINE = " / ";

    /** The part of the letters' size that a gap between two letters of one piece may have. */
    private static final double GAP = 0.6;

    /**
     * How far above or below its label a figure may stand, in points. The second line of a broken total is
     * up to 20 points off the label, and the next text under a total starts about 40 points off.
     */
    private static final double REACH = 32;

    /** Letters that follow one another on one line. A gap wider than a space ends the piece. */
    record Piece(int page, double left, double right, double baseline, double size, String text) {

        private boolean isOver(Piece other) {
            return left < other.right && other.left < right;
        }

        private boolean isOnTheLineOf(Piece other) {
            return Math.abs(baseline - other.baseline) < 1;
        }

        private double awayFrom(Piece label) {
            return page == label.page ? Math.abs(baseline - label.baseline) : Double.MAX_VALUE;
        }

        private Piece and(TextPosition letter) {
            return new Piece(page, left, letter.getXDirAdj() + letter.getWidthDirAdj(), baseline, size,
                    text + letter.getUnicode());
        }
    }

    static PrintedInvoice of(byte[] pdf) {
        List<Piece> pieces = new ArrayList<>();
        try (PDDocument document = Loader.loadPDF(pdf)) {
            new PDFTextStripper() {
                @Override
                protected void processTextPosition(TextPosition letter) {
                    add(pieces, getCurrentPageNo(), letter);
                }
            }.getText(document);
        } catch (IOException broken) {
            throw new UncheckedIOException(broken);
        }
        return new PrintedInvoice(pieces.stream().filter(piece -> !piece.text().isBlank()).toList());
    }

    private static void add(List<Piece> pieces, int page, TextPosition letter) {
        double left = letter.getXDirAdj();
        double size = letter.getFontSizeInPt();
        Piece last = pieces.isEmpty() ? null : pieces.get(pieces.size() - 1);
        if (last != null && last.page() == page && Math.abs(last.baseline() - letter.getYDirAdj()) < 0.1
                && Math.abs(left - last.right()) < GAP * size) {
            pieces.set(pieces.size() - 1, last.and(letter));
        } else {
            pieces.add(new Piece(page, left, left + letter.getWidthDirAdj(), letter.getYDirAdj(), size,
                    letter.getUnicode()));
        }
    }

    /**
     * What stands to the right of a label, as cells from left to right. Pieces one above another are one
     * cell, and {@link #NEXT_LINE} stands between its lines.
     *
     * @param mark  the mark in the label
     * @param marks the marks of all the labels. A piece belongs to the one it is nearest to in height
     */
    List<String> beside(String mark, Collection<String> marks) {
        Piece label = labelled(mark);
        List<Piece> others = marks.stream().filter(other -> !other.equals(mark)).map(this::labelled).toList();
        List<List<Piece>> cells = new ArrayList<>();
        for (Piece piece : pieces) {
            double away = piece.awayFrom(label);
            if (piece.left() < label.right() || away > REACH
                    || others.stream().anyMatch(other -> piece.equals(other) || piece.awayFrom(other) < away)) {
                continue;
            }
            List<Piece> cell = new ArrayList<>(List.of(piece));
            cells.removeIf(other -> other.stream().anyMatch(piece::isOver) && cell.addAll(other));
            cells.add(cell);
        }
        return cells.stream()
                .sorted(Comparator.comparingDouble(cell -> cell.stream().mapToDouble(Piece::left).min().orElseThrow()))
                .map(PrintedInvoice::text).toList();
    }

    /** Everything the document says, a line for each piece. */
    String words() {
        return pieces.stream().map(piece -> piece.text().strip()).collect(Collectors.joining("\n"));
    }

    private Piece labelled(String mark) {
        List<Piece> found = pieces.stream().filter(piece -> piece.text().contains(mark)).toList();
        if (found.size() != 1) {
            throw new IllegalStateException("the label " + mark + " is printed " + found.size() + " times, not once");
        }
        return found.get(0);
    }

    private static String text(List<Piece> cell) {
        StringBuilder text = new StringBuilder();
        Piece last = null;
        for (Piece piece : cell.stream().sorted(Comparator.comparingDouble(Piece::baseline)
                .thenComparingDouble(Piece::left)).toList()) {
            text.append(last == null ? "" : piece.isOnTheLineOf(last) ? " " : NEXT_LINE).append(piece.text().strip());
            last = piece;
        }
        return text.toString();
    }
}
