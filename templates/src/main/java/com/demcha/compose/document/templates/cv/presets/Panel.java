package com.demcha.compose.document.templates.cv.presets;

import com.demcha.compose.document.templates.core.identity.Link;

import com.demcha.compose.document.templates.core.text.TextStyles;

import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.dsl.RowBuilder;
import com.demcha.compose.document.dsl.SectionBuilder;
import com.demcha.compose.document.node.DocumentLinkOptions;
import com.demcha.compose.document.node.TextAlign;
import com.demcha.compose.document.style.*;
import com.demcha.compose.document.templates.api.DocumentTemplate;
import com.demcha.compose.document.templates.cv.components.*;
import com.demcha.compose.document.templates.cv.data.*;
import com.demcha.compose.document.templates.core.theme.BrandTheme;
import com.demcha.compose.document.templates.core.widgets.CardWidget;
import com.demcha.compose.font.FontName;

import com.demcha.compose.document.templates.core.identity.ContactUri;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * v2 port of the legacy "Panel" CV preset.
 *
 * <p>Panel-led CV. Two full-width cards stand over two columns of cards
 * of equal width, all sharing the same shell (rounded corner, thin teal
 * stroke):</p>
 * <ol>
 *   <li><strong>Header card</strong> — pale-teal fill, centred Poppins
 *       UPPERCASE name, optional job title, centred meta + link
 *       line.</li>
 *   <li><strong>Profile card</strong> — full-width white card with
 *       UPPERCASE teal title, accent strip, and the summary
 *       paragraph.</li>
 *   <li><strong>Two-column row</strong> — a card for each section:
 *       <em>Skills</em>, <em>Education</em> and <em>Additional</em> on
 *       the left, <em>Experience</em> and <em>Projects</em> on the
 *       right, with a small vertical gap between the cards.</li>
 * </ol>
 *
 * <h2>One page, and what happens past it</h2>
 *
 * <p>A CV that fits the page is one sheet. A longer one goes on to as many
 * pages as it needs: each column fills the page under the profile and
 * continues on the next one. A card is cut between two of its entries. Its
 * part on the next page is a card with the same frame on all four sides and
 * without the heading, which stays with the first entry. A job or a degree, a
 * group of skills, a row of a list and a section that is one paragraph each
 * move to another page whole. When only the profile runs over, or leaves no
 * room under it for an entry, and the columns fit the page it ends on or the
 * one after it, the CV stays the one sheet.</p>
 *
 * <p>An entry too tall for a card of its own on one page raises
 * {@link com.demcha.compose.document.exceptions.AtomicNodeTooLargeException
 * AtomicNodeTooLargeException}, whose message names it, from {@code compose}
 * and not from the render.</p>
 *
 * <p>The pages are fixed in {@code compose}, by the page size and the margins
 * the session has then. Set those, {@code pageMargins}, and any header or
 * footer that takes room from the page, before it. A larger page set afterwards
 * is not filled further, and on a smaller one the columns of a page can go to
 * the next one whole or be refused at the render. Every page after the one the
 * profile ends on is planned by the height of the page that follows it and by
 * the width of the page the profile ends on. Where the columns of a page then
 * do not fit it, the CV stays the one sheet if that can be drawn. If not, a page
 * can stay empty, or the render refuses the CV. On later pages with narrower
 * side margins the cards of a column can differ in width.</p>
 *
 * <p>The preset stays a thin orchestrator. Every visual shell goes
 * through {@link CardWidget}; the module title + accent strip pair is
 * preset-local because no other v2 preset places the tick
 * <em>below</em> the title. Body rendering uses a preset-local
 * dispatcher (functionally equivalent to
 * {@code SectionDispatcher.renderBody}) that draws
 * {@link EntriesSection} headers as a single "title - date" paragraph
 * via {@link EntryCompactRenderer#titleDateBody} instead of the
 * standard {@code EntryRenderer}'s 2-column Row — the engine bans
 * nested horizontal rows, and the side cards sit inside the
 * {@code flow.addRow}.</p>
 */
public final class Panel {

    /**
     * Stable template identifier.
     */
    public static final String ID = "panel";

    /**
     * Human-readable display name.
     */
    public static final String DISPLAY_NAME = "Panel";

    /**
     * Recommended page margin (in points) — matches V1 ProductLeader.
     */
    public static final double RECOMMENDED_MARGIN = 18.0;

    /**
     * V1 ProductLeader deep navy used for the masthead text.
     */
    private static final DocumentColor HEADER_TEXT =
            DocumentColor.rgb(20, 44, 66);

    /**
     * V1 ProductLeader teal accent used for module titles + links.
     */
    private static final DocumentColor ACCENT =
            DocumentColor.rgb(0, 128, 128);

    /**
     * V1 ProductLeader white panel fill.
     */
    private static final DocumentColor PANEL_FILL = DocumentColor.WHITE;

    /**
     * Width of the accent strip drawn under each module title.
     */
    private static final double ACCENT_STRIP_WIDTH = 54.0;

    /**
     * Stroke thickness shared by every Panel card (header, profile,
     * side modules, additional). Keeping a single value here is the
     * only knob that makes all panels render with visually identical
     * borders — diverging this between the header and the modules
     * leaks straight into the visible card outline width.
     */
    private static final double PANEL_STROKE_THICKNESS = 0.45;

    private static final List<String> SUMMARY_KEYS =
            List.of("summary", "professional summary", "profile");
    private static final List<String> SKILL_KEYS =
            List.of("technical skills", "skills");
    private static final List<String> EDUCATION_KEYS =
            List.of("education", "certifications");
    private static final List<String> EXPERIENCE_KEYS =
            List.of("experience", "professional experience", "employment", "work");
    private static final List<String> PROJECT_KEYS =
            List.of("projects", "project");
    private static final List<String> ADDITIONAL_KEYS =
            List.of("additional information", "additional");

    private Panel() {
    }

    /**
     * Builds the preset with its Panel theme.
     *
     * @return ready-to-use template
     */
    public static DocumentTemplate<CvDocument> create() {
        return create(BrandTheme.panel());
    }

    /**
     * Builds the preset with a caller-supplied theme.
     *
     * @param theme active theme
     * @return ready-to-use template
     */
    public static DocumentTemplate<CvDocument> create(BrandTheme theme) {
        Objects.requireNonNull(theme, "theme");
        return new Template(theme);
    }

    /**
     * A card of the two columns.
     *
     * @param title   its heading
     * @param section what it holds; {@code null} when the CV has no such section
     */
    private record Card(String title, CvSection section) {

        /** How many entries it holds. A paragraph is one. */
        int size() {
            if (section instanceof SkillsSection skills) {
                return skills.groups().size();
            }
            if (section instanceof RowsSection rows) {
                return rows.rows().size();
            }
            if (section instanceof EntriesSection entries) {
                return entries.entries().size();
            }
            return 1;
        }

        /** The section with the entries from one index up to another alone. */
        CvSection part(int from, int to) {
            if (section instanceof SkillsSection skills) {
                return new SkillsSection(skills.title(), skills.groups().subList(from, to));
            }
            if (section instanceof RowsSection rows) {
                return new RowsSection(rows.title(), rows.rows().subList(from, to), rows.style());
            }
            if (section instanceof EntriesSection entries) {
                return new EntriesSection(entries.title(), entries.entries().subList(from, to));
            }
            return section;
        }
    }

    /**
     * One entry of a card: what moves to another page whole.
     *
     * @param card  the card
     * @param index the entry's index in the card's section
     */
    private record Entry(Card card, int index) {

        /** The card's title, with the index behind it for every entry but the first. */
        String name() {
            return index == 0 ? card.title() : card.title() + "_" + index;
        }
    }

    private record Template(BrandTheme theme) implements DocumentTemplate<CvDocument> {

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

                // Pre-compute card widths so every panel renders at an
                // identical outer width regardless of content. Sections in
                // the v2 engine fit content min-width by default, so the
                // longest line in (say) Skills would otherwise push that
                // card wider than Education or Additional. The widthAnchor
                // spacer below pins each card's content area to the
                // pre-computed target.
                double innerWidth = document.canvas().innerWidth();
                double gap = theme.spacing().pageFlowSpacing();
                double cardPadding = theme.spacing().bannerInnerPadding();
                double fullCardContentWidth = innerWidth - 2 * cardPadding;
                double sideCardContentWidth =
                        (innerWidth - gap) / 2 - 2 * cardPadding;

                List<CvSection> sections = doc.sectionsIn(Slot.MAIN);
                CvSection summary = SectionLookup.firstMatching(sections, SUMMARY_KEYS);
                CvSection skills = SectionLookup.firstMatching(sections, SKILL_KEYS);
                CvSection education = SectionLookup.firstMatching(sections, EDUCATION_KEYS);
                CvSection experience = SectionLookup.firstMatching(sections, EXPERIENCE_KEYS);
                CvSection projects = SectionLookup.firstMatching(sections, PROJECT_KEYS);
                CvSection additional = SectionLookup.firstMatching(sections, ADDITIONAL_KEYS);

                // Left column = three separate cards (Skills, Education,
                // Additional). Right column = two separate cards (Experience,
                // Projects). Every card is anchored to sideCardContentWidth
                // so all panels in each column are visually identical width.
                List<Entry> left = entries(new Card("Skills", skills),
                        new Card("Education", education),
                        new Card("Additional", additional));
                List<Entry> right = entries(new Card("Experience", experience),
                        new Card("Projects", projects));
                boolean hasColumns = !left.isEmpty() || !right.isEmpty();

                Runnable sheet = () -> document.pageFlow(flow -> {
                    flow.name("CvV2PanelRoot").spacing(gap);
                    addHeader(flow, doc.identity(), fullCardContentWidth);
                    addFullWidthPanel(flow, "Profile", "Profile", summary,
                            fullCardContentWidth);
                    if (hasColumns) {
                        flow.addRow("CvV2PanelStacked", row -> columns(row,
                                side -> addCards(side, left, sideCardContentWidth),
                                side -> addCards(side, right, sideCardContentWidth)));
                    }
                });
                if (!hasColumns) {
                    sheet.run();
                    return;
                }
                // The rows of a longer CV stand in a flow without spacing of its
                // own, so the gaps the sheet's flow puts between its cards are
                // spacers here.
                Consumer<PageFlowBuilder> top = flow -> {
                    flow.name("CvV2PanelRoot").spacing(0);
                    addHeader(flow, doc.identity(), fullCardContentWidth);
                    flow.spacer(0, gap);
                    if (hasContent(summary)) {
                        addFullWidthPanel(flow, "Profile", "Profile", summary,
                                fullCardContentWidth);
                        flow.spacer(0, gap);
                    }
                };
                SheetOrPages.compose(document, sheet, top,
                        room -> composePages(document, room, sheet, top, left, right));
            }

            /**
             * Composes a CV whose columns do not all fit under the profile: one row
             * of cards per page.
             *
             * @return the number of pages, the one with the top among them
             */
            private int composePages(DocumentSession document, SheetOrPages.Room room,
                                     Runnable sheet, Consumer<PageFlowBuilder> top,
                                     List<Entry> left, List<Entry> right) {
                double gap = theme.spacing().pageFlowSpacing();
                double cardPadding = theme.spacing().bannerInnerPadding();
                double columnWidth = (room.width() - gap) / 2;
                double contentWidth = columnWidth - 2 * cardPadding;
                // A page's column always has one card open: its frame comes off the
                // height, and the entries fill what is left.
                double firstPage = room.firstPage() - cardFrame();
                double laterPages = room.nextPage() - cardFrame();
                ColumnPages.Plan plan = ColumnPages.split(document, room.page(), List.of(
                        new ColumnPages.Column(0, columnWidth + gap, cardPadding, cardPadding,
                                firstPage, laterPages, blocks(left)),
                        new ColumnPages.Column(columnWidth + gap, 0, cardPadding, cardPadding,
                                firstPage, laterPages, blocks(right))));

                // Under a long profile there may be no room for a single entry. The
                // first row then goes on to the next page by itself.
                int skipped = plan.blocks(0, 0).isEmpty() && plan.blocks(1, 0).isEmpty() ? 1 : 0;
                if (plan.pages() == skipped + 1) {
                    // Only the profile runs over: the columns are whole on one page.
                    sheet.run();
                    return plan.pages();
                }
                ColumnPages.Plan rows = new ColumnPages.Plan(plan.columns().stream()
                        .map(column -> column.subList(skipped, column.size())).toList());
                document.pageFlow(flow -> {
                    top.accept(flow);
                    ColumnPages.addRows(flow, rows, "CvV2PanelStacked", (row, page) -> columns(row,
                            side -> addCards(side, onPage(left, rows.blocks(0, page)), contentWidth),
                            side -> addCards(side, onPage(right, rows.blocks(1, page)), contentWidth)));
                });
                return plan.pages();
            }

            /** The two columns of cards, side by side. */
            private void columns(RowBuilder row, Consumer<SectionBuilder> left,
                                 Consumer<SectionBuilder> right) {
                double gap = theme.spacing().pageFlowSpacing();
                row.spacing(gap)
                        .weights(1.0, 1.0)
                        .addSection("CvV2PanelStackedLeft", side -> {
                            side.spacing(gap);
                            left.accept(side);
                        })
                        .addSection("CvV2PanelStackedRight", side -> {
                            side.spacing(gap);
                            right.accept(side);
                        });
            }

            /** What the frame of a card adds to the height of its entries. */
            private double cardFrame() {
                // The width anchor has no height, but the card's spacing follows it.
                return 2 * theme.spacing().bannerInnerPadding()
                       + theme.spacing().sectionBodySpacing();
            }

            /** The entries of a column's cards, in reading order; empty cards are left out. */
            private static List<Entry> entries(Card... cards) {
                List<Entry> entries = new ArrayList<>();
                for (Card card : cards) {
                    if (hasContent(card.section())) {
                        for (int index = 0; index < card.size(); index++) {
                            entries.add(new Entry(card, index));
                        }
                    }
                }
                return List.copyOf(entries);
            }

            private static List<Entry> onPage(List<Entry> entries, List<Integer> indices) {
                return indices.stream().map(entries::get).toList();
            }

            /**
             * The entries as blocks to be measured, without the frames of their
             * cards. What separates an entry from the one above it is its lead: the
             * gap inside the card, or the foot of one card, the gap between the two
             * and the head of the next.
             */
            private List<ColumnPages.Block> blocks(List<Entry> entries) {
                List<ColumnPages.Block> blocks = new ArrayList<>(entries.size());
                for (Entry entry : entries) {
                    double above = entry.index() == 0
                            ? cardFrame() + theme.spacing().pageFlowSpacing()
                            : entryGap(entry.card().section());
                    blocks.add(new ColumnPages.Block(entry.name(),
                            lead -> lead.spacer(0, above),
                            block -> {
                                block.spacing(theme.spacing().sectionBodySpacing());
                                renderModule(block, entry.card(), entry.index(), entry.index() + 1);
                            }));
                }
                return blocks;
            }

            /** The height between two entries of a card, as {@link #renderCardBody} leaves it. */
            private double entryGap(CvSection section) {
                double spacing = theme.spacing().sectionBodySpacing();
                boolean separated = section instanceof EntriesSection
                                    || section instanceof RowsSection rows
                                       && rows.style() == RowStyle.BULLETED_STACKED;
                return separated ? spacing + theme.spacing().entrySeparation() + spacing : spacing;
            }

            /**
             * Draws the entries in their cards, one card for each run of entries of
             * the same section. A card whose first entry is on an earlier page has
             * the same frame and no heading.
             */
            private void addCards(SectionBuilder column, List<Entry> entries, double anchorWidth) {
                int from = 0;
                while (from < entries.size()) {
                    Entry first = entries.get(from);
                    int to = from + 1;
                    while (to < entries.size() && entries.get(to).card() == first.card()) {
                        to++;
                    }
                    addSidePanel(column, first, first.index() + to - from, anchorWidth);
                    from = to;
                }
            }

            private void addHeader(PageFlowBuilder flow, CvIdentity identity,
                                   double anchorWidth) {
                CardWidget.render(flow, "CvV2PanelHeader",
                        headerStyle(),
                        card -> {
                            widthAnchor(card, anchorWidth);
                            // Inline the name paragraph instead of going through
                            // Headline.uppercaseCentered — that widget calls
                            // host.padding(theme.spacing.headlinePadding()) which
                            // overrides the card's padding set by CardWidget,
                            // making the header outline visibly wider than the
                            // panel cards below it.
                            card.addParagraph(paragraph -> paragraph
                                    .text(identity.name().full()
                                            .toUpperCase(Locale.ROOT))
                                    .textStyle(nameStyle())
                                    .align(TextAlign.CENTER)
                                    .margin(DocumentInsets.zero()));
                            if (!identity.jobTitle().isBlank()) {
                                card.addParagraph(paragraph -> paragraph
                                        .text(identity.jobTitle())
                                        .textStyle(headerBodyStyle())
                                        .align(TextAlign.CENTER)
                                        .margin(DocumentInsets.zero()));
                            }
                            String address = identity.contact().address();
                            String phone = identity.contact().phone();
                            if (!address.isBlank() || !phone.isBlank()) {
                                // The number is its own run rather than part of one joined string, so
                                // it can carry a dialling target without the address being swept into
                                // it. The glyphs and their order are what the joined string gave.
                                card.addParagraph(paragraph -> {
                                    paragraph.textStyle(headerMetaStyle())
                                            .align(TextAlign.CENTER)
                                            .margin(DocumentInsets.zero());
                                    if (!address.isBlank()) {
                                        paragraph.inlineText(address.trim(), headerMetaStyle());
                                    }
                                    if (!phone.isBlank()) {
                                        if (!address.isBlank()) {
                                            paragraph.inlineText(" | ", headerMetaStyle());
                                        }
                                        DocumentLinkOptions dial = ContactUri.telLink(phone);
                                        if (dial == null) {
                                            paragraph.inlineText(phone.trim(), headerMetaStyle());
                                        } else {
                                            paragraph.inlineText(phone.trim(), headerMetaStyle(), dial);
                                        }
                                    }
                                });
                            }
                            addLinkRow(card, identity);
                        });
            }

            private void addLinkRow(SectionBuilder section, CvIdentity identity) {
                boolean hasEmail = !identity.contact().email().isBlank();
                boolean hasLinks = !identity.links().isEmpty();
                if (!hasEmail && !hasLinks) {
                    return;
                }
                DocumentTextStyle bodyStyle = headerMetaStyle();
                DocumentTextStyle linkStyle = headerLinkStyle();
                section.addParagraph(paragraph -> paragraph
                        .textStyle(bodyStyle)
                        .align(TextAlign.CENTER)
                        .margin(DocumentInsets.zero())
                        .rich(rich -> {
                            boolean first = true;
                            String email = identity.contact().email();
                            if (!email.isBlank()) {
                                rich.with(email, linkStyle,
                                        new DocumentLinkOptions("mailto:" + email));
                                first = false;
                            }
                            for (Link link : identity.links()) {
                                if (link.label().isBlank()) {
                                    continue;
                                }
                                if (!first) {
                                    rich.style(" | ", bodyStyle);
                                }
                                first = false;
                                if (link.url().isBlank()) {
                                    rich.style(link.label(), bodyStyle);
                                } else {
                                    rich.with(link.label(), linkStyle,
                                            new DocumentLinkOptions(link.url()));
                                }
                            }
                        }));
            }

            /**
             * Renders a full-width top-level card (Profile). Shares the
             * exact same shell as {@link #addSidePanel} and
             * {@link #headerStyle} so every panel on the page draws with
             * the same outline width and corner radius.
             */
            private void addFullWidthPanel(PageFlowBuilder flow, String name,
                                           String title, CvSection section,
                                           double anchorWidth) {
                if (!hasContent(section)) {
                    return;
                }
                CardWidget.render(flow, "CvV2Panel" + name + "Card",
                        panelStyle(),
                        card -> {
                            widthAnchor(card, anchorWidth);
                            renderModuleHeader(card, title);
                            renderCardBody(card, section);
                        });
            }

            /**
             * Renders one panel card inside a left/right column section.
             * Each section in a side column gets its own card so the
             * column reads as a stack of separately-bordered panels of
             * identical width but varying height.
             *
             * @param first the first entry the card holds
             * @param end   the index, in its section, of the entry after the last
             */
            private void addSidePanel(SectionBuilder column, Entry first, int end,
                                      double anchorWidth) {
                CardWidget.render(column, "CvV2Panel" + first.name() + "Card",
                        panelStyle(),
                        card -> {
                            widthAnchor(card, anchorWidth);
                            renderModule(card, first.card(), first.index(), end);
                        });
            }

            /** The entries from one index up to another, under the heading if the first is among them. */
            private void renderModule(SectionBuilder host, Card card, int from, int to) {
                if (from == 0) {
                    renderModuleHeader(host, card.title());
                }
                renderCardBody(host, card.part(from, to));
            }

            /**
             * Anchors a card's content min-width to the given target. Sections
             * in the v2 engine default to fit-content widths inside columns;
             * adding a zero-height spacer of the exact target width forces the
             * card's content area to that width so every panel renders at the
             * same outer width regardless of how long its longest paragraph is.
             */
            private void widthAnchor(SectionBuilder card, double width) {
                card.spacer(width, 0.0);
            }

            private static boolean hasContent(CvSection section) {
                return SectionLookup.hasContent(section);
            }

            private void renderModuleHeader(SectionBuilder card, String title) {
                // Header (title + accent strip) in a keep-with-next subsection so, when
                // this is the full-width single-column Profile card and a long summary
                // splits it across a page break, the title stays with the first line of
                // the body rather than stranding at the page bottom. The subsection's
                // spacing matches the card, so placement is unchanged; in the side
                // columns (fixed Row slots) keep-with-next is inert, so those cards are
                // byte-identical.
                card.addSection("Header", header -> header
                        .keepWithNext()
                        .spacing(theme.spacing().sectionBodySpacing())
                        .addParagraph(paragraph -> paragraph
                                .text(title.toUpperCase(Locale.ROOT))
                                .textStyle(moduleTitleStyle())
                                .align(TextAlign.LEFT)
                                .margin(DocumentInsets.zero()))
                        .addShape(shape -> shape
                                .name("CvV2PanelAccent_"
                                      + SectionLookup.normalize(title))
                                .size(ACCENT_STRIP_WIDTH,
                                        theme.spacing().accentRuleWidth())
                                .fillColor(ACCENT)
                                .cornerRadius(
                                        theme.spacing().accentRuleWidth() / 2.0)
                                .margin(DocumentInsets.zero())));
            }

            /**
             * Preset-local body dispatcher. Functionally equivalent to
             * {@link SectionDispatcher}
             * except that {@link EntriesSection} entries are drawn through
             * {@link EntryCompactRenderer#titleDateBody} (single-paragraph
             * "title - date" header) instead of the standard
             * {@code EntryRenderer}'s two-column Row header. The engine
             * bans nested horizontal rows; since every Panel module card
             * may sit inside the page-level 2-column {@code flow.addRow},
             * the entry header must stay row-free here.
             */
            private void renderCardBody(SectionBuilder card, CvSection section) {
                if (section instanceof ParagraphSection paragraph) {
                    ParagraphRenderer.render(card, paragraph.body(), theme);
                } else if (section instanceof SkillsSection skills) {
                    SkillsRenderer.render(card, skills, theme);
                } else if (section instanceof RowsSection rows) {
                    boolean stackedNeedsSeparator =
                            rows.style() == RowStyle.BULLETED_STACKED;
                    for (int i = 0; i < rows.rows().size(); i++) {
                        if (i > 0 && stackedNeedsSeparator) {
                            card.spacer(0, theme.spacing().entrySeparation());
                        }
                        RowRenderer.render(card, rows.rows().get(i),
                                rows.style(), theme);
                    }
                } else if (section instanceof EntriesSection entries) {
                    for (int i = 0; i < entries.entries().size(); i++) {
                        if (i > 0) {
                            card.spacer(0, theme.spacing().entrySeparation());
                        }
                        CvEntry entry = entries.entries().get(i);
                        EntryCompactRenderer.titleDateBody(card, entry,
                                theme.entryTitleStyle(),
                                theme.entryDateStyle(),
                                theme.entrySubtitleStyle(),
                                theme.bodyStyle(),
                                " - ",
                                1.0,
                                DocumentInsets.zero(),
                                DocumentInsets.zero(),
                                DocumentInsets.top(theme.spacing().paragraphMarginTop()),
                                theme.typography().bodyLineSpacing(),
                                false);
                    }
                }
            }

            /**
             * Shared shell for every module card (Profile, Skills,
             * Education, Additional, Experience, Projects). White fill,
             * the same stroke/corner as the header, and the
             * {@code bannerInnerPadding} the theme exposes.
             */
            private CardWidget.Style panelStyle() {
                return CardWidget.Style.builder()
                        .spacing(theme.spacing().sectionBodySpacing())
                        .padding(DocumentInsets.of(
                                theme.spacing().bannerInnerPadding()))
                        .fillColor(PANEL_FILL)
                        .stroke(DocumentStroke.of(theme.palette().rule(),
                                PANEL_STROKE_THICKNESS))
                        .cornerRadius(theme.spacing().bannerCornerRadius())
                        .build();
            }

            /**
             * Header card shell. Same outline (stroke, padding, corner) as
             * {@link #panelStyle()} — only the fill is tinted teal so the
             * masthead reads as a distinct band while still being visually
             * the same width as every other panel below it.
             */
            private CardWidget.Style headerStyle() {
                return CardWidget.Style.builder()
                        .spacing(4)
                        .padding(DocumentInsets.of(
                                theme.spacing().bannerInnerPadding()))
                        .fillColor(theme.palette().banner())
                        .stroke(DocumentStroke.of(theme.palette().rule(),
                                PANEL_STROKE_THICKNESS))
                        .cornerRadius(theme.spacing().bannerCornerRadius())
                        .build();
            }

            private DocumentTextStyle nameStyle() {
                return TextStyles.of(FontName.POPPINS,
                        theme.typography().sizeHeadline(),
                        DocumentTextDecoration.BOLD,
                        HEADER_TEXT);
            }

            private DocumentTextStyle headerBodyStyle() {
                return TextStyles.of(theme.typography().bodyFont(),
                        theme.typography().sizeBody(),
                        DocumentTextDecoration.DEFAULT,
                        theme.palette().ink());
            }

            private DocumentTextStyle headerMetaStyle() {
                return TextStyles.of(theme.typography().bodyFont(),
                        theme.typography().sizeContact(),
                        DocumentTextDecoration.DEFAULT,
                        theme.palette().ink());
            }

            private DocumentTextStyle headerLinkStyle() {
                return TextStyles.of(theme.typography().bodyFont(),
                        theme.typography().sizeContact(),
                        DocumentTextDecoration.UNDERLINE,
                        ACCENT);
            }

            private DocumentTextStyle moduleTitleStyle() {
                return TextStyles.of(FontName.POPPINS,
                        theme.typography().sizeBanner(),
                        DocumentTextDecoration.BOLD,
                        ACCENT);
            }
        }
}
