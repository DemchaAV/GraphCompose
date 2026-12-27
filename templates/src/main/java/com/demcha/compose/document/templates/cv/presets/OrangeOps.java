package com.demcha.compose.document.templates.cv.presets;

import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.dsl.RowBuilder;
import com.demcha.compose.document.dsl.SectionBuilder;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.templates.api.DocumentTemplate;
import com.demcha.compose.document.templates.cv.components.SectionLookup;
import com.demcha.compose.document.templates.cv.data.CvDocument;
import com.demcha.compose.document.templates.cv.data.CvSection;
import com.demcha.compose.document.templates.cv.data.EntriesSection;
import com.demcha.compose.document.templates.cv.data.ParagraphSection;
import com.demcha.compose.document.templates.cv.data.SkillsSection;
import com.demcha.compose.font.FontName;

import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

import static com.demcha.compose.document.templates.cv.presets.OrangeOpsStyles.ASIDE_CELL_WEIGHT;
import static com.demcha.compose.document.templates.cv.presets.OrangeOpsStyles.COLUMN_RULE_THICKNESS;
import static com.demcha.compose.document.templates.cv.presets.OrangeOpsStyles.GUTTER;
import static com.demcha.compose.document.templates.cv.presets.OrangeOpsStyles.LATER_PAGE_TOP;
import static com.demcha.compose.document.templates.cv.presets.OrangeOpsStyles.MAIN_CELL_WEIGHT;
import static com.demcha.compose.document.templates.cv.presets.OrangeOpsStyles.MARGIN_BOTTOM;
import static com.demcha.compose.document.templates.cv.presets.OrangeOpsStyles.MARGIN_TOP;
import static com.demcha.compose.document.templates.cv.presets.OrangeOpsStyles.MARGIN_X;
import static com.demcha.compose.document.templates.cv.presets.OrangeOpsStyles.PAGE;
import static com.demcha.compose.document.templates.cv.presets.OrangeOpsStyles.RULE;

/**
 * Orange Ops — an operations CV: a two-tone name over a dark role bar
 * with accent slashes, a contact strip across the page, and a body split into a
 * narrow aside of skills, achievement discs, a degree and certifications
 * against a wide column of profile, roles, a metric strip and closing lines.
 *
 * <h2>The caller registers the display family</h2>
 *
 * <p>The sheet is set in Lato, with Oswald for the name, the headings and the
 * achievement titles. Oswald is not one of the families
 * {@code graph-compose-fonts} carries and the templates artifact carries no
 * fonts at all, so the family is <em>named</em> here and registered by whoever
 * composes the document:</p>
 *
 * <pre>{@code
 * document.registerFontFamily(
 *         FontFamilyDefinition.classpath(OrangeOps.DISPLAY_FONT, "/fonts/oswald/Oswald-Regular.ttf")
 *                 .wordFamily("Oswald")
 *                 .boldResource("/fonts/oswald/Oswald-SemiBold.ttf")
 *                 .build());
 * DocumentTemplate<CvDocument> template = OrangeOps.create();
 * template.compose(document, cv);
 * }</pre>
 *
 * <p>Without that registration the layout fails, naming the family. Register a
 * condensed face under the name: every length on the sheet was measured against
 * one, and the name alone is set at the size whose cap band matches the
 * design's, so a wider face runs it off the page. Register it before
 * {@code compose}, as above: whether the CV goes on to a second page is decided
 * there, and without the family it is composed as one sheet.</p>
 *
 * <h2>Why the page margins are zero</h2>
 *
 * <p>The role bar bleeds past the left margin to the paper's edge, and a
 * section's bleed extends its own fill rather than a shape inside it — so it
 * cannot carry the trapezoid out to the edge. The session therefore takes
 * {@link DocumentInsets} of zero on both sides and each band applies the
 * horizontal margin as its own padding: one constant in four places rather than
 * a special case for one band.</p>
 *
 * <h2>Every horizontal pair inside a column is a table or a layer stack</h2>
 *
 * <p>The aside and the main column are row cells, and a row cannot nest inside
 * one. So every horizontal arrangement inside them is a table, a layer stack,
 * or an inline run — never a nested row. A table cell here is only ever given a
 * paragraph or a spacer: a section with composite children in a cell reserves
 * its box and draws nothing.</p>
 *
 * <h2>One page, and what happens past it</h2>
 *
 * <p>A CV that fits the sheet is drawn as designed. A longer one goes on to as
 * many pages as it needs: each column fills the page under the masthead and
 * continues on the next one, which has no masthead and a margin at its top. The
 * profile, a role, an achievement card, the degree and each of the lists — the
 * skills, the certifications, the metric strip and the closing lines — move to
 * another page whole. A heading stays with the first entry under it and is not
 * repeated, and the hairline above a block is left behind when the block opens a
 * page.</p>
 *
 * <p>Any of those that is taller than a page raises
 * {@link com.demcha.compose.document.exceptions.AtomicNodeTooLargeException
 * AtomicNodeTooLargeException}, whose message names it, from {@code compose} and
 * not from the render. One that would fit a page but for the margin at its top
 * is refused too, unless both columns whole fit a page: then the CV stays the one
 * sheet, whose columns go to page 2 with nothing left under the masthead.</p>
 *
 * <p>The pages are fixed in {@code compose}, for the A4 page and the margin the
 * preset sets there. A page size or a margin set on the session afterwards does
 * not change which blocks share a page: a larger page is not filled further, and
 * on a smaller one the columns of a page can go to the next one whole, with an
 * empty page left behind, or be refused at the render. Set {@code pageMargins},
 * and any header or footer that takes room from the page, before it. Every page
 * after the first is planned by the height of the second and the width of the
 * first. Where the columns of a page then do not fit it, the CV stays the one
 * sheet if that can be drawn. If not, a page can stay empty, or the render
 * refuses the CV.</p>
 *
 * <h2>How a document reaches its berth</h2>
 *
 * <p>The columns are fixed, so the preset assigns each section a berth by title
 * rather than reading {@link
 * com.demcha.compose.document.templates.cv.data.Slot}. It has eight — four in
 * the aside and four in the main column, in the order the design stacks
 * them:</p>
 *
 * <ul>
 *   <li>skills, a {@link SkillsSection} whose groups are flattened into one
 *       dotted list — the design draws no group names;</li>
 *   <li>achievements, an {@link EntriesSection} whose entries carry a mark, a
 *       title and a body — the discs;</li>
 *   <li>education, an {@link EntriesSection} whose first entry is drawn, its
 *       body one line per line;</li>
 *   <li>certifications, an {@link EntriesSection} of a title over its issuer;</li>
 *   <li>the profile, a {@link ParagraphSection};</li>
 *   <li>experience, an {@link EntriesSection} whose bodies are bullets;</li>
 *   <li>the metric strip, an {@link EntriesSection} whose entries carry the
 *       number as the title and the caption below it as the body;</li>
 *   <li>the closing lines, an {@link EntriesSection} of a label and its value.</li>
 * </ul>
 *
 * <p>A section whose title matches no berth is not drawn, and a berth with no
 * section takes its heading, its rule and its join hairline with it.</p>
 *
 * <p>A main-column berth's title is split at its first opening bracket: what
 * comes before is the heading, and the bracket and everything after it is set
 * smaller beside it, which is how the design writes {@code KEY KPI SNAPSHOT
 * (Recent 12 Months)}. An aside heading is drawn whole.</p>
 *
 * <h2>The marks and the links</h2>
 *
 * <p>An achievement, the degree, a metric and a closing line each take the mark
 * its entry names in {@code CvEntry.icon()}, from this preset's own vocabulary,
 * and an unknown token is reported as a data error naming the set. An entry
 * with no token is drawn without a mark.</p>
 *
 * <p>The email, the phone and each link are reachable from the PDF, with the
 * {@code mailto:} and {@code tel:} targets built from the values. A link is
 * drawn as its own label with the address behind it, so the contact strip's
 * width does not depend on how long an address happens to be, and it takes the
 * mark of the network it points at or the globe. An achievement title, a job
 * title, the degree and a certification become links when their entry carries
 * {@code CvEntry.link()}.</p>
 *
 * @since 2.4.0
 */
public final class OrangeOps {

    /** Stable identifier of this preset. */
    public static final String ID = "orange-ops";

    /** Human-readable name of this preset. */
    public static final String DISPLAY_NAME = "Orange Ops";

    /**
     * The display family this preset sets its name and headings in.
     *
     * <p>Named, not carried — register a family under this name on the session
     * before composing. See the class documentation.</p>
     */
    public static final FontName DISPLAY_FONT = OrangeOpsStyles.DISPLAY_FONT;

    private static final List<String> PROFILE_KEYS =
            List.of("profile", "summary", "about");
    private static final List<String> SKILL_KEYS =
            List.of("skills", "expertise", "competencies");
    private static final List<String> ACHIEVEMENT_KEYS =
            List.of("achievements", "awards", "highlights");
    private static final List<String> EDUCATION_KEYS =
            List.of("education", "qualifications");
    private static final List<String> CERTIFICATION_KEYS =
            List.of("certifications", "certificates", "licences", "licenses");
    private static final List<String> EXPERIENCE_KEYS =
            List.of("experience", "employment", "work history", "career");
    private static final List<String> METRIC_KEYS =
            List.of("kpi", "metrics", "snapshot", "results");
    private static final List<String> ADDITIONAL_KEYS =
            List.of("additional", "other", "extras", "interests");

    private OrangeOps() {
    }

    /**
     * Creates the template.
     *
     * @return a template composing a {@link CvDocument}
     */
    public static DocumentTemplate<CvDocument> create() {
        return new Template();
    }

    private record Template() implements DocumentTemplate<CvDocument> {

        @Override
        public String id() {
            return ID;
        }

        @Override
        public String displayName() {
            return DISPLAY_NAME;
        }

        @Override
        public void compose(DocumentSession document, CvDocument doc) {
            Objects.requireNonNull(document, "document");
            Objects.requireNonNull(doc, "doc");
            List<CvSection> sections = doc.sections();

            SkillsSection skills = berth(sections, SkillsSection.class, SKILL_KEYS);
            ParagraphSection profile = berth(sections, ParagraphSection.class, PROFILE_KEYS);

            // Six berths take the same shape, so each is claimed against what
            // the ones before it took: the metric keys are broad enough to
            // catch an achievements block titled "Results", and the closing
            // keys broad enough to catch anything left over.
            EntriesSection achievements =
                    berth(sections, EntriesSection.class, ACHIEVEMENT_KEYS);
            EntriesSection education =
                    berth(sections, EntriesSection.class, EDUCATION_KEYS, achievements);
            EntriesSection certifications = berth(sections, EntriesSection.class,
                    CERTIFICATION_KEYS, achievements, education);
            EntriesSection experience = berth(sections, EntriesSection.class,
                    EXPERIENCE_KEYS, achievements, education, certifications);
            EntriesSection metrics = berth(sections, EntriesSection.class,
                    METRIC_KEYS, achievements, education, certifications, experience);
            EntriesSection additional = berth(sections, EntriesSection.class, ADDITIONAL_KEYS,
                    achievements, education, certifications, experience, metrics);

            // Every length on the sheet is a share of the design's own grid, so
            // the preset sets the page and its margins rather than following
            // what the caller configured.
            document.pageSize(PAGE).margin(new DocumentInsets(MARGIN_TOP, 0, MARGIN_BOTTOM, 0));

            Consumer<PageFlowBuilder> top = page -> {
                page.name("OrangeOpsCv");
                page.spacing(0);
                OrangeOpsMasthead.render(page, doc.identity());
            };
            Runnable sheet = () -> document.pageFlow(page -> {
                top.accept(page);
                page.addRow("Body", row -> body(row,
                        side -> OrangeOpsAside.compose(side, skills, achievements, education,
                                certifications),
                        main -> OrangeOpsMain.compose(main, profile, experience, metrics,
                                additional)));
            });
            SheetOrPages.compose(document, sheet, top, room -> {
                List<ColumnPages.Block> asidePieces =
                        OrangeOpsAside.pieces(skills, achievements, education, certifications);
                List<ColumnPages.Block> mainPieces =
                        OrangeOpsMain.pieces(profile, experience, metrics, additional);
                double firstPage = room.firstPage();
                double laterPages = room.nextPage() - LATER_PAGE_TOP;
                ColumnPages.Plan plan = ColumnPages.split(document, room.page(), List.of(
                        new ColumnPages.Column(0, room.width() * MAIN_CELL_WEIGHT,
                                MARGIN_X, GUTTER / 2, firstPage, laterPages, asidePieces),
                        new ColumnPages.Column(room.width() * ASIDE_CELL_WEIGHT, 0,
                                GUTTER / 2, MARGIN_X, firstPage, laterPages, mainPieces)));
                document.pageFlow(page -> {
                    top.accept(page);
                    // The top margin stands above the row and not in its columns: the divider
                    // is an edge of the main cell and would run up through its padding.
                    ColumnPages.addRows(page, plan, "Body", LATER_PAGE_TOP, (row, index) -> body(row,
                            side -> ColumnPages.compose(side, asidePieces, plan.blocks(0, index)),
                            main -> ColumnPages.compose(main, mainPieces, plan.blocks(1, index))));
                });
                return plan.pages();
            });
        }

        /** The two columns of one page, side by side, with the divider between them. */
        private static void body(RowBuilder row, Consumer<SectionBuilder> aside,
                                 Consumer<SectionBuilder> wide) {
            row.spacing(0);
            row.weights(ASIDE_CELL_WEIGHT, MAIN_CELL_WEIGHT);
            row.addSection("Aside", side -> {
                side.spacing(0);
                side.padding(0f, (float) (GUTTER / 2), 0f, (float) MARGIN_X);
                aside.accept(side);
            });
            row.addSection("Main", main -> {
                main.spacing(0);
                main.padding(0f, (float) MARGIN_X, 0f, (float) (GUTTER / 2));
                // The divider is the main cell's own left accent: its x
                // is that cell's left edge, so it cannot drift from the
                // split, and its height is the column's. A page
                // background would fix both by ratio and drift the
                // moment the content changed.
                main.accentLeft(RULE, COLUMN_RULE_THICKNESS);
                wide.accept(main);
            });
        }

        /**
         * The first section of the wanted shape whose title names this berth,
         * skipping any another berth has already claimed, or {@code null} when
         * the document fills no such berth.
         */
        @SafeVarargs
        private static <T extends CvSection> T berth(List<CvSection> sections, Class<T> type,
                                                     List<String> keys, T... taken) {
            for (CvSection section : sections) {
                if (!type.isInstance(section) || isTaken(section, taken)) {
                    continue;
                }
                for (String key : keys) {
                    if (SectionLookup.titleContains(section.title(), key)) {
                        return type.cast(section);
                    }
                }
            }
            return null;
        }

        private static boolean isTaken(CvSection section, CvSection[] taken) {
            for (CvSection claimed : taken) {
                if (section == claimed) {
                    return true;
                }
            }
            return false;
        }
    }
}
