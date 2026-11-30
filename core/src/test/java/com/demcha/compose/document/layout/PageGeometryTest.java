package com.demcha.compose.document.layout;

import com.demcha.compose.engine.components.style.Margin;
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A page geometry is a value: a layout graph carries it, and two layouts laid out alike are equal
 * and print alike. It also says whether every page has the same margin, by the margins the pages
 * end up with and not by the overrides.
 */
class PageGeometryTest {

    private static final Margin OWN = Margin.of(36);
    private static final Margin OTHER = new Margin(36, 36, 136, 36);
    private static final int TO_THE_END = Integer.MAX_VALUE;
    private static final LayoutCanvas CANVAS = LayoutCanvas.from(400, 600, OWN);

    @Test
    void twoResolversOfTheSameCanvasAndOverridesAreEqual() {
        PageGeometry one = PageGeometry.of(CANVAS, List.of(new PageMarginOverride(1, Integer.MAX_VALUE,
                new Margin(36, 36, 136, 36))));
        PageGeometry other = PageGeometry.of(CANVAS, List.of(new PageMarginOverride(1, Integer.MAX_VALUE,
                new Margin(36, 36, 136, 36))));

        assertThat(one).isEqualTo(other).hasSameHashCodeAs(other);
        assertThat(one.toString()).isEqualTo(other.toString());
        assertThat(one).isNotEqualTo(PageGeometry.of(CANVAS, List.of()));
    }

    @Test
    void aLayoutGraphGivenNoGeometryHasTheCanvasMarginOnEveryPage() {
        LayoutGraph graph = new LayoutGraph(CANVAS, 2, List.of(), List.of());

        assertThat(graph.pageGeometry()).isEqualTo(PageGeometry.of(CANVAS, List.of()));
        assertThat(graph.pageGeometry().marginForPage(1)).isEqualTo(CANVAS.margin());
    }

    static Stream<Named<List<PageMarginOverride>>> overridesThatLeaveOneMargin() {
        return Stream.of(
                Named.of("no overrides", List.of()),
                Named.of("the canvas margin on one page", List.of(page(1, OWN))),
                Named.of("the canvas margin on every page", List.of(new PageMarginOverride(0, TO_THE_END, OWN))),
                Named.of("another margin that a later override covers completely",
                        List.of(page(2, OTHER), new PageMarginOverride(1, 4, OWN))),
                Named.of("one new margin, from two overrides that meet",
                        List.of(new PageMarginOverride(3, TO_THE_END, OTHER), new PageMarginOverride(0, 3, OTHER))));
    }

    @ParameterizedTest
    @MethodSource("overridesThatLeaveOneMargin")
    void marginsThatComeOutTheSameOnEveryPageAreUniform(List<PageMarginOverride> overrides) {
        assertThat(PageGeometry.of(CANVAS, overrides).hasUniformMargin()).isTrue();
    }

    /**
     * No override covers page index {@code Integer.MAX_VALUE}, so reading an open end as a
     * page would find the canvas margin there.
     */
    @Test
    void anOpenEndIsNotReadAsAPage() {
        PageGeometry geometry = PageGeometry.of(CANVAS, List.of(new PageMarginOverride(0, TO_THE_END, OTHER)));
        assertThat(geometry.marginForPage(Integer.MAX_VALUE)).isEqualTo(OWN);

        assertThat(geometry.hasUniformMargin()).isTrue();
    }

    static Stream<Named<List<PageMarginOverride>>> overridesThatLeaveTwoMargins() {
        return Stream.of(
                Named.of("one page", List.of(page(1, OTHER))),
                Named.of("the first page only", List.of(page(0, OTHER))),
                Named.of("the first three pages, so only a page after the range differs",
                        List.of(new PageMarginOverride(0, 3, OTHER))),
                Named.of("a range", List.of(new PageMarginOverride(2, 5, OTHER))),
                Named.of("from a later page on", List.of(new PageMarginOverride(1, TO_THE_END, OTHER))),
                Named.of("a page few documents reach", List.of(page(5000, OTHER))),
                Named.of("a new margin from the first page on, with a later exception",
                        List.of(new PageMarginOverride(0, TO_THE_END, OTHER), page(4, OWN))),
                Named.of("another margin that a later override covers in part",
                        List.of(new PageMarginOverride(1, 4, OTHER), new PageMarginOverride(1, 3, OWN))),
                Named.of("only the top", List.of(page(1, new Margin(37, 36, 36, 36)))),
                Named.of("only the right", List.of(page(1, new Margin(36, 37, 36, 36)))),
                Named.of("only the bottom", List.of(page(1, new Margin(36, 36, 37, 36)))),
                Named.of("only the left", List.of(page(1, new Margin(36, 36, 36, 37)))),
                Named.of("a content area of the same size, moved", List.of(page(1, new Margin(26, 26, 46, 46)))),
                Named.of("a difference smaller than any layout tolerance",
                        List.of(page(1, new Margin(36, 36, 36 + 1e-9, 36)))));
    }

    @ParameterizedTest
    @MethodSource("overridesThatLeaveTwoMargins")
    void aPageThatEndsUpWithAnotherMarginIsNotUniform(List<PageMarginOverride> overrides) {
        assertThat(PageGeometry.of(CANVAS, overrides).hasUniformMargin()).isFalse();
    }

    /** A negative zero places everything where zero does, though the two margins are not equal. */
    @Test
    void aNegativeZeroIsTheSameMarginAsZero() {
        Margin negativeZero = new Margin(-0.0, -0.0, -0.0, -0.0);
        assertThat(negativeZero).isNotEqualTo(Margin.zero());

        assertThat(PageGeometry.of(LayoutCanvas.from(400, 600, Margin.zero()), List.of(page(1, negativeZero)))
                .hasUniformMargin()).isTrue();
    }

    /**
     * Every list of up to three overrides that start on one of the first three pages,
     * closed or open-ended, against a check of each page up to the one after the last bound.
     */
    @Test
    void theAnswerMatchesAPageByPageCheck() {
        List<PageMarginOverride> choices = new ArrayList<>();
        for (int from = 0; from < 3; from++) {
            for (int to : new int[]{1, 2, 3, TO_THE_END}) {
                if (to > from) {
                    choices.add(new PageMarginOverride(from, to, OWN));
                    choices.add(new PageMarginOverride(from, to, OTHER));
                }
            }
        }
        List<List<PageMarginOverride>> lists = new ArrayList<>();
        for (PageMarginOverride a : choices) {
            lists.add(List.of(a));
            for (PageMarginOverride b : choices) {
                lists.add(List.of(a, b));
                for (PageMarginOverride c : choices) {
                    lists.add(List.of(a, b, c));
                }
            }
        }

        assertThat(lists).hasSize(18 + 18 * 18 + 18 * 18 * 18).allSatisfy(overrides -> {
            PageGeometry geometry = PageGeometry.of(CANVAS, overrides);
            boolean same = true;
            for (int page = 1; page <= 4; page++) {
                same &= geometry.marginForPage(page).equals(geometry.marginForPage(0));
            }
            assertThat(geometry.hasUniformMargin()).isEqualTo(same);
        });
    }

    private static PageMarginOverride page(int pageIndex, Margin margin) {
        return new PageMarginOverride(pageIndex, pageIndex + 1, margin);
    }
}
