package com.demcha.compose.document.templates.cv.presets;

import com.demcha.compose.document.templates.core.identity.Link;

import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.PageBackgroundFill;
import com.demcha.compose.document.dsl.ImageBuilder;
import com.demcha.compose.document.dsl.SectionBuilder;
import com.demcha.compose.document.dsl.ShapeContainerBuilder;
import com.demcha.compose.document.image.DocumentImageData;
import com.demcha.compose.document.image.DocumentImageFitMode;
import com.demcha.compose.document.node.DocumentLinkOptions;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.node.InlineImageAlignment;
import com.demcha.compose.document.node.LayerAlign;
import com.demcha.compose.document.node.TextAlign;
import com.demcha.compose.document.style.ClipPolicy;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextDecoration;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.document.svg.SvgIcon;
import com.demcha.compose.document.templates.api.DocumentTemplate;
import com.demcha.compose.document.templates.core.text.TextOrnaments;
import com.demcha.compose.document.templates.core.text.TextStyles;
import com.demcha.compose.document.templates.core.text.MarkdownInline;
import com.demcha.compose.document.templates.cv.components.ProjectLabel;
import com.demcha.compose.document.templates.cv.components.SectionLookup;
import com.demcha.compose.document.templates.cv.data.*;
import com.demcha.compose.document.templates.core.theme.BrandTheme;
import com.demcha.compose.document.templates.core.identity.SvgGlyph;

import com.demcha.compose.document.templates.core.identity.ContactUri;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * v2 port of the legacy "Sidebar Portrait" CV preset.
 *
 * <p>Two-column resume with a pale-beige portrait sidebar on the
 * left (circular photo, contact stack with inline icons, education /
 * key skills / languages summary) and the main career narrative on
 * the right (large serif name, professional profile, experience
 * timeline of bold position + subtitle + description). Visual
 * signature ported from the v1
 * {@code SidebarPortraitCvTemplateComposer}: Crimson Text serif for
 * the hero name, Lato body, restrained grey palette.</p>
 *
 * <p>The photograph is the author's own, {@link CvIdentity#portrait()}. It
 * fills the circle in its own proportions, and what does not fit is cut
 * evenly at both ends. When the author gave none, a drawn face stands
 * there.</p>
 *
 * <p>The two-column page chrome is painted by
 * {@link com.demcha.compose.document.api.DocumentSession#pageBackgrounds},
 * so the sidebar fill stretches edge-to-edge on every page (including
 * continuation pages of multi-page CVs) without any preset-side
 * filler logic. Use {@link Options} to override the sidebar fill,
 * main fill or accent colour without forking the theme.</p>
 *
 * <p>The name and the job title keep places as high as they are drawn on the
 * CV's own page, also behind a letter whose page has other side margins. That is
 * settled in {@code compose}: with a side margin set after it, or something put
 * before the CV after it, the name can stand over the job title or leave a gap
 * above it. Behind a letter the name also stands over the job title where the
 * right place would make the CV taller than its page. A CV that only just does not
 * fit under the letter can keep a gap, or be refused although the next page would
 * hold it.</p>
 *
 * <h2>What this preset does not draw</h2>
 *
 * <p>Each block is capped at the number of items the composition was drawn
 * for: <strong>2</strong> experience entries, <strong>2</strong> education
 * entries, <strong>5</strong> skills, <strong>3</strong> languages and
 * <strong>2</strong> projects. Anything past a cap is <em>not rendered</em> —
 * it does not move to a continuation page, and neither the API nor the
 * produced PDF says it was dropped. A CV with four jobs shows the first
 * two.</p>
 *
 * <p>The caps are load-bearing rather than a matter of taste. The two columns
 * are one layer stack, and a stack is atomic — it must fit a page whole or
 * the paginator raises {@code AtomicNodeTooLargeException} rather than
 * breaking inside it. Lifting a cap without teaching the preset to choose its
 * own page boundaries turns a CV that silently lost an entry into one that
 * fails to render at all.</p>
 *
 * <p>So this preset is a choice about how much a reader should see, not a
 * layout that adapts to the document handed to it. For a CV whose length is
 * the author's rather than the template's, use a preset that paginates —
 * {@link TimelineMinimal} splits its own columns with {@link ColumnPagination}
 * and carries every entry it is given onto as many pages as it needs.</p>
 */
public final class SidebarPortrait {

    /**
     * Stable template identifier.
     */
    public static final String ID = "sidebar-portrait";

    /**
     * Human-readable display name.
     */
    public static final String DISPLAY_NAME = "Sidebar Portrait";

    /**
     * Recommended page margin (in points) — 0 so the sidebar bleeds to the edge.
     */
    public static final double RECOMMENDED_MARGIN = 0.0;

    /**
     * Ratio of the page width allocated to the left sidebar column.
     */
    private static final double SIDEBAR_WIDTH_RATIO = 0.34;

    /**
     * V1 default mid-grey accent used for the divider rule under sidebar headings.
     */
    private static final DocumentColor DEFAULT_ACCENT =
            DocumentColor.rgb(106, 106, 106);

    /**
     * Contact glyph fill — a dark slate that reads clearly on the pale-beige
     * portrait sidebar fill. Recolours the shared {@link SvgGlyph} silhouettes
     * via {@code rich.shape(...)}.
     */
    private static final DocumentColor ICON_COLOR = DocumentColor.rgb(58, 58, 58);

    /**
     * Inner content width of the sidebar column. Derived from the V1
     * SidebarPortrait token set (sidebar outer width minus 13pt left +
     * 13pt right padding); preserves the half-on-sidebar /
     * half-on-hero portrait geometry against the canonical A4 page.
     */
    private static final double SIDEBAR_INNER_WIDTH = 156.4;

    /**
     * Diameter of the circular portrait photo. V1 SidebarPortrait
     * token — chosen so the photo's horizontal extent fits inside
     * {@link #SIDEBAR_INNER_WIDTH} with breathing room either side.
     */
    private static final double PHOTO_DIAMETER = 98.0;

    /**
     * Vertical offset of the hero strip from the top of the main
     * column. Tuned so the hero strip's vertical centre lines up with
     * the photo's centre, producing the half-on-sidebar / half-on-hero
     * portrait effect.
     *
     * <p>Paired with {@link #HERO_PADDING_TOP} / {@link #HERO_PADDING_BOTTOM}
     * — the offset is adjusted whenever the padding changes so the
     * strip's vertical centre stays on the same axis as the photo.</p>
     */
    private static final double HERO_TOP_OFFSET = 59.0;

    /**
     * Top / bottom padding inside the hero strip. The original V1
     * design used 8 / 6; the strip now renders 1.4× taller while
     * keeping the same on-page centre line via the adjusted
     * {@link #HERO_TOP_OFFSET}.
     */
    private static final double HERO_PADDING_TOP = 19.0;
    private static final double HERO_PADDING_BOTTOM = 17.0;

    /**
     * Width of the accent divider rule drawn above each sidebar
     * heading. V1 SidebarPortrait token — kept short so the rule
     * reads as a tick mark, not a separator line.
     */
    private static final double SIDEBAR_HEADER_RULE_WIDTH = 50.0;

    /**
     * Width of the divider rule under each main-column section title
     * (Professional Profile / Experience / Projects). V1 token —
     * sized to match the natural main-column inner width once the 34pt
     * left + right padding is subtracted from the column's allocated
     * outer width.
     */
    private static final double MAIN_SECTION_RULE_WIDTH = 346.0;

    /*
     * How much of each block the one-page composition draws. Entries past a
     * cap are dropped, not paginated — see the class documentation.
     */

    /** Education entries drawn in the sidebar; the rest are dropped. */
    private static final int EDUCATION_LIMIT = 2;

    /** Skill tokens drawn in the sidebar; the rest are dropped. */
    private static final int SKILL_LIMIT = 5;

    /** Language rows drawn in the sidebar; the rest are dropped. */
    private static final int LANGUAGE_LIMIT = 3;

    /** Experience entries drawn in the main column; the rest are dropped. */
    private static final int EXPERIENCE_LIMIT = 2;

    private static final String TEMPLATE_ASSET_ROOT =
            "/templates/cv/sidebar-portrait/";
    private static final String CONTACT_ICON_ROOT =
            TEMPLATE_ASSET_ROOT + "icons/";
    private static final String PORTRAIT_FILE = "portrait.svg";
    private static final Map<String, SvgIcon> PORTRAIT_CACHE =
            new ConcurrentHashMap<>();

    private static final List<String> EDUCATION_KEYS =
            List.of("education", "certifications");
    private static final List<String> SKILL_KEYS =
            List.of("skills", "technical skills");
    private static final List<String> LANGUAGE_KEYS =
            List.of("languages", "additional information", "additional");
    private static final List<String> SUMMARY_KEYS =
            List.of("profile", "professional profile", "summary",
                    "professional summary");
    private static final List<String> EXPERIENCE_KEYS =
            List.of("experience", "employment", "professional experience",
                    "work");
    private static final List<String> PROJECT_KEYS =
            List.of("projects", "project", "selected projects");

    /**
     * Maximum number of project rows rendered in the main column.
     *
     * <p>The side-by-side body is one layer stack, which is atomic by
     * engine contract, so the whole sidebar and main column have to fit
     * on a single page — content overflow raises
     * {@code AtomicNodeTooLargeException} instead of page-breaking.
     * Capping projects keeps the dense canonical
     * sample data inside the page bound; richer CVs that genuinely
     * need page-breaking sidebar layouts will need a separate
     * preset wired against a future splittable-row engine primitive.</p>
     */
    private static final int PROJECT_LIMIT = 2;

    private SidebarPortrait() {
    }

    /**
     * Builds the preset with its Sidebar Portrait theme and default
     * options (theme's banner fill for the sidebar, white for the
     * main column, mid-grey accent rule).
     *
     * @return ready-to-use template
     */
    public static DocumentTemplate<CvDocument> create() {
        return create(BrandTheme.sidebarPortrait(), Options.defaults());
    }

    /**
     * Builds the preset with a caller-supplied theme and default
     * options.
     *
     * @param theme active theme
     * @return ready-to-use template
     */
    public static DocumentTemplate<CvDocument> create(BrandTheme theme) {
        return create(theme, Options.defaults());
    }

    /**
     * Builds the preset with explicit colour options. Use this to
     * override the sidebar fill, main fill or accent colour without
     * forking the theme.
     *
     * @param theme   active theme
     * @param options sidebar colour options
     * @return ready-to-use template
     */
    public static DocumentTemplate<CvDocument> create(BrandTheme theme,
                                                      Options options) {
        Objects.requireNonNull(theme, "theme");
        Objects.requireNonNull(options, "options");
        return new Template(theme, options);
    }

    /**
     * Sidebar Portrait customisation knobs. {@code null} fields fall
     * back to the V1 defaults documented on each accessor.
     *
     * @param sidebarFillColor sidebar column fill; {@code null} →
     *                         {@code theme.palette().banner()}
     * @param mainFillColor    main column fill; {@code null} →
     *                         {@link DocumentColor#WHITE}
     * @param accentColor      divider rule colour above each sidebar
     *                         heading; {@code null} → V1 rgb(106,106,106)
     */
    public record Options(DocumentColor sidebarFillColor,
                          DocumentColor mainFillColor,
                          DocumentColor accentColor) {

        /**
         * Default options: every field unset, falling back to the V1
         * defaults.
         *
         * @return options that leave the committed look unchanged
         */
        public static Options defaults() {
            return new Options(null, null, null);
        }

        /**
         * Starts a mutable builder for the sidebar colour knobs.
         *
         * @return new builder
         */
        public static Builder builder() {
            return new Builder();
        }

        /**
         * Builder for {@link Options}.
         */
        public static final class Builder {
            private DocumentColor sidebarFillColor;
            private DocumentColor mainFillColor;
            private DocumentColor accentColor;

            private Builder() {
            }

            /**
             * Sets the sidebar column fill.
             *
             * @param value sidebar fill colour
             * @return this builder
             */
            public Builder sidebarFillColor(DocumentColor value) {
                this.sidebarFillColor = value;
                return this;
            }

            /**
             * Sets the main column fill.
             *
             * @param value main fill colour
             * @return this builder
             */
            public Builder mainFillColor(DocumentColor value) {
                this.mainFillColor = value;
                return this;
            }

            /**
             * Sets the divider rule colour above each sidebar heading.
             *
             * @param value accent colour
             * @return this builder
             */
            public Builder accentColor(DocumentColor value) {
                this.accentColor = value;
                return this;
            }

            /**
             * Builds the configured options.
             *
             * @return a new {@link Options} with the configured colours
             */
            public Options build() {
                return new Options(sidebarFillColor, mainFillColor,
                        accentColor);
            }
        }
    }

    private static final class Template implements DocumentTemplate<CvDocument> {

        private final BrandTheme theme;
        private final DocumentColor sidebarFill;
        private final DocumentColor mainFill;
        private final DocumentColor accent;

        Template(BrandTheme theme, Options options) {
            this.theme = theme;
            this.sidebarFill = options.sidebarFillColor() != null
                    ? options.sidebarFillColor()
                    : theme.palette().banner();
            this.mainFill = options.mainFillColor() != null
                    ? options.mainFillColor()
                    : DocumentColor.WHITE;
            this.accent = options.accentColor() != null
                    ? options.accentColor()
                    : DEFAULT_ACCENT;
        }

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

            List<CvSection> sections = doc.sectionsIn(Slot.MAIN);

            // The column widths follow the page, as the row's weights did.
            double innerWidth = document.canvas().innerWidth();
            double sidebarWidth = innerWidth * SIDEBAR_WIDTH_RATIO;
            double mainWidth = innerWidth * (1.0 - SIDEBAR_WIDTH_RATIO);

            // Paint the two-column chrome via pageBackgrounds — the
            // engine emits both fills on every page automatically, so
            // overflow content on page 2+ keeps the same visual
            // structure without any preset-side filler logic.
            document.pageBackgrounds(List.of(
                    PageBackgroundFill.leftColumn(SIDEBAR_WIDTH_RATIO,
                            sidebarFill),
                    PageBackgroundFill.rightColumn(1.0 - SIDEBAR_WIDTH_RATIO,
                            mainFill)));

            // The name is drawn first, the sidebar next and the rest of the
            // main column last. The hero strip is composed twice for that:
            // once with its fill and the name, once with neither, each holding
            // the other's place. A reader that follows the content stream
            // meets the name, then the contact lines. See ReadingOrderColumns.
            Map<String, ReadingOrderColumns.Box> measured = ReadingOrderColumns.measure(document,
                    page -> page.add(heroLayer(sidebarWidth, doc.identity(),
                            HeroPart.WHOLE, Map.of())),
                    HERO_NAME, HERO_SUBTITLE);

            ReadingOrderColumns.compose(document, measured, hero -> document.dsl()
                    .pageFlow()
                    .name("CvV2SidebarPortraitRoot")
                    .spacing(theme.spacing().pageFlowSpacing())
                    .padding(DocumentInsets.zero())
                    .addLayerStack(grid -> grid
                            .name("CvV2SidebarPortraitBody")
                            .layer(heroLayer(sidebarWidth, doc.identity(),
                                    HeroPart.NAME, hero),
                                    LayerAlign.TOP_LEFT)
                            .layer(ReadingOrderColumns.column(
                                    "CvV2SidebarPortraitSidebarLayer",
                                    0, mainWidth,
                                    "CvV2SidebarPortraitSidebar",
                                    section -> addSidebar(section, doc,
                                            sections)),
                                    LayerAlign.TOP_LEFT)
                            .layer(ReadingOrderColumns.column(
                                    "CvV2SidebarPortraitMainLayer",
                                    sidebarWidth, 0,
                                    "CvV2SidebarPortraitMain",
                                    section -> {
                                        section.spacing(0)
                                                .padding(DocumentInsets.zero());
                                        addNameBlock(section, doc.identity(),
                                                HeroPart.SUBTITLE, hero);
                                        addMain(section, sections);
                                    }),
                                    LayerAlign.TOP_LEFT))
                    .build());
        }

        /**
         * The layer that draws the hero strip's fill and the name, inset to
         * the main column — or, as {@link HeroPart#WHOLE}, the strip laid out
         * on its own to be measured.
         */
        private DocumentNode heroLayer(double sidebarWidth, CvIdentity identity,
                                       HeroPart part,
                                       Map<String, ReadingOrderColumns.Box> held) {
            return ReadingOrderColumns.column("CvV2SidebarPortraitNameLayer",
                    sidebarWidth, 0, "CvV2SidebarPortraitNameColumn", section -> {
                        section.spacing(0).padding(DocumentInsets.zero());
                        addNameBlock(section, identity, part, held);
                    });
        }

        // -- Sidebar -------------------------------------------------------

        private void addSidebar(SectionBuilder section, CvDocument doc,
                                List<CvSection> sections) {
            // Sidebar section deliberately has no fillColor — the
            // pageBackgrounds emitted in compose() paint the pale fill
            // edge-to-edge on every page.
            section.spacing(9)
                    .padding(new DocumentInsets(54, 20, 45.45, 26));

            addPhotoBlock(section, doc.identity());
            addContactBlock(section, doc.identity());

            CvSection education = SectionLookup.firstMatching(sections,
                    EDUCATION_KEYS);
            if (hasContent(education)) {
                addSidebarHeader(section, "Education");
                addEducationEntries(section, education);
            }

            CvSection skills = SectionLookup.firstMatching(sections, SKILL_KEYS);
            if (hasContent(skills)) {
                addSidebarHeader(section, "Skills");
                addSkillsList(section, skills);
            }

            CvSection languages = SectionLookup.firstMatching(sections,
                    LANGUAGE_KEYS);
            if (hasContent(languages)) {
                addSidebarHeader(section, "Languages");
                addLanguageList(section, languages);
            }
        }

        private void addPhotoBlock(SectionBuilder section, CvIdentity identity) {
            double sideInset = Math.max(0.0,
                    (SIDEBAR_INNER_WIDTH - PHOTO_DIAMETER) / 2.0);
            // Wrapped in a layer stack so the photograph, or the drawn face
            // in its place, keeps its centred side insets + 17pt bottom
            // margin (addSvgIcon has no margin overload). Both have the same
            // height, so the column below stands the same under either.
            section.addLayerStack(photo -> photo
                    .name("CvV2SidebarPortraitPhoto")
                    .margin(new DocumentInsets(0, sideInset, 17, sideInset))
                    .layer(portrait(identity)));
        }

        /**
         * Renders the icon + label contact stack in the sidebar.
         *
         * <p>Inlined instead of delegating to a shared
         * {@code ContactLine} variant because none of the existing
         * widgets carry an inline PNG icon followed by the text label
         * on the same baseline — every shared variant assumes either
         * pipe-separated text or a stacked link list with no glyph.
         * If a second preset ever needs the same icon-driven contact
         * stack, extract this into
         * {@code cv/widgets/IconContactLine}.</p>
         */
        private void addContactBlock(SectionBuilder section, CvIdentity identity) {
            List<ContactItem> items = contactItems(identity);
            if (items.isEmpty()) {
                return;
            }
            DocumentTextStyle textStyle = contactStyle();
            for (ContactItem item : items) {
                section.addParagraph(paragraph -> paragraph
                        .textStyle(textStyle)
                        .align(TextAlign.LEFT)
                        .lineSpacing(1.35)
                        .margin(DocumentInsets.top(3))
                        .link(item.linkOptions())
                        .rich(rich -> {
                            if (item.iconFile() != null) {
                                rich.shape(glyph(item.iconFile()).outline(10.0),
                                        ICON_COLOR, null,
                                        InlineImageAlignment.CENTER,
                                        0.0, item.linkOptions());
                                rich.style("  ", textStyle);
                            }
                            if (item.linkOptions() != null) {
                                rich.link(item.text(), item.linkOptions());
                            } else {
                                rich.style(item.text(), textStyle);
                            }
                        }));
            }
        }

        private void addSidebarHeader(SectionBuilder section, String title) {
            if (title == null || title.isBlank()) {
                return;
            }
            section.addLine(line -> line
                    .horizontal(SIDEBAR_HEADER_RULE_WIDTH)
                    .color(accent)
                    .thickness(0.75)
                    .margin(new DocumentInsets(12, 0, 7, 0)));
            section.addParagraph(paragraph -> paragraph
                    .text(TextOrnaments.upper(title))
                    .textStyle(sidebarHeaderStyle())
                    .align(TextAlign.LEFT)
                    .margin(DocumentInsets.zero()));
        }

        private void addEducationEntries(SectionBuilder section,
                                         CvSection eduSection) {
            if (!(eduSection instanceof EntriesSection entries)) {
                return;
            }
            DocumentTextStyle headingStyle = sidebarEntryTitleStyle();
            DocumentTextStyle metaStyle = sidebarEntryMetaStyle();

            List<CvEntry> list = entries.entries();
            for (int i = 0; i < Math.min(list.size(), EDUCATION_LIMIT); i++) {
                CvEntry entry = list.get(i);
                section.addParagraph(paragraph -> paragraph
                        .textStyle(headingStyle)
                        .align(TextAlign.LEFT)
                        .lineSpacing(1.2)
                        .margin(DocumentInsets.top(6))
                        .rich(rich -> MarkdownInline.appendUpperCased(rich, entry.title(), headingStyle)));
                if (!entry.subtitle().isBlank()) {
                    section.addParagraph(paragraph -> paragraph
                            .textStyle(metaStyle)
                            .align(TextAlign.LEFT)
                            .lineSpacing(1.2)
                            .margin(DocumentInsets.zero())
                            .rich(rich -> MarkdownInline.append(rich, entry.subtitle(), metaStyle)));
                }
                if (!entry.date().isBlank()) {
                    section.addParagraph(paragraph -> paragraph
                            .text(MarkdownInline.plainText(entry.date()))
                            .textStyle(metaStyle)
                            .align(TextAlign.LEFT)
                            .lineSpacing(1.2)
                            .margin(DocumentInsets.zero()));
                }
            }
        }

        private void addSkillsList(SectionBuilder section,
                                   CvSection skillSection) {
            if (!(skillSection instanceof SkillsSection skills)) {
                return;
            }
            DocumentTextStyle skillStyle = sidebarSkillStyle();
            List<String> tokens = skillTokens(skills);
            for (String token : tokens.stream().limit(SKILL_LIMIT).toList()) {
                section.addParagraph(paragraph -> paragraph
                        .text(MarkdownInline.plainText(token))
                        .textStyle(skillStyle)
                        .lineSpacing(1.35)
                        .align(TextAlign.LEFT)
                        .margin(DocumentInsets.top(3)));
            }
        }

        private void addLanguageList(SectionBuilder section,
                                     CvSection langSection) {
            DocumentTextStyle nameStyle = sidebarLanguageNameStyle();
            DocumentTextStyle metaStyle = sidebarLanguageMetaStyle();
            List<String> items = languageItems(langSection);
            for (String item : items.stream().limit(LANGUAGE_LIMIT).toList()) {
                String text = MarkdownInline.plainText(item);
                int paren = text.indexOf('(');
                String langName = paren > 0
                        ? text.substring(0, paren).trim()
                        : text.trim();
                String level = paren > 0
                        ? text.substring(paren).trim()
                        : "";
                if (langName.isBlank()) {
                    continue;
                }
                section.addParagraph(paragraph -> paragraph
                        .textStyle(nameStyle)
                        .align(TextAlign.LEFT)
                        .margin(DocumentInsets.top(4))
                        .rich(rich -> {
                            rich.style(langName.toUpperCase(Locale.ROOT),
                                    nameStyle);
                            if (!level.isBlank()) {
                                rich.style("  " + level, metaStyle);
                            }
                        }));
            }
        }

        // -- Main column ---------------------------------------------------

        /** The name of the hero strip's name paragraph, which the preset measures. */
        private static final String HERO_NAME = "CvV2SidebarPortraitName";

        /** The name of the hero strip's subtitle paragraph, which the preset measures. */
        private static final String HERO_SUBTITLE = "CvV2SidebarPortraitSubtitle";

        /** The piece of the hero strip a layer draws; see {@link #addNameBlock}. */
        private enum HeroPart {
            /** The whole strip, laid out on its own to be measured. */
            WHOLE,
            /** The fill and the name, holding the subtitle's place. */
            NAME,
            /** The subtitle alone, under a stand-in for the name. */
            SUBTITLE
        }

        /**
         * The hero strip: the name over the subtitle, on the sidebar's fill.
         *
         * <p>The page draws the strip in two pieces so that the name comes
         * first in the content stream, before the sidebar's contact lines:
         * {@link HeroPart#NAME} carries the fill and the name, and
         * {@link HeroPart#SUBTITLE} the subtitle, each holding the other's
         * place with a stand-in of the size {@code held} records, so the two
         * lie over each other as the one strip.</p>
         */
        private void addNameBlock(SectionBuilder section, CvIdentity identity,
                                  HeroPart part,
                                  Map<String, ReadingOrderColumns.Box> held) {
            String displayName = identity == null
                    ? ""
                    : ReadingOrderColumns.withoutBlankEnd(identity.name().full());
            String jobTitle = identity == null ? "" : identity.jobTitle();
            // Without a title the subtitle stays, empty: it holds the line's
            // place, so the strip keeps its height and nothing moves.
            String subline = jobTitle == null || jobTitle.isBlank()
                    ? ""
                    : jobTitle;
            section.addSection("CvV2SidebarPortraitHero", hero -> {
                hero.padding(new DocumentInsets(HERO_PADDING_TOP, 34,
                                HERO_PADDING_BOTTOM, 34))
                        .spacing(3)
                        .margin(DocumentInsets.top(HERO_TOP_OFFSET));
                if (part != HeroPart.SUBTITLE) {
                    hero.fillColor(sidebarFill);
                }
                // Name is rendered inline rather than via
                // Headline.uppercaseCentered because that widget
                // calls host.padding(theme.spacing().headlinePadding())
                // which would overwrite the hero strip's
                // carefully-tuned HERO_PADDING_TOP / BOTTOM and
                // break the on-axis alignment with the photo.
                if (part == HeroPart.SUBTITLE) {
                    ReadingOrderColumns.holdPlace(hero, "CvV2SidebarPortraitNamePlace",
                            held.get(HERO_NAME), DocumentInsets.zero());
                } else {
                    hero.addParagraph(paragraph -> paragraph
                            .name(HERO_NAME)
                            .text(displayName)
                            .textStyle(nameStyle())
                            .align(TextAlign.CENTER)
                            .lineSpacing(1.0)
                            .margin(DocumentInsets.zero()));
                }
                if (part == HeroPart.NAME) {
                    ReadingOrderColumns.holdPlace(hero, "CvV2SidebarPortraitSubtitlePlace",
                            held.get(HERO_SUBTITLE), DocumentInsets.zero());
                } else {
                    hero.addParagraph(paragraph -> paragraph
                            .name(HERO_SUBTITLE)
                            .text(TextOrnaments.upper(subline))
                            .textStyle(subtitleStyle())
                            .align(TextAlign.CENTER)
                            .margin(DocumentInsets.zero()));
                }
            });
        }

        private void addMain(SectionBuilder section, List<CvSection> sections) {
            section.addSection("CvV2SidebarPortraitContent", content -> {
                content.spacing(10)
                        .padding(new DocumentInsets(24, 34, 24, 34));

                CvSection profile = SectionLookup.firstMatching(sections,
                        SUMMARY_KEYS);
                if (hasContent(profile)) {
                    addMainSectionHeader(content, "Professional Profile");
                    addProfileBody(content, profile);
                }

                CvSection experience = SectionLookup.firstMatching(sections,
                        EXPERIENCE_KEYS);
                if (hasContent(experience)) {
                    addMainSectionHeader(content, "Experience");
                    addExperienceEntries(content, experience);
                }

                CvSection projects = SectionLookup.firstMatching(sections,
                        PROJECT_KEYS);
                if (hasContent(projects)) {
                    addMainSectionHeader(content, "Projects");
                    addProjectsList(content, projects);
                }
            });
        }

        private void addMainSectionHeader(SectionBuilder section, String title) {
            if (title == null || title.isBlank()) {
                return;
            }
            section.addParagraph(paragraph -> paragraph
                    .text(TextOrnaments.upper(title))
                    .textStyle(mainHeaderStyle())
                    .align(TextAlign.LEFT)
                    .margin(DocumentInsets.top(8)));
            section.addLine(line -> line
                    .horizontal(MAIN_SECTION_RULE_WIDTH)
                    .color(theme.palette().rule())
                    .thickness(theme.spacing().accentRuleWidth())
                    .margin(new DocumentInsets(2, 0, 7, 0)));
        }

        private void addProfileBody(SectionBuilder section,
                                    CvSection profileSection) {
            if (!(profileSection instanceof ParagraphSection paragraphSection)) {
                return;
            }
            DocumentTextStyle base = mainBodyStyle();
            String body = paragraphSection.body();
            if (body == null || body.isBlank()) {
                return;
            }
            section.addParagraph(paragraph -> paragraph
                    .textStyle(base)
                    .lineSpacing(1.35)
                    .align(TextAlign.LEFT)
                    .margin(DocumentInsets.top(2))
                    .rich(rich -> MarkdownInline.appendTrimmed(rich, body, base)));
        }

        private void addExperienceEntries(SectionBuilder section,
                                          CvSection expSection) {
            if (!(expSection instanceof EntriesSection entries)) {
                return;
            }
            DocumentTextStyle positionStyle = mainEntryTitleStyle();
            DocumentTextStyle subtitleStyle = mainEntrySubtitleStyle();
            DocumentTextStyle bodyStyle = mainBodyStyle();

            List<CvEntry> list = entries.entries();
            for (int i = 0; i < Math.min(list.size(), EXPERIENCE_LIMIT); i++) {
                CvEntry entry = list.get(i);
                section.addParagraph(paragraph -> paragraph
                        .textStyle(positionStyle)
                        .align(TextAlign.LEFT)
                        .margin(DocumentInsets.top(8))
                        .rich(rich -> MarkdownInline.appendUpperCased(rich, entry.title(), positionStyle)));

                String subtitle = composeSubtitle(entry);
                if (!subtitle.isBlank()) {
                    section.addParagraph(paragraph -> paragraph
                            .text(subtitle)
                            .textStyle(subtitleStyle)
                            .align(TextAlign.LEFT)
                            .margin(DocumentInsets.zero()));
                }
                if (!entry.body().isBlank()) {
                    String description = entry.body();
                    section.addParagraph(paragraph -> paragraph
                            .textStyle(bodyStyle)
                            .lineSpacing(1.35)
                            .align(TextAlign.LEFT)
                            .margin(DocumentInsets.top(2))
                            .rich(rich -> MarkdownInline.appendTrimmed(rich,
                                    description, bodyStyle)));
                }
            }
        }

        private static String composeSubtitle(CvEntry entry) {
            // Deliberately flattened: this experience subtitle shares one fused meta
            // line with the date, so an inline [label](url) is reduced to its label
            // text here (the entry title and the education subtitle still link).
            String sub = MarkdownInline.plainText(entry.subtitle());
            String date = MarkdownInline.plainText(entry.date());
            if (sub.isBlank()) {
                return date;
            }
            if (date.isBlank()) {
                return sub;
            }
            return sub + " | " + date;
        }

        /**
         * Renders the Projects section in the main column. Same visual
         * grammar as Profile / Experience — section heading + rule
         * via {@link #addMainSectionHeader}, then a stacked row per
         * project where each row carries a bold title, optional
         * italic stack context parsed by {@link ProjectLabel}, and a
         * body paragraph. Each project lives as separate paragraphs
         * inside the same flow, so the engine page-breaks naturally
         * between projects on multi-page CVs and the pageBackgrounds
         * keep the sidebar fill repeating on every continuation page.
         */
        private void addProjectsList(SectionBuilder section,
                                     CvSection projectSection) {
            if (!(projectSection instanceof RowsSection rows)) {
                return;
            }
            DocumentTextStyle titleStyle = mainProjectTitleStyle();
            DocumentTextStyle contextStyle = mainProjectContextStyle();
            DocumentTextStyle bodyStyle = mainBodyStyle();

            List<CvRow> list = rows.rows();
            for (int i = 0; i < Math.min(list.size(), PROJECT_LIMIT); i++) {
                CvRow row = list.get(i);
                ProjectLabel label = ProjectLabel.parse(row.label());
                String body = MarkdownInline.plainText(row.body());
                double topMargin = i == 0 ? 4.0 : 8.0;

                section.addParagraph(paragraph -> paragraph
                        .textStyle(titleStyle)
                        .align(TextAlign.LEFT)
                        .lineSpacing(1.2)
                        .margin(DocumentInsets.top(topMargin))
                        .rich(rich -> {
                            MarkdownInline.append(rich, label.title(), titleStyle);
                            if (!label.stack().isBlank()) {
                                rich.style(" (" + label.stack() + ")",
                                        contextStyle);
                            }
                        }));
                if (!body.isBlank()) {
                    section.addParagraph(paragraph -> paragraph
                            .textStyle(bodyStyle)
                            .lineSpacing(1.35)
                            .align(TextAlign.LEFT)
                            .margin(DocumentInsets.top(2))
                            .rich(rich -> MarkdownInline.appendTrimmed(rich,
                                    body, bodyStyle)));
                }
            }
        }

        // -- Style factories ------------------------------------------------

        private DocumentTextStyle nameStyle() {
            return TextStyles.of(theme.typography().headlineFont(),
                    theme.typography().sizeHeadline(),
                    DocumentTextDecoration.BOLD,
                    theme.palette().ink());
        }

        private DocumentTextStyle subtitleStyle() {
            return TextStyles.of(theme.typography().bodyFont(),
                    theme.typography().sizeEntryDate(),
                    DocumentTextDecoration.DEFAULT,
                    theme.palette().ink())
                    .withLetterSpacing(TextOrnaments.SPACED_CAPS);
        }

        private DocumentTextStyle contactStyle() {
            return TextStyles.of(theme.typography().bodyFont(),
                    theme.typography().sizeContact(),
                    DocumentTextDecoration.DEFAULT,
                    theme.palette().ink());
        }

        private DocumentTextStyle sidebarHeaderStyle() {
            return TextStyles.of(theme.typography().bodyFont(),
                    10.8,
                    DocumentTextDecoration.BOLD,
                    theme.palette().ink())
                    .withLetterSpacing(TextOrnaments.SPACED_CAPS);
        }

        private DocumentTextStyle sidebarEntryTitleStyle() {
            return TextStyles.of(theme.typography().bodyFont(),
                    8.4,
                    DocumentTextDecoration.BOLD,
                    theme.palette().ink());
        }

        private DocumentTextStyle sidebarEntryMetaStyle() {
            return TextStyles.of(theme.typography().bodyFont(),
                    7.8,
                    DocumentTextDecoration.DEFAULT,
                    theme.palette().muted());
        }

        private DocumentTextStyle sidebarSkillStyle() {
            return TextStyles.of(theme.typography().bodyFont(),
                    theme.typography().sizeEntrySubtitle(),
                    DocumentTextDecoration.DEFAULT,
                    theme.palette().ink());
        }

        private DocumentTextStyle sidebarLanguageNameStyle() {
            return TextStyles.of(theme.typography().bodyFont(),
                    8.1,
                    DocumentTextDecoration.BOLD,
                    theme.palette().ink());
        }

        private DocumentTextStyle sidebarLanguageMetaStyle() {
            return TextStyles.of(theme.typography().bodyFont(),
                    7.9,
                    DocumentTextDecoration.DEFAULT,
                    theme.palette().muted());
        }

        private DocumentTextStyle mainHeaderStyle() {
            return TextStyles.of(theme.typography().bodyFont(),
                    theme.typography().sizeBanner(),
                    DocumentTextDecoration.BOLD,
                    theme.palette().ink())
                    .withLetterSpacing(TextOrnaments.SPACED_CAPS);
        }

        private DocumentTextStyle mainBodyStyle() {
            return TextStyles.of(theme.typography().bodyFont(),
                    theme.typography().sizeBody(),
                    DocumentTextDecoration.DEFAULT,
                    theme.palette().ink());
        }

        private DocumentTextStyle mainEntryTitleStyle() {
            return TextStyles.of(theme.typography().bodyFont(),
                    theme.typography().sizeEntryTitle(),
                    DocumentTextDecoration.BOLD,
                    theme.palette().ink());
        }

        private DocumentTextStyle mainEntrySubtitleStyle() {
            return TextStyles.of(theme.typography().bodyFont(),
                    9.2,
                    DocumentTextDecoration.DEFAULT,
                    theme.palette().ink());
        }

        private DocumentTextStyle mainProjectTitleStyle() {
            return TextStyles.of(theme.typography().bodyFont(),
                    theme.typography().sizeEntryTitle(),
                    DocumentTextDecoration.BOLD,
                    theme.palette().ink());
        }

        private DocumentTextStyle mainProjectContextStyle() {
            return TextStyles.of(theme.typography().bodyFont(),
                    theme.typography().sizeEntryDate(),
                    DocumentTextDecoration.ITALIC,
                    theme.palette().muted());
        }
    }

    // -- Static helpers ----------------------------------------------------

    private static boolean hasContent(CvSection section) {
        return SectionLookup.hasContent(section);
    }

    private static List<ContactItem> contactItems(CvIdentity identity) {
        if (identity == null) {
            return List.of();
        }
        List<ContactItem> items = new ArrayList<>();
        addContactItem(items, "phone.svg", identity.contact().phone(),
                ContactUri.telLink(identity.contact().phone()));
        String email = identity.contact().email();
        if (!email.isBlank()) {
            addContactItem(items, "email.svg", email,
                    new DocumentLinkOptions("mailto:" + email));
        }
        addContactItem(items, "location.svg", identity.contact().address(),
                null);
        for (Link link : identity.links()) {
            String label = link.label();
            if (label.isBlank()) {
                continue;
            }
            String url = link.url();
            addContactItem(items, pickIconFile(label), label,
                    url.isBlank()
                            ? null
                            : new DocumentLinkOptions(url.trim()));
        }
        return List.copyOf(items);
    }

    private static void addContactItem(List<ContactItem> items,
                                       String iconFile, String text,
                                       DocumentLinkOptions linkOptions) {
        if (text != null && !text.isBlank()) {
            items.add(new ContactItem(iconFile, text.trim(), linkOptions));
        }
    }

    private static String pickIconFile(String label) {
        String normalized = SectionLookup.normalize(label);
        if (normalized.contains("github")) {
            return "github.svg";
        }
        if (normalized.contains("dribbble")) {
            return "dribbble.svg";
        }
        if (normalized.contains("google")) {
            return "google.svg";
        }
        // LinkedIn and any other link → the LinkedIn glyph (V1 fallback).
        return "linkedin.svg";
    }

    private static SvgGlyph glyph(String iconFile) {
        return SvgGlyph.fromResource(CONTACT_ICON_ROOT + iconFile);
    }

    /**
     * The author's photograph, or the bundled drawing of a face when the
     * author gave none. The drawing is round itself and needs no clip.
     */
    private static DocumentNode portrait(CvIdentity identity) {
        if (identity == null || identity.portrait().isEmpty()) {
            return portraitIcon().node(PHOTO_DIAMETER);
        }
        return photoDisc(identity.portrait().get());
    }

    /**
     * The photograph, clipped to a disc. It is drawn with {@code COVER}, so a
     * picture that is not square fills the disc and is cut rather than
     * squeezed.
     */
    private static DocumentNode photoDisc(DocumentImageData photo) {
        return new ShapeContainerBuilder()
                .name("CvV2SidebarPortraitPhotoDisc")
                .circle(PHOTO_DIAMETER)
                .clipPolicy(ClipPolicy.CLIP_PATH)
                .center(new ImageBuilder()
                        .name("CvV2SidebarPortraitPhotoImage")
                        .source(photo)
                        .size(PHOTO_DIAMETER, PHOTO_DIAMETER)
                        .fitMode(DocumentImageFitMode.COVER)
                        .build())
                .build();
    }

    private static SvgIcon portraitIcon() {
        return PORTRAIT_CACHE.computeIfAbsent(TEMPLATE_ASSET_ROOT + PORTRAIT_FILE,
                SidebarPortrait::readSvgIcon);
    }

    private static SvgIcon readSvgIcon(String resourcePath) {
        try (InputStream input = SidebarPortrait.class
                .getResourceAsStream(resourcePath)) {
            if (input == null) {
                throw new IllegalStateException(
                        "Missing sidebar portrait asset: " + resourcePath);
            }
            return SvgIcon.parse(
                    new String(input.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(
                    "Failed to read sidebar portrait asset: " + resourcePath,
                    e);
        }
    }

    private static List<String> skillTokens(SkillsSection skills) {
        List<String> tokens = new ArrayList<>();
        for (SkillGroup group : skills.groups()) {
            String inline = MarkdownInline.plainText(group.skillsInline());
            for (String token : inline.split(",")) {
                String clean = token.trim();
                if (!clean.isBlank()) {
                    tokens.add(clean);
                }
            }
        }
        return tokens;
    }

    /**
     * Extracts language strings out of a section. Accepts either an
     * explicit {@code RowsSection} with a "Languages: ..." row or any
     * row whose body looks like an inline list, plus a fallback that
     * parses {@code SkillsSection.groups()} when languages are stored
     * as a single group inside the additional-information slot.
     */
    private static List<String> languageItems(CvSection section) {
        if (section == null) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        if (section instanceof RowsSection rows) {
            for (CvRow row : rows.rows()) {
                String label = MarkdownInline.plainText(row.label()).trim();
                String body = MarkdownInline.plainText(row.body()).trim();
                String lower = label.toLowerCase(Locale.ROOT);
                if (lower.contains("language") && !body.isBlank()) {
                    for (String part : body.split(",")) {
                        String p = part.trim();
                        if (!p.isBlank()) {
                            result.add(p);
                        }
                    }
                } else if (!label.isBlank()
                           && (body.contains("(") || body.contains("|"))) {
                    result.add(label + " " + body);
                }
            }
        } else if (section instanceof SkillsSection skills) {
            for (SkillGroup group : skills.groups()) {
                String inline = MarkdownInline.plainText(group.skillsInline());
                for (String part : inline.split(",")) {
                    String p = part.trim();
                    if (!p.isBlank()) {
                        result.add(p);
                    }
                }
            }
        }
        return result;
    }

    private record ContactItem(String iconFile, String text,
                               DocumentLinkOptions linkOptions) {
    }
}
