package com.demcha.compose.document.templates.cv.presets;

import com.demcha.compose.document.dsl.SectionBuilder;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.node.LayerAlign;
import com.demcha.compose.document.node.ListMarker;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentLetterSpacing;
import com.demcha.compose.document.style.DocumentRowColumn;
import com.demcha.compose.document.templates.cv.components.SectionLookup;
import com.demcha.compose.document.templates.cv.data.CvEntry;
import com.demcha.compose.document.templates.cv.data.CvIdentity;
import com.demcha.compose.document.templates.cv.data.EntriesSection;
import com.demcha.compose.document.templates.cv.data.ParagraphSection;

import java.util.List;

import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.ACCENT;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.BODY_SIZE;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.DATE_WEIGHT;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.DETAIL_SIZE;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.EMPLOYER_SIZE;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.EMPLOYER_TO_HIGHLIGHTS;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.ENTRY_GAP;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.ENTRY_INDENT;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.EXPERIENCE_TO_ENTRIES;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.HIGHLIGHT_ITEM_GAP;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.HIGHLIGHT_LEADING;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.INK;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.MAIN_CONTENT_WIDTH;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.MAIN_PAD_LEFT;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.MAIN_PAD_RIGHT;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.MAIN_PAD_TOP;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.MARKER_DIAMETER;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.MASTHEAD_RULE_THICKNESS;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.MASTHEAD_RULE_WIDTH;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.MASTHEAD_TO_TITLE;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.NAME_FAMILY_SIZE;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.NAME_GIVEN_SIZE;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.JOB_TITLE_SIZE;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.ROLE_SIZE;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.ROLE_TO_EMPLOYER;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.RULE;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.RULE_THICKNESS;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.RULE_TO_SUMMARY;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.SMALL_SIZE;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.SUMMARY_LEADING;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.SUMMARY_TO_EXPERIENCE;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.TITLE_TO_RULE;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.textStyle;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldStyles.JOB_TITLE_TRACKING_EM;
import static com.demcha.compose.document.templates.cv.presets.CharcoalGoldWidgets.mainHeading;

/**
 * The paper right column: the two-tone name over its tracked role, the
 * summary, and the roles held on a dated rail.
 */
final class CharcoalGoldMain {

    /** The name of the paragraph that carries the given name. */
    static final String GIVEN_NAME = "GivenName";

    /** The name of the paragraph that carries the family name. */
    static final String FAMILY_NAME = "FamilyName";

    private static final DocumentInsets FAMILY_NAME_MARGIN =
            new DocumentInsets(0, 0, (float) MASTHEAD_TO_TITLE, 0);

    private CharcoalGoldMain() {
    }

    /**
     * The two halves of the name alone, where {@link #compose} keeps their
     * place: the column's padding, then the masthead holding the name and
     * nothing under it. The preset draws this before the sidebar, so a reader
     * that follows the content stream meets the name before the contact
     * heading.
     *
     * @param column     a layer inset to the main column
     * @param givenName  the given name to draw
     * @param familyName the family name to draw
     */
    static void composeName(SectionBuilder column, String givenName, String familyName) {
        pad(column);
        column.addSection("Masthead", block -> {
            block.spacing(0);
            renderName(block, givenName, familyName);
        });
    }

    static void compose(SectionBuilder main,
                        CvIdentity identity,
                        ReadingOrderColumns.Box givenName,
                        ReadingOrderColumns.Box familyName,
                        ParagraphSection summary,
                        EntriesSection experience) {
        main.name("MainColumn");
        pad(main);
        renderMasthead(main, identity, givenName, familyName);
        if (SectionLookup.hasContent(summary)) {
            renderSummary(main, summary);
        }
        if (SectionLookup.hasContent(experience)) {
            renderExperience(main, experience);
        }
    }

    // -- masthead --------------------------------------------------------

    private static void pad(SectionBuilder column) {
        column.spacing(0);
        column.padding((float) MAIN_PAD_TOP, (float) MAIN_PAD_RIGHT, 0f, (float) MAIN_PAD_LEFT);
    }

    /**
     * The name in two tones and two sizes — the given name in ink, the
     * family name larger and in gold.
     *
     * <p>The two halves come from {@code CvName}, which is why this preset
     * wants a structured name rather than one string: nothing else could
     * tell it where to change colour.</p>
     */
    private static void renderName(SectionBuilder block, String givenName, String familyName) {
        block.addParagraph(p -> p
                .name(GIVEN_NAME)
                .text(givenName)
                .textStyle(textStyle(NAME_GIVEN_SIZE, INK, false))
                .lineSpacing(1.0));
        block.addParagraph(p -> p
                .name(FAMILY_NAME)
                .text(familyName)
                .textStyle(textStyle(NAME_FAMILY_SIZE, ACCENT, false))
                .lineSpacing(1.0)
                .margin(0f, 0f, (float) MASTHEAD_TO_TITLE, 0f));
    }

    /**
     * The masthead under the name: the role tracked out, and the short gold
     * rule that closes the block. The name above them is drawn by
     * {@link #composeName}; stand-ins keep the place of its two halves here.
     */
    private static void renderMasthead(SectionBuilder main, CvIdentity identity,
                                       ReadingOrderColumns.Box givenName,
                                       ReadingOrderColumns.Box familyName) {
        main.addSection("Masthead", block -> {
            block.spacing(0);
            ReadingOrderColumns.holdPlace(block, "GivenNamePlace", givenName,
                    DocumentInsets.zero());
            ReadingOrderColumns.holdPlace(block, "FamilyNamePlace", familyName,
                    FAMILY_NAME_MARGIN);
            block.addParagraph(p -> p
                    .name("JobTitle")
                    .text(identity.jobTitle())
                    .textStyle(textStyle(JOB_TITLE_SIZE, INK, false)
                            .withLetterSpacing(DocumentLetterSpacing.ofFontSize(JOB_TITLE_TRACKING_EM)))
                    .margin(0f, 0f, (float) TITLE_TO_RULE, 0f));
            block.addLine(line -> line
                    .name("MastheadRule")
                    .horizontal(MASTHEAD_RULE_WIDTH)
                    .thickness(MASTHEAD_RULE_THICKNESS)
                    .color(ACCENT));
        });
    }

    // -- summary ---------------------------------------------------------

    /**
     * The opening block, one paragraph per line of the section's body. This
     * design gives it no heading, so the section's title is not drawn.
     */
    private static void renderSummary(SectionBuilder main, ParagraphSection summary) {
        main.addSection("Summary", block -> {
            block.spacing(0);
            block.margin((float) RULE_TO_SUMMARY, 0f, 0f, 0f);
            List<String> paragraphs = CharcoalGoldText.lines(summary.body());
            for (int i = 0; i < paragraphs.size(); i++) {
                int index = i;
                block.addParagraph(p -> p
                        .name("Summary_" + index)
                        .text(paragraphs.get(index))
                        .textStyle(textStyle(BODY_SIZE, INK, false))
                        .lineSpacing(SUMMARY_LEADING));
            }
        });
    }

    // -- experience ------------------------------------------------------

    /**
     * The roles held: the dates in gold at the left, and the entry itself
     * behind a hairline rail with a ringed marker capping each role.
     */
    private static void renderExperience(SectionBuilder main, EntriesSection experience) {
        main.addSection("Experience", block -> {
            block.spacing(0);
            block.margin((float) SUMMARY_TO_EXPERIENCE, 0f, 0f, 0f);
            block.keepTogether();
            mainHeading(block, experience.title());
            renderExperienceTimeline(block, experience.entries());
        });
    }

    /**
     * The roles, on one rail.
     *
     * <p>Three columns now, where the row had two: the marker has a column of its own and the
     * rail runs through its centre, so it can no longer be painted through. The leading column
     * carries the date plus the half marker the old date cell lent it, which is what keeps the
     * rail on the same line the body's border drew.</p>
     *
     * <p>Wrapped in a layer because a row nested in a row cell is refused and this sheet's main
     * column is one — the same wrapper the entries already went through.</p>
     */
    private static void renderExperienceTimeline(SectionBuilder block, List<CvEntry> entries) {
        SectionBuilder holder = new SectionBuilder();
        holder.name("ExperienceRailHolder");
        holder.spacing(0);
        holder.margin(new DocumentInsets(EXPERIENCE_TO_ENTRIES, 0, 0, 0));
        holder.addTimeline(timeline -> {
            timeline.markerOnRail()
                    .connector(RULE, RULE_THICKNESS)
                    // The old date cell, less the indent the marker gap now supplies: a row
                    // spaces every pair of columns, so the gap is paid once before the axis
                    // and once after it.
                    .leadingColumn(DocumentRowColumn.fixed(
                            DATE_WEIGHT * MAIN_CONTENT_WIDTH + MARKER_DIAMETER - ENTRY_INDENT))
                    .axisWidth(MARKER_DIAMETER)
                    .markerGap(ENTRY_INDENT - MARKER_DIAMETER / 2.0)
                    .gutter(0)
                    .spacing(ENTRY_GAP);
            for (int i = 0; i < entries.size(); i++) {
                CvEntry entry = entries.get(i);
                int index = i;
                timeline.entry(CharcoalGoldWidgets.ringMarker(index), e -> e
                        .leading(date -> date.addParagraph(p -> p
                                .name("Period_" + index)
                                .text(entry.date())
                                .textStyle(textStyle(DETAIL_SIZE, ACCENT, false))))
                        .content(body -> renderEntryBody(body, entry, index)));
            }
        });
        DocumentNode node = holder.build();
        // The timeline goes in through a layer stack rather than straight into the
        // block. A timeline publishes a row, a row cannot nest inside a row cell,
        // and this block can sit in one — the stack is what insulates it. Unwinding
        // the stacks that turn out not to need it buys no capability, so they stay
        // until that is done as its own deliberate cleanup.
        block.addLayerStack(stack -> stack
                .name("ExperienceRail")
                .layer(node, LayerAlign.TOP_LEFT, 0));
    }

    private static void renderEntryBody(SectionBuilder body, CvEntry entry, int index) {
        body.spacing(0);
        body.addParagraph(p -> {
            p.name("Role_" + index);
            p.textStyle(textStyle(ROLE_SIZE, INK, true));
            p.margin(new DocumentInsets(0, 0, ROLE_TO_EMPLOYER, 0));
            CharcoalGoldText.title(p, entry, textStyle(ROLE_SIZE, INK, true));
        });
        body.addParagraph(p -> p
                .name("Employer_" + index)
                .text(employerLine(entry))
                .textStyle(textStyle(EMPLOYER_SIZE, INK, true))
                .margin(0f, 0f, (float) EMPLOYER_TO_HIGHLIGHTS, 0f));
        List<String> highlights = CharcoalGoldText.lines(entry.body());
        if (!highlights.isEmpty()) {
            body.addList(list -> list
                    .name("Highlights_" + index)
                    .items(highlights)
                    .marker(ListMarker.bullet())
                    .textStyle(textStyle(SMALL_SIZE, INK, false))
                    .itemSpacing(HIGHLIGHT_ITEM_GAP)
                    .lineSpacing(HIGHLIGHT_LEADING));
        }
    }

    /** The employer, and the place beside it behind a raised dot. */
    private static String employerLine(CvEntry entry) {
        return entry.place().isBlank()
                ? entry.subtitle()
                : entry.subtitle() + "   ·   " + entry.place();
    }

    /**
     * The role, with the ring positioned back over the rail beside it.
     *
     * <p>The marker is placed from the title's own layer stack rather than
     * from the row, so it sits on the role's first line whatever the title
     * measures — and half its diameter left of the body's border, which puts
     * the ring centred on the rail.</p>
     */
}
