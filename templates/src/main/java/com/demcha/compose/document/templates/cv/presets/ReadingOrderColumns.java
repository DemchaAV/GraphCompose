package com.demcha.compose.document.templates.cv.presets;

import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.dsl.SectionBuilder;
import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.snapshot.LayoutNodeSnapshot;
import com.demcha.compose.document.style.DocumentInsets;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Side-by-side page columns drawn in the order a reader should meet them.
 *
 * <p>A row draws its columns left to right, and the content stream follows that order. A resume
 * parser that reads the stream rather than the page meets whatever the left column opens with — a
 * monogram, a contact heading — before the name at the top of the right column, and takes that for
 * the name. The same columns laid as the layers of one stack can be drawn in any order: each layer
 * spans the stack and is inset to the band its column held in the row, so nothing moves on the
 * page, and a stack is atomic exactly as the row was.</p>
 *
 * <p>Drawing the whole right column first trades one field for another. The parsers read the
 * contact details only from the lines above the first section heading, so a right column drawn
 * first closes that block at its own first heading, before the left column's contact lines are
 * reached. A preset draws the name alone first instead, then the left column, then the rest of the
 * right column under a stand-in as tall as the name — {@link #measure} lays the name out on its own
 * to find that height, and {@link #compose} corrects it where the CV stands on another page than the
 * one it was measured on.</p>
 */
final class ReadingOrderColumns {

    /**
     * White space at the end of a name, with the characters after it that the
     * engine takes out before it breaks lines: Unicode category C, without the
     * direction marks and the two joiners, which it keeps.
     */
    private static final Pattern BLANK_END = Pattern.compile("\\p{javaWhitespace}"
            + "[\\p{javaWhitespace}\\p{C}&&[^\\u061C\\u200C-\\u200F\\u202A-\\u202E\\u2066-\\u2069]]*\\z");

    private ReadingOrderColumns() {
    }

    /**
     * The size a node was laid out at.
     *
     * @param width  placed width in points
     * @param height placed height in points, margins excluded
     */
    record Box(double width, double height) {
    }

    /**
     * One column as a layer: a section as wide as the stack, inset on either side so the section
     * inside it gets the band a weighted row would have given the column.
     *
     * @param name        the name of the full-width layer
     * @param insetLeft   the width taken by the columns to its left
     * @param insetRight  the width taken by the columns to its right
     * @param contentName the name of the section that carries the column's content
     * @param content     composes that section exactly as the row's column did
     * @return the layer's node
     */
    static DocumentNode column(String name, double insetLeft, double insetRight,
                               String contentName, Consumer<SectionBuilder> content) {
        SectionBuilder layer = new SectionBuilder();
        layer.name(name).spacing(0).padding(new DocumentInsets(0, insetRight, 0, insetLeft));
        layer.addSection(contentName, content);
        return layer.build();
    }

    /**
     * Lays {@code probe} out on its own and returns the size of each named node in it.
     *
     * <p>The session's roots are set aside while the probe is laid out and put back afterwards, so
     * a preset can measure whatever the caller composed before it. The page size, the margin and the
     * page backgrounds are left as they are, which is why a probe inset the way its nodes will be on
     * the page lays them out at the width they will have there.</p>
     *
     * <p>The sizes are read from the layout snapshot, which rounds to a thousandth of a point, so a
     * stand-in built from one can differ from the node it replaces by up to half a thousandth.</p>
     *
     * @param document the session the preset composes into, with its page already set
     * @param probe    composes the nodes to measure, inset as they will be on the page
     * @param names    the names of the nodes whose sizes are wanted
     * @return each named node's size, by name
     * @throws IllegalStateException if the probe lays out no node of one of the names
     */
    static Map<String, Box> measure(DocumentSession document, Consumer<PageFlowBuilder> probe,
                                    String... names) {
        List<DocumentNode> roots = document.roots();
        document.clear();
        try {
            document.pageFlow(probe);
            return sizes(document, 0, Set.of(names));
        } finally {
            put(document, roots);
        }
    }

    /**
     * Composes a CV with places as high as its names are drawn.
     *
     * <p>{@link #measure} lays the names out on the session's first page. Behind a letter the CV can
     * stand on a page with other side margins, and a name break into another number of lines there.
     * So where the session holds something already, the CV is composed with the measured sizes, laid
     * out, and composed once more if a name was drawn at another height. With nothing before it the
     * CV is composed with the measured sizes and not laid out here.</p>
     *
     * <p>Where no page holds the CV with the measured places, it is composed once with places of no
     * size, only to see how high its names are drawn where it then stands.</p>
     *
     * <p>The second CV can stand on another page than the first, and its names break differently
     * there. It is kept where that leaves a gap under a name, and the first stays where it puts a
     * name over a text. The first also stays where composing or laying out the second fails, and
     * where the session cannot be laid out for another reason than its height: the render then throws
     * what it has always thrown. A layout that fails here leaves a {@code document.layout.failed}
     * warning in the lifecycle log. An {@link Error} is not held back, and can leave the session
     * without the CV.</p>
     *
     * @param document the session the preset composes into, with its page already set
     * @param measured the sizes the names were measured at, by the names of their nodes
     * @param cv       adds the CV to the session's roots, and nothing else to the session, with
     *                 places of the sizes it is given; each name is drawn by one node
     * @throws AtomicNodeTooLargeException from {@code cv} with the measured sizes, when composing it
     *                                     again does not help either; the session is then as
     *                                     {@code cv} left it
     */
    static void compose(DocumentSession document, Map<String, Box> measured,
                        Consumer<Map<String, Box>> cv) {
        List<DocumentNode> before = document.roots();
        if (before.isEmpty()) {
            cv.accept(measured);
            return;
        }
        AtomicNodeTooLargeException refusal = null;
        try {
            cv.accept(measured);
        } catch (AtomicNodeTooLargeException tooTall) {
            refusal = tooTall;
        }
        List<DocumentNode> first = document.roots();
        try {
            if (composedAsDrawn(document, before, measured, cv, refusal != null)) {
                return;
            }
        } catch (RuntimeException notLaidOut) {
            // Not a question of the places, or the CV with other places is refused.
        }
        put(document, first);
        if (refusal != null) {
            throw refusal;
        }
    }

    /**
     * Whether the CV now in the session is the one to keep, composed again if need be: with places as
     * high as its names, or with no name over a text in the second.
     *
     * @param refused whether {@code cv} refused the measured sizes, so that the CV is not in the
     *                session
     */
    private static boolean composedAsDrawn(DocumentSession document, List<DocumentNode> before,
                                           Map<String, Box> measured,
                                           Consumer<Map<String, Box>> cv, boolean refused) {
        Set<String> names = measured.keySet();
        Optional<Map<String, Box>> first =
                refused ? Optional.empty() : sizesIfAPageHoldsThem(document, before.size(), names);
        if (first.isPresent() && sameHeights(first.get(), measured)) {
            return true;
        }
        Map<String, Box> drawn =
                first.orElseGet(() -> composeAgain(document, before, noSizes(names), cv));
        return !sameHeights(drawn, measured)
                && noneHigher(composeAgain(document, before, drawn, cv), drawn);
    }

    /** Composes the CV with places of these sizes, and returns those its names are drawn at. */
    private static Map<String, Box> composeAgain(DocumentSession document, List<DocumentNode> before,
                                                 Map<String, Box> places,
                                                 Consumer<Map<String, Box>> cv) {
        put(document, before);
        cv.accept(places);
        return sizes(document, before.size(), places.keySet());
    }

    /** The sizes, or nothing where the session holds a block too tall for its page. */
    private static Optional<Map<String, Box>> sizesIfAPageHoldsThem(DocumentSession document,
                                                                    int firstRoot,
                                                                    Set<String> names) {
        try {
            return Optional.of(sizes(document, firstRoot, names));
        } catch (AtomicNodeTooLargeException tooTall) {
            return Optional.empty();
        }
    }

    /**
     * Lays the session out and reads the size of each named node under its roots from this index on.
     * What stands before them can have nodes of the same names, another CV of the preset for one.
     */
    private static Map<String, Box> sizes(DocumentSession document, int firstRoot,
                                          Set<String> names) {
        List<LayoutNodeSnapshot> nodes = document.layoutSnapshot().nodes();
        List<String> roots = nodes.stream()
                .filter(node -> node.parentPath() == null && node.childIndex() >= firstRoot)
                .map(node -> node.path() + "/")
                .toList();
        Map<String, Box> sizes = new HashMap<>();
        for (LayoutNodeSnapshot node : nodes) {
            if (node.entityName() != null && names.contains(node.entityName())
                    && roots.stream().anyMatch(node.path()::startsWith)) {
                sizes.putIfAbsent(node.entityName(),
                        new Box(node.placementWidth(), node.placementHeight()));
            }
        }
        for (String name : names) {
            if (!sizes.containsKey(name)) {
                throw new IllegalStateException("The layout has no node named " + name);
            }
        }
        return sizes;
    }

    private static Map<String, Box> noSizes(Set<String> names) {
        Map<String, Box> sizes = new HashMap<>();
        names.forEach(name -> sizes.put(name, new Box(0, 0)));
        return sizes;
    }

    /** Whether each name is as high in both, to the thousandth of a point the sizes are rounded to. */
    private static boolean sameHeights(Map<String, Box> one, Map<String, Box> other) {
        return one.keySet().stream().allMatch(name ->
                Math.abs(one.get(name).height() - other.get(name).height()) < 0.0015);
    }

    /** Whether no name is higher than its place, so that none stands over what is under it. */
    private static boolean noneHigher(Map<String, Box> names, Map<String, Box> places) {
        return names.keySet().stream().allMatch(name ->
                names.get(name).height() - places.get(name).height() < 0.0015);
    }

    private static void put(DocumentSession document, List<DocumentNode> roots) {
        document.clear();
        document.addAll(roots);
    }

    /**
     * A name as it is drawn: without the white space at its end, and without the characters after
     * that which the engine takes out before it breaks lines. A stack puts such white space on an
     * empty line of its own, and what stands under the name would then stand a line too low. A
     * character of that kind right after the last letter stays.
     *
     * @param name the name as the CV has it
     * @return the name to draw
     */
    static String withoutBlankEnd(String name) {
        return BLANK_END.matcher(name).replaceFirst("");
    }

    /**
     * An invisible stand-in the size of {@code box}: it keeps the place of a node drawn in another
     * layer, so everything after it in the flow lands where it did.
     *
     * @param flow   the flow the node stood in
     * @param name   the stand-in's name
     * @param box    the size of the node it stands in for
     * @param margin that node's margin
     */
    static void holdPlace(SectionBuilder flow, String name, Box box, DocumentInsets margin) {
        flow.addSpacer(spacer -> spacer
                .name(name)
                .width(box.width())
                .height(box.height())
                .margin(margin));
    }
}
