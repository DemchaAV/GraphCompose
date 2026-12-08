package com.demcha.compose.document.dsl;

import com.demcha.compose.document.node.ListItem;
import com.demcha.compose.document.node.ListMarker;
import com.demcha.compose.document.node.ListMarkerRole;
import com.demcha.compose.document.node.ListNode;
import com.demcha.compose.document.node.ListNumberFormat;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentTextStyle;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A numbered list is resolved when it is built: every numbered item gets a marker that draws its
 * own number and carries it as its role, counted per scope from that scope's start.
 */
class ListBuilderNumberingTest {

    private static List<String> markers(List<ListItem> items) {
        return items.stream().map(item -> item.marker() == null ? null : item.marker().value()).toList();
    }

    @Test
    void numberedNumbersTheTopLevelFromOne() {
        ListNode node = new ListBuilder().numbered().addItem("a").addItem("b").addItem("c").build();

        assertThat(node.items()).as("a numbered list is an item tree").isEmpty();
        assertThat(markers(node.nestedItems())).containsExactly("1. ", "2. ", "3. ");
        assertThat(node.nestedItems().get(2).marker().role())
                .isEqualTo(new ListMarkerRole.Number(ListNumberFormat.DECIMAL, 3, "", "."));
        assertThat(node.nestedItems()).extracting(ListItem::label).containsExactly("a", "b", "c");
    }

    @Test
    void startSetsTheFirstNumber() {
        ListNode node = new ListBuilder().numbered().start(7).items("a", "b", "c").build();

        assertThat(markers(node.nestedItems())).containsExactly("7. ", "8. ", "9. ");
    }

    @Test
    void startMayBeZeroAndNeverNegative() {
        assertThat(markers(new ListBuilder().numbered().start(0).items("a", "b").build().nestedItems()))
                .containsExactly("0. ", "1. ");
        assertThatThrownBy(() -> new ListBuilder().start(-1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aFormatAndAffixesShapeTheNumber() {
        ListNode node = new ListBuilder().numbered(ListNumberFormat.LOWER_ALPHA, "(", ")")
                .items("a", "b").build();

        assertThat(markers(node.nestedItems())).containsExactly("(a) ", "(b) ");
        assertThat(new ListBuilder().numbered(ListNumberFormat.UPPER_ROMAN, null, null)
                .items("a", "b").build().nestedItems())
                .extracting(item -> item.marker().value())
                .containsExactly("I ", "II ");
    }

    @Test
    void everySubListCountsOnItsOwnFromItsScopesStart() {
        ListNode node = new ListBuilder()
                .numbered()
                .numberedFor(1, ListNumberFormat.LOWER_ALPHA, "", ".")
                .addItem("one", sub -> sub.addItem("x").addItem("y"))
                .addItem("two", sub -> sub.start(3).addItem("x").addItem("y"))
                .build();

        List<ListItem> top = node.nestedItems();
        assertThat(markers(top)).containsExactly("1. ", "2. ");
        assertThat(markers(top.get(0).children())).containsExactly("a. ", "b. ");
        assertThat(markers(top.get(1).children())).as("a sub-list's own start").containsExactly("c. ", "d. ");
    }

    @Test
    void aDepthWithoutNumberingKeepsItsCascade() {
        ListNode node = new ListBuilder()
                .numbered()
                .addItem("one", sub -> sub.addItem("x"))
                .build();

        assertThat(node.nestedItems().get(0).marker().isNumbered()).isTrue();
        assertThat(node.nestedItems().get(0).children().get(0).marker())
                .as("left to the per-depth cascade, as before").isNull();
    }

    @Test
    void anItemWithItsOwnMarkerOrATaskTakesNoNumber() {
        ListNode node = new ListBuilder()
                .numbered()
                .addItem("a")
                .item(i -> i.text("note").marker(ListMarker.dash()))
                .addTask(true, t -> t.plain("done"))
                .addItem("b")
                .build();

        assertThat(markers(node.nestedItems())).containsExactly("1. ", "- ", "☑ ", "2. ");
    }

    @Test
    void anExplicitNumberedMarkerIsNeverRenumbered() {
        ListNode node = new ListBuilder()
                .numbered()
                .item(i -> i.text("seventh").marker(ListMarker.decimal(7)))
                .addItem("next")
                .build();

        assertThat(markers(node.nestedItems())).containsExactly("7. ", "1. ");
    }

    @Test
    void theLastOfMarkerAndNumberingWinsAtADepth() {
        assertThat(markers(new ListBuilder().numbered().dash().items("a").build().nestedItems()))
                .as("marker after numbered: no numbering, so the flat path").isEmpty();
        assertThat(new ListBuilder().numbered().dash().items("a").build().items()).containsExactly("a");
        assertThat(markers(new ListBuilder().dash().numbered().items("a").build().nestedItems()))
                .containsExactly("1. ");
        assertThat(markers(new ListBuilder().numbered().markerFor(0, ListMarker.dash())
                .addItem("a", sub -> sub.addItem("x")).build().nestedItems()))
                .containsExactly("- ");
        assertThat(markers(new ListBuilder().markerFor(0, ListMarker.dash()).numbered()
                .addItem("a", sub -> sub.addItem("x")).build().nestedItems()))
                .containsExactly("1. ");
    }

    @Test
    void numberingReplacesTheDepthsMarkerOverrideAndNullClearsBoth() {
        ListBuilder builder = new ListBuilder().markerFor(1, ListMarker.dash())
                .numberedFor(1, ListNumberFormat.DECIMAL, "", ")");
        assertThat(builder.markerOverrides()).doesNotContainKey(1);

        ListNode cleared = builder.markerFor(1, null)
                .addItem("a", sub -> sub.addItem("x")).build();
        assertThat(cleared.nestedItems().get(0).children().get(0).marker()).isNull();
        assertThat(builder.markerOverrides()).isEmpty();
    }

    @Test
    void numberedForRefusesANegativeDepthAndAMissingFormat() {
        assertThatThrownBy(() -> new ListBuilder().numberedFor(-1, ListNumberFormat.DECIMAL, "", "."))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ListBuilder().numberedFor(0, null, "", "."))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new ListBuilder().numbered(null, "", "."))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void startAloneChangesNothing() {
        ListNode node = new ListBuilder().start(5).items("a", "b").build();

        assertThat(node.items()).as("still the flat list").containsExactly("a", "b");
        assertThat(node.nestedItems()).isEmpty();
    }

    @Test
    void aListThatUsesNoneOfThisBuildsAsBefore() {
        ListNode flat = new ListBuilder().dash().items("a", "b").build();
        assertThat(flat.items()).containsExactly("a", "b");
        assertThat(flat.nestedItems()).isEmpty();

        ListNode nested = new ListBuilder().markerFor(1, ListMarker.dash())
                .addItem("a", sub -> sub.addItem("x")).build();
        ListItem a = nested.nestedItems().get(0);
        assertThat(a.marker()).isNull();
        assertThat(a.blocks()).isEmpty();
        assertThat(a.children().get(0).marker()).isEqualTo(ListMarker.dash());
        assertThat(a.children().get(0).marker().role()).isNull();
    }

    @Test
    void separateListsNumberSeparately() {
        ListNode first = new ListBuilder().numbered().items("a", "b").build();
        ListNode second = new ListBuilder().numbered().items("c").build();

        assertThat(markers(first.nestedItems())).containsExactly("1. ", "2. ");
        assertThat(markers(second.nestedItems())).containsExactly("1. ");
    }

    @Test
    void aTaskBoxIsSizedFromTheTextStyleTheListIsBuiltWith() {
        DocumentColor ink = DocumentColor.rgb(40, 50, 60);
        ListBuilder builder = new ListBuilder().addTask(false, t -> t.plain("todo"));
        // The style is set after the task was added: the box takes the style the list is built with.
        builder.textStyle(DocumentTextStyle.builder().size(12).color(ink).build());

        ListItem task = builder.build().nestedItems().get(0);

        assertThat(task.label()).isEqualTo("todo");
        assertThat(task.marker()).isEqualTo(ListMarker.checkbox(false, 9, ink, ink));
        assertThat(task.marker().role()).isEqualTo(new ListMarkerRole.Checkbox(false));
    }

    @Test
    void aSubListBuilderNumbersItsOwnSubListAlone() {
        ListNode node = new ListBuilder()
                .addItem("Steps", s -> s.numbered().addItem("a").addItem("b"))
                .addItem("Other", s -> s.addItem("x"))
                .item(i -> i.text("More").subItems(s -> s.numbered(ListNumberFormat.UPPER_ALPHA, "", ")")
                        .start(3).addItem("c")))
                .build();

        List<ListItem> top = node.nestedItems();
        assertThat(markers(top.get(0).children())).containsExactly("1. ", "2. ");
        assertThat(markers(top.get(1).children())).as("a sibling sub-list stays bulleted").containsExactly((String) null);
        assertThat(markers(top.get(2).children())).containsExactly("C) ");
    }

    @Test
    void aSubListBuildersNumberingWinsAndCountsDepthFromItsOwnLevel() {
        ListNode node = new ListBuilder()
                .numberedFor(1, ListNumberFormat.LOWER_ALPHA, "", ".")
                .addItem("one", s -> s.numbered(ListNumberFormat.LOWER_ROMAN, "", ")")
                        .numberedFor(1, ListNumberFormat.DECIMAL, "(", ")")
                        .addItem("x", g -> g.addItem("deep")))
                .addItem("two", s -> s.addItem("y", g -> g.addItem("deep")))
                .build();

        ListItem one = node.nestedItems().get(0);
        ListItem two = node.nestedItems().get(1);
        assertThat(markers(one.children())).as("the sub-list builder wins").containsExactly("i) ");
        assertThat(markers(one.children().get(0).children())).as("its depth 1 is the list's depth 2")
                .containsExactly("(1) ");
        assertThat(markers(two.children())).as("the outer builder's depth 1").containsExactly("a. ");
        assertThat(two.children().get(0).children().get(0).marker()).as("nothing set for depth 2 here").isNull();
    }

    @Test
    void aTaskInsideANumberedSubListTakesNoNumber() {
        ListNode node = new ListBuilder()
                .addItem("Plan", s -> s.numbered().addItem("a").addTask(false, t -> t.plain("todo")).addItem("b"))
                .build();

        assertThat(markers(node.nestedItems().get(0).children())).containsExactly("1. ", "☐ ", "2. ");
    }

    @Test
    void numberingDeeperThanTheListLeavesAFlatListFlat() {
        ListNode node = new ListBuilder().numberedFor(3, ListNumberFormat.DECIMAL, "", ".").items("a").build();

        assertThat(node.items()).containsExactly("a");
        assertThat(node.nestedItems()).isEmpty();
    }

    @Test
    void numbersThatWouldRunPastIntegerMaxValueAreRefusedAtBuild() {
        assertThat(markers(new ListBuilder().numbered().start(Integer.MAX_VALUE).items("last").build().nestedItems()))
                .containsExactly(Integer.MAX_VALUE + ". ");
        ListBuilder overflowing = new ListBuilder().numbered().start(Integer.MAX_VALUE).items("last", "one too many");

        assertThatThrownBy(overflowing::build)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(String.valueOf(Integer.MAX_VALUE));
    }

    @Test
    void addTaskNeedsContent() {
        assertThatThrownBy(() -> new ListBuilder().addTask(true, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("content");
    }
}
