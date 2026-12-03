package com.demcha.compose.document.layout;

import com.demcha.compose.engine.components.style.Margin;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Unit coverage for the page-flow cursor arithmetic on {@link CompilerState}
 * (the {@code advanceSpace} / {@code closeBottomSpace} helpers pulled off
 * {@link LayoutCompiler}). A 200×100 canvas with 10pt margins gives an 80pt
 * content height, so the page fills at {@code usedHeight == 80}.
 */
class CompilerStateTest {

    private static final double EPS = 1e-9;

    private static CompilerState state() {
        return new CompilerState(LayoutCanvas.from(200, 100, Margin.of(10)));
    }

    @Test
    void closeBottomSpaceNeverMovesTheCursorBackAboveWhereTheContentEnded() {
        CompilerState state = state();
        state.usedHeight = 80.3;            // a block admitted within the capacity tolerance
        state.closeBottomSpace(16);
        assertThat(state.usedHeight).isCloseTo(80.3, within(EPS));
        assertThat(state.pageIndex).isZero();
    }

    @Test
    void advanceSpaceConsumesHeightWhenItFits() {
        CompilerState state = state();
        state.advanceSpace(30);
        assertThat(state.usedHeight).isCloseTo(30, within(EPS));
        assertThat(state.pageIndex).isZero();
        assertThat(state.maxTouchedPage).isZero();
    }

    @Test
    void advanceSpaceSpillsToANewPageWhenItOverflowsAUsedPage() {
        CompilerState state = state();
        state.usedHeight = 70;              // 10pt left on the page
        state.advanceSpace(20);             // doesn't fit → new page, then consume
        assertThat(state.pageIndex).isEqualTo(1);
        assertThat(state.usedHeight).isCloseTo(20, within(EPS));
    }

    @Test
    void advanceSpaceDropsANonPositiveAmount() {
        CompilerState state = state();
        state.usedHeight = 15;
        state.advanceSpace(0);
        state.advanceSpace(-5);
        assertThat(state.usedHeight).isCloseTo(15, within(EPS));
        assertThat(state.pageIndex).isZero();
    }

    @Test
    void advanceSpaceDoesNotPaginateAFreshPageAndCapsAtContentHeight() {
        CompilerState state = state();      // usedHeight 0 → the "already used" guard is false
        state.advanceSpace(1000);           // over-tall on an empty page: stays, capped
        assertThat(state.pageIndex).isZero();
        assertThat(state.usedHeight).isCloseTo(80, within(EPS));
    }

    @Test
    void closeBottomSpacePositiveAdvancesWhenItFits() {
        CompilerState state = state();
        state.usedHeight = 10;
        state.closeBottomSpace(20);
        assertThat(state.usedHeight).isCloseTo(30, within(EPS));
    }

    @Test
    void closeBottomSpaceStopsAtThePageEndInsteadOfOpeningAPage() {
        CompilerState state = state();
        state.usedHeight = 70;              // 10pt left; a 32pt closing inset does not fit
        state.closeBottomSpace(32);
        assertThat(state.pageIndex).isZero();
        assertThat(state.maxTouchedPage).isZero();
        assertThat(state.usedHeight).isCloseTo(80, within(EPS));
        assertThat(state.remainingHeight()).isCloseTo(0, within(EPS));
    }

    @Test
    void closeBottomSpaceThatExactlyFillsThePageStaysOnIt() {
        CompilerState state = state();
        state.usedHeight = 48;
        state.closeBottomSpace(32);
        assertThat(state.pageIndex).isZero();
        assertThat(state.usedHeight).isCloseTo(80, within(EPS));
    }

    @Test
    void closeBottomSpaceOnAFullPageLeavesTheNextPageUntouched() {
        CompilerState state = state();
        state.usedHeight = 80;
        state.closeBottomSpace(16);
        assertThat(state.pageIndex).isZero();
        assertThat(state.maxTouchedPage).isZero();
        assertThat(state.usedHeight).isCloseTo(80, within(EPS));
    }

    @Test
    void closeBottomSpaceStopsAtTheActivePagesOwnEnd() {
        // Page 2 on has 30pt top and bottom margins, so 40pt of content height.
        LayoutCanvas canvas = LayoutCanvas.from(200, 100, Margin.of(10));
        CompilerState state = new CompilerState(canvas, PageGeometry.of(canvas, java.util.List.of(
                new PageMarginOverride(1, Integer.MAX_VALUE, new Margin(30, 10, 30, 10)))));
        state.newPage();
        state.usedHeight = 30;
        state.closeBottomSpace(32);
        assertThat(state.pageIndex).isEqualTo(1);
        assertThat(state.usedHeight).isCloseTo(40, within(EPS));
    }

    @Test
    void closeBottomSpaceNegativePullsTheCursorUpClampedAtZero() {
        CompilerState state = state();
        state.usedHeight = 30;
        state.closeBottomSpace(-10);
        assertThat(state.usedHeight).isCloseTo(20, within(EPS));

        state.usedHeight = 5;
        state.closeBottomSpace(-10);        // would go negative → clamped to 0
        assertThat(state.usedHeight).isZero();
    }

    /**
     * Page 2 has 40pt of content height and page 3 80pt. The page after the cut counts
     * only while nothing stands on it.
     */
    @Test
    void thePageAfterACutShortInsetCountsOnlyWhileItIsEmpty() {
        LayoutCanvas canvas = LayoutCanvas.from(200, 100, Margin.of(10));
        CompilerState state = new CompilerState(canvas, PageGeometry.of(canvas, java.util.List.of(
                new PageMarginOverride(1, 2, new Margin(30, 10, 30, 10)))));
        state.usedHeight = 70;
        state.closeBottomSpace(16);         // 10pt left: cut short
        assertThat(state.followsCutShortInset()).as("on the page that cut it").isFalse();

        state.newPage();
        assertThat(state.followsCutShortInset()).isTrue();

        state.usedHeight = 5;
        assertThat(state.followsCutShortInset()).as("something stands on the page").isFalse();
    }
}
