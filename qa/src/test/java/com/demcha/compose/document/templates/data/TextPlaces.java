package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.PlacedNode;
import com.demcha.compose.document.layout.payloads.EllipseFragmentPayload;
import com.demcha.compose.document.layout.payloads.ParagraphFragmentPayload;
import com.demcha.compose.document.layout.payloads.ParagraphLine;
import com.demcha.compose.document.layout.payloads.ParagraphTextSpan;
import com.demcha.compose.document.layout.payloads.PathFragmentPayload;
import com.demcha.compose.document.layout.payloads.PolygonFragmentPayload;
import com.demcha.compose.document.layout.payloads.ShapeFragmentPayload;
import com.demcha.compose.document.layout.payloads.TableRowFragmentPayload;
import com.demcha.compose.engine.components.content.table.TableResolvedCell;

import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Where a layout puts each line of a document's text, in the order the lines are drawn, and the blocks
 * each has to stay in.
 *
 * <p>A text has to stay in its own box and, if it is in a table, in its cell. It has to stay between the
 * sides of the blocks it is part of, a column or a card, as far up as the first one that the layout begins
 * to the left of its parent: that one was put there on purpose, a sidebar in the page's margin for one, and
 * what is round it says nothing of where its text belongs. From top to bottom a text has to stay in those
 * of the blocks that are drawn, with a ground or a border. One that is not drawn has no edge a reader could
 * see a text cross.</p>
 *
 * <p>A disc or another shape that is no rectangle counts with the box round it. What a table's cell is composed of
 * is not known block by block: a paragraph in there is held to its own box, to the cell and to what is round the table,
 * and the text of a table in there to its own cell and not to the outer one. A ground that is drawn in a layer of its own,
 * beside the text's, is no block of the text.</p>
 *
 * <p>Every text has to have a node in the layout, and every node its parent. Where one is missing the blocks are not
 * known, and the reading fails with its path. So it does for a text in a page zone, which the layout has no nodes of.</p>
 */
final class TextPlaces {

    private static final double SAME = 0.01;

    /**
     * A box a text has to stay in.
     *
     * @param box  its place on the page
     * @param tall whether the text has to stay in it from top to bottom too, and not from side to side only
     */
    record Block(Rectangle2D box, boolean tall) {
    }

    /**
     * A text on one page: a paragraph or a cell.
     *
     * @param page   the page, from 0
     * @param name   what the layout calls it
     * @param says   its letters, the spaces left out
     * @param blocks the boxes it has to stay in
     */
    record Text(int page, String name, String says, List<Block> blocks) {
    }

    /**
     * A line of a text.
     *
     * @param text the text
     * @param from how many of the text's letters stand in the lines before
     * @param says the line's own letters
     */
    record Line(Text text, int from, String says) {
    }

    private final Map<String, PlacedNode> nodes = new HashMap<>();
    private final Map<String, List<Block>> drawn = new HashMap<>();
    private final Map<String, List<Block>> cells = new HashMap<>();
    private final List<Line> lines = new ArrayList<>();

    private TextPlaces() {
    }

    /** The lines of the layout. */
    static List<Line> of(LayoutGraph layout) {
        TextPlaces places = new TextPlaces();
        layout.nodes().forEach(node -> places.nodes.put(node.path(), node));
        for (PlacedFragment fragment : layout.fragments()) {
            if (isDrawn(fragment.payload())) {
                places.drawn.computeIfAbsent(onItsPage(fragment), none -> new ArrayList<>())
                        .add(new Block(box(fragment), true));
            }
        }
        layout.fragments().forEach(places::read);
        return places.lines;
    }

    /** Whether it is a shape with a ground or a border. */
    private static boolean isDrawn(Object payload) {
        if (payload instanceof ShapeFragmentPayload shape) {
            return shape.fillColor() != null || shape.fillPaint() != null || shape.stroke() != null
                    || shape.sideBorders() != null;
        }
        if (payload instanceof EllipseFragmentPayload ellipse) {
            return ellipse.fillColor() != null || ellipse.stroke() != null;
        }
        if (payload instanceof PolygonFragmentPayload polygon) {
            return polygon.fillColor() != null || polygon.stroke() != null;
        }
        return payload instanceof PathFragmentPayload path && (path.fillColor() != null || path.fillPaint() != null
                || path.stroke() != null || path.strokePaint() != null);
    }

    private void read(PlacedFragment fragment) {
        if (fragment.payload() instanceof TableRowFragmentPayload row) {
            for (TableResolvedCell each : row.cells()) {
                Block cell = new Block(new Rectangle2D.Double(fragment.x() + each.x(),
                        fragment.y() + each.yOffset(), each.width(), each.height()), true);
                if (each.lines().stream().allMatch(String::isBlank)) {
                    cells.computeIfAbsent(onItsPage(fragment), none -> new ArrayList<>()).add(cell);
                }
                List<Block> blocks = around(fragment);
                blocks.add(cell);
                add(fragment, " " + each.name(), each.lines(), blocks);
            }
        } else if (fragment.payload() instanceof ParagraphFragmentPayload paragraph) {
            List<Block> blocks = around(fragment);
            blocks.add(new Block(box(fragment), true));
            // What a cell is composed of has the table's path and stands somewhere in one of its cells.
            if (cells.containsKey(onItsPage(fragment))) {
                blocks.add(cellOf(fragment));
            }
            add(fragment, " #" + fragment.fragmentIndex(), paragraph.lines().stream().map(TextPlaces::words).toList(),
                    blocks);
        }
    }

    /** A line's words in the order they are drawn. */
    private static String words(ParagraphLine line) {
        return line.spansInVisualOrder().stream().filter(ParagraphTextSpan.class::isInstance)
                .map(span -> ((ParagraphTextSpan) span).text()).collect(Collectors.joining());
    }

    private void add(PlacedFragment fragment, String part, List<String> words, List<Block> blocks) {
        List<String> letters = words.stream().map(TextPlaces::letters).toList();
        Text text = new Text(fragment.pageIndex(), fragment.path() + part, String.join("", letters), List.copyOf(blocks));
        int from = 0;
        for (String line : letters) {
            lines.add(new Line(text, from, line));
            from += line.length();
        }
    }

    /** What of a text is drawn as letters. */
    static String letters(String text) {
        return text.codePoints().filter(c -> !Character.isWhitespace(c) && !Character.isSpaceChar(c)
                        && !Character.isISOControl(c) && Character.getType(c) != Character.FORMAT)
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append).toString();
    }

    /** The smallest cell without a text of its own that the paragraph starts in. Where there is none, no place is right. */
    private Block cellOf(PlacedFragment paragraph) {
        double top = paragraph.y() + paragraph.height();
        return cells.get(onItsPage(paragraph)).stream()
                .filter(cell -> cell.box().contains(paragraph.x() + SAME, top - SAME))
                .min(Comparator.comparingDouble(cell -> cell.box().getWidth() * cell.box().getHeight()))
                .orElseGet(() -> new Block(new Rectangle2D.Double(), true));
    }

    /** The blocks round the text's own, up to one without a parent or to the left of its parent. */
    private List<Block> around(PlacedFragment text) {
        List<Block> blocks = new ArrayList<>();
        PlacedNode inside = node(text.path(), text);
        boolean first = true;
        while (inside.parentPath() != null) {
            PlacedNode round = node(inside.parentPath(), text);
            if (!first && inside.placementX() < round.placementX() - SAME) {
                break;
            }
            blocks.add(new Block(new Rectangle2D.Double(round.placementX(), round.placementY(),
                    round.placementWidth(), round.placementHeight()), false));
            blocks.addAll(drawn.getOrDefault(round.path() + " on " + text.pageIndex(), List.of()));
            first = false;
            inside = round;
        }
        return blocks;
    }

    private PlacedNode node(String path, PlacedFragment text) {
        PlacedNode node = nodes.get(path);
        if (node == null) {
            throw new IllegalStateException("the layout has no node at " + path + ", so it is not known which blocks the "
                    + "text at " + text.path() + " has to stay in");
        }
        return node;
    }

    private static String onItsPage(PlacedFragment fragment) {
        return fragment.path() + " on " + fragment.pageIndex();
    }

    private static Rectangle2D box(PlacedFragment fragment) {
        return new Rectangle2D.Double(fragment.x(), fragment.y(), fragment.width(), fragment.height());
    }
}
