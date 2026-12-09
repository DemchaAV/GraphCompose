package com.demcha.compose.document.dsl;

import com.demcha.compose.document.node.InlineRun;
import com.demcha.compose.document.node.ListItem;
import com.demcha.compose.document.node.ListMarker;
import com.demcha.compose.document.node.ListNode;
import com.demcha.compose.document.node.ListNumberFormat;
import com.demcha.compose.document.node.TextAlign;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextStyle;

import java.util.*;
import java.util.function.Consumer;

/**
 * Builder for semantic list nodes with marker and spacing controls.
 *
 * @since 1.0.0
 */
public final class ListBuilder {
    /**
     * Share of the list's text size a task box takes, so the box sits about as
     * high as the text's capitals rather than towering over them.
     */
    private static final double TASK_BOX_SCALE = 0.75;

    /**
     * Items as authored, in source order. An entry is resolved into a
     * {@link ListItem} only at {@link #build()}, because what its marker is can
     * depend on calls made after it was added — the text style a task box is
     * sized from, and the numbering of its depth.
     */
    private final List<Entry> entries = new ArrayList<>();
    private final Map<Integer, ListMarker> markerOverrides = new LinkedHashMap<>();
    /** Per-depth automatic numbering; a depth is in this map or in {@link #markerOverrides}, never both. */
    private final Map<Integer, NumberStyle> numbering = new LinkedHashMap<>();
    /** First ordinal of this scope's numbered items. */
    private int start = 1;
    private String name = "";
    /**
     * Whether the items still fit the flat {@code List<String>} shape a list had
     * before it could nest. Nesting is one reason they do not; a rich item, whose
     * content is runs rather than a label, is the other — it has to reach the
     * layout as a {@link ListItem}, and the flat path carries only labels.
     */
    private boolean needsItemTree = false;
    /**
     * Whether the author declared depth. Kept apart from {@link #needsItemTree}
     * because the two answer different questions, and only this one decides
     * whose marker depth 0 takes: a nested list resolves every level from the
     * per-depth cascade and {@link #markerFor(int, ListMarker)}, while a flat
     * list's marker is its own — and a list of rich items is still flat.
     */
    private boolean declaredDepth = false;
    private ListMarker marker = ListMarker.bullet();
    private DocumentTextStyle textStyle = DocumentTextStyle.DEFAULT;
    private TextAlign align = TextAlign.LEFT;
    private double lineSpacing = 0.0;
    private double itemSpacing = 0.0;
    private String continuationIndent = "";
    private boolean normalizeMarkers = true;
    private DocumentInsets padding = DocumentInsets.zero();
    private DocumentInsets margin = DocumentInsets.zero();
    private boolean hangingIndent = false;
    private double markerGap = ListNode.DEFAULT_MARKER_GAP;

    /**
     * Creates a list builder.
     */
    public ListBuilder() {
    }

    /**
     * Resolves one scope's entries into items. An item's own marker is kept as
     * given; a task item gets its box; an item at a numbered depth gets the next
     * ordinal of its scope, counted from the scope's start over those items
     * only; any other item takes its depth's marker override, or none, which
     * leaves it to the per-depth cascade.
     *
     * <p>{@code inherited} is the numbering the enclosing scopes set, by absolute
     * depth. The scope's own numbering is relative to the scope and is laid over
     * it, so the nearer builder wins.</p>
     */
    private List<ListItem> resolve(Scope scope,
                                   int depth,
                                   Map<Integer, NumberStyle> inherited,
                                   Map<Integer, ListMarker> overrides) {
        if (scope.entries().isEmpty()) {
            return List.of();
        }
        Map<Integer, NumberStyle> effectiveNumbering = inherited;
        if (!scope.numbering().isEmpty()) {
            effectiveNumbering = new LinkedHashMap<>(inherited);
            for (Map.Entry<Integer, NumberStyle> own : scope.numbering().entrySet()) {
                effectiveNumbering.put(depth + own.getKey(), own.getValue());
            }
        }
        NumberStyle style = effectiveNumbering.get(depth);
        long next = scope.start();
        List<ListItem> out = new ArrayList<>(scope.entries().size());
        for (Entry entry : scope.entries()) {
            ListItem item = entry.item();
            ListMarker effective;
            if (item.marker() != null) {
                effective = item.marker();
            } else if (entry.task() != null) {
                effective = taskMarker(entry.task());
            } else if (style != null) {
                if (next > Integer.MAX_VALUE) {
                    throw new IllegalStateException("list numbering runs past " + Integer.MAX_VALUE
                            + " from start " + scope.start());
                }
                effective = ListMarker.number(style.format(), (int) next++, style.prefix(), style.suffix());
            } else {
                effective = overrides.get(depth);
            }
            List<ListItem> children = resolve(entry.children(), depth + 1, effectiveNumbering, overrides);
            out.add(new ListItem(item.label(), item.runs(), effective, children, item.blocks()));
        }
        return List.copyOf(out);
    }

    private ListMarker taskMarker(boolean checked) {
        return ListMarker.checkbox(checked, textStyle.size() * TASK_BOX_SCALE,
                textStyle.color(), textStyle.color());
    }

    /**
     * One item as authored. {@code item} carries the label, runs, explicit
     * marker and blocks, never children; {@code children} is the item's
     * sub-list; {@code task} is the state of a task box, or {@code null} for an
     * item that is not a task.
     */
    private record Entry(ListItem item, Scope children, Boolean task) {
        static Entry leaf(ListItem item) {
            return new Entry(item, Scope.EMPTY, null);
        }

        static Entry withChildren(ListItem item, ListBuilder childScope) {
            return new Entry(item, childScope.scope(), null);
        }
    }

    /**
     * One level's items as authored, with the first ordinal of its numbered
     * items and the numbering its builder set, by depth relative to the level.
     */
    private record Scope(List<Entry> entries, int start, Map<Integer, NumberStyle> numbering) {
        static final Scope EMPTY = new Scope(List.of(), 1, Map.of());
    }

    /** A snapshot of this builder as one level of an enclosing list. */
    private Scope scope() {
        return new Scope(List.copyOf(entries), start, Map.copyOf(numbering));
    }

    /** How one depth is numbered: the numeral style and the text around it. */
    private record NumberStyle(ListNumberFormat format, String prefix, String suffix) {
    }

    /**
     * Sets the list node name.
     *
     * @param name name used in snapshots and layout graph paths
     * @return this builder
     */
    public ListBuilder name(String name) {
        this.name = name == null ? "" : name;
        return this;
    }

    /**
     * Replaces list items from varargs.
     *
     * @param items item texts
     * @return this builder
     */
    public ListBuilder items(String... items) {
        this.entries.clear();
        if (items != null) {
            for (String item : items) {
                this.entries.add(Entry.leaf(new ListItem(item, null, List.of())));
            }
        }
        return this;
    }

    /**
     * Replaces list items from a collection.
     *
     * @param items item texts
     * @return this builder
     */
    public ListBuilder items(List<String> items) {
        this.entries.clear();
        if (items != null) {
            for (String item : items) {
                this.entries.add(Entry.leaf(new ListItem(item, null, List.of())));
            }
        }
        return this;
    }

    /**
     * Appends one list item.
     *
     * @param item item text
     * @return this builder
     */
    public ListBuilder addItem(String item) {
        this.entries.add(Entry.leaf(new ListItem(item, null, List.of())));
        return this;
    }

    /**
     * Appends one nested list item with the given label and a builder
     * callback that adds the item's children. The callback receives a
     * fresh {@link ListBuilder} scoped to the child level — every
     * {@code addItem(...)} call inside the callback adds a child of
     * this item, and nested {@code addItem(label, body)} calls extend
     * the tree to deeper levels.
     *
     * <p>Switching to nested authoring promotes the list to the nested
     * code path; markers, indentation, and pagination are resolved per
     * depth. Mixing {@link #addItem(String)} (flat) and this method on
     * the same builder is supported — the flat items become depth-0
     * leaves alongside the nested entries.</p>
     *
     * @param label visible label for this item
     * @param body  callback that adds children of this item
     * @return this builder
     */
    public ListBuilder addItem(String label, Consumer<ListBuilder> body) {
        Objects.requireNonNull(body, "body");
        this.needsItemTree = true;
        this.declaredDepth = true;
        ListBuilder childScope = new ListBuilder();
        body.accept(childScope);
        this.entries.add(Entry.withChildren(new ListItem(label, null, List.of()), childScope));
        return this;
    }

    /**
     * Appends one list item whose content is styled in pieces.
     *
     * <p>{@code "Bold label: normal description"} becomes one item rather than a
     * row of two columns pretending to be one. The content is a {@link RichText}
     * — the same inline runs a paragraph is made of, taken by the same builder
     * {@link ParagraphBuilder#rich(Consumer)} takes — so the library has one
     * rich-text model and not a second one for lists.</p>
     *
     * <p>The item lays out on the measured marker geometry:
     * {@link #hangingIndent(boolean)} is required, and the layout says so if it
     * is missing. The marker is measured, {@link #markerGap(double)} applies, and
     * every visual line of the content — the first, the ones it wraps onto, the
     * ones that continue on the next page — starts at one x. A rich item is
     * content whatever its runs draw, so runs of an icon and no text are still a
     * row.</p>
     *
     * <p>Seed the supplied builder with {@link RichText#plain(String)} — not
     * {@code t.text(...)}: {@link RichText#text(String)} is a static factory, so
     * that call compiles but builds a separate, discarded {@code RichText} and
     * leaves this item empty.</p>
     *
     * @param content callback that appends this item's inline runs
     * @return this builder
     * @throws NullPointerException if {@code content} is null
     * @since 2.4.0
     */
    public ListBuilder addItem(Consumer<RichText> content) {
        Objects.requireNonNull(content, "content");
        RichText rich = RichText.empty();
        content.accept(rich);
        this.needsItemTree = true;
        this.entries.add(Entry.leaf(ListItem.ofRuns(rich.runs())));
        return this;
    }

    /**
     * Appends one nested list item whose own content is styled in pieces.
     *
     * <p>{@link #addItem(Consumer)} with children, so a styled label can head a
     * sub-tree.</p>
     *
     * @param content callback that appends this item's inline runs
     * @param body    callback that adds children of this item
     * @return this builder
     * @throws NullPointerException if either callback is null
     * @since 2.4.0
     */
    public ListBuilder addItem(Consumer<RichText> content, Consumer<ListBuilder> body) {
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(body, "body");
        this.needsItemTree = true;
        this.declaredDepth = true;
        RichText rich = RichText.empty();
        content.accept(rich);
        ListBuilder childScope = new ListBuilder();
        body.accept(childScope);
        List<InlineRun> runs = rich.runs();
        this.entries.add(Entry.withChildren(
                new ListItem(InlineRun.plainText(runs), runs, null, List.of()), childScope));
        return this;
    }

    /**
     * Appends one item built in full: its lead content, its marker, the blocks it
     * holds and its sub-items.
     *
     * <p>Everything {@code addItem(...)} can say, and what it cannot — an item of
     * several paragraphs, a table or a code block inside an item:</p>
     *
     * <pre>{@code
     * list.numbered()
     *     .item(i -> i.text("Install")
     *             .blocks(b -> b.addParagraph("Run the installer, then restart."))
     *             .subItems(s -> s.addItem("Windows").addItem("macOS")));
     * }</pre>
     *
     * <p>A new name rather than another {@code addItem} overload: an
     * {@code addItem(Consumer<ListItemBuilder>)} would have the same erasure as
     * {@link #addItem(Consumer)} and could not exist beside it.</p>
     *
     * <p><b>Blocks are not laid out yet.</b> An item's blocks are carried on the
     * built {@link ListItem}, but list layout does not place them in this
     * version, so they reach no output; see {@link ListItem}.</p>
     *
     * @param spec callback that describes the item
     * @return this builder
     * @throws NullPointerException if {@code spec} is null
     * @since 2.6.0
     */
    public ListBuilder item(Consumer<ListItemBuilder> spec) {
        Objects.requireNonNull(spec, "spec");
        ListItemBuilder builder = new ListItemBuilder();
        spec.accept(builder);
        ListItem item = builder.toItem();
        ListBuilder childScope = builder.subItemScope();
        // An item of plain text and nothing else is what addItem(String) adds, and
        // keeps a flat list flat; anything a label cannot carry needs the item tree.
        if (item.isRich() || item.marker() != null || item.hasBlocks()
                || builder.task() != null || childScope != null) {
            this.needsItemTree = true;
        }
        if (childScope != null) {
            this.declaredDepth = true;
            this.entries.add(new Entry(item, childScope.scope(), builder.task()));
        } else {
            this.entries.add(new Entry(item, Scope.EMPTY, builder.task()));
        }
        return this;
    }

    /**
     * Appends one task-list item: a drawn box, ticked or not, and the item's
     * styled content.
     *
     * <p>The box is a {@link ListMarker#checkbox(boolean, double, DocumentColor,
     * DocumentColor) checkbox marker} sized from the list's
     * {@link #textStyle(DocumentTextStyle) text style} — three quarters of its
     * size, in its colour — as the style stands when the list is built. Like
     * every drawn marker it needs {@link #hangingIndent(boolean)}, and the layout
     * says so if it is missing. A task item does not take a number in a
     * {@link #numbered() numbered} list.</p>
     *
     * <p>Seed the supplied builder with {@link RichText#plain(String)}, as for
     * {@link #addItem(Consumer)}.</p>
     *
     * @param checked whether the box is ticked
     * @param content callback that appends the item's inline runs
     * @return this builder
     * @throws NullPointerException if {@code content} is null
     * @since 2.6.0
     */
    public ListBuilder addTask(boolean checked, Consumer<RichText> content) {
        Objects.requireNonNull(content, "content");
        RichText rich = RichText.empty();
        content.accept(rich);
        this.needsItemTree = true;
        this.entries.add(new Entry(ListItem.ofRuns(rich.runs()), Scope.EMPTY, checked));
        return this;
    }

    /**
     * Numbers the top level of the list {@code 1.}, {@code 2.}, {@code 3.}.
     *
     * <p>The same as {@code numbered(ListNumberFormat.DECIMAL, "", ".")}.</p>
     *
     * @return this builder
     * @see #numbered(ListNumberFormat, String, String)
     * @since 2.6.0
     */
    public ListBuilder numbered() {
        return numbered(ListNumberFormat.DECIMAL, "", ".");
    }

    /**
     * Numbers this builder's own level — the top level of the list, or the
     * sub-list a callback was handed this builder for: every item there that has
     * no marker of its own gets {@code prefix}, its ordinal in {@code format}, then
     * {@code suffix} — {@code numbered(LOWER_ALPHA, "(", ")")} draws
     * {@code (a)}, {@code (b)}, {@code (c)}.
     *
     * <p>Ordinals start at {@link #start(int)} (1 unless set) and count only the
     * numbered items, so an item with its own marker, or a
     * {@link #addTask(boolean, Consumer) task}, does not take a number. Each
     * item's marker is worked out when the list is built and is an ordinary
     * {@link ListMarker#number(ListNumberFormat, int, String, String) numbered
     * marker}: the layout draws its text, and its {@link ListMarker#role() role}
     * says it is a number, for a backend that writes the list as its
     * application's own. Every list is numbered on its own: two lists, even
     * adjacent ones, never continue each other's numbers.</p>
     *
     * <p><b>Lay a numbered list out with {@link #hangingIndent(boolean)
     * hangingIndent(true)}.</b> Without it the list takes the older nested
     * layout: the number is a prefix on the item's first line, the lines an item
     * wraps onto start at the list's left edge rather than under its text, and
     * an author-typed marker such as {@code "- "} is kept rather than stripped.
     * With it, every line of an item starts at one x, and the numbered items and
     * {@link #addTask(boolean, Consumer) tasks} at one depth share one marker
     * column, as wide as the widest of their markers anywhere in the list: the
     * text of {@code 9.} and {@code 10.}, or of {@code i)} and {@code iv)},
     * starts at one x, the way a Word list level shares one text position, and
     * their sub-items hang from it. An item with a marker of its own that is
     * neither a number nor a task box keeps a column as wide as that marker.</p>
     *
     * <p>Numbering is this level's marker, so it replaces whatever
     * {@link #marker(ListMarker)} or {@code markerFor(0, …)} set before it, and a
     * later call to either replaces it. Deeper levels are numbered through
     * {@link #numberedFor(int, ListNumberFormat, String, String)}.</p>
     *
     * <p>On a builder handed to a sub-item callback, this numbers that sub-list
     * alone — {@code addItem("Steps", s -> s.numbered().addItem("a"))} is a
     * bullet item holding a numbered sub-list, beside items whose sub-lists stay
     * bulleted — and it wins over numbering the outer builder set for that
     * depth.</p>
     *
     * @param format the numeral style
     * @param prefix text before the numeral; {@code null} reads as none
     * @param suffix text after the numeral; {@code null} reads as none
     * @return this builder
     * @throws NullPointerException if {@code format} is null
     * @since 2.6.0
     */
    public ListBuilder numbered(ListNumberFormat format, String prefix, String suffix) {
        return numberedFor(0, format, prefix, suffix);
    }

    /**
     * Numbers the items at the given depth, as
     * {@link #numbered(ListNumberFormat, String, String)} numbers the top level.
     *
     * <p>Each sub-list counts on its own: the children of every item start
     * again from their scope's {@link #start(int)}, so {@code 1.}, {@code a.},
     * {@code b.}, {@code 2.}, {@code a.}.</p>
     *
     * <p>{@code depth} counts from this builder's own level. On the builder the
     * list is built from, that is the list's depth; on a builder handed to a
     * sub-item callback, depth 0 is that sub-list and depth 1 its children, and
     * what it sets applies to that sub-list's items only, winning over what the
     * outer builder set for the same depths. (Unlike numbering, a sub-item
     * builder's {@link #markerFor(int, ListMarker)} overrides are not read: only
     * the outer builder's are.)</p>
     *
     * <p>A depth is numbered or has a marker override, not both: this replaces a
     * {@code markerFor(depth, …)} set before it, and a later
     * {@code markerFor(depth, …)} replaces this — with {@code null} it clears
     * both.</p>
     *
     * @param depth  zero-based depth (0 = top-level)
     * @param format the numeral style
     * @param prefix text before the numeral; {@code null} reads as none
     * @param suffix text after the numeral; {@code null} reads as none
     * @return this builder
     * @throws IllegalArgumentException when {@code depth} is negative
     * @throws NullPointerException     if {@code format} is null
     * @since 2.6.0
     */
    public ListBuilder numberedFor(int depth, ListNumberFormat format, String prefix, String suffix) {
        if (depth < 0) {
            throw new IllegalArgumentException("depth must be non-negative: " + depth);
        }
        Objects.requireNonNull(format, "format");
        this.markerOverrides.remove(depth);
        this.numbering.put(depth, new NumberStyle(format,
                prefix == null ? "" : prefix, suffix == null ? "" : suffix));
        return this;
    }

    /**
     * Sets the first ordinal of this builder's numbered items: {@code start(7)}
     * numbers them {@code 7.}, {@code 8.}, {@code 9.}.
     *
     * <p>Applies to the items of this builder's own level. A sub-list starts
     * from 1 unless the builder handed to its callback calls {@code start}
     * itself. Without numbering at that level it changes nothing.</p>
     *
     * <p>The list is refused at {@link #build()} with an
     * {@link IllegalStateException} when its numbers would run past
     * {@link Integer#MAX_VALUE}.</p>
     *
     * @param first the first ordinal, zero or more
     * @return this builder
     * @throws IllegalArgumentException when {@code first} is negative
     * @since 2.6.0
     */
    public ListBuilder start(int first) {
        if (first < 0) {
            throw new IllegalArgumentException("start must be non-negative: " + first);
        }
        this.start = first;
        return this;
    }

    /**
     * Overrides the marker used for items at the given depth when no
     * per-item marker is set. Depth 0 is the top-level marker; depth 1
     * is the first nested level, and so on.
     *
     * <p>When unset, depth-0 falls back to {@link #marker(ListMarker)}
     * (default {@code bullet()}), and deeper levels fall back to a
     * built-in cascade ({@code •} → {@code ◦} → {@code ▪} → {@code ·}).
     * This setter wins over the cascade but is overridden by an
     * explicit per-item marker.</p>
     *
     * <p>It also replaces numbering set for that depth by
     * {@link #numberedFor(int, ListNumberFormat, String, String)}, and
     * {@code null} clears that as well.</p>
     *
     * @param depth  zero-based depth (0 = top-level)
     * @param marker marker to render at that depth, or {@code null} to clear an override
     * @return this builder
     * @throws IllegalArgumentException when {@code depth} is negative
     */
    public ListBuilder markerFor(int depth, ListMarker marker) {
        if (depth < 0) {
            throw new IllegalArgumentException("depth must be non-negative: " + depth);
        }
        this.numbering.remove(depth);
        if (marker == null) {
            this.markerOverrides.remove(depth);
        } else {
            this.markerOverrides.put(depth, marker);
        }
        return this;
    }

    /**
     * Sets the list marker.
     *
     * <p>It replaces top-level numbering set before it by {@link #numbered()}.</p>
     *
     * @param marker list marker
     * @return this builder
     */
    public ListBuilder marker(ListMarker marker) {
        this.marker = marker == null ? ListMarker.bullet() : marker;
        this.numbering.remove(0);
        return this;
    }

    /**
     * Sets a custom list marker.
     *
     * @param marker marker text
     * @return this builder
     */
    public ListBuilder marker(String marker) {
        return marker(ListMarker.custom(marker));
    }

    /**
     * Sets a marker that is drawn rather than typed — a coloured disc, an icon,
     * a glyph in a face of its own.
     *
     * <p>The marker is a {@link RichText}, the same inline runs a paragraph and
     * a list item are made of, so {@code m -> m.dot(4, ACCENT)} is a teal disc,
     * {@code m -> m.color("•", ACCENT)} is an accent bullet beside near-black
     * text, and {@code m -> m.svgIcon(icon, 8)} is an icon. A marker's colour is
     * its own here; the text form takes the list's, which is what a design with
     * a coloured mark and dark copy could not say.</p>
     *
     * <p>Drawn or typed, the marker is measured and occupies the marker column:
     * {@link #markerGap(double)} is points of real space after it and every
     * visual line of the item starts at one x. So this needs
     * {@link #hangingIndent(boolean)}, and the layout says so if it is missing —
     * the older layout puts the marker inside the item's text, where a drawing
     * cannot go.</p>
     *
     * <p>Seed the supplied builder with {@link RichText#plain(String)} — not
     * {@code m.text(...)}: {@link RichText#text(String)} is a static factory, so
     * that call compiles but builds a separate, discarded {@code RichText} and
     * leaves the list markerless.</p>
     *
     * <p>This sets the list's marker, which is its depth-0 marker. A drawn marker
     * at a deeper level goes through {@link #markerFor(int, ListMarker)} as
     * {@code markerFor(1, ListMarker.ofRuns(RichText.empty().dot(4, ACCENT).runs()))}
     * — deliberately not a second lambda overload, because
     * {@code markerFor(depth, null)} clears an override and a lambda overload
     * would make that call ambiguous for code that already compiles.</p>
     *
     * @param marker callback that appends the marker's inline runs
     * @return this builder
     * @throws NullPointerException if {@code marker} is null
     * @since 2.4.0
     */
    public ListBuilder marker(Consumer<RichText> marker) {
        Objects.requireNonNull(marker, "marker");
        RichText rich = RichText.empty();
        marker.accept(rich);
        return marker(ListMarker.ofRuns(rich.runs()));
    }


    /**
     * Uses bullet markers.
     *
     * @return this builder
     */
    public ListBuilder bullet() {
        return marker(ListMarker.bullet());
    }

    /**
     * Uses dash markers.
     *
     * @return this builder
     */
    public ListBuilder dash() {
        return marker(ListMarker.dash());
    }

    /**
     * Uses markerless rows.
     *
     * @return this builder
     */
    public ListBuilder noMarker() {
        return marker(ListMarker.none());
    }

    /**
     * Sets list text style with the public canonical style value.
     *
     * @param textStyle list text style
     * @return this builder
     */
    public ListBuilder textStyle(DocumentTextStyle textStyle) {
        this.textStyle = textStyle == null ? DocumentTextStyle.DEFAULT : textStyle;
        return this;
    }

    /**
     * Sets list item alignment.
     *
     * @param align item text alignment
     * @return this builder
     */
    public ListBuilder align(TextAlign align) {
        this.align = align == null ? TextAlign.LEFT : align;
        return this;
    }

    /**
     * Sets spacing between wrapped lines within one item.
     *
     * @param lineSpacing line spacing in points
     * @return this builder
     */
    public ListBuilder lineSpacing(double lineSpacing) {
        this.lineSpacing = lineSpacing;
        return this;
    }

    /**
     * Sets spacing between list items.
     *
     * @param itemSpacing item spacing in points
     * @return this builder
     */
    public ListBuilder itemSpacing(double itemSpacing) {
        this.itemSpacing = itemSpacing;
        return this;
    }

    /**
     * Sets the prefix used only for wrapped continuation lines when the list
     * has no visible marker.
     *
     * @param continuationIndent continuation-line prefix, often a few spaces
     * @return this builder
     */
    public ListBuilder continuationIndent(String continuationIndent) {
        this.continuationIndent = continuationIndent == null ? "" : continuationIndent;
        return this;
    }

    /**
     * Lays the list out as a marker column and a content column, so every
     * visual line of an item — the lines it wraps onto, and the lines that
     * continue on the next page — starts at the same horizontal position, one
     * marker width plus {@link #markerGap(double)} in from the item's own start.
     *
     * <p>Off by default, and this is not a step towards making it the default.
     * Unset, a list renders exactly as it did in v1.4 through 2.3: the marker is
     * a text prefix on the first line and wrapped lines carry a run of spaces
     * measured to clear it, which lands them a fraction of a space width off the
     * first line's text. Setting this replaces that approximation with
     * geometry.</p>
     *
     * <p>Applies to nested lists too — depth, marker and content stay apart
     * instead of being concatenated into one label, so each level resolves its
     * own content origin. Two consequences of that are worth knowing. Because a
     * nested label is no longer carrying a baked-in marker that must survive,
     * {@link #normalizeMarkers(boolean)} applies to it the way it already
     * applies to a flat item, so an author-typed {@code "- "} is stripped from a
     * child label as well. And an item that draws nothing at all — no text and
     * no marker — contributes no row, so its children hang at the level it would
     * have occupied rather than one deeper.</p>
     *
     * <p><b>In DOCX, the top level's column.</b> This is geometry, and the
     * backends that do their own layout — PDF and PPTX — apply it in full. The
     * semantic DOCX export writes a Word paragraph per item and lets Word lay it
     * out: the same paragraphs, the same text, the same nesting. Word positions
     * content at absolute indents and has no way to be told "start the text one
     * marker width plus a gap from here", so the export gives the top level the
     * column the layout set its marker in — the marker's width and the gap — as
     * the list's indent and hanging, or as a tab and a hanging indent where the
     * list is not a Word list. It does so where the gap covers what Word may set
     * the marker wider: a picture, its edges included, or text at its size to the
     * half point, half a point clear — Word setting it in the page's face where
     * the export embeds it, or in a standard face set in the same widths. A list
     * that nests items, a marker made of runs, and a marker the gap does not
     * clear keep stated columns.</p>
     *
     * @param hangingIndent whether items use marker/content geometry
     * @return this builder
     * @since 2.4.0
     */
    public ListBuilder hangingIndent(boolean hangingIndent) {
        this.hangingIndent = hangingIndent;
        return this;
    }

    /**
     * Sets the space between an item's marker and its content, in points.
     *
     * <p>Observed only when {@link #hangingIndent(boolean)} is set. The legacy
     * layout's gap is whatever the marker's own trailing separator measures, and
     * this value does not change it.</p>
     *
     * <p>Real geometry, never spaces. A markerless item takes no gap at all,
     * rather than an unexplained inset.</p>
     *
     * <p>In the semantic DOCX export it sets the top level's marker column, as
     * {@link #hangingIndent(boolean)} describes, where it covers what Word may set
     * the marker wider; it never becomes characters in the text.</p>
     *
     * @param markerGap gap in points; {@code 0} is allowed
     * @return this builder
     * @throws IllegalArgumentException when {@code markerGap} is negative, NaN or infinite
     * @since 2.4.0
     */
    public ListBuilder markerGap(double markerGap) {
        if (markerGap < 0 || Double.isNaN(markerGap) || Double.isInfinite(markerGap)) {
            throw new IllegalArgumentException("markerGap must be finite and non-negative: " + markerGap);
        }
        this.markerGap = markerGap;
        return this;
    }

    /**
     * Sets whether leading raw markers should be stripped from input items.
     *
     * @param normalizeMarkers whether input markers are normalized
     * @return this builder
     */
    public ListBuilder normalizeMarkers(boolean normalizeMarkers) {
        this.normalizeMarkers = normalizeMarkers;
        return this;
    }

    /**
     * Sets list padding with the public canonical spacing value.
     *
     * @param padding padding in points
     * @return this builder
     */
    public ListBuilder padding(DocumentInsets padding) {
        this.padding = padding == null ? DocumentInsets.zero() : padding;
        return this;
    }

    /**
     * Sets list padding from explicit side values.
     *
     * @param top    top padding
     * @param right  right padding
     * @param bottom bottom padding
     * @param left   left padding
     * @return this builder
     */
    public ListBuilder padding(float top, float right, float bottom, float left) {
        return padding(new DocumentInsets(top, right, bottom, left));
    }

    /**
     * Sets list margin with the public canonical spacing value.
     *
     * @param margin margin in points
     * @return this builder
     */
    public ListBuilder margin(DocumentInsets margin) {
        this.margin = margin == null ? DocumentInsets.zero() : margin;
        return this;
    }

    /**
     * Sets list margin from explicit side values.
     *
     * @param top    top margin
     * @param right  right margin
     * @param bottom bottom margin
     * @param left   left margin
     * @return this builder
     */
    public ListBuilder margin(float top, float right, float bottom, float left) {
        return margin(new DocumentInsets(top, right, bottom, left));
    }

    /**
     * Builds the semantic list node.
     *
     * <p>When only {@link #addItem(String)} was used the result is a
     * flat list (back-compat with v1.4 / v1.5). As soon as something is
     * added that a list of labels cannot hold — a nested item via
     * {@link #addItem(String, Consumer)}, a rich item via
     * {@link #addItem(Consumer)}, a {@link #addTask(boolean, Consumer) task},
     * or an {@link #item(Consumer) item} with more than plain text, any of them
     * once — the result is an item tree; flat items added before that become depth-0 leaves
     * alongside the rest, preserving source order. Per-depth marker
     * overrides set via {@link #markerFor(int, ListMarker)} are baked
     * into each item's resolved marker before the node is sealed.</p>
     *
     * <p>Numbering is resolved here too: a list whose top level is
     * {@link #numbered() numbered} is an item tree, since a list of labels has
     * one marker for all of them, and every numbered item gets its own numbered
     * marker. So do task boxes, sized
     * from the text style as it stands now.</p>
     *
     * @return list node
     */
    public ListNode build() {
        if (!needsItemTree && !numbering.containsKey(0)) {
            // Back-compat flat path. node.items() carries the labels
            // and node.nestedItems() is empty; rendering matches the
            // v1.4 / v1.5 flat-list behaviour exactly.
            List<String> flatLabels = new ArrayList<>(entries.size());
            for (Entry entry : entries) {
                flatLabels.add(entry.item().label());
            }
            return new ListNode(
                    name,
                    List.copyOf(flatLabels),
                    List.of(),
                    marker,
                    textStyle,
                    align,
                    lineSpacing,
                    itemSpacing,
                    continuationIndent,
                    normalizeMarkers,
                    padding,
                    margin,
                    hangingIndent,
                    markerGap);
        }
        // Nested path. Source order across flat and nested entries is
        // preserved because both flow through the unified `items` list.
        // A flat list's marker is its own, whether its items are strings or
        // runs. Only a list whose author declared depth hands depth 0 to the
        // per-depth cascade — that is the nested contract, and markerFor(0, …)
        // is how it is overridden. Without this a dashed list would render one
        // bullet the moment one of its items needed styling.
        Map<Integer, ListMarker> effectiveOverrides = markerOverrides;
        if (!declaredDepth) {
            effectiveOverrides = new LinkedHashMap<>(markerOverrides);
            effectiveOverrides.putIfAbsent(0, marker);
        }
        List<ListItem> resolved = resolve(scope(), 0, Map.of(), effectiveOverrides);
        return new ListNode(
                name,
                List.of(),
                resolved,
                marker,
                textStyle,
                align,
                lineSpacing,
                itemSpacing,
                continuationIndent,
                normalizeMarkers,
                padding,
                margin,
                hangingIndent,
                markerGap);
    }

    /**
     * Returns the per-depth marker overrides set on this builder, used
     * by the layout pipeline to resolve item markers when no per-item
     * override is set.
     *
     * @return map of depth → marker overrides
     */
    public Map<Integer, ListMarker> markerOverrides() {
        return Map.copyOf(markerOverrides);
    }
}

/**
 * Builder for semantic images.
 */
