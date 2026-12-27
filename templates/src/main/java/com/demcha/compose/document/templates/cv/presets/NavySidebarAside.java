package com.demcha.compose.document.templates.cv.presets;

import com.demcha.compose.document.dsl.EllipseBuilder;
import com.demcha.compose.document.dsl.ImageBuilder;
import com.demcha.compose.document.dsl.ParagraphBuilder;
import com.demcha.compose.document.dsl.SectionBuilder;
import com.demcha.compose.document.dsl.ShapeContainerBuilder;
import com.demcha.compose.document.image.DocumentImageData;
import com.demcha.compose.document.node.DocumentLinkOptions;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.node.InlineImageAlignment;
import com.demcha.compose.document.node.LayerAlign;
import com.demcha.compose.document.style.ClipPolicy;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextDecoration;
import com.demcha.compose.document.templates.core.identity.ContactUri;
import com.demcha.compose.document.templates.core.identity.Link;
import com.demcha.compose.document.templates.cv.components.SectionLookup;
import com.demcha.compose.document.templates.cv.data.CvEntry;
import com.demcha.compose.document.templates.cv.data.CvIdentity;
import com.demcha.compose.document.templates.cv.data.CvRow;
import com.demcha.compose.document.templates.cv.data.CvSkill;
import com.demcha.compose.document.templates.cv.data.EntriesSection;
import com.demcha.compose.document.templates.cv.data.RowsSection;
import com.demcha.compose.document.templates.cv.data.SkillGroup;
import com.demcha.compose.document.templates.cv.data.SkillsSection;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.AVATAR_DIAMETER;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.AVATAR_RING;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.AVATAR_RING_WIDTH;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.AVATAR_TO_HEADING;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.BODY_SIZE;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.BULLET_LEADING;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.CONTACT_ROW_GAP;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.EDU_DEGREE_GAP;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.EDU_ENTRY_GAP;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.EDU_LINE_GAP;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.LANGUAGE_ROW_GAP;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.LANGUAGE_VALUE_X;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.LIST_BULLET_DIAMETER;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.NAVY;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.PAGE_MARGIN;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.SIDEBAR_BAND_HEIGHT;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.SIDEBAR_BLOCK_GAP;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.SIDEBAR_INNER_WIDTH;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.SIDEBAR_PAD_TOP;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.SIDEBAR_PAD_X;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.SIDEBAR_STRONG;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.SIDEBAR_TEXT;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.SKILL_ITEM_GAP;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.compact;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.sidebarBody;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarStyles.style;
import static com.demcha.compose.document.templates.cv.presets.NavySidebarWidgets.sidebarHeading;

/**
 * The navy left column: the ringed portrait, the contact channels, the
 * degrees, the skills and the languages.
 */
final class NavySidebarAside {

    /**
     * The contact heading. It is not read from the document because the
     * channels are not a section — they come off the identity, which carries
     * no title of its own.
     */
    static final String CONTACT_HEADING = "Contact";

    private NavySidebarAside() {
    }

    static void compose(SectionBuilder section,
                        CvIdentity identity,
                        EntriesSection education,
                        SkillsSection skills,
                        RowsSection languages) {
        pad(section, SIDEBAR_PAD_TOP);
        section.addSection("Avatar", inner -> {
            inner.padding(new DocumentInsets(0, 0, AVATAR_TO_HEADING, 0));
            renderPortrait(inner, identity);
        });
        section.addSection("Contact", inner -> renderContact(inner, identity, CONTACT_ROW_GAP));
        if (SectionLookup.hasContent(education)) {
            section.addSection("Education", inner -> renderEducation(inner, education));
        }
        if (SectionLookup.hasContent(skills)) {
            section.addSection("Skills", inner -> renderSkills(inner, skills, SIDEBAR_BLOCK_GAP));
        }
        if (SectionLookup.hasContent(languages)) {
            section.addSection("Languages",
                    inner -> renderLanguages(inner, languages, SIDEBAR_BLOCK_GAP));
        }
    }

    /**
     * The column as blocks that move to another page whole, for a CV longer
     * than the sheet: the portrait, the contact channels, each degree, the
     * skills and the languages. The first degree carries the heading.
     *
     * <p>A block ends with its last line. The gap to the next one, which on
     * the sheet is in part the margin of that line and in part the margin of
     * the next heading, is the next block's lead: nothing of it is left at the
     * foot of a page or at the top of one.</p>
     */
    static List<ColumnPages.Block> blocks(CvIdentity identity,
                                          EntriesSection education,
                                          SkillsSection skills,
                                          RowsSection languages) {
        List<ColumnPages.Block> blocks = new ArrayList<>();
        blocks.add(ColumnPages.Block.of("Avatar",
                column -> column.addSection("Avatar", inner -> renderPortrait(inner, identity))));
        blocks.add(new ColumnPages.Block("Contact", gap("ContactGap", AVATAR_TO_HEADING),
                column -> column.addSection("Contact", inner -> renderContact(inner, identity, 0))));
        double above = CONTACT_ROW_GAP + SIDEBAR_BLOCK_GAP;
        if (SectionLookup.hasContent(education)) {
            for (int i = 0; i < education.entries().size(); i++) {
                int index = i;
                String name = index == 0 ? "Education" : "Education_" + index;
                blocks.add(new ColumnPages.Block(name,
                        gap(name + "Gap", index == 0 ? above : EDU_ENTRY_GAP),
                        column -> column.addSection(name, inner -> {
                            if (index == 0) {
                                sidebarHeading(inner, education.title(), 0);
                            }
                            renderDegree(inner, education.entries().get(index), 0);
                        })));
            }
            above = EDU_ENTRY_GAP + SIDEBAR_BLOCK_GAP;
        }
        if (SectionLookup.hasContent(skills)) {
            blocks.add(new ColumnPages.Block("Skills", gap("SkillsGap", above),
                    column -> column.addSection("Skills", inner -> renderSkills(inner, skills, 0))));
            above = SIDEBAR_BLOCK_GAP;
        }
        if (SectionLookup.hasContent(languages)) {
            blocks.add(new ColumnPages.Block("Languages", gap("LanguagesGap", above),
                    column -> column.addSection("Languages",
                            inner -> renderLanguages(inner, languages, 0))));
        }
        return blocks;
    }

    /**
     * One page of the column in a longer CV: its padding, and the blocks the
     * plan put there. The gap at the top of a page after the first stands
     * above both columns and is not this one's.
     */
    static void composePage(SectionBuilder section, List<ColumnPages.Block> blocks,
                            List<Integer> onPage, boolean firstPage) {
        pad(section, firstPage ? SIDEBAR_PAD_TOP : 0);
        ColumnPages.compose(section, blocks, onPage);
    }

    private static void pad(SectionBuilder section, double top) {
        section.spacing(0)
                .padding(new DocumentInsets(top, SIDEBAR_PAD_X, PAGE_MARGIN, SIDEBAR_PAD_X));
    }

    private static Consumer<SectionBuilder> gap(String name, double height) {
        return column -> column.addSpacer(spacer -> spacer.name(name).height(height));
    }

    // -- portrait --------------------------------------------------------

    /**
     * The photograph, clipped to a disc inside a pale ring. An identity
     * carrying no portrait draws the ring around a navy disc, which is the
     * same shape with nothing in it rather than a hole in the column.
     */
    private static void renderPortrait(SectionBuilder section, CvIdentity identity) {
        DocumentNode circle = identity.portrait()
                .map(NavySidebarAside::clippedPhoto)
                .orElseGet(NavySidebarAside::emptyDisc);
        section.addContainer(ring -> ring
                .name("AvatarRing")
                .circle(AVATAR_DIAMETER + 2.0 * AVATAR_RING_WIDTH)
                .fillColor(AVATAR_RING)
                .center(circle));
    }

    private static DocumentNode clippedPhoto(DocumentImageData image) {
        return new ShapeContainerBuilder()
                .name("AvatarCircle")
                .circle(AVATAR_DIAMETER)
                .clipPolicy(ClipPolicy.CLIP_PATH)
                .fillColor(NAVY)
                // size(), not fitToBounds(): the disc clips, so the photo is
                // drawn to fill it and whatever falls outside is cut away.
                .center(new ImageBuilder()
                        .name("AvatarPhoto")
                        .source(image)
                        .size(AVATAR_DIAMETER, AVATAR_DIAMETER)
                        .build())
                .build();
    }

    /**
     * The disc with no photograph in it. It is an ellipse rather than the
     * same clipping container holding nothing, because a shape container
     * with no layer is rejected — the clip needs something to cut.
     */
    private static DocumentNode emptyDisc() {
        return new EllipseBuilder()
                .name("AvatarCircle")
                .circle(AVATAR_DIAMETER)
                .fillColor(NAVY)
                .build();
    }

    // -- contact ---------------------------------------------------------

    /**
     * The contact channels, in the order the design sets them: phone, email,
     * address, then whatever links the identity carries.
     *
     * <p>The phone, the email and each link are reachable from the PDF: the
     * dial and mail targets are built from the values, so a document does
     * not carry the same address twice. The annotations sit beside the
     * content stream and draw nothing, which is why a clickable channel is
     * the same ink as a plain one.</p>
     *
     * @param gapBelow the gap under the last channel
     */
    private static void renderContact(SectionBuilder section, CvIdentity identity,
                                      double gapBelow) {
        sidebarHeading(section, CONTACT_HEADING, 0);
        List<Channel> channels = channels(identity);
        for (int i = 0; i < channels.size(); i++) {
            renderChannel(section, channels.get(i),
                    i + 1 < channels.size() ? CONTACT_ROW_GAP : gapBelow);
        }
    }

    private static void renderChannel(SectionBuilder section, Channel channel, double gapBelow) {
        double size = NavySidebarIcons.size(channel.token());
        DocumentLinkOptions link = channel.href() == null
                ? null
                : new DocumentLinkOptions(channel.href());
        ParagraphBuilder row = new ParagraphBuilder()
                .name("Contact_" + compact(channel.token()))
                .textStyle(sidebarBody())
                .inlineImage(NavySidebarIcons.image(channel.token()), size, size,
                        InlineImageAlignment.CENTER, 0.0, link);
        // The gap between the mark and the value is set as spaces rather than
        // an indent: the row is one paragraph, so the mark and the text share
        // a baseline and wrap together.
        if (link == null) {
            row.inlineText("   " + channel.value(), sidebarBody());
        } else {
            row.inlineText("   " + channel.value(), sidebarBody(), link);
        }
        section.add(row.margin(new DocumentInsets(0, 0, gapBelow, 0)).build());
    }

    private static List<Channel> channels(CvIdentity identity) {
        List<Channel> channels = new ArrayList<>();
        String phone = identity.contact().phone();
        channels.add(new Channel(NavySidebarIcons.PHONE, phone, ContactUri.tel(phone)));
        String email = identity.contact().email();
        channels.add(new Channel(NavySidebarIcons.EMAIL, email, "mailto:" + email));
        channels.add(new Channel(NavySidebarIcons.LOCATION,
                identity.contact().address(), null));
        for (Link link : identity.links()) {
            channels.add(new Channel(NavySidebarIcons.LINKEDIN, link.label(), link.url()));
        }
        return channels;
    }

    /**
     * A contact row. The packaged set has one network mark, so every link
     * takes it — this design ships no globe.
     */
    private record Channel(String token, String value, String href) {
    }

    // -- education -------------------------------------------------------

    private static void renderEducation(SectionBuilder section, EntriesSection education) {
        sidebarHeading(section, education.title(), SIDEBAR_BLOCK_GAP);
        for (CvEntry entry : education.entries()) {
            renderDegree(section, entry, EDU_ENTRY_GAP);
        }
    }

    /**
     * A degree as four lines: the qualification in capitals, the
     * institution, where it was, and the years. The third line is the
     * entry's {@code place} — the field the model gives a location, rather
     * than the body, which this design has nowhere to put.
     */
    private static void renderDegree(SectionBuilder section, CvEntry entry, double gapBelow) {
        section.addParagraph(p -> p
                .name("Degree_" + compact(entry.title()))
                .text(entry.title().toUpperCase(Locale.ROOT))
                .textStyle(style(BODY_SIZE, SIDEBAR_STRONG, DocumentTextDecoration.BOLD))
                .lineSpacing(BULLET_LEADING)
                .margin(new DocumentInsets(0, 0, EDU_DEGREE_GAP, 0)));
        line(section, "Institution_" + compact(entry.title()), entry.subtitle(), EDU_LINE_GAP);
        line(section, "Campus_" + compact(entry.title()), entry.place(), EDU_LINE_GAP);
        line(section, "Years_" + compact(entry.title()), entry.date(), gapBelow);
    }

    private static void line(SectionBuilder section, String name, String text, double gapBelow) {
        section.addParagraph(p -> p
                .name(name)
                .text(text)
                .textStyle(sidebarBody())
                .margin(new DocumentInsets(0, 0, gapBelow, 0)));
    }

    // -- skills ----------------------------------------------------------

    /**
     * The skills as a plain bullet list. This design draws no meters, so a
     * level the document carries is not read here.
     */
    private static void renderSkills(SectionBuilder section, SkillsSection skills,
                                     double gapAbove) {
        sidebarHeading(section, skills.title(), gapAbove);
        section.addList(list -> list
                .name("SkillsList")
                .bullet()
                .items(names(skills))
                .textStyle(sidebarBody())
                .lineSpacing(BULLET_LEADING)
                .itemSpacing(SKILL_ITEM_GAP)
                .margin(DocumentInsets.zero()));
    }

    /**
     * The section's skills as one list of names. This design sets no group
     * headings, so a document that groups its skills gets them in the order
     * the groups were declared.
     */
    private static List<String> names(SkillsSection section) {
        List<String> out = new ArrayList<>();
        for (SkillGroup group : section.groups()) {
            for (CvSkill skill : group.entries()) {
                out.add(skill.name());
            }
        }
        return out;
    }

    // -- languages -------------------------------------------------------

    /**
     * Language rows: a dotted label at the left, the proficiency anchored at
     * a fixed offset behind a dash so the second column lines up whatever
     * the names measure.
     *
     * <p>The rows are {@link CvRow}s rather than levelled skills because
     * this design writes the proficiency out — "Native", "Advanced" — and a
     * number could not carry those words back.</p>
     */
    private static void renderLanguages(SectionBuilder section, RowsSection languages,
                                        double gapAbove) {
        sidebarHeading(section, languages.title(), gapAbove);
        // The row gap is section spacing rather than a margin on each band:
        // the bands are shape containers, and a container's margin would sit
        // inside the clip rather than between the rows.
        section.spacing(LANGUAGE_ROW_GAP);
        for (CvRow row : languages.rows()) {
            DocumentNode label = new ParagraphBuilder()
                    .name("Language_" + compact(row.label()))
                    .textStyle(sidebarBody())
                    .dot(LIST_BULLET_DIAMETER, SIDEBAR_TEXT)
                    .inlineText("  " + row.label(), sidebarBody())
                    .margin(DocumentInsets.zero())
                    .build();
            DocumentNode value = new ParagraphBuilder()
                    .name("Proficiency_" + compact(row.label()))
                    .text("–   " + row.body())
                    .textStyle(sidebarBody())
                    .margin(DocumentInsets.zero())
                    .build();
            section.addContainer(band -> band
                    .name("LanguageRow_" + compact(row.label()))
                    .rectangle(SIDEBAR_INNER_WIDTH, SIDEBAR_BAND_HEIGHT)
                    .clipPolicy(ClipPolicy.OVERFLOW_VISIBLE)
                    .centerLeft(label)
                    .position(value, LANGUAGE_VALUE_X, 0, LayerAlign.CENTER_LEFT));
        }
    }
}
