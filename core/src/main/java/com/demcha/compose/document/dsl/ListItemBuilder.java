package com.demcha.compose.document.dsl;

import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.node.InlineRun;
import com.demcha.compose.document.node.ListItem;
import com.demcha.compose.document.node.ListMarker;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Builder for one list item: its lead content, its marker, the blocks it holds
 * and its sub-items.
 *
 * <p>Reached through {@link ListBuilder#item(Consumer)}. Each setter of the
 * lead content and of the marker replaces what an earlier call set — the last
 * of {@link #text(String)} and {@link #rich(Consumer)} is the content, the last
 * of {@link #marker(ListMarker)} and {@link #checked(boolean)} is the marker —
 * while {@link #blocks(Consumer)} and {@link #subItems(Consumer)} add to what
 * earlier calls added.</p>
 *
 * @author Artem Demchyshyn
 * @since 2.6.0
 */
public final class ListItemBuilder {
    private String label = "";
    private List<InlineRun> runs = List.of();
    private ListMarker marker;
    private Boolean task;
    private final List<DocumentNode> blocks = new ArrayList<>();
    private ListBuilder subItems;

    ListItemBuilder() {
    }

    /**
     * Sets the item's content to plain text.
     *
     * @param label visible item text; {@code null} reads as empty
     * @return this builder
     * @since 2.6.0
     */
    public ListItemBuilder text(String label) {
        this.label = label == null ? "" : label;
        this.runs = List.of();
        return this;
    }

    /**
     * Sets the item's content to styled runs — the same {@link RichText} a
     * paragraph and {@link ListBuilder#addItem(Consumer)} take.
     *
     * <p>Seed the supplied builder with {@link RichText#plain(String)}, not
     * {@code t.text(...)}, which is a static factory and leaves this item
     * empty.</p>
     *
     * @param content callback that appends the item's inline runs
     * @return this builder
     * @throws NullPointerException if {@code content} is null
     * @since 2.6.0
     */
    public ListItemBuilder rich(Consumer<RichText> content) {
        Objects.requireNonNull(content, "content");
        RichText rich = RichText.empty();
        content.accept(rich);
        this.runs = rich.runs();
        this.label = InlineRun.plainText(this.runs);
        return this;
    }

    /**
     * Gives the item a marker of its own. An item with its own marker keeps it
     * whatever its depth would give it: it is never renumbered, and it does not
     * take a number from a {@link ListBuilder#numbered() numbered} level.
     *
     * @param marker the item's marker, or {@code null} to take its depth's
     * @return this builder
     * @since 2.6.0
     */
    public ListItemBuilder marker(ListMarker marker) {
        this.marker = marker;
        this.task = null;
        return this;
    }

    /**
     * Makes the item a task: its marker is a drawn box, ticked or not, sized
     * from the list's text style as {@link ListBuilder#addTask(boolean, Consumer)}
     * sizes it.
     *
     * @param checked whether the box is ticked
     * @return this builder
     * @since 2.6.0
     */
    public ListItemBuilder checked(boolean checked) {
        this.task = checked;
        this.marker = null;
        return this;
    }

    /**
     * Adds blocks the item holds after its lead content — paragraphs, tables,
     * code, a separate list — with the vocabulary of any flow:
     * {@code b -> b.addParagraph("…").addTable(…)}.
     *
     * <p>A list added here is a list of its own, numbered on its own; a
     * sub-list of this list goes in {@link #subItems(Consumer)}. Only the blocks
     * the callback adds are kept: settings of the section itself — its padding,
     * spacing, fill or keep rules — are not, since the blocks sit in the item and
     * not in a section.</p>
     *
     * <p><b>Not laid out yet.</b> The blocks are carried on the built
     * {@link ListItem}, but list layout does not place them in this version, so
     * they reach no output.</p>
     *
     * @param body callback that adds the blocks
     * @return this builder
     * @throws NullPointerException if {@code body} is null
     * @since 2.6.0
     */
    public ListItemBuilder blocks(Consumer<SectionBuilder> body) {
        Objects.requireNonNull(body, "body");
        SectionBuilder section = new SectionBuilder();
        body.accept(section);
        this.blocks.addAll(section.build().children());
        return this;
    }

    /**
     * Adds sub-items: the next level of the same list. The callback receives a
     * {@link ListBuilder} scoped to that level, as
     * {@link ListBuilder#addItem(String, Consumer)} gives one; its
     * {@link ListBuilder#numbered()} numbers this sub-list and its
     * {@link ListBuilder#start(int)} sets where the sub-list's numbers start.
     *
     * @param body callback that adds the sub-items
     * @return this builder
     * @throws NullPointerException if {@code body} is null
     * @since 2.6.0
     */
    public ListItemBuilder subItems(Consumer<ListBuilder> body) {
        Objects.requireNonNull(body, "body");
        if (this.subItems == null) {
            this.subItems = new ListBuilder();
        }
        body.accept(this.subItems);
        return this;
    }

    /** The item without children; the owning list resolves its sub-items and marker. */
    ListItem toItem() {
        return new ListItem(label, runs, marker, List.of(), blocks);
    }

    /** The sub-item scope, or {@code null} when {@link #subItems(Consumer)} was never called. */
    ListBuilder subItemScope() {
        return subItems;
    }

    /** The task box state, or {@code null} for an item that is not a task. */
    Boolean task() {
        return task;
    }
}
