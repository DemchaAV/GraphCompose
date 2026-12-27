package com.demcha.compose.document.templates.cv.presets;

import com.demcha.compose.document.dsl.ParagraphBuilder;
import com.demcha.compose.document.dsl.SectionBuilder;
import com.demcha.compose.document.dsl.TimelineMarker;
import com.demcha.compose.document.dsl.TimelineRailEnd;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.node.LayerAlign;
import com.demcha.compose.document.node.TextAlign;
import com.demcha.compose.document.style.ClipPolicy;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentStroke;
import com.demcha.compose.document.style.DocumentTextDecoration;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.document.templates.core.text.MarkdownInline;
import com.demcha.compose.document.templates.cv.components.SectionLookup;
import com.demcha.compose.document.templates.cv.data.CvEntry;
import com.demcha.compose.document.templates.cv.data.CvIdentity;
import com.demcha.compose.document.templates.cv.data.EntriesSection;
import com.demcha.compose.document.templates.cv.data.ParagraphSection;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.ACCENT;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.BODY;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.BODY_LEADING;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.BODY_SIZE;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.BULLET_ITEM_GAP;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.BULLET_LEADING;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.DATE_OVERFLOW;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.ENTRY_EMPLOYER_TO_BULLETS;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.ENTRY_GAP;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.ENTRY_HEAD_BAND_HEIGHT;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.ENTRY_TEXT_INSET;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.ENTRY_TITLE_TO_EMPLOYER;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.ENTRY_WIDTH;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.HEADER_TO_BODY;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.INK;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.JOB_TITLE_SIZE;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.MAIN_CONTENT_WIDTH;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.MAIN_PAD_TOP;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.MAIN_RULE;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.MAIN_RULE_THICKNESS;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.MARKER_DIAMETER;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.NAME_SIZE;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.NAME_TO_ROLE;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.NAVY;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.PAGE_MARGIN;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.RAIL;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.RAIL_MARGIN_LEFT;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.RAIL_WIDTH;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.ROLE_SIZE;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.ROLE_TO_SUMMARY;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.RULE_GAP_ABOVE;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.RULE_GAP_BELOW;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.SUMMARY_RULE_GAP_BELOW;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.SUMMARY_SIZE;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.TITLE_OVERFLOW;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.TROUGH;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.body;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.compact;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.style;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.tracked;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarWidgets.indentedList;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarWidgets.sectionHeader;

/**
 * The white right column: the name and role, the summary, then the roles
 * held on a timeline rail, the achievements and the certifications, each
 * opened by a hairline and a badged heading.
 */
final class NavySidebarMain {

    /** The name of the paragraph that carries the candidate's name. */
    static final String NAME = "Name";

    private static final DocumentInsets NAME_MARGIN = new DocumentInsets(0, 0, NAME_TO_ROLE, 0);

    /**
     * White space at the end of a name, with the characters after it that the
     * engine takes out before it breaks lines: Unicode category C, without the
     * direction marks and the two joiners, which it keeps.
     */
    private static final Pattern BLANK_END = Pattern.compile("\\p{javaWhitespace}"
            + "[\\p{javaWhitespace}\\p{C}&&[^\\u061C\\u200C-\\u200F\\u202A-\\u202E\\u2066-\\u2069]]*\\z");

    private NavySidebarMain() {
    }

    /**
     * The name alone, where {@link #compose} keeps its place: the column's
     * padding, then the identity block holding the name and nothing under it.
     * The preset draws this before the sidebar, so a reader that follows the
     * content stream meets the name before the contact heading.
     *
     * @param section  a layer inset to the main column
     * @param identity whose name to draw
     */
    static void composeName(SectionBuilder section, CvIdentity identity) {
        pad(section, MAIN_PAD_TOP);
        section.addSection("Identity", inner -> renderName(inner, identity));
    }

    static void compose(SectionBuilder section,
                        CvIdentity identity,
                        ReadingOrderColumns.Box name,
                        ParagraphSection summary,
                        EntriesSection experience,
                        ParagraphSection achievements,
                        ParagraphSection certifications) {
        pad(section, MAIN_PAD_TOP);
        renderIdentity(section, identity, name, ROLE_TO_SUMMARY);
        if (SectionLookup.hasContent(summary)) {
            section.addSection("Summary", inner -> renderSummary(inner, summary));
        }
        if (SectionLookup.hasContent(experience)) {
            rule(section, RULE_GAP_ABOVE, SUMMARY_RULE_GAP_BELOW);
            renderJobs(section, experience, 0, experience.entries().size() - 1);
        }
        if (SectionLookup.hasContent(achievements)) {
            rule(section, RULE_GAP_ABOVE, RULE_GAP_BELOW);
            renderAchievements(section, achievements);
        }
        if (SectionLookup.hasContent(certifications)) {
            rule(section, RULE_GAP_ABOVE, RULE_GAP_BELOW);
            renderCertifications(section, certifications);
        }
    }

    /**
     * One block of the column in a CV longer than the sheet.
     *
     * @param job   the job's index, or {@link #NO_JOB}: the jobs that share a
     *              page are strung on one rail
     * @param block the block as a plan measures it
     */
    record Piece(int job, ColumnPages.Block block) {
    }

    /** The {@link Piece#job} of a block that is not a job. */
    private static final int NO_JOB = -1;

    /**
     * The column as blocks that move to another page whole, for a CV longer
     * than the sheet: the name's place with the role, the summary, each job,
     * the achievements and the certifications. The first job carries the
     * heading, and the hairline above a block is its lead, left out where the
     * block opens a page. A later job's lead is the gap between two jobs, which
     * only the plan counts: on the page the timeline sets it.
     *
     * @param name the size of the name, whose place the first block holds
     */
    static List<Piece> pieces(CvIdentity identity,
                              ReadingOrderColumns.Box name,
                              ParagraphSection summary,
                              EntriesSection experience,
                              ParagraphSection achievements,
                              ParagraphSection certifications) {
        List<Piece> pieces = new ArrayList<>();
        pieces.add(new Piece(NO_JOB, ColumnPages.Block.of("Identity",
                main -> renderIdentity(main, identity, name, 0))));
        // The gap under the role goes to whatever follows it.
        double above = ROLE_TO_SUMMARY;
        if (SectionLookup.hasContent(summary)) {
            pieces.add(new Piece(NO_JOB, new ColumnPages.Block("Summary",
                    main -> main.addSpacer(gap -> gap.name("SummaryGap").height(ROLE_TO_SUMMARY)),
                    main -> main.addSection("Summary", inner -> renderSummary(inner, summary)))));
            above = 0;
        }
        if (SectionLookup.hasContent(experience)) {
            double ruleAbove = RULE_GAP_ABOVE + above;
            for (int i = 0; i < experience.entries().size(); i++) {
                int job = i;
                pieces.add(new Piece(job, new ColumnPages.Block(jobsName(job),
                        job == 0
                                ? main -> rule(main, ruleAbove, SUMMARY_RULE_GAP_BELOW)
                                : main -> main.addSpacer(gap -> gap
                                        .name("JobGap_" + job).height(ENTRY_GAP)),
                        main -> renderJobs(main, experience, job, job))));
            }
            above = 0;
        }
        if (SectionLookup.hasContent(achievements)) {
            double ruleAbove = RULE_GAP_ABOVE + above;
            pieces.add(new Piece(NO_JOB, new ColumnPages.Block("Achievements",
                    main -> rule(main, ruleAbove, RULE_GAP_BELOW),
                    main -> renderAchievements(main, achievements))));
            above = 0;
        }
        if (SectionLookup.hasContent(certifications)) {
            double ruleAbove = RULE_GAP_ABOVE + above;
            pieces.add(new Piece(NO_JOB, new ColumnPages.Block("Certifications",
                    main -> rule(main, ruleAbove, RULE_GAP_BELOW),
                    main -> renderCertifications(main, certifications))));
        }
        return pieces;
    }

    /**
     * One page of the column in a longer CV: its padding, and the blocks the
     * plan put there, the jobs among them on one rail. The gap at the top of a
     * page after the first stands above both columns and is not this one's.
     */
    static void composePage(SectionBuilder section, List<Piece> pieces, EntriesSection experience,
                            List<Integer> onPage, boolean firstPage) {
        pad(section, firstPage ? MAIN_PAD_TOP : 0);
        int at = 0;
        while (at < onPage.size()) {
            Piece piece = pieces.get(onPage.get(at));
            if (at > 0 && piece.block().lead() != null) {
                piece.block().lead().accept(section);
            }
            if (piece.job() == NO_JOB) {
                piece.block().content().accept(section);
                at++;
                continue;
            }
            int last = at;
            while (last + 1 < onPage.size() && pieces.get(onPage.get(last + 1)).job() != NO_JOB) {
                last++;
            }
            renderJobs(section, experience, piece.job(), pieces.get(onPage.get(last)).job());
            at = last + 1;
        }
    }

    /**
     * The hairline that opens a block. It belongs to the block below it, so
     * a block the document does not fill takes its rule with it instead of
     * leaving one hanging. The gap below is authored per rule: the one that
     * opens the experience block is set four points wider than the two that
     * follow it.
     *
     * @param section  the main column
     * @param gapAbove the gap between the block above and the rule
     * @param gapBelow the gap between the rule and the block it opens
     */
    private static void rule(SectionBuilder section, double gapAbove, double gapBelow) {
        section.addLine(line -> line
                .name("SectionRule")
                .horizontal(MAIN_CONTENT_WIDTH)
                .thickness(MAIN_RULE_THICKNESS)
                .color(MAIN_RULE)
                .margin(new DocumentInsets(gapAbove, 0, gapBelow, 0)));
    }

    // -- identity --------------------------------------------------------

    private static void pad(SectionBuilder section, double top) {
        section.spacing(0)
                .padding(new DocumentInsets(top, PAGE_MARGIN, PAGE_MARGIN, TROUGH));
    }

    private static void renderIdentity(SectionBuilder section, CvIdentity identity,
                                       ReadingOrderColumns.Box name, double gapBelow) {
        section.addSection("Identity", inner -> {
            // The name itself is drawn by composeName; this keeps its place.
            ReadingOrderColumns.holdPlace(inner, "NamePlace", name, NAME_MARGIN);
            renderRole(inner, identity, gapBelow);
        });
    }

    private static void renderName(SectionBuilder section, CvIdentity identity) {
        DocumentTextStyle nameStyle = style(NAME_SIZE, INK, DocumentTextDecoration.DEFAULT);
        // A stack puts white space at the end of a name on an empty line of its own,
        // and the role would then stand a line too low.
        String name = BLANK_END.matcher(identity.name().full()).replaceFirst("");
        section.addParagraph(p -> p
                .name(NAME)
                .text(name.toUpperCase(Locale.ROOT))
                .textStyle(nameStyle)
                .align(TextAlign.LEFT)
                .margin(NAME_MARGIN));
    }

    private static void renderRole(SectionBuilder section, CvIdentity identity, double gapBelow) {
        DocumentTextStyle roleStyle = style(ROLE_SIZE, ACCENT, DocumentTextDecoration.BOLD);
        section.addParagraph(p -> {
            p.name("Role");
            p.textStyle(roleStyle);
            tracked(p, identity.jobTitle().toUpperCase(Locale.ROOT), roleStyle);
            p.align(TextAlign.LEFT);
            p.margin(new DocumentInsets(0, 0, gapBelow, 0));
        });
    }

    // -- summary ---------------------------------------------------------

    /**
     * The opening paragraph. It is the one block this design gives no
     * heading, so the section's title is not drawn.
     */
    private static void renderSummary(SectionBuilder section, ParagraphSection summary) {
        section.addParagraph(p -> p
                .name("Summary")
                .text(summary.body())
                .textStyle(style(SUMMARY_SIZE, BODY, DocumentTextDecoration.DEFAULT))
                .lineSpacing(BODY_LEADING)
                .margin(DocumentInsets.zero()));
    }

    // -- experience ------------------------------------------------------

    /** The name of the section that begins with this job. */
    private static String jobsName(int from) {
        return from == 0 ? "Experience" : "Experience_" + from;
    }

    /**
     * The roles held, strung on a vertical rail with a filled marker at each
     * one: the jobs {@code from} to {@code to}, under the heading when the
     * first of them is among them.
     *
     * <p>The rail runs from the first of their markers to the last, not to the foot of the
     * last role's text.</p>
     */
    private static void renderJobs(SectionBuilder section, EntriesSection experience,
                                   int from, int to) {
        section.addSection(jobsName(from), inner -> {
            if (from == 0) {
                sectionHeader(inner, NavySidebarIcons.BRIEFCASE, experience.title());
            }
            renderRail(inner, experience.entries().subList(from, to + 1),
                    from == 0 ? HEADER_TO_BODY : 0);
        });
    }

    private static void renderRail(SectionBuilder section, List<CvEntry> jobs, double gapAbove) {
        SectionBuilder holder = new SectionBuilder();
        holder.name("ExperienceRailHolder");
        holder.spacing(0);
        // The rail starts where the first marker's band does, which is half a title's
        // overhang below the heading or the top of the page; the axis column centres the
        // rail on itself, so the timeline starts half a marker to the left of the rail.
        holder.margin(new DocumentInsets(gapAbove + TITLE_OVERFLOW, 0, 0,
                RAIL_MARGIN_LEFT - MARKER_DIAMETER / 2.0));
        holder.addTimeline(timeline -> {
            timeline.markerOnRail()
                    .rail(rail -> rail
                            .stroke(DocumentStroke.of(RAIL, RAIL_WIDTH))
                            .from(TimelineRailEnd.MARKER).to(TimelineRailEnd.MARKER))
                    .axisWidth(MARKER_DIAMETER)
                    .markerGap(ENTRY_TEXT_INSET - MARKER_DIAMETER / 2.0)
                    .gutter(0)
                    .spacing(ENTRY_GAP + TITLE_OVERFLOW);
            for (CvEntry entry : jobs) {
                timeline.entry(entryMarker(entry), e -> e.content(body -> renderEntry(body, entry)));
            }
        });
        DocumentNode node = holder.build();
        // The timeline goes in through a layer stack rather than straight into the
        // section. A timeline publishes a row, and a row cannot nest inside a row cell:
        // with the stack between them this section could sit in one.
        // Unwinding the stacks that turn out not to need it buys no capability, so
        // they stay until that is done as its own deliberate cleanup.
        section.addLayerStack(stack -> stack
                .name("ExperienceRail")
                .layer(node, LayerAlign.TOP_LEFT, 0));
    }

    /** The filled disc that marks a role, in a box as tall as the head band it rides. */
    private static TimelineMarker entryMarker(CvEntry entry) {
        return TimelineMarker.custom(MARKER_DIAMETER, ENTRY_HEAD_BAND_HEIGHT,
                column -> column.addEllipse(ellipse -> ellipse
                        .name("Marker_" + compact(entry.title()))
                        .circle(MARKER_DIAMETER)
                        .fillColor(NAVY)));
    }

    /** One role: the head band carrying its title and dates, then the body. */
    private static void renderEntry(SectionBuilder body, CvEntry entry) {
        body.spacing(0);
        renderEntryHead(body, entry);
        renderEntryBody(body, entry);
    }

    /**
     * The marker, the position in capitals and the dates, all on the
     * marker's axis: the band is as tall as the marker, and the two pieces
     * of type are pulled up by half their own overhang to centre on it.
     */
    private static void renderEntryHead(SectionBuilder rail, CvEntry entry) {
        DocumentNode title = new ParagraphBuilder()
                .name("JobTitle_" + compact(entry.title()))
                .text(entry.title().toUpperCase(Locale.ROOT))
                .textStyle(style(JOB_TITLE_SIZE, INK, DocumentTextDecoration.BOLD))
                .margin(DocumentInsets.zero())
                .build();
        DocumentNode dates = new ParagraphBuilder()
                .name("JobDates_" + compact(entry.title()))
                .text(entry.date())
                .textStyle(body())
                .align(TextAlign.RIGHT)
                .margin(DocumentInsets.zero())
                .build();
        // The marker has left the band for the timeline's axis column, so the band starts at
        // the content column and the title no longer walks in past the rail.
        rail.addContainer(head -> head
                .name("EntryHead_" + compact(entry.title()))
                .rectangle(ENTRY_WIDTH - ENTRY_TEXT_INSET, ENTRY_HEAD_BAND_HEIGHT)
                .clipPolicy(ClipPolicy.OVERFLOW_VISIBLE)
                .position(title, 0, -TITLE_OVERFLOW, LayerAlign.CENTER_LEFT)
                .position(dates, 0, -DATE_OVERFLOW, LayerAlign.CENTER_RIGHT));
    }

    /** The employer in accent, then one bullet per line of the entry body. */
    private static void renderEntryBody(SectionBuilder rail, CvEntry entry) {
        // No left inset: the content column already starts where the text did, and the gap
        // below an entry is the timeline's spacing rather than the last list's bottom margin.
        rail.addParagraph(p -> p
                .name("Employer_" + compact(entry.title()))
                .text(entry.subtitle())
                .textStyle(style(BODY_SIZE, ACCENT, DocumentTextDecoration.DEFAULT))
                .margin(new DocumentInsets(
                        ENTRY_TITLE_TO_EMPLOYER + TITLE_OVERFLOW, 0,
                        ENTRY_EMPLOYER_TO_BULLETS, 0)));
        List<String> highlights = lines(entry.body());
        if (!highlights.isEmpty()) {
            rail.addList(list -> list
                    .name("Highlights_" + compact(entry.title()))
                    .bullet()
                    .items(highlights)
                    .textStyle(body())
                    .lineSpacing(BULLET_LEADING)
                    .itemSpacing(BULLET_ITEM_GAP)
                    .margin(DocumentInsets.zero()));
        }
    }

    // -- closing blocks --------------------------------------------------

    private static void renderAchievements(SectionBuilder section, ParagraphSection block) {
        section.addSection("Achievements", inner ->
                renderBulletBlock(inner, NavySidebarIcons.TROPHY, block, "AchievementsList"));
    }

    private static void renderCertifications(SectionBuilder section, ParagraphSection block) {
        section.addSection("Certifications", inner ->
                renderBulletBlock(inner, NavySidebarIcons.CERTIFICATE, block, "CertificationsList"));
    }

    /** A badged heading over an indented bullet list, one bullet per line. */
    private static void renderBulletBlock(SectionBuilder section, String iconToken,
                                          ParagraphSection block, String listName) {
        sectionHeader(section, iconToken, block.title());
        indentedList(section, listName, lines(block.body()));
    }

    /**
     * One bullet per non-blank line — the family's way of carrying a list in
     * a field the model types as a single string.
     */
    private static List<String> lines(String body) {
        List<String> out = new ArrayList<>();
        for (String line : body.split("\\R")) {
            String clean = MarkdownInline.plainText(line).trim();
            if (!clean.isBlank()) {
                out.add(clean);
            }
        }
        return out;
    }
}
