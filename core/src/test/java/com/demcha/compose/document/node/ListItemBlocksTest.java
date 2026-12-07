package com.demcha.compose.document.node;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A list item holds blocks after its lead content, and an item built the way items were built
 * before holds none.
 */
class ListItemBlocksTest {

    private static final DocumentNode SPACER = new SpacerNode("Gap", 10, 4, null, null);

    @Test
    void anItemCarriesItsBlocksInOrder() {
        DocumentNode second = new SpacerNode("Second", 1, 1, null, null);
        ListItem item = new ListItem("Lead", List.of(), null, List.of(), List.of(SPACER, second));

        assertThat(item.blocks()).containsExactly(SPACER, second);
        assertThat(item.hasBlocks()).isTrue();
        assertThat(item.isLeaf()).as("blocks are not children").isTrue();
    }

    @Test
    void theOlderConstructorsBuildAnItemWithoutBlocks() {
        ListItem four = new ListItem("Lead", List.of(), ListMarker.dash(), List.of());
        ListItem three = new ListItem("Lead", ListMarker.dash(), List.of());

        assertThat(four.blocks()).isEmpty();
        assertThat(four.hasBlocks()).isFalse();
        assertThat(three).isEqualTo(four);
        assertThat(four).isEqualTo(new ListItem("Lead", List.of(), ListMarker.dash(), List.of(), List.of()));
        assertThat(ListItem.of("x").blocks()).isEmpty();
        assertThat(ListItem.ofRuns(List.of()).blocks()).isEmpty();
    }

    @Test
    void absentBlocksReadAsNone() {
        ListItem item = new ListItem("Lead", null, null, null, null);

        assertThat(item.blocks()).isEmpty();
        assertThat(item.hasBlocks()).isFalse();
    }

    @Test
    void aNullBlockIsRefused() {
        List<DocumentNode> withNull = Arrays.asList(SPACER, null);

        assertThatThrownBy(() -> new ListItem("Lead", List.of(), null, List.of(), withNull))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void theBlocksAreCopiedNotShared() {
        List<DocumentNode> source = new ArrayList<>(List.of(SPACER));
        ListItem item = new ListItem("Lead", List.of(), null, List.of(), source);

        source.add(SPACER);

        assertThat(item.blocks()).hasSize(1);
        assertThatThrownBy(() -> item.blocks().add(SPACER))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
