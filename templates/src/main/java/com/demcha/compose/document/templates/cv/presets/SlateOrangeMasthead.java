package com.demcha.compose.document.templates.cv.presets;

import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.PageBackgroundFill;
import com.demcha.compose.document.dsl.LayerStackBuilder;
import com.demcha.compose.document.dsl.LineBuilder;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.dsl.SectionBuilder;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.PlacedNode;
import com.demcha.compose.document.layout.payloads.ParagraphFragmentPayload;
import com.demcha.compose.document.layout.payloads.ParagraphLine;
import com.demcha.compose.document.node.DocumentLinkOptions;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.node.HorizontalAlign;
import com.demcha.compose.document.node.LayerAlign;
import com.demcha.compose.document.node.TextAlign;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.document.templates.core.identity.Contact;
import com.demcha.compose.document.templates.core.identity.ContactUri;
import com.demcha.compose.document.templates.core.identity.Link;
import com.demcha.compose.document.templates.cv.data.CvIdentity;
import com.demcha.compose.document.templates.cv.data.ParagraphSection;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.ACCENT;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.BODY_FONT;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.BODY_TOP;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.CONTACT_PAD_LEFT;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.CONTACT_PITCH;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.CONTACT_SIZE;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.CONTACT_TOP;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.CREDENTIALS_DIVIDER_HEIGHT;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.CREDENTIALS_DIVIDER_X;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.CREDENTIALS_DIVIDER_Y;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.DISPLAY_FONT;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.HAIRLINE_BOTTOM;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.HAIRLINE_HEIGHT;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.HAIRLINE_THICKNESS;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.HAIRLINE_TOP;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.HALF_GAP;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.IDENTITY_TOP;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.IDENTITY_WIDTH;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.INITIALS_TO_RULE;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.LINE_FACTOR;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.MASTHEAD_FOOT;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.MASTHEAD_HEIGHT;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.MASTHEAD_INK;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.MASTHEAD_MUTED;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.MASTHEAD_TOLERANCE;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.MONOGRAM_HEIGHT;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.MONOGRAM_RULE_THICKNESS;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.MONOGRAM_RULE_WIDTH;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.MONOGRAM_SIZE;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.MONOGRAM_TOP;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.NAME_SIZE;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.NAME_TO_ROLE;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.PAGE;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.PAGE_HEIGHT;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.PAGE_MARGIN;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.PAGE_WIDTH;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.ROLE_LINE_SIZE;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.ROLE_TO_TAGLINE;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.RULE;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.RULE_FAINT;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.RULE_THICKNESS;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.SIDEBAR_WIDTH;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.SLATE;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.TAGLINE_SEPARATOR;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.TAGLINE_SIZE;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.TILE_WIDTH;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.gap;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeStyles.style;
import static com.demcha.compose.document.templates.cv.presets.SlateOrangeWidgets.inlineIcon;

/**
 * The page chrome and the band above the body: the monogram tile, the
 * identity strip, the orange hairline and the contact column.
 */
final class SlateOrangeMasthead {

    /** The name of the section that fills the band where it is not a page background. */
    static final String OWN_BAND = "MastheadBand";

    private static final String STACK = "Masthead";
    private static final String TILE = "Monogram";
    private static final String CONTACTS = "Contact";
    private static final String NAME = "Name";
    private static final String ROLE = "RoleLine";
    private static final String TAGLINE = "Tagline";

    private SlateOrangeMasthead() {
    }

    /**
     * How high the band is.
     *
     * @param height   the band's height, its room at the foot included
     * @param initials the height of the tile's content, the padding above it
     *                 included and nothing under it
     * @param grown    whether the text needs more than the design's band
     */
    record Size(double height, double initials, boolean grown) {
    }

    /** The design's band, for a masthead that cannot be measured. */
    static final Size DESIGN = new Size(MASTHEAD_HEIGHT, MONOGRAM_HEIGHT, false);

    /** One line of the contact column: a mark, a value and where it points. */
    private record Channel(String token, String value, String href) {
    }

    /**
     * The four fills of the one sheet, whose geometry is a fact about the page
     * rather than about any content: the slate band, the orange tile over its
     * left end, the hairline dividing the two body columns, and the fainter one
     * dividing the two credential columns.
     *
     * <p>They are page backgrounds rather than section fills or lines, so they
     * take their geometry from the canvas and reach the paper's edges. A page
     * background is drawn on every page of the session and has one height, so
     * it serves a CV of one page with a masthead of the design's height and no
     * other: {@link #renderWithOwnFills} is for the rest. Order matters — the
     * tile is listed after the band so it paints over it.</p>
     */
    static void renderChrome(DocumentSession document) {
        document.pageBackgrounds(List.of(
                PageBackgroundFill.topBandPoints(MASTHEAD_HEIGHT, PAGE_HEIGHT, SLATE),
                new PageBackgroundFill(0.0, 0.0,
                        TILE_WIDTH / PAGE_WIDTH, MASTHEAD_HEIGHT / PAGE_HEIGHT, ACCENT),
                new PageBackgroundFill(
                        (PAGE_MARGIN + SIDEBAR_WIDTH + HALF_GAP) / PAGE_WIDTH,
                        (MASTHEAD_HEIGHT + BODY_TOP) / PAGE_HEIGHT,
                        RULE_THICKNESS / PAGE_WIDTH,
                        (PAGE_HEIGHT - MASTHEAD_HEIGHT - BODY_TOP - PAGE_MARGIN) / PAGE_HEIGHT,
                        RULE),
                new PageBackgroundFill(
                        CREDENTIALS_DIVIDER_X, CREDENTIALS_DIVIDER_Y,
                        RULE_THICKNESS / PAGE_WIDTH, CREDENTIALS_DIVIDER_HEIGHT,
                        RULE_FAINT)));
    }

    /**
     * The band's content, as four cells side by side: the tile, the identity
     * strip, the hairline and the contact column.
     *
     * <p>The cells are the layers of one stack rather than the columns of a
     * row, so the identity strip can be drawn first: a reader that follows the
     * content stream meets the name before the tile's initials. Each layer is
     * inset to the band a row of fixed columns would give its cell, and the
     * contact column takes whatever the other three leave, so the page is the
     * same either way.</p>
     *
     * <p>The band's height is set by the hairline cell: that cell's padding and
     * its line add up to the height of the slate fill exactly, so the body
     * below starts where the fill ends. Where the text ends lower than the
     * fill, the body starts under the text.</p>
     */
    static void render(PageFlowBuilder page, CvIdentity identity, ParagraphSection specialisms) {
        page.addLayerStack(band -> layers(band, identity, specialisms, false, HAIRLINE_HEIGHT,
                tile -> { }));
    }

    /**
     * The same band with fills of its own instead of page backgrounds, as high
     * as its text needs: the slate is the fill of a section around the stack
     * and the orange that of the tile, which is padded down to the band's foot.
     * The hairline is longer by what the band has grown. Empty lines under the
     * last text are left out: they would push the band down with them.
     *
     * <p>The fills are as wide as the page's content area, which is the whole
     * paper unless a page margin rule gives this page side margins.</p>
     *
     * @param size the band's height, by {@link #sizeIn} or {@link #measure}
     */
    static void renderWithOwnFills(PageFlowBuilder page, CvIdentity identity,
                                   ParagraphSection specialisms, Size size) {
        page.addSection(OWN_BAND, ground -> ground
                .spacing(0)
                .keepTogether()
                .fillColor(SLATE)
                .addLayerStack(band -> layers(band, identity, specialisms, true,
                        size.height() - HAIRLINE_TOP - HAIRLINE_BOTTOM,
                        tile -> tile.fillColor(ACCENT).padding((float) MONOGRAM_TOP, 0f,
                                (float) (size.height() - size.initials()), 0f))));
    }

    private static void layers(LayerStackBuilder band, CvIdentity identity,
                               ParagraphSection specialisms, boolean endsWithText,
                               double hairline, Consumer<SectionBuilder> tileFill) {
        double width = PAGE.width();
        double identityLeft = TILE_WIDTH;
        double hairlineLeft = identityLeft + IDENTITY_WIDTH;
        double contactLeft = hairlineLeft + HAIRLINE_THICKNESS;
        band.name(STACK)
                .layer(ReadingOrderColumns.column("IdentityLayer",
                                identityLeft, width - hairlineLeft, "Identity",
                                block -> renderIdentity(block, identity, specialisms,
                                        endsWithText)),
                        LayerAlign.TOP_LEFT)
                .layer(ReadingOrderColumns.column("MonogramLayer",
                                0, width - identityLeft, TILE,
                                tile -> {
                                    renderTile(tile, identity);
                                    tileFill.accept(tile);
                                }),
                        LayerAlign.TOP_LEFT)
                .layer(ReadingOrderColumns.column("MastheadHairlineLayer",
                                hairlineLeft, width - contactLeft, "MastheadHairline",
                                cell -> renderHairline(cell, hairline)),
                        LayerAlign.TOP_LEFT)
                .layer(ReadingOrderColumns.column("ContactLayer",
                                contactLeft, 0, CONTACTS,
                                block -> renderContact(block, identity, endsWithText)),
                        LayerAlign.TOP_LEFT);
    }

    // -- the band's height -------------------------------------------------

    /**
     * How high the band has to be for the text of the masthead in a layout, by
     * the box of its last line. A line with nothing in it is no text where it
     * stands last: an empty job title with no specialisms under it, or a line
     * break at the end of the name or the address.
     *
     * @param layout      the session's layout
     * @param firstRoot   the index of the CV's root among the session's: a CV
     *                    before it has a masthead of the same names
     * @param identity    the name, the job title and the contact lines in it
     * @param specialisms the specialisms in it, or {@code null}
     * @throws IllegalStateException if the layout has no such masthead
     */
    static Size sizeIn(LayoutGraph layout, int firstRoot, CvIdentity identity,
                       ParagraphSection specialisms) {
        Set<String> roots = layout.nodes().stream()
                .filter(node -> node.parentPath() == null && node.childIndex() >= firstRoot)
                .map(node -> node.path() + "/")
                .collect(Collectors.toSet());
        List<PlacedNode> nodes = layout.nodes().stream()
                .filter(node -> roots.stream().anyMatch(node.path()::startsWith))
                .toList();
        PlacedNode stack = named(nodes, STACK);
        String last = lastOfIdentity(identity, specialisms);
        double foot = Math.min(
                named(nodes, last).placementY() + emptyAtEnd(layout, roots, last),
                named(nodes, CONTACTS).placementY()
                        + emptyAtEnd(layout, roots, addressLine(identity)));
        double text = stack.placementY() + stack.placementHeight() - foot;
        boolean grown = text > MASTHEAD_HEIGHT + MASTHEAD_TOLERANCE;
        return new Size(grown ? text + MASTHEAD_FOOT : Math.max(MASTHEAD_HEIGHT, text),
                named(nodes, TILE).placementHeight(), grown);
    }

    /**
     * The height of the empty lines at the end of a paragraph. They are read
     * from its lines and not counted in its text: a space at the end of a full
     * line is laid out as a line of its own.
     */
    private static double emptyAtEnd(LayoutGraph layout, Set<String> roots, String paragraph) {
        List<ParagraphLine> lines = layout.fragments().stream()
                .filter(fragment -> roots.stream().anyMatch(fragment.path()::startsWith)
                        && fragment.path().contains("/" + paragraph + "["))
                .map(PlacedFragment::payload)
                .filter(ParagraphFragmentPayload.class::isInstance)
                .flatMap(payload -> ((ParagraphFragmentPayload) payload).lines().stream())
                .toList();
        double height = 0;
        for (int i = lines.size() - 1; i >= 0 && endOfText(lines.get(i).text()) == 0; i--) {
            height += lines.get(i).lineHeight();
        }
        return height;
    }

    // -- where the text ends -----------------------------------------------

    /** The node of the identity strip's last text: under it there are empty lines at most. */
    private static String lastOfIdentity(CvIdentity identity, ParagraphSection specialisms) {
        if (specialisms != null && endOfText(specialisms.body()) > 0) {
            return TAGLINE;
        }
        return endOfText(identity.jobTitle()) > 0 ? ROLE : NAME;
    }

    /** Where the last character that is not a space or a line break ends, zero where there is none. */
    private static int endOfText(String text) {
        int end = text.length();
        while (end > 0 && (Character.isWhitespace(text.charAt(end - 1))
                || Character.isSpaceChar(text.charAt(end - 1)))) {
            end--;
        }
        return end;
    }

    private static String toEndOfText(String text) {
        return text.substring(0, endOfText(text));
    }

    private static PlacedNode named(List<PlacedNode> nodes, String name) {
        return nodes.stream()
                .filter(node -> name.equals(node.semanticName()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "The layout has no node named " + name));
    }

    /**
     * The same for a masthead that is in no layout yet: it is laid out under
     * the session's roots, on the page it will stand on, and taken out again.
     * That page can have side margins, and a name breaks into another number
     * of lines there.
     *
     * @param document the session the preset composes into, with its page
     *                 already set and without the CV
     */
    static Size measure(DocumentSession document, CvIdentity identity,
                        ParagraphSection specialisms) {
        List<DocumentNode> before = document.roots();
        document.pageFlow(page -> render(page, identity, specialisms));
        try {
            return sizeIn(document.layoutGraph(), before.size(), identity, specialisms);
        } finally {
            document.clear();
            document.addAll(before);
        }
    }

    // -- the tile ----------------------------------------------------------

    /**
     * The initials and the short rule under them, centred in the tile.
     *
     * <p>Both are centred on the cell rather than positioned at a measured x,
     * so they follow the same constant the tile's fill uses. The initials come
     * from the name itself: a document states its name once, and a second
     * place to keep true is a second place to be wrong.</p>
     */
    private static void renderTile(SectionBuilder tile, CvIdentity identity) {
        tile.spacing(0);
        tile.padding((float) MONOGRAM_TOP, 0f, 0f, 0f);
        tile.addParagraph(p -> p
                .name("Initials")
                .text(initials(identity))
                .align(TextAlign.CENTER)
                .lineSpacing(0)
                .textStyle(style(DISPLAY_FONT, MONOGRAM_SIZE, MASTHEAD_INK, true))
                .margin(0f, 0f, (float) INITIALS_TO_RULE, 0f));
        tile.addAligned(HorizontalAlign.CENTER, new LineBuilder()
                .name("MonogramRule")
                .horizontal(MONOGRAM_RULE_WIDTH)
                .thickness(MONOGRAM_RULE_THICKNESS)
                .color(MASTHEAD_INK)
                .build());
    }

    private static String initials(CvIdentity identity) {
        StringBuilder out = new StringBuilder(2);
        appendInitial(out, identity.name().first());
        appendInitial(out, identity.name().last());
        return out.toString();
    }

    private static void appendInitial(StringBuilder out, String part) {
        if (!part.isBlank()) {
            out.append(Character.toUpperCase(part.charAt(0)));
        }
    }

    // -- the identity strip ------------------------------------------------

    /**
     * Name, role line and specialism strip, stacked on one left edge.
     *
     * @param endsWithText whether the strip ends with its last text, without
     *                     the empty lines and the gap under it
     */
    private static void renderIdentity(SectionBuilder block, CvIdentity identity,
                                       ParagraphSection specialisms, boolean endsWithText) {
        String last = endsWithText ? lastOfIdentity(identity, specialisms) : TAGLINE;
        String name = identity.name().full();
        block.spacing(0);
        block.padding((float) IDENTITY_TOP, 0f, 0f, (float) PAGE_MARGIN);
        block.addParagraph(p -> p
                .name(NAME)
                .text((NAME.equals(last) ? toEndOfText(name) : name)
                        .toUpperCase(Locale.ROOT))
                .lineSpacing(0)
                .textStyle(style(DISPLAY_FONT, NAME_SIZE, MASTHEAD_INK, true))
                .margin(0f, 0f, NAME.equals(last) ? 0f : (float) NAME_TO_ROLE, 0f));
        if (NAME.equals(last)) {
            return;
        }
        block.addParagraph(p -> p
                .name(ROLE)
                .text((ROLE.equals(last) ? toEndOfText(identity.jobTitle()) : identity.jobTitle())
                        .toUpperCase(Locale.ROOT))
                .lineSpacing(0)
                .textStyle(style(DISPLAY_FONT, ROLE_LINE_SIZE, ACCENT, true))
                .margin(0f, 0f, ROLE.equals(last) ? 0f : (float) ROLE_TO_TAGLINE, 0f));
        if (ROLE.equals(last) || specialisms == null || specialisms.body().isBlank()) {
            return;
        }
        block.addParagraph(p -> p
                .name(TAGLINE)
                .text(String.join(TAGLINE_SEPARATOR, lines(specialisms.body())))
                .lineSpacing(0)
                .textStyle(style(DISPLAY_FONT, TAGLINE_SIZE, MASTHEAD_MUTED, false)));
    }

    /** The specialisms, one per line the document wrote. */
    private static List<String> lines(String body) {
        List<String> out = new ArrayList<>();
        for (String line : body.split(String.valueOf((char) 10))) {
            if (!line.isBlank()) {
                out.add(line.strip().toUpperCase(Locale.ROOT));
            }
        }
        return out;
    }

    // -- the hairline ------------------------------------------------------

    /**
     * The vertical accent between the two halves of the band. It is a cell of
     * the band, so its horizontal position comes from the widths of the cells
     * before it rather than from a measured x — and its padding and length are
     * what gives the band its height.
     */
    private static void renderHairline(SectionBuilder cell, double length) {
        cell.spacing(0);
        cell.padding((float) HAIRLINE_TOP, 0f, (float) HAIRLINE_BOTTOM, 0f);
        cell.addLine(line -> line
                .name("MastheadHairlineRule")
                .vertical(length)
                .thickness(HAIRLINE_THICKNESS)
                .color(ACCENT));
    }

    // -- the contact column ------------------------------------------------

    /**
     * The contact lines.
     *
     * <p>Each is one paragraph rather than a table: the mark is an inline run
     * measured into the line box, so it shares a baseline with its value by
     * construction, and nothing here has to line up with a column. Where the
     * value points somewhere the run becomes an inline link, so the target
     * reaches the PDF as a real annotation rather than as text that merely
     * looks like one.</p>
     *
     * <p>A link shows its own label and carries the address behind it, so the
     * column's width does not depend on how long a profile happens to be
     * called.</p>
     *
     * @param endsWithText whether the empty lines at the end of the address are
     *                     left out
     */
    private static void renderContact(SectionBuilder block, CvIdentity identity,
                                      boolean endsWithText) {
        block.spacing(0);
        block.padding((float) CONTACT_TOP, 0f, 0f, (float) CONTACT_PAD_LEFT);
        DocumentTextStyle valueStyle = style(BODY_FONT, CONTACT_SIZE, MASTHEAD_INK, false);
        List<Channel> channels = channels(identity);
        for (int i = 0; i < channels.size(); i++) {
            Channel channel = channels.get(i);
            boolean last = i == channels.size() - 1;
            String name = contactLine(i, channel);
            block.addParagraph(p -> {
                p.name(name);
                p.lineSpacing(0);
                inlineIcon(p, channel.token());
                p.inlineText("   ", valueStyle);
                if (channel.href() == null || channel.href().isBlank()) {
                    p.inlineText(last && endsWithText
                            ? toEndOfText(channel.value())
                            : channel.value(), valueStyle);
                } else {
                    p.inlineText(channel.value(), valueStyle,
                            new DocumentLinkOptions(channel.href()));
                }
                p.margin(0f, 0f,
                        last ? 0f : (float) gap(CONTACT_PITCH, CONTACT_SIZE * LINE_FACTOR), 0f);
            });
        }
    }

    private static String contactLine(int index, Channel channel) {
        return "Contact_" + index + "_" + channel.token();
    }

    /** The node of the last contact line, which is always the address. */
    private static String addressLine(CvIdentity identity) {
        List<Channel> channels = channels(identity);
        int last = channels.size() - 1;
        return contactLine(last, channels.get(last));
    }

    /** The column's order: how to call, how to write, the links, then where. */
    private static List<Channel> channels(CvIdentity identity) {
        Contact contact = identity.contact();
        List<Channel> channels = new ArrayList<>();
        channels.add(new Channel(SlateOrangeIcons.PHONE, contact.phone(),
                ContactUri.tel(contact.phone())));
        channels.add(new Channel(SlateOrangeIcons.EMAIL, contact.email(),
                "mailto:" + contact.email()));
        for (Link link : identity.links()) {
            channels.add(new Channel(SlateOrangeIcons.LINKEDIN, link.label(), link.url()));
        }
        channels.add(new Channel(SlateOrangeIcons.LOCATION, contact.address(), null));
        return channels;
    }
}
