package com.demcha.compose.document.node;

import com.demcha.compose.document.style.DocumentColor;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A marker says what it means beside what it draws, and the two cannot disagree: a numbered
 * marker draws its own number, a task box draws its box. A marker without a role is exactly the
 * marker a list had before roles existed.
 */
class ListMarkerRoleTest {

    private static final DocumentColor INK = DocumentColor.rgb(20, 20, 20);

    @Test
    void aNumberedMarkerDrawsItsNumberAndCarriesIt() {
        ListMarker marker = ListMarker.number(ListNumberFormat.LOWER_ROMAN, 4, "(", ")");

        assertThat(marker.value()).isEqualTo("(iv) ");
        assertThat(marker.runs()).isEmpty();
        assertThat(marker.role()).isEqualTo(new ListMarkerRole.Number(ListNumberFormat.LOWER_ROMAN, 4, "(", ")"));
        assertThat(marker.isNumbered()).isTrue();
        assertThat(marker.isCheckbox()).isFalse();
    }

    @Test
    void decimalIsANumberFollowedByAFullStop() {
        ListMarker marker = ListMarker.decimal(7);

        assertThat(marker.value()).isEqualTo("7. ");
        assertThat(marker.role()).isEqualTo(new ListMarkerRole.Number(ListNumberFormat.DECIMAL, 7, "", "."));
        assertThat(marker).isEqualTo(ListMarker.number(ListNumberFormat.DECIMAL, 7, "", "."));
    }

    @Test
    void absentAffixesReadAsNone() {
        ListMarkerRole.Number role = new ListMarkerRole.Number(ListNumberFormat.UPPER_ALPHA, 2, null, null);

        assertThat(role.prefix()).isEmpty();
        assertThat(role.suffix()).isEmpty();
        assertThat(ListMarker.number(ListNumberFormat.UPPER_ALPHA, 2, null, null).value()).isEqualTo("B ");
    }

    @Test
    void aNumberNeedsAFormatAndANonNegativeOrdinal() {
        assertThatThrownBy(() -> new ListMarkerRole.Number(null, 1, "", "."))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("format");
        assertThatThrownBy(() -> new ListMarkerRole.Number(ListNumberFormat.DECIMAL, -1, "", "."))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ListMarker.decimal(-3))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(ListMarker.decimal(0).value()).as("a list may start from zero").isEqualTo("0. ");
    }

    @Test
    void aNumberRoleAndAValueThatDisagreeAreRefused() {
        ListMarkerRole.Number seven = new ListMarkerRole.Number(ListNumberFormat.DECIMAL, 7, "", ".");

        assertThatThrownBy(() -> new ListMarker("8.", List.of(), seven))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("7.");
        // The value is normalized before it is compared, so the trailing separator is not a disagreement.
        assertThat(new ListMarker("7.", List.of(), seven)).isEqualTo(ListMarker.decimal(7));
        assertThat(new ListMarker(" 7. ", null, seven)).isEqualTo(ListMarker.decimal(7));
    }

    @Test
    void aCheckboxMarkerIsADrawnBoxReadingAsABallotBox() {
        ListMarker open = ListMarker.checkbox(false, 9, INK, INK);
        ListMarker done = ListMarker.checkbox(true, 9, INK, INK);

        assertThat(open.value()).isEqualTo("☐ ");
        assertThat(done.value()).isEqualTo("☑ ");
        assertThat(open.role()).isEqualTo(new ListMarkerRole.Checkbox(false));
        assertThat(done.role()).isEqualTo(new ListMarkerRole.Checkbox(true));
        assertThat(done.isCheckbox()).isTrue();
        assertThat(done.isNumbered()).isFalse();
        assertThat(done.isRich()).as("the box is drawn").isTrue();
        assertThat(done.runs()).singleElement().isEqualTo(InlineShapeRun.checkbox(9, true, INK, INK));
        assertThat(open.runs()).singleElement().isEqualTo(InlineShapeRun.checkbox(9, false, INK, INK));
    }

    @Test
    void aNumberedMarkerIsTextAndNeverRuns() {
        ListMarkerRole.Number one = new ListMarkerRole.Number(ListNumberFormat.DECIMAL, 1, "", ".");
        List<InlineRun> box = List.of(InlineShapeRun.checkbox(9, true, INK, INK));

        // The layout draws a marker's runs rather than its value, so runs would let the two drift.
        assertThatThrownBy(() -> new ListMarker("1.", box, one))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("runs");
    }

    @Test
    void aCheckboxThatReadsAsTheOtherStateIsRefused() {
        List<InlineRun> box = List.of(InlineShapeRun.checkbox(9, true, INK, INK));

        assertThatThrownBy(() -> new ListMarker("☐", box, new ListMarkerRole.Checkbox(true)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("☑");
        assertThatThrownBy(() -> new ListMarker("", box, new ListMarkerRole.Checkbox(false)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new ListMarker("☑", box, new ListMarkerRole.Checkbox(true)))
                .isEqualTo(ListMarker.checkbox(true, 9, INK, INK));
    }

    @Test
    void aCheckboxRoleWithoutRunsToDrawItIsRefused() {
        assertThatThrownBy(() -> new ListMarker("☐", List.of(), new ListMarkerRole.Checkbox(false)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("runs");
    }

    @Test
    void absentCheckboxColoursFallBackToTheFrameAndThenToBlack() {
        assertThat(ListMarker.checkbox(true, 9, INK, null))
                .isEqualTo(ListMarker.checkbox(true, 9, INK, INK));
        assertThat(ListMarker.checkbox(true, 9, null, null))
                .isEqualTo(ListMarker.checkbox(true, 9, DocumentColor.BLACK, DocumentColor.BLACK));
        assertThat(ListMarker.checkbox(false, 9, null, INK).runs())
                .singleElement().isEqualTo(InlineShapeRun.checkbox(9, false, DocumentColor.BLACK, INK));
    }

    @Test
    void aCheckboxNeedsAFinitePositiveSize() {
        assertThatThrownBy(() -> ListMarker.checkbox(true, 0, INK, INK))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ListMarker.checkbox(true, -2, INK, INK))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ListMarker.checkbox(true, Double.NaN, INK, INK))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ListMarker.checkbox(true, Double.POSITIVE_INFINITY, INK, INK))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void theOlderConstructorsBuildAMarkerWithoutARole() {
        assertThat(new ListMarker("-").role()).isNull();
        assertThat(new ListMarker("-", List.of()).role()).isNull();
        assertThat(new ListMarker("-", List.of())).isEqualTo(new ListMarker("-", List.of(), null));
        for (ListMarker plain : List.of(ListMarker.bullet(), ListMarker.dash(), ListMarker.none(),
                ListMarker.custom("1."), ListMarker.defaultForDepth(2),
                ListMarker.ofRuns(List.of(InlineShapeRun.checkbox(9, true, INK, INK))))) {
            assertThat(plain.role()).as(plain.value()).isNull();
            assertThat(plain.isNumbered()).isFalse();
            assertThat(plain.isCheckbox()).isFalse();
        }
    }

    @Test
    void aTypedNumberIsNotANumberedMarker() {
        // custom("1.") draws the same text as decimal(1), and is still a plain marker: only the role
        // says a marker is numbered, so nothing guesses it from the text.
        assertThat(ListMarker.custom("1.").value()).isEqualTo(ListMarker.decimal(1).value());
        assertThat(ListMarker.custom("1.")).isNotEqualTo(ListMarker.decimal(1));
    }
}
