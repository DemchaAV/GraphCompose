package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.PlacedNode;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.table.DocumentTableColumn;
import com.demcha.compose.document.templates.data.PrintedLetters.Letter;
import com.demcha.compose.document.templates.data.VisibleText.Fault;
import com.demcha.compose.document.templates.data.VisibleText.Finding;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.awt.geom.Rectangle2D;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * {@link VisibleText} finds the faults that were put into small documents, by their names and at their letters, and
 * finds nothing in the same documents without them.
 */
class VisibleTextTest {

    @ParameterizedTest
    @EnumSource
    void aPlantedFaultIsFoundAtItsLettersAndNothingElseIs(PlantedDocument planted) throws Exception {
        assertThat(faults(planted.drawn(true))).isEqualTo(planted.faults());
    }

    @ParameterizedTest
    @EnumSource
    void theSameDocumentWithoutTheFaultIsRight(PlantedDocument planted) throws Exception {
        assertThat(faults(planted.drawn(false))).isEmpty();
    }

    @Test
    void aTextThePdfDoesNotDrawIsNotWhereTheLayoutHasIt() throws Exception {
        DrawnDocument both = PlantedDocument.drawn(page -> page.add(PlantedDocument.text("Paid by", DocumentColor.BLACK))
                .add(PlantedDocument.text("card", DocumentColor.BLACK)));
        DrawnDocument first = PlantedDocument.drawn(page -> page.add(PlantedDocument.text("Paid by", DocumentColor.BLACK)));

        assertThat(faults(new DrawnDocument(both.layout(), first.pdf()))).isEqualTo(Map.of(Fault.NOT_IN_THE_LAYOUT, "c"));
    }

    @Test
    void aCellsTextIsHeldToItsCell() throws Exception {
        assertThat(faults(new DrawnDocument(cells("Paid by card", "").layout(), cells("Paid by card", "").pdf()))).isEmpty();
        assertThat(faults(new DrawnDocument(cells("Paid by card", "").layout(), cells("", "Paid by card").pdf())))
                .isEqualTo(Map.of(Fault.OUT_OF_ITS_BLOCK, "Paidbycard"));
    }

    private static DrawnDocument cells(String left, String right) throws Exception {
        return PlantedDocument.drawn(page -> page.addTable(table -> table
                .columns(DocumentTableColumn.fixed(110), DocumentTableColumn.fixed(110)).row(left, right)));
    }

    @Test
    void aTextIsHeldToItsOwnBox() throws Exception {
        DrawnDocument here = PlantedDocument.drawn(page -> page.add(PlantedDocument.text("Paid by card", DocumentColor.BLACK)));
        DrawnDocument lower = PlantedDocument.drawn(page -> page.addSpacer(spacer -> spacer.height(20))
                .add(PlantedDocument.text("Paid by card", DocumentColor.BLACK)));

        assertThat(faults(new DrawnDocument(here.layout(), lower.pdf())))
                .isEqualTo(Map.of(Fault.OUT_OF_ITS_BLOCK, "Paidbycard"));
    }

    @Test
    void aTextIsNotReadWhereTheLayoutDoesNotSayWhichBlocksItIsIn() throws Exception {
        LayoutGraph layout = PlantedDocument.drawn(page -> page.add(PlantedDocument.text("Paid", DocumentColor.BLACK))).layout();

        assertThat(TextPlaces.of(layout)).hasSize(1);
        assertThat(layout.nodes()).hasSizeGreaterThan(1).allSatisfy(gone -> {
            List<PlacedNode> others = layout.nodes().stream().filter(node -> node != gone).toList();
            assertThatThrownBy(() -> TextPlaces.of(
                    new LayoutGraph(layout.canvas(), layout.totalPages(), others, layout.fragments())))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageStartingWith("the layout has no node at " + gone.path() + ", ");
        });
    }

    @Test
    void aLetterItsFontDrawsNothingForIsNotSeen() {
        Letter nothing = new Letter(0, 1, "x", 11, 20, 26, null, null, new Rectangle2D.Double(0, 0, 260, 160), 0, 0);

        assertThat(VisibleText.faults(nothing, List.of())).containsExactly(Fault.NOT_SEEN);
    }

    @Test
    void aLetterIsOffThePageWhereItsInkIsPastTheEdgeByMoreThanAnotherFontMayDrawIt() {
        Rectangle2D sheet = new Rectangle2D.Double(0, 0, 260, 160);

        assertThat(VisibleText.faults(letterUpTo(160, sheet), List.of())).isEmpty();
        assertThat(VisibleText.faults(letterUpTo(160.1, sheet), List.of())).isEmpty();
        assertThat(VisibleText.faults(letterUpTo(160.5, sheet), List.of())).containsExactly(Fault.OFF_THE_PAGE);
    }

    /** A letter of 10 points, whole and seen, with its ink up to this height. */
    private static Letter letterUpTo(double top, Rectangle2D sheet) {
        Rectangle2D ink = new Rectangle2D.Double(20, top - 7, 6, 7);
        return new Letter(0, 1, "O", 10, 20, 26, ink, ink, sheet, 0, 1);
    }

    @Test
    void theLettersOfAPagesFooterAreReadThoughTheLayoutDoesNotKnowThem() throws Exception {
        DrawnDocument words = PlantedDocument.drawn(page -> page.add(PlantedDocument.text("Paid", DocumentColor.BLACK)));
        DrawnDocument nothing = PlantedDocument.drawn(page -> page.addSpacer(spacer -> spacer.height(20)));

        assertThat(VisibleText.of(new DrawnDocument(nothing.layout(), words.pdf())).letters())
                .extracting(placed -> placed.letter().text()).containsExactly("P", "a", "i", "d");
    }

    /** The faults of a document, each with the first letter of those it is found at, in the order they are drawn. */
    private static Map<Fault, String> faults(DrawnDocument document) {
        Map<Fault, String> faults = new EnumMap<>(Fault.class);
        for (Finding finding : VisibleText.of(document).findings()) {
            faults.merge(finding.fault(), finding.text().says().substring(finding.at(), finding.at() + 1), String::concat);
        }
        return faults;
    }
}
