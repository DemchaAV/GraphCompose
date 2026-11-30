package com.demcha.compose.document.layout;

import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A strict {@link CapacityRefusals} throws where a block is refused. A deferring one
 * keeps the first refusal, with the stack trace of the place that refused it.
 */
class CapacityRefusalsTest {

    @Test
    void strictThrowsWhereTheBlockIsRefused() {
        CapacityRefusals refusals = CapacityRefusals.strict();

        assertThatThrownBy(() -> refusals.refuse("Block[0]", 220, 100))
                .isInstanceOf(AtomicNodeTooLargeException.class)
                .hasMessageContaining("'Block[0]' requires outer height 220.0 but page capacity is 100.0");
        assertThatCode(refusals::throwIfRefused).doesNotThrowAnyException();
    }

    @Test
    void deferringThrowsOnlyWhenAskedAndKeepsTheFirstRefusal() {
        CapacityRefusals refusals = CapacityRefusals.deferring();

        refusals.refuse("Block[0]", 220, 100);
        refusals.refuse("Block[1]", 330, 100);

        assertThatThrownBy(refusals::throwIfRefused)
                .isInstanceOf(AtomicNodeTooLargeException.class)
                .hasMessageContaining("'Block[0]' requires outer height 220.0");
    }

    @Test
    void aDeferredRefusalKeepsTheStackTraceOfItsPlacement() {
        CapacityRefusals refusals = CapacityRefusals.deferring();
        placeABlockThatDoesNotFit(refusals);

        assertThatThrownBy(refusals::throwIfRefused)
                .hasStackTraceContaining("placeABlockThatDoesNotFit");
    }

    @Test
    void deferringThrowsNothingWhenNoBlockWasRefused() {
        CapacityRefusals refusals = CapacityRefusals.deferring();

        assertThatCode(refusals::throwIfRefused).doesNotThrowAnyException();
    }

    @Test
    void aCompileThatFailsAfterARefusalReportsTheRefusalWithTheFailureSuppressed() {
        CapacityRefusals refusals = CapacityRefusals.deferring();
        IllegalStateException failure = new IllegalStateException("too wide");
        refusals.refuse("Block[0]", 220, 100);

        assertThat(refusals.refusalOr(failure))
                .isInstanceOf(AtomicNodeTooLargeException.class)
                .hasMessageContaining("'Block[0]' requires outer height 220.0")
                .hasSuppressedException(failure);
    }

    @Test
    void aCompileThatFailsWithoutARefusalReportsItsOwnFailure() {
        IllegalStateException failure = new IllegalStateException("too wide");

        assertThat(CapacityRefusals.deferring().refusalOr(failure)).isSameAs(failure);
        assertThat(CapacityRefusals.strict().refusalOr(failure)).isSameAs(failure);
    }

    private static void placeABlockThatDoesNotFit(CapacityRefusals refusals) {
        refusals.refuse("Block[0]", 220, 100);
    }
}
