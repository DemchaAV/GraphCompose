package com.demcha.compose.document.api;

import com.demcha.compose.document.dsl.ParagraphBuilder;
import com.demcha.compose.document.dsl.SectionBuilder;
import com.demcha.compose.document.dsl.TableBuilder;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.node.PageReferenceNode;
import com.demcha.compose.document.node.TableNode;
import com.demcha.compose.document.node.TextAlign;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.document.table.DocumentTableCell;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Whether a document holds a page reference decides whether its layout is compiled more
 * than once: only then does the layout resolver feed the anchors' pages back for the
 * references to print. A reference the walk misses keeps its placeholder, so the walk has
 * to reach every node the layout lays out — a table's composed cells included, which hold
 * their node in {@link DocumentTableCell#content()} rather than in
 * {@link DocumentNode#children()}.
 *
 * <p>The lean core opens no session (it carries no font metrics), so the walk is asserted
 * directly here; that the resolved number reaches the page is asserted against a live
 * session in the qa suite.</p>
 */
class PageReferenceDetectionTest {

    @Test
    void aReferenceInAComposedTableCellIsFound() {
        TableNode table = new TableBuilder().autoColumns(2)
                .rowCells(DocumentTableCell.text("Chapter 2"), DocumentTableCell.node(reference("chapter2")))
                .build();

        assertThat(DocumentSession.containsPageReference(List.of(table))).isTrue();
    }

    @Test
    void aReferenceInACellOfATableThatSitsInACellIsFound() {
        TableNode inner = new TableBuilder().autoColumns(1)
                .rowCells(DocumentTableCell.node(reference("chapter2")))
                .build();
        TableNode outer = new TableBuilder().autoColumns(2)
                .rowCells(DocumentTableCell.text("Contents"), DocumentTableCell.node(inner))
                .build();

        assertThat(DocumentSession.containsPageReference(List.of(outer))).isTrue();
    }

    @Test
    void aReferenceInAContainerInACellIsFound() {
        TableNode table = new TableBuilder().autoColumns(1)
                .rowCells(DocumentTableCell.node(new SectionBuilder()
                        .addParagraph("See page")
                        .add(reference("chapter2"))
                        .build()))
                .build();

        assertThat(DocumentSession.containsPageReference(List.of(table))).isTrue();
    }

    @Test
    void aReferenceInATableInsideAContainerIsFound() {
        TableNode table = new TableBuilder().autoColumns(1)
                .rowCells(DocumentTableCell.node(reference("chapter2")))
                .build();
        DocumentNode section = new SectionBuilder().addParagraph("Contents").add(table).build();

        assertThat(DocumentSession.containsPageReference(List.of(section))).isTrue();
    }

    @Test
    void aReferenceInALaterRowOrInAHeaderRowIsFound() {
        TableNode inALaterRow = new TableBuilder().autoColumns(2)
                .rowCells(DocumentTableCell.text("One"), DocumentTableCell.text("1"))
                .rowCells(DocumentTableCell.text("Two"), DocumentTableCell.node(reference("two")))
                .build();
        TableNode inTheHeader = new TableBuilder().autoColumns(1)
                .headerCells(DocumentTableCell.node(reference("two")))
                .repeatHeader()
                .row("body")
                .build();

        assertThat(DocumentSession.containsPageReference(List.of(inALaterRow))).isTrue();
        assertThat(DocumentSession.containsPageReference(List.of(inTheHeader))).isTrue();
    }

    @Test
    void aTableWithoutAReferenceInItsCellsIsNotCounted() {
        TableNode table = new TableBuilder().autoColumns(2)
                .rowCells(DocumentTableCell.text("Chapter 2"),
                        DocumentTableCell.node(new ParagraphBuilder().text("no reference").anchor("chapter2").build()))
                .rowCells(DocumentTableCell.node(new TableBuilder().autoColumns(1).row("nested").build()),
                        DocumentTableCell.node(new SectionBuilder().addParagraph("plain").build()))
                .build();

        assertThat(DocumentSession.containsPageReference(List.of(table))).isFalse();
    }

    @Test
    void referencesOutsideTablesAreFoundAsBefore() {
        assertThat(DocumentSession.containsPageReference(List.of(reference("a")))).isTrue();
        assertThat(DocumentSession.containsPageReference(
                List.of(new SectionBuilder().addParagraph("See").add(reference("a")).build()))).isTrue();
        assertThat(DocumentSession.containsPageReference(
                List.of(new SectionBuilder().addParagraph("No reference").build()))).isFalse();
        assertThat(DocumentSession.containsPageReference(List.of())).isFalse();
    }

    private static PageReferenceNode reference(String anchor) {
        return new PageReferenceNode(anchor, DocumentTextStyle.DEFAULT, TextAlign.RIGHT);
    }
}
