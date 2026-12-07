package com.demcha.compose.document.layout;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.demcha.compose.document.backend.fixed.MeasurementResources;
import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import com.demcha.compose.engine.components.style.Margin;
import com.demcha.compose.engine.components.style.Padding;
import com.demcha.compose.engine.measurement.TextMeasurementSystem;
import com.demcha.compose.font.FontLibrary;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.InstanceOfAssertFactories.STRING;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Locks the extracted convergence loop's control flow in isolation. The
 * byte-identical layout output is guarded by the qa regression / parity suites;
 * these assert the recompile count and returned graph directly, driving the
 * resolver through a mocked {@link DocumentLayoutResolver.Context} and a mocked
 * {@link LayoutCompiler} so no real layout is computed.
 */
class DocumentLayoutResolverTest {

    private final LayoutCanvas canvas = mock(LayoutCanvas.class);
    private final LayoutCompiler compiler = mock(LayoutCompiler.class);
    private final DocumentLayoutResolver.Context context = mock(DocumentLayoutResolver.Context.class);

    DocumentLayoutResolverTest() {
        MeasurementResources measurementResources = mock(MeasurementResources.class);
        when(measurementResources.fontLibrary()).thenReturn(mock(FontLibrary.class));
        when(measurementResources.textMeasurementSystem()).thenReturn(mock(TextMeasurementSystem.class));
        when(context.registry()).thenReturn(mock(NodeRegistry.class));
        when(context.canvas()).thenReturn(canvas);
        when(context.compiler()).thenReturn(compiler);
        when(context.measurementResources()).thenReturn(measurementResources);
        when(context.sessionId()).thenReturn("test-session");
    }

    private LayoutGraph graph() {
        return new LayoutGraph(canvas, 1, List.of(), List.of());
    }

    private LayoutGraph graphWith(PlacedNode... nodes) {
        return new LayoutGraph(canvas, 1, List.of(nodes), List.of());
    }

    private static PlacedNode placed(String path, int startPage) {
        return new PlacedNode(path, path, "block", null, 0, 0, 0,
                0, 0, 0, 0, 0, 0, startPage, startPage, 0, 0, Margin.zero(), Padding.zero());
    }

    @Test
    void nullContextIsRejected() {
        assertThatNullPointerException()
                .isThrownBy(() -> new DocumentLayoutResolver(null))
                .withMessageContaining("context");
    }

    @Test
    void plainDocumentCompilesExactlyOnce() {
        LayoutGraph only = graph();
        when(context.pageGeometry()).thenReturn(null);
        when(context.hasPageReference()).thenReturn(false);
        when(compiler.compile(any(), any(), any(), any())).thenReturn(only);

        LayoutGraph result = new DocumentLayoutResolver(context).resolve();

        assertThat(result).isSameAs(only);
        verify(compiler, times(1)).compile(any(), any(), any(), any());
        verify(context, never()).resolvePageNumbers(any());
    }

    @Test
    void pageReferenceRecompilesUntilNumbersStabilize() {
        LayoutGraph first = graph();
        LayoutGraph settled = graph();
        when(context.pageGeometry()).thenReturn(null);
        when(context.hasPageReference()).thenReturn(true);
        when(compiler.compile(any(), any(), any(), any())).thenReturn(first, settled);
        // Same resolved numbers on both reads → the layout settles after one recompile.
        when(context.resolvePageNumbers(any())).thenReturn(Map.of("intro", 1));

        LayoutGraph result = new DocumentLayoutResolver(context).resolve();

        assertThat(result).isSameAs(settled);
        verify(compiler, times(2)).compile(any(), any(), any(), any());
    }

    @Test
    void perPageMarginRecompilesUntilStartPagesStabilize() {
        LayoutGraph first = graphWith(placed("body", 0));
        LayoutGraph settled = graphWith(placed("body", 0));
        when(context.pageGeometry()).thenReturn(mock(PageGeometry.class));
        when(context.hasPageReference()).thenReturn(false);
        when(compiler.compile(any(), any(), any(), any())).thenReturn(first, settled);

        LayoutGraph result = new DocumentLayoutResolver(context).resolve();

        // Same node start-pages on both reads → the margin fixed point settles after
        // one recompile, with no page-reference resolution involved.
        assertThat(result).isSameAs(settled);
        verify(compiler, times(2)).compile(any(), any(), any(), any());
        verify(context, never()).resolvePageNumbers(any());
    }

    @Test
    void coupledResolveWaitsForBothPageNumbersAndStartPages() {
        LayoutGraph pass0 = graphWith(placed("body", 0));
        LayoutGraph pass1 = graphWith(placed("body", 1));
        LayoutGraph pass2 = graphWith(placed("body", 1));
        when(context.pageGeometry()).thenReturn(mock(PageGeometry.class));
        when(context.hasPageReference()).thenReturn(true);
        when(compiler.compile(any(), any(), any(), any())).thenReturn(pass0, pass1, pass2);
        // Page numbers are stable from the first read; only the start-pages keep
        // moving, so the loop must NOT settle until the margin fixed point also does.
        when(context.resolvePageNumbers(any())).thenReturn(Map.of("intro", 1));

        LayoutGraph result = new DocumentLayoutResolver(context).resolve();

        assertThat(result).isSameAs(pass2);
        verify(compiler, times(3)).compile(any(), any(), any(), any());
    }

    @Test
    void nonConvergingDocumentIsCappedAndReturnsLastLayout() {
        when(context.pageGeometry()).thenReturn(null);
        when(context.hasPageReference()).thenReturn(true);
        // A distinct graph per compile so we can assert the LAST one is returned.
        LayoutGraph[] graphs = new LayoutGraph[1 + DocumentLayoutResolver.MAX_PASSES];
        Arrays.setAll(graphs, i -> graph());
        when(compiler.compile(any(), any(), any(), any()))
                .thenReturn(graphs[0], Arrays.copyOfRange(graphs, 1, graphs.length));
        // Numbers never repeat → the loop never settles and runs to the cap.
        AtomicInteger tick = new AtomicInteger();
        when(context.resolvePageNumbers(any())).thenAnswer(inv -> Map.of("intro", tick.incrementAndGet()));

        LayoutGraph result = new DocumentLayoutResolver(context).resolve();

        assertThat(result).isSameAs(graphs[graphs.length - 1]);
        verify(compiler, times(1 + DocumentLayoutResolver.MAX_PASSES)).compile(any(), any(), any(), any());
    }

    @Test
    void nonConvergingDocumentThrowsWhenFailOnUnconvergedPropertyIsSet() {
        when(context.pageGeometry()).thenReturn(null);
        when(context.hasPageReference()).thenReturn(true);
        when(compiler.compile(any(), any(), any(), any())).thenReturn(graph());
        // Numbers never repeat → the loop runs to the cap without settling.
        AtomicInteger tick = new AtomicInteger();
        when(context.resolvePageNumbers(any())).thenAnswer(inv -> Map.of("intro", tick.incrementAndGet()));

        String property = DocumentLayoutResolver.FAIL_ON_UNCONVERGED_PROPERTY;
        String previous = System.getProperty(property);
        System.setProperty(property, "true");
        try {
            assertThatThrownBy(() -> new DocumentLayoutResolver(context).resolve())
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("did not converge")
                    .hasMessageContaining("test-session");
        } finally {
            if (previous == null) {
                System.clearProperty(property);
            } else {
                System.setProperty(property, previous);
            }
        }
    }

    // ── Capacity refusals: only the returned layout's refusal is thrown ──────

    @Test
    void aRefusalInEarlierPassesOnlyDoesNotStopTheSettledLayout() {
        LayoutGraph[] graphs = documentSettlingInThreePasses();
        compileRefusing(graphs, 740.0, 730.0, null);

        LayoutGraph result = new DocumentLayoutResolver(context).resolve();

        assertThat(result).isSameAs(graphs[2]);
        verify(compiler, times(3)).compile(any(), any(), any(), any());
    }

    @Test
    void theSettledPassRefusalIsThrownAfterTheSamePasses() {
        LayoutGraph[] graphs = documentSettlingInThreePasses();
        compileRefusing(graphs, 740.0, null, 220.0);

        assertThatThrownBy(() -> new DocumentLayoutResolver(context).resolve())
                .isInstanceOf(AtomicNodeTooLargeException.class)
                .hasMessageContaining("'Block[2]' requires outer height 220.0");
        verify(compiler, times(3)).compile(any(), any(), any(), any());
    }

    @Test
    void pageReferenceDocumentThrowsTheSettledPassRefusal() {
        when(context.pageGeometry()).thenReturn(null);
        when(context.hasPageReference()).thenReturn(true);
        when(context.resolvePageNumbers(any())).thenReturn(Map.of("intro", 1));
        compileRefusing(new LayoutGraph[]{graph(), graph()}, 361.0, 361.0);

        assertThatThrownBy(() -> new DocumentLayoutResolver(context).resolve())
                .isInstanceOf(AtomicNodeTooLargeException.class)
                .hasMessageContaining("'Block[1]' requires outer height 361.0");
        verify(compiler, times(2)).compile(any(), any(), any(), any());
    }

    @Test
    void anUnsettledDocumentThrowsTheRefusalOfItsLastLayout() {
        compileRefusing(documentThatNeverSettles(), 740.0, null, null, null, null, 220.0);

        assertThatThrownBy(() -> new DocumentLayoutResolver(context).resolve())
                .isInstanceOf(AtomicNodeTooLargeException.class)
                .hasMessageContaining("'Block[5]' requires outer height 220.0");
        verify(compiler, times(1 + DocumentLayoutResolver.MAX_PASSES)).compile(any(), any(), any(), any());
    }

    @Test
    void anUnsettledDocumentReturnsItsLastLayoutWhenOnlyEarlierPassesRefused() {
        LayoutGraph[] graphs = documentThatNeverSettles();
        compileRefusing(graphs, 740.0, 740.0, 740.0, 740.0, 740.0, null);

        LayoutGraph result = new DocumentLayoutResolver(context).resolve();

        assertThat(result).isSameAs(graphs[graphs.length - 1]);
        verify(compiler, times(1 + DocumentLayoutResolver.MAX_PASSES)).compile(any(), any(), any(), any());
    }

    @Test
    void theUnconvergedFailureComesBeforeTheRefusalOfTheLastLayout() {
        compileRefusing(documentThatNeverSettles(), null, null, null, null, null, 220.0);

        String property = DocumentLayoutResolver.FAIL_ON_UNCONVERGED_PROPERTY;
        String previous = System.getProperty(property);
        System.setProperty(property, "true");
        try {
            assertThatThrownBy(() -> new DocumentLayoutResolver(context).resolve())
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("did not converge");
        } finally {
            if (previous == null) {
                System.clearProperty(property);
            } else {
                System.setProperty(property, previous);
            }
        }
    }

    @Test
    void aPassThatFailsAfterARefusalThrowsTheRefusal() {
        documentSettlingInThreePasses();
        RuntimeException failure = new IllegalArgumentException("any failure");
        when(compiler.compile(any(), any(), any(), any())).thenAnswer(inv -> {
            inv.getArgument(3, CapacityRefusals.class).refuse("Block[0]", 220, 100);
            throw failure;
        });

        assertThatThrownBy(() -> new DocumentLayoutResolver(context).resolve())
                .isInstanceOf(AtomicNodeTooLargeException.class)
                .hasMessageContaining("'Block[0]' requires outer height 220.0")
                .hasSuppressedException(failure);
        verify(compiler, times(1)).compile(any(), any(), any(), any());
    }

    @Test
    void aLaterPassThatFailsWithoutARefusalThrowsItsOwnFailure() {
        LayoutGraph first = documentSettlingInThreePasses()[0];
        IllegalStateException failure = new IllegalStateException("too wide");
        when(compiler.compile(any(), any(), any(), any()))
                .thenAnswer(inv -> {
                    inv.getArgument(3, CapacityRefusals.class).refuse("Block[0]", 220, 100);
                    return first;
                })
                .thenThrow(failure);

        assertThatThrownBy(() -> new DocumentLayoutResolver(context).resolve()).isSameAs(failure);
        verify(compiler, times(2)).compile(any(), any(), any(), any());
    }

    @Test
    void aPlainDocumentIsRefusedInsideItsOnlyCompile() {
        when(context.pageGeometry()).thenReturn(null);
        when(context.hasPageReference()).thenReturn(false);
        AtomicBoolean wentOnAfterTheRefusal = new AtomicBoolean();
        when(compiler.compile(any(), any(), any(), any())).thenAnswer(inv -> {
            inv.getArgument(3, CapacityRefusals.class).refuse("Block[0]", 361, 360);
            wentOnAfterTheRefusal.set(true);
            return graph();
        });

        assertThatThrownBy(() -> new DocumentLayoutResolver(context).resolve())
                .isInstanceOf(AtomicNodeTooLargeException.class)
                .hasMessageContaining("requires outer height 361.0 but page capacity is 360.0");
        assertThat(wentOnAfterTheRefusal).isFalse();
        verify(compiler, times(1)).compile(any(), any(), any(), any());
    }

    /** Per-page margins: the block starts on page 3 in the first pass, then on page 2. */
    private LayoutGraph[] documentSettlingInThreePasses() {
        when(context.pageGeometry()).thenReturn(mock(PageGeometry.class));
        when(context.hasPageReference()).thenReturn(false);
        return new LayoutGraph[]{
                graphWith(placed("body", 2)), graphWith(placed("body", 1)), graphWith(placed("body", 1))};
    }

    /** A page reference whose number changes in every pass, with one graph per compile. */
    private LayoutGraph[] documentThatNeverSettles() {
        when(context.pageGeometry()).thenReturn(null);
        when(context.hasPageReference()).thenReturn(true);
        AtomicInteger tick = new AtomicInteger();
        when(context.resolvePageNumbers(any())).thenAnswer(inv -> Map.of("intro", tick.incrementAndGet()));
        LayoutGraph[] graphs = new LayoutGraph[1 + DocumentLayoutResolver.MAX_PASSES];
        Arrays.setAll(graphs, i -> graph());
        return graphs;
    }

    // ── Table rows taller than their page: placed, and reported once ─────────

    @Test
    void aDocumentOfOnePassPlacesATallTableRowAndReportsIt() {
        when(context.pageGeometry()).thenReturn(null);
        when(context.hasPageReference()).thenReturn(false);
        LayoutGraph only = graph();
        List<Boolean> placed = new java.util.ArrayList<>();
        when(compiler.compile(any(), any(), any(), any())).thenAnswer(inv -> {
            placed.add(inv.getArgument(3, CapacityRefusals.class).placeTallTableRow("Table[0]", 1, 408, 360, 0));
            return only;
        });

        try (Warnings warnings = new Warnings()) {
            assertThat(new DocumentLayoutResolver(context).resolve()).isSameAs(only);

            assertThat(placed).containsExactly(true);
            assertThat(warnings.messages()).singleElement(STRING).contains("path=Table[0]", "row=1");
        }
    }

    @Test
    void aDocumentOfSeveralPassesReportsOnlyTheRowsOfTheReturnedLayout() {
        LayoutGraph[] graphs = documentSettlingInThreePasses();
        AtomicInteger compiles = new AtomicInteger();
        when(compiler.compile(any(), any(), any(), any())).thenAnswer(inv -> {
            int pass = compiles.getAndIncrement();
            assertThat(inv.getArgument(3, CapacityRefusals.class)
                    .placeTallTableRow("Table[" + pass + "]", 1, 408, 360, 0)).isTrue();
            return graphs[pass];
        });

        try (Warnings warnings = new Warnings()) {
            assertThat(new DocumentLayoutResolver(context).resolve()).isSameAs(graphs[2]);

            assertThat(warnings.messages()).singleElement(STRING).contains("path=Table[2]");
        }
    }

    @Test
    void aReturnedPassThatRefusesAnotherBlockThrowsAndReportsNoRow() {
        LayoutGraph[] graphs = documentSettlingInThreePasses();
        AtomicInteger compiles = new AtomicInteger();
        when(compiler.compile(any(), any(), any(), any())).thenAnswer(inv -> {
            int pass = compiles.getAndIncrement();
            CapacityRefusals refusals = inv.getArgument(3, CapacityRefusals.class);
            refusals.placeTallTableRow("Table[" + pass + "]", 1, 408, 360, 0);
            refusals.refuse("Block[" + pass + "]", 500, 360);
            return graphs[pass];
        });

        try (Warnings warnings = new Warnings()) {
            assertThatThrownBy(() -> new DocumentLayoutResolver(context).resolve())
                    .isInstanceOf(AtomicNodeTooLargeException.class)
                    .hasMessageContaining("Block[2]");

            assertThat(warnings.messages()).isEmpty();
        }
    }

    /** Collects the WARN messages of the pagination logger while open. */
    private static final class Warnings implements AutoCloseable {
        private final Logger logger = (Logger) LoggerFactory.getLogger("com.demcha.compose.engine.pagination");
        private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

        Warnings() {
            appender.start();
            logger.addAppender(appender);
        }

        List<String> messages() {
            return appender.list.stream()
                    .filter(event -> event.getLevel() == Level.WARN)
                    .map(ILoggingEvent::getFormattedMessage)
                    .toList();
        }

        @Override
        public void close() {
            logger.detachAppender(appender);
        }
    }

    /**
     * Compile N returns graph N, and refuses {@code Block[N]} when
     * {@code refusedHeights[N]} is not null.
     */
    private void compileRefusing(LayoutGraph[] graphs, Double... refusedHeights) {
        AtomicInteger compiles = new AtomicInteger();
        when(compiler.compile(any(), any(), any(), any())).thenAnswer(inv -> {
            int pass = compiles.getAndIncrement();
            if (refusedHeights[pass] != null) {
                inv.getArgument(3, CapacityRefusals.class).refuse("Block[" + pass + "]", refusedHeights[pass], 100);
            }
            return graphs[pass];
        });
    }
}
