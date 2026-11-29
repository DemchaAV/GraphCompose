package com.demcha.compose.document.layout;

import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import com.demcha.compose.engine.components.style.Margin;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/**
 * Unit coverage for {@link LayoutCompiler#admitAtomicBlock}: the capacity check reads
 * the page the block lands on. A 200×400 canvas with 20pt margins gives page 1 a
 * 360pt content height; from page 2 on, 150pt top and bottom margins leave 100pt.
 */
class LayoutCompilerAtomicAdmissionTest {

    private static final double EPS = 1e-9;
    private static final LayoutCanvas CANVAS = LayoutCanvas.from(200, 400, Margin.of(20));

    private final LayoutCompiler compiler = new LayoutCompiler(new NodeRegistry());

    private static CompilerState shortFromPageTwo() {
        PageGeometry geometry = PageGeometry.of(CANVAS, List.of(
                new PageMarginOverride(1, Integer.MAX_VALUE, new Margin(150, 20, 150, 20))));
        return new CompilerState(CANVAS, geometry);
    }

    private static CompilerState shortPageOneOnly() {
        PageGeometry geometry = PageGeometry.of(CANVAS, List.of(
                new PageMarginOverride(0, 1, new Margin(150, 20, 150, 20))));
        return new CompilerState(CANVAS, geometry);
    }

    @Test
    void aBlockThatMovesToAShorterPageIsCheckedAgainstThatPage() {
        CompilerState state = shortFromPageTwo();
        state.usedHeight = 200;             // 160pt left on page 1; page 2 holds 100pt

        assertThatThrownBy(() -> compiler.admitAtomicBlock(220, "Block[0]", state))
                .isInstanceOf(AtomicNodeTooLargeException.class)
                .hasMessageContaining("page capacity is 100.0");
    }

    @Test
    void aBlockThatFitsTheShorterNextPageStillMovesThere() {
        CompilerState state = shortFromPageTwo();
        state.usedHeight = 300;             // 60pt left on page 1

        compiler.admitAtomicBlock(90, "Block[0]", state);

        assertThat(state.pageIndex).isEqualTo(1);
        assertThat(state.usedHeight).isCloseTo(0, within(EPS));
        assertThat(state.maxTouchedPage).isEqualTo(1);
    }

    @Test
    void aBlockThatFitsTheRemainingHeightStaysWhereTheNextPageWouldNotHoldIt() {
        CompilerState state = shortFromPageTwo();
        state.usedHeight = 100;             // 260pt left on page 1; page 2 is only 100pt

        compiler.admitAtomicBlock(220, "Block[0]", state);

        assertThat(state.pageIndex).isZero();
        assertThat(state.usedHeight).isCloseTo(100, within(EPS));
    }

    @Test
    void aBlockTallerThanAPartlyUsedShortPageMovesToTheTallerNextPage() {
        CompilerState state = shortPageOneOnly();
        state.usedHeight = 40;              // page 1 holds 100pt; page 2 holds 360pt

        compiler.admitAtomicBlock(220, "Block[0]", state);

        assertThat(state.pageIndex).isEqualTo(1);
        assertThat(state.usedHeight).isCloseTo(0, within(EPS));
    }

    @Test
    void aBlockTallerThanAFreshPageThrowsWithoutMoving() {
        CompilerState state = shortPageOneOnly();     // nothing placed on the 100pt page 1

        assertThatThrownBy(() -> compiler.admitAtomicBlock(220, "Block[0]", state))
                .isInstanceOf(AtomicNodeTooLargeException.class)
                .hasMessageContaining("page capacity is 100.0");
        assertThat(state.pageIndex).isZero();
    }

    @Test
    void theCapacityToleranceStillAbsorbsRoundingOnTheLandingPage() {
        CompilerState state = shortFromPageTwo();
        state.usedHeight = 300;

        compiler.admitAtomicBlock(100.4, "Block[0]", state);   // within 0.5pt of page 2's 100pt

        assertThat(state.pageIndex).isEqualTo(1);
        assertThatThrownBy(() -> {
            CompilerState next = shortFromPageTwo();
            next.usedHeight = 300;
            compiler.admitAtomicBlock(100.6, "Block[0]", next);
        }).isInstanceOf(AtomicNodeTooLargeException.class);
    }

    @Test
    void withoutPerPageMarginsEveryPageHasTheCanvasHeight() {
        CompilerState state = new CompilerState(CANVAS);
        state.usedHeight = 200;

        compiler.admitAtomicBlock(220, "Block[0]", state);

        assertThat(state.pageIndex).isEqualTo(1);
        assertThatThrownBy(() -> compiler.admitAtomicBlock(361, "Block[1]", new CompilerState(CANVAS)))
                .isInstanceOf(AtomicNodeTooLargeException.class)
                .hasMessageContaining("page capacity is 360.0");
    }
}
