package com.demcha.compose.document.layout;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.InstanceOfAssertFactories.STRING;

/**
 * A strict {@link CapacityRefusals} throws where a block is refused. A deferring one
 * keeps the first refusal, with the stack trace of the place that refused it. A document's
 * refusals place a table row taller than its page and report it, a deferring instance only
 * when asked; a strict one refuses it.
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

    @Test
    void strictRefusesATallTableRowAndReportsNothing() {
        CapacityRefusals refusals = CapacityRefusals.strict();

        assertThat(refusals.placeTallTableRow("Table[0]", 2, 408, 360, 1)).isFalse();
        refusals.reportTallTableRows();

        assertThat(warnings()).isEmpty();
    }

    @Test
    void aDocumentsRefusalsPlaceATallTableRowAndReportItAtOnce() {
        CapacityRefusals refusals = CapacityRefusals.forDocument();

        assertThat(refusals.placeTallTableRow("Table[0]", 2, 408, 360, 1)).isTrue();

        assertThat(warnings()).singleElement(STRING)
                .contains("path=Table[0]", "row=2", "outerHeight=408.0", "pageCapacity=360.0", "page=2");
        assertThatThrownBy(() -> refusals.refuse("Block[1]", 220, 100))
                .as("any other block is still refused at once")
                .isInstanceOf(AtomicNodeTooLargeException.class);
    }

    @Test
    void deferringPlacesATallTableRowAndReportsItOnlyWhenAskedOnce() {
        CapacityRefusals refusals = CapacityRefusals.deferring();

        assertThat(refusals.placeTallTableRow("Table[0]", 2, 408, 360, 1)).isTrue();
        assertThat(warnings()).isEmpty();

        refusals.reportTallTableRows();
        refusals.reportTallTableRows();

        assertThat(warnings()).singleElement(STRING).contains("path=Table[0]", "row=2");
        assertThatCode(refusals::throwIfRefused).doesNotThrowAnyException();
    }

    private ListAppender<ILoggingEvent> appender;
    private Logger logger;

    @BeforeEach
    void captureWarnings() {
        logger = (Logger) LoggerFactory.getLogger("com.demcha.compose.engine.pagination");
        appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void releaseAppender() {
        logger.detachAppender(appender);
    }

    private List<String> warnings() {
        return appender.list.stream()
                .filter(event -> event.getLevel() == Level.WARN)
                .map(ILoggingEvent::getFormattedMessage)
                .toList();
    }

    private static void placeABlockThatDoesNotFit(CapacityRefusals refusals) {
        refusals.refuse("Block[0]", 220, 100);
    }
}
