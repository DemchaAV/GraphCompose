package com.demcha.compose.document.layout;

import com.demcha.compose.document.exceptions.AtomicNodeTooLargeException;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.node.SpacerNode;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.engine.components.style.Margin;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.stubbing.Answer;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Engine-level contract for {@link SplittableLeafCompiler}, extracted from
 * {@link LayoutCompiler}. Whole-document pagination is guarded end-to-end by the
 * qa parity / snapshot suites; these pin the split loop's decisions — a piece
 * that fits whole, the no-progress guard, the too-large throw, and where a piece goes
 * when that refusal is deferred — in isolation with a stub {@link NodeDefinition} so
 * the branches are exercised directly.
 */
class SplittableLeafCompilerTest {

    // 200×100 canvas, 10pt margins → ~80pt of inner content height per page.
    private CompilerState state = new CompilerState(LayoutCanvas.from(200, 100, Margin.of(10)));

    @SuppressWarnings("unchecked")
    private final NodeDefinition<DocumentNode> definition = mock(NodeDefinition.class);
    private final PrepareContext prepareContext = mock(PrepareContext.class);
    private final FragmentContext fragmentContext = mock(FragmentContext.class);
    private final List<PlacedNode> nodes = new ArrayList<>();
    private final List<PlacedFragment> fragments = new ArrayList<>();

    private static PreparedNode<DocumentNode> leaf(double height) {
        DocumentNode node = new SpacerNode("leaf", 100, height, DocumentInsets.zero(), DocumentInsets.zero());
        return PreparedNode.leaf(node, new MeasureResult(100, height));
    }

    private void compile(PreparedNode<DocumentNode> prepared) {
        SplittableLeafCompiler.compile(prepared, definition, "leaf", "leaf", null, 0, 1,
                10, 180, false, new CompileContext(state, prepareContext, fragmentContext, nodes, fragments));
    }

    @Test
    void aPieceThatFitsWholeIsPlacedOnASinglePage() {
        when(definition.emitFragments(any(), any(), any()))
                .thenReturn(List.of(new LayoutFragment("leaf", 0, 0.0, 0.0, 100, 10, "band")));

        compile(leaf(10)); // 10pt fits in the ~80pt page.

        assertThat(nodes).singleElement().satisfies(n -> {
            assertThat(n.startPage()).isZero();
            assertThat(n.endPage()).isZero();
        });
        assertThat(fragments).hasSize(1);
        assertThat(state.usedHeight).isGreaterThan(0.0);
    }

    @Test
    @Timeout(value = 10, unit = TimeUnit.SECONDS) // a regressed no-progress guard loops forever; fail fast instead.
    void aSplitThatReturnsTheOriginalAsItsTailIsRejectedAsNoProgress() {
        // The piece cannot fit whole, so it is split; the definition returns the
        // input as the tail — an infinite split loop the compiler must reject.
        PreparedNode<DocumentNode> tooTall = leaf(10_000);
        when(definition.split(any(), any()))
                .thenReturn(new PreparedSplitResult<>(leaf(20), tooTall));

        assertThatThrownBy(() -> compile(tooTall))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("did not make progress");
    }

    @Test
    void aPieceThatCannotBeSplitOnAnEmptyPageThrowsTooLarge() {
        // Doesn't fit whole and the definition can't split it (head == null) on a
        // fresh page — it can never be placed, so the too-large error is raised.
        when(definition.split(any(), any()))
                .thenReturn(new PreparedSplitResult<>(null, null));

        assertThatThrownBy(() -> compile(leaf(10_000)))
                .isInstanceOf(AtomicNodeTooLargeException.class)
                .hasMessageContaining("page capacity");
    }

    @Test
    void aHeadTallerThanAnEmptyPageThrowsTooLarge() {
        when(definition.split(any(), any()))
                .thenReturn(new PreparedSplitResult<>(leaf(90), leaf(110)));

        assertThatThrownBy(() -> compile(leaf(200)))
                .isInstanceOf(AtomicNodeTooLargeException.class)
                .hasMessageContaining("requires outer height 90.0 but page capacity is 80.0");
    }

    /** A leaf of {@code height} whose last {@code bottomPadding} points are bottom padding. */
    private static PreparedNode<DocumentNode> paddedLeaf(double height, double bottomPadding) {
        DocumentNode node = new SpacerNode("leaf", 100, height,
                new DocumentInsets(0, 0, bottomPadding, 0), DocumentInsets.zero());
        return PreparedNode.leaf(node, new MeasureResult(100, height));
    }

    /**
     * Answers {@code split} with the piece itself while the request leaves room for all of
     * its height but its bottom padding, the way the built-in list and paragraph splits
     * answer, and with {@code smaller} below that; records every requested height.
     */
    private Answer<PreparedSplitResult<DocumentNode>> wholeUntilAskedForLessThanItsUnits(
            PreparedNode<DocumentNode> piece, double bottomPadding,
            PreparedSplitResult<DocumentNode> smaller, List<Double> requested) {
        double units = piece.measureResult().height() - bottomPadding;
        return inv -> {
            double height = inv.<SplitRequest>getArgument(1).remainingHeight();
            requested.add(height);
            return height >= units ? PreparedSplitResult.whole(piece) : smaller;
        };
    }

    @Test
    void aPieceWhoseUnitsFitAnEmptyPageOnlyWithoutItsBottomPaddingIsSplitAgain() {
        emitOneBandPerPiece();
        PreparedNode<DocumentNode> piece = paddedLeaf(85, 10); // 75pt of units fit the 80pt page
        PreparedNode<DocumentNode> rest = paddedLeaf(25, 10);
        List<Double> requested = new ArrayList<>();
        when(definition.split(same(piece), any())).thenAnswer(wholeUntilAskedForLessThanItsUnits(
                piece, 10, new PreparedSplitResult<>(leaf(60), rest), requested));

        compile(piece);

        assertThat(requested).containsExactly(80.0, 75.0 - 1e-3);
        assertThat(fragments).extracting(PlacedFragment::pageIndex).containsExactly(0, 1);
        assertThat(fragments).extracting(PlacedFragment::height).containsExactly(60.0, 25.0);
        assertThat(nodes).singleElement().satisfies(n -> {
            assertThat(n.startPage()).isZero();
            assertThat(n.endPage()).isEqualTo(1);
        });
    }

    @Test
    void aSecondSplitThatHelpsLeavesADeferredRefusalUnrecorded() {
        CapacityRefusals refusals = deferRefusals();
        emitOneBandPerPiece();
        PreparedNode<DocumentNode> piece = paddedLeaf(85, 10);
        when(definition.split(same(piece), any())).thenAnswer(wholeUntilAskedForLessThanItsUnits(
                piece, 10, new PreparedSplitResult<>(leaf(60), paddedLeaf(25, 10)), new ArrayList<>()));

        compile(piece);

        assertThat(fragments).extracting(PlacedFragment::pageIndex).containsExactly(0, 1);
        assertThatCode(refusals::throwIfRefused).doesNotThrowAnyException();
    }

    @Test
    @Timeout(value = 10, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void aSecondSplitThatDoesNotHelpLeavesADeferredRefusalAsItWas() {
        CapacityRefusals refusals = deferRefusals();
        emitOneBandPerPiece();
        PreparedNode<DocumentNode> piece = paddedLeaf(85, 10);
        when(definition.split(same(piece), any())).thenAnswer(wholeUntilAskedForLessThanItsUnits(
                piece, 10, new PreparedSplitResult<>(null, piece), new ArrayList<>()));

        compile(piece);

        assertThat(fragments).singleElement().satisfies(f -> {
            assertThat(f.pageIndex()).isZero();
            assertThat(f.height()).isEqualTo(85.0);
        });
        assertThatThrownBy(refusals::throwIfRefused)
                .isInstanceOf(AtomicNodeTooLargeException.class)
                .hasMessageContaining("requires outer height 85.0 but page capacity is 80.0");
    }

    @Test
    void aPieceOnAPageThatHoldsContentMovesOnWithoutASecondSplit() {
        emitOneBandPerPiece();
        state.usedHeight = 50; // 30pt left
        PreparedNode<DocumentNode> piece = paddedLeaf(35, 10); // 25pt of units fit, 35 do not
        List<Double> requested = new ArrayList<>();
        when(definition.split(same(piece), any())).thenAnswer(wholeUntilAskedForLessThanItsUnits(
                piece, 10, new PreparedSplitResult<>(leaf(15), paddedLeaf(20, 10)), requested));

        compile(piece);

        assertThat(requested).containsExactly(30.0);
        assertThat(fragments).singleElement().satisfies(f -> {
            assertThat(f.pageIndex()).isEqualTo(1);
            assertThat(f.height()).isEqualTo(35.0);
        });
    }

    /** As above, on the empty page after a cut-short inset: 30pt there, 80pt on the next. */
    @Test
    void aPieceOnThePageAfterACutShortInsetMovesOnWithoutASecondSplit() {
        LayoutCanvas canvas = LayoutCanvas.from(200, 100, Margin.of(10));
        state = new CompilerState(canvas, PageGeometry.of(canvas, List.of(
                new PageMarginOverride(1, 2, new Margin(35, 10, 35, 10)))));
        state.usedHeight = 70;
        state.closeBottomSpace(16);
        emitOneBandPerPiece();
        PreparedNode<DocumentNode> piece = paddedLeaf(35, 10);
        List<Double> requested = new ArrayList<>();
        when(definition.split(same(piece), any())).thenAnswer(wholeUntilAskedForLessThanItsUnits(
                piece, 10, new PreparedSplitResult<>(leaf(15), paddedLeaf(20, 10)), requested));

        compile(piece);

        assertThat(requested).containsExactly(30.0);
        assertThat(fragments).singleElement().satisfies(f -> {
            assertThat(f.pageIndex()).isEqualTo(2);
            assertThat(f.height()).isEqualTo(35.0);
        });
    }

    @Test
    void noSecondSplitIsAskedForWhenItWouldRepeatTheFirst() {
        // 90pt of units do not fit the 80pt page even without the bottom padding.
        PreparedNode<DocumentNode> piece = paddedLeaf(100, 10);
        List<Double> requested = new ArrayList<>();
        when(definition.split(same(piece), any())).thenAnswer(inv -> {
            requested.add(inv.<SplitRequest>getArgument(1).remainingHeight());
            return new PreparedSplitResult<>(leaf(90), paddedLeaf(10, 10));
        });

        assertThatThrownBy(() -> compile(piece))
                .isInstanceOf(AtomicNodeTooLargeException.class)
                .hasMessageContaining("requires outer height 90.0 but page capacity is 80.0");
        assertThat(requested).containsExactly(80.0);
    }

    @Test
    void aPieceWithoutBottomPaddingIsRefusedAfterOneSplit() {
        PreparedNode<DocumentNode> piece = leaf(85);
        List<Double> requested = new ArrayList<>();
        when(definition.split(same(piece), any())).thenAnswer(wholeUntilAskedForLessThanItsUnits(
                piece, 10, new PreparedSplitResult<>(leaf(60), leaf(25)), requested));

        assertThatThrownBy(() -> compile(piece))
                .isInstanceOf(AtomicNodeTooLargeException.class)
                .hasMessageContaining("requires outer height 85.0 but page capacity is 80.0");
        assertThat(requested).containsExactly(80.0);
    }

    /** Second splits that do not help: the refusal names the first split's head. */
    static Stream<Arguments> secondSplitsThatDoNotHelp() {
        PreparedNode<DocumentNode> piece = paddedLeaf(85, 10);
        return Stream.of(
                Arguments.of(Named.of("no head", new PreparedSplitResult<>(null, piece)), piece),
                Arguments.of(Named.of("a head that still does not fit",
                        new PreparedSplitResult<>(leaf(82), paddedLeaf(13, 10))), piece),
                Arguments.of(Named.of("the piece itself as the tail",
                        new PreparedSplitResult<>(leaf(10), piece)), piece));
    }

    @ParameterizedTest
    @MethodSource("secondSplitsThatDoNotHelp")
    @Timeout(value = 10, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void aSecondSplitThatDoesNotHelpLeavesTheRefusalAsItWas(
            PreparedSplitResult<DocumentNode> second, PreparedNode<DocumentNode> piece) {
        List<Double> requested = new ArrayList<>();
        when(definition.split(same(piece), any())).thenAnswer(
                wholeUntilAskedForLessThanItsUnits(piece, 10, second, requested));

        assertThatThrownBy(() -> compile(piece))
                .isInstanceOf(AtomicNodeTooLargeException.class)
                .hasMessageContaining("requires outer height 85.0 but page capacity is 80.0");
        assertThat(requested).containsExactly(80.0, 75.0 - 1e-3);
    }

    /**
     * The two ways a split can leave nothing to place on an empty page, and the height
     * each refusal names. Without a head, the built-in definitions return the piece they
     * were given as the tail.
     */
    static Stream<Arguments> unplaceableSplits() {
        Answer<PreparedSplitResult<DocumentNode>> noHead =
                inv -> new PreparedSplitResult<>(null, inv.getArgument(0));
        Answer<PreparedSplitResult<DocumentNode>> tallHead =
                inv -> new PreparedSplitResult<>(leaf(90), leaf(110));
        return Stream.of(
                Arguments.of(Named.of("no head", noHead), 200.0),
                Arguments.of(Named.of("head taller than the page", tallHead), 90.0));
    }

    @ParameterizedTest
    @MethodSource("unplaceableSplits")
    // A refused piece that is never placed loops forever and ignores an interrupt, so the
    // timeout needs its own thread.
    @Timeout(value = 10, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void aDeferredRefusalOfTheFirstPiecePlacesTheWholeLeafOnTheEmptyPage(
            Answer<PreparedSplitResult<DocumentNode>> unplaceable, double refusedHeight) {
        CapacityRefusals refusals = deferRefusals();
        emitOneBandPerPiece();
        state.usedHeight = 50; // 30pt left: the leaf moves on first, as only an empty page refuses it.
        when(definition.split(any(), any())).thenAnswer(unplaceable);

        compile(leaf(200));

        assertThat(nodes).singleElement().satisfies(n -> {
            assertThat(n.startPage()).isEqualTo(1);
            assertThat(n.endPage()).isEqualTo(1);
            assertThat(n.placementX()).isEqualTo(10.0);
            assertThat(n.placementY()).isEqualTo(90.0 - 200.0);
        });
        assertThat(fragments).singleElement().satisfies(f -> {
            assertThat(f.pageIndex()).isEqualTo(1);
            assertThat(f.y()).isEqualTo(90.0 - 200.0);
            assertThat(f.height()).isEqualTo(200.0);
        });
        assertThat(state.pageIndex).isEqualTo(1);
        assertThat(state.maxTouchedPage).isEqualTo(1);
        assertThat(state.usedHeight).isEqualTo(200.0);
        assertThat(state.remainingHeight()).isZero();
        assertThatThrownBy(refusals::throwIfRefused)
                .isInstanceOf(AtomicNodeTooLargeException.class)
                .hasMessageContaining("'leaf' requires outer height " + refusedHeight
                                      + " but page capacity is 80.0");
    }

    @ParameterizedTest
    @MethodSource("unplaceableSplits")
    @Timeout(value = 10, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void aDeferredRefusalOfALaterPiecePlacesTheRestOnItsPage(
            Answer<PreparedSplitResult<DocumentNode>> unplaceable, double refusedHeight) {
        CapacityRefusals refusals = deferRefusals();
        emitOneBandPerPiece();
        PreparedNode<DocumentNode> whole = leaf(260);
        PreparedNode<DocumentNode> rest = leaf(200);
        when(definition.split(same(whole), any())).thenReturn(new PreparedSplitResult<>(leaf(60), rest));
        when(definition.split(same(rest), any())).thenAnswer(unplaceable);

        compile(whole);

        // The record starts where the first piece stands and ends on the refused page.
        assertThat(nodes).singleElement().satisfies(n -> {
            assertThat(n.startPage()).isZero();
            assertThat(n.endPage()).isEqualTo(1);
            assertThat(n.placementX()).isEqualTo(10.0);
            assertThat(n.placementY()).isEqualTo(90.0 - 60.0);
            assertThat(n.placementHeight()).isEqualTo(260.0);
        });
        assertThat(fragments).extracting(PlacedFragment::pageIndex).containsExactly(0, 1);
        assertThat(fragments).extracting(PlacedFragment::y).containsExactly(90.0 - 60.0, 90.0 - 200.0);
        assertThat(fragments).extracting(PlacedFragment::height).containsExactly(60.0, 200.0);
        assertThat(state.pageIndex).isEqualTo(1);
        assertThat(state.usedHeight).isEqualTo(200.0);
        assertThatThrownBy(refusals::throwIfRefused)
                .isInstanceOf(AtomicNodeTooLargeException.class)
                .hasMessageContaining("'leaf' requires outer height " + refusedHeight
                                      + " but page capacity is 80.0");
    }

    /**
     * Page 2 has 30pt of content height and page 3 80pt, and the end of page 1 cut a
     * closing inset short. A leaf that either kind of split leaves with nothing to place on
     * page 2 moves on to page 3 instead of being refused.
     */
    @ParameterizedTest
    @MethodSource("unplaceableSplitsAlone")
    @Timeout(value = 10, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void aLeafRefusedOnThePageAfterACutShortInsetMovesToTheTallerPageAfterIt(
            Answer<PreparedSplitResult<DocumentNode>> unplaceable) {
        LayoutCanvas canvas = LayoutCanvas.from(200, 100, Margin.of(10));
        state = new CompilerState(canvas, PageGeometry.of(canvas, List.of(
                new PageMarginOverride(1, 2, new Margin(35, 10, 35, 10)))));
        state.usedHeight = 70;
        state.closeBottomSpace(16);
        emitOneBandPerPiece();
        when(definition.split(any(), any())).thenAnswer(unplaceable);

        compile(leaf(60));

        assertThat(nodes).singleElement().satisfies(n -> {
            assertThat(n.startPage()).isEqualTo(2);
            assertThat(n.endPage()).isEqualTo(2);
            assertThat(n.placementY()).isEqualTo(90.0 - 60.0);
        });
        assertThat(fragments).singleElement().satisfies(f -> assertThat(f.pageIndex()).isEqualTo(2));
    }

    /** The two unplaceable splits, without the height a refusal names. */
    static Stream<Arguments> unplaceableSplitsAlone() {
        return unplaceableSplits().map(arguments -> Arguments.of(arguments.get()[0]));
    }

    private CapacityRefusals deferRefusals() {
        CapacityRefusals refusals = CapacityRefusals.deferring();
        state = new CompilerState(LayoutCanvas.from(200, 100, Margin.of(10)), null, refusals);
        return refusals;
    }

    private void emitOneBandPerPiece() {
        when(definition.emitFragments(any(), any(), any())).thenAnswer(inv -> {
            MeasureResult piece = inv.<PreparedNode<DocumentNode>>getArgument(0).measureResult();
            return List.of(new LayoutFragment("leaf", 0, 0.0, 0.0, piece.width(), piece.height(), "band"));
        });
    }
}
