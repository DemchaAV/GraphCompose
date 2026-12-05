package com.demcha.compose.document.dsl;

import com.demcha.compose.document.node.InlineTextRun;
import com.demcha.compose.document.node.ListItem;
import com.demcha.compose.document.node.ListMarker;
import com.demcha.compose.document.node.ListNode;
import com.demcha.compose.document.node.ListNumberFormat;
import com.demcha.compose.document.node.ParagraphNode;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentTextStyle;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * One item described in full: lead content, marker, the blocks it holds and its sub-items.
 */
class ListItemBuilderTest {

    private static ListItem only(ListBuilder builder) {
        return builder.build().nestedItems().get(0);
    }

    @Test
    void anItemOfPlainTextKeepsAFlatListFlatAsAddItemDoes() {
        ListNode viaItem = new ListBuilder().dash().item(i -> i.text("Install")).addItem("Run").build();
        ListNode viaAddItem = new ListBuilder().dash().addItem("Install").addItem("Run").build();

        assertThat(viaItem.items()).containsExactly("Install", "Run");
        assertThat(viaItem.nestedItems()).isEmpty();
        assertThat(viaItem).isEqualTo(viaAddItem);
    }

    @Test
    void anItemWithMoreThanPlainTextMakesTheListAnItemTree() {
        ListItem item = only(new ListBuilder().item(i -> i.text("Install").blocks(b -> b.addParagraph("p"))));

        assertThat(item.label()).isEqualTo("Install");
        assertThat(item.runs()).isEmpty();
        assertThat(item.children()).isEmpty();
        assertThat(item.marker()).as("a flat list's own marker").isEqualTo(ListMarker.bullet());
        assertThat(new ListBuilder().item(i -> i.text("a").marker(ListMarker.dash())).build().nestedItems())
                .hasSize(1);
        assertThat(new ListBuilder().item(i -> i.text("a").checked(true)).build().nestedItems()).hasSize(1);
    }

    @Test
    void absentTextReadsAsEmptyAndAnEmptySpecIsAnEmptyItem() {
        assertThat(new ListBuilder().item(i -> i.text(null)).build().items()).containsExactly("");
        assertThat(new ListBuilder().item(i -> { }).build().items()).containsExactly("");
    }

    @Test
    void richContentIsRunsReadingAsTheirText() {
        ListItem item = only(new ListBuilder().item(i -> i.rich(t -> t.bold("Label:").plain(" text"))));

        assertThat(item.label()).isEqualTo("Label: text");
        assertThat(item.runs()).hasSize(2).allMatch(InlineTextRun.class::isInstance);
        assertThat(item.isRich()).isTrue();
    }

    @Test
    void theLastOfTextAndRichIsTheContent() {
        assertThat(new ListBuilder().item(i -> i.rich(t -> t.plain("rich")).text("plain")).build().items())
                .as("plain text in the end: no runs left, so the list stays flat").containsExactly("plain");
        assertThat(only(new ListBuilder().item(i -> i.text("plain").rich(t -> t.plain("rich")))).label())
                .isEqualTo("rich");
    }

    @Test
    void blocksAreTheFlowVocabularyInOrderAndAddUp() {
        ListItem item = only(new ListBuilder().item(i -> i.text("Lead")
                .blocks(b -> b.addParagraph("first").addParagraph("second"))
                .blocks(b -> b.addList(l -> l.items("own list")))));

        assertThat(item.hasBlocks()).isTrue();
        assertThat(item.blocks()).hasSize(3);
        assertThat(item.blocks().get(0)).isInstanceOf(ParagraphNode.class);
        assertThat(((ParagraphNode) item.blocks().get(1)).text()).isEqualTo("second");
        assertThat(item.blocks().get(2)).as("a list in blocks is a list of its own").isInstanceOf(ListNode.class);
        assertThat(item.children()).isEmpty();
    }

    @Test
    void subItemsAreTheNextLevelOfTheSameListAndAddUp() {
        ListNode node = new ListBuilder().numbered()
                .numberedFor(1, ListNumberFormat.LOWER_ALPHA, "", ")")
                .item(i -> i.text("Install")
                        .subItems(s -> s.addItem("Windows"))
                        .subItems(s -> s.addItem("macOS")))
                .build();

        ListItem install = node.nestedItems().get(0);
        assertThat(install.children()).extracting(ListItem::label).containsExactly("Windows", "macOS");
        assertThat(install.children()).extracting(c -> c.marker().value()).containsExactly("a) ", "b) ");
    }

    @Test
    void subItemsDeclareDepthAsAddItemWithABodyDoes() {
        ListItem item = only(new ListBuilder().dash().item(i -> i.text("a").subItems(s -> s.addItem("x"))));
        ListItem viaAddItem = only(new ListBuilder().dash().addItem("a", s -> s.addItem("x")));

        assertThat(item.marker()).as("depth 0 goes to the cascade, as for addItem(label, body)")
                .isEqualTo(viaAddItem.marker()).isNull();
        assertThat(item.children()).isEqualTo(viaAddItem.children());
    }

    @Test
    void blocksAloneDoNotDeclareDepth() {
        ListItem item = only(new ListBuilder().dash().item(i -> i.text("a").blocks(b -> b.addParagraph("p"))));

        assertThat(item.marker()).isEqualTo(ListMarker.dash());
    }

    @Test
    void anOwnMarkerIsKept() {
        assertThat(only(new ListBuilder().item(i -> i.text("a").marker(ListMarker.custom("→")))).marker())
                .isEqualTo(ListMarker.custom("→"));
        // A task beside it makes the list an item tree, so the item's resolved marker is visible.
        ListItem cleared = new ListBuilder().dash().addTask(true, t -> t.plain("t"))
                .item(i -> i.text("a").marker(ListMarker.custom("x")).marker(null))
                .build().nestedItems().get(1);
        assertThat(cleared.marker()).as("null takes the depth's marker").isEqualTo(ListMarker.dash());
    }

    @Test
    void checkedMakesATaskSizedFromTheListsTextStyle() {
        DocumentColor ink = DocumentColor.rgb(1, 2, 3);
        ListItem item = only(new ListBuilder()
                .textStyle(DocumentTextStyle.builder().size(8).color(ink).build())
                .item(i -> i.text("done").checked(true)));

        assertThat(item.marker()).isEqualTo(ListMarker.checkbox(true, 6, ink, ink));
        assertThat(item.marker().isCheckbox()).isTrue();
    }

    @Test
    void theLastOfMarkerAndCheckedIsTheMarker() {
        assertThat(only(new ListBuilder().item(i -> i.text("a").checked(true).marker(ListMarker.dash()))).marker())
                .isEqualTo(ListMarker.dash());
        assertThat(only(new ListBuilder().item(i -> i.text("a").marker(ListMarker.dash()).checked(false)))
                .marker().isCheckbox()).isTrue();
    }

    @Test
    void anItemWithBlocksSurvivesNestingIntact() {
        ListNode node = new ListBuilder()
                .addItem("parent", sub -> sub.item(i -> i.text("child").blocks(b -> b.addParagraph("p"))))
                .build();

        assertThat(node.nestedItems().get(0).children().get(0).blocks()).hasSize(1);
    }

    @Test
    void nullCallbacksAreRefused() {
        assertThatThrownBy(() -> new ListBuilder().item(null))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("spec");
        assertThatThrownBy(() -> new ListBuilder().item(i -> i.rich(null)))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("content");
        assertThatThrownBy(() -> new ListBuilder().item(i -> i.blocks(null)))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("body");
        assertThatThrownBy(() -> new ListBuilder().item(i -> i.subItems(null)))
                .isInstanceOf(NullPointerException.class).hasMessageContaining("body");
    }
}
