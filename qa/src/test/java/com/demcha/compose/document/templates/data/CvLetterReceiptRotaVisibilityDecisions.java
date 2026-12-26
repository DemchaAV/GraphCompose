package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.data.FilledDocument.Texts;
import com.demcha.compose.document.templates.data.VisibilityDecisions.Lists;
import com.demcha.compose.document.templates.data.VisibilityDecisions.NotPrinted;
import com.demcha.compose.document.templates.data.VisibilityDecisions.NotVisible;
import com.demcha.compose.document.templates.data.VisibilityDecisions.Refused;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static com.demcha.compose.document.templates.data.CvLetterReceiptRotaDecisions.LANGUAGES_ONLY;
import static com.demcha.compose.document.templates.data.FilledDocument.Texts.LONG;
import static com.demcha.compose.document.templates.data.FilledDocument.Texts.ORDINARY;
import static com.demcha.compose.document.templates.data.VisibilityDecisions.BESIDE_IT;
import static com.demcha.compose.document.templates.data.VisibilityDecisions.COLUMN;
import static com.demcha.compose.document.templates.data.VisibilityDecisions.ROW;
import static com.demcha.compose.document.templates.data.VisibilityDecisions.found;
import static com.demcha.compose.document.templates.data.VisibilityDecisions.printed;
import static com.demcha.compose.document.templates.data.VisibilityDecisions.shortened;
import static com.demcha.compose.document.templates.data.VisibleText.Fault.CUT_BY_A_FRAME;
import static com.demcha.compose.document.templates.data.VisibleText.Fault.NOT_SEEN;
import static com.demcha.compose.document.templates.data.VisibleText.Fault.OFF_THE_PAGE;
import static com.demcha.compose.document.templates.data.VisibleText.Fault.OUT_OF_ITS_BLOCK;
import static com.demcha.compose.document.templates.data.VisibleText.Fault.OVER_ANOTHER_TEXT;

/**
 * The texts of the CVs, the letters, the receipt and the rota that a reader does not see right today, and those the
 * presets do not lay out or do not print.
 *
 * <p>The lists are what those of {@link InvoiceProposalVisibilityDecisions} are: {@link #NOT_VISIBLE}, {@link #REFUSED}
 * and {@link #NOT_PRINTED} are of defects and may only get shorter, and the others say of what little is known. An entry is
 * a record of what a preset does today, never an approval of it, whatever its cause says of the design. It goes when the
 * preset is mended.</p>
 *
 * <p>A field is named by its path in the preset's data, and one in a section of a CV by {@link #in} with the section's
 * title.</p>
 */
final class CvLetterReceiptRotaVisibilityDecisions {

    // ---------------------------------------------------------------- not seen right

    private static final String BAND = "the text stands in a band of a fixed height, which is not drawn round it and "
            + "does not grow: from the second line on it goes over what is above and below, or under it where that has a "
            + "ground or a picture of its own. Where it begins some way into the band it is still broken to the band's whole "
            + "width, and goes past the right edge by as much. A title and a date in one band do not make room for each other "
            + "either";
    private static final String LANGUAGE = "how well a language is spoken stands at a fixed distance from the row's left "
            + "edge, whatever the language is called: a longer name runs into it. The level is still broken to the row's whole "
            + "width, and goes past the right edge by as much. The row has a fixed height too, and a second line of either goes "
            + "over the next row";
    private static final String LEVEL = "the row has a fixed height, and its level stands over the name: from the second "
            + "line on the name goes over the next row, and its end is under the dots or the bar";
    private static final String PLATE = "the text stands on a plate or a chip of a fixed size, which cuts off what does "
            + "not fit";
    private static final String MASTHEAD = "the dark ground of the masthead is a fill of the page and has a fixed height, "
            + "and the masthead grows with its texts: what is below the ground is white on white";
    private static final String CONTACTS = "the contacts stand side by side in one row and do not make room for each "
            + "other: what is wider than the page is off it";
    private static final String HEADING = "the heading begins some way into its column, after a badge, and is broken to a "
            + "width that does not take that off: it goes past the right edge by as much. It is as high as the badge and does "
            + "not grow, so a second line goes over what is above and below";
    private static final String PILL = "each line of the status has a ground of its own, higher than the line: that of the "
            + "next one covers the foot of the one above";
    private static final String PAGE_FOOTER = "the page's footer is one line that is never broken, and its two texts do "
            + "not make room for each other: where both are long they stand one over the other";

    static final List<NotVisible> NOT_VISIBLE = List.of(
            found("NavySidebar", ORDINARY, LANGUAGE, Set.of(OVER_ANOTHER_TEXT), in("LANGUAGES", "rows[].body", "rows[].label")),
            found("NavySidebar", LONG, LANGUAGE, Set.of(OUT_OF_ITS_BLOCK, OVER_ANOTHER_TEXT), in("LANGUAGES", "rows[].body")),
            found("NavySidebar", LONG, LANGUAGE, Set.of(OVER_ANOTHER_TEXT), in("LANGUAGES", "rows[].label")),
            found("NavySidebar", LONG, BAND, Set.of(OVER_ANOTHER_TEXT), in("ACHIEVEMENTS", "title")),
            found("NavySidebar", LONG, BAND, Set.of(OVER_ANOTHER_TEXT), in("CERTIFICATIONS", "title")),
            found("NavySidebar", LONG, BAND, Set.of(OVER_ANOTHER_TEXT),
                    in("EXPERIENCE", "title", "entries[].title", "entries[].date")),
            found("NavySidebar", LONG, BESIDE_IT, Set.of(OVER_ANOTHER_TEXT), in("ACHIEVEMENTS", "body")),
            found("NavySidebar", LONG, BESIDE_IT, Set.of(OVER_ANOTHER_TEXT), in("CERTIFICATIONS", "body")),
            found("NavySidebar", LONG, BESIDE_IT, Set.of(OVER_ANOTHER_TEXT), in("EXPERIENCE", "entries[].subtitle")),

            found("OrangeOps", LONG, PLATE, Set.of(OUT_OF_ITS_BLOCK, CUT_BY_A_FRAME, NOT_SEEN), "identity.jobTitle"),

            found("ProfessionalSidebar", LONG, BAND, Set.of(OVER_ANOTHER_TEXT),
                    in("EXPERIENCE", "entries[].title", "entries[].date")),
            found("ProfessionalSidebar", LONG, BAND, Set.of(OVER_ANOTHER_TEXT),
                    in("PROJECTS", "entries[].title", "entries[].date")),
            found("ProfessionalSidebar", LONG, BESIDE_IT, Set.of(OVER_ANOTHER_TEXT), in("EXPERIENCE", "entries[].subtitle")),
            found("ProfessionalSidebar", LONG, BESIDE_IT, Set.of(OVER_ANOTHER_TEXT), in("PROJECTS", "entries[].body")),
            found("ProfessionalSidebar", LONG, LEVEL, Set.of(OVER_ANOTHER_TEXT, NOT_SEEN),
                    in("LANGUAGES", "groups[].entries[].name")),
            found("ProfessionalSidebar", LONG, LEVEL, Set.of(OVER_ANOTHER_TEXT, NOT_SEEN),
                    in("SKILLS", "groups[].entries[].name")),

            found("SerifHeadline", LONG, BAND, Set.of(OVER_ANOTHER_TEXT),
                    "identity.contact.address", "identity.contact.phone", "identity.links[].label"),
            found("SerifHeadline", LONG, BAND, Set.of(OUT_OF_ITS_BLOCK, OVER_ANOTHER_TEXT), "identity.contact.email"),
            found("SerifHeadline", LONG, BAND, Set.of(OVER_ANOTHER_TEXT), in("EDUCATION", "title")),
            found("SerifHeadline", LONG, BAND, Set.of(OVER_ANOTHER_TEXT),
                    in("EXPERIENCE", "entries[].title", "entries[].date")),
            found("SerifHeadline", LONG, BAND, Set.of(OVER_ANOTHER_TEXT, NOT_SEEN), in("EXPERIENCE", "title")),
            found("SerifHeadline", LONG, BAND, Set.of(NOT_SEEN), in("PROJECTS", "title")),
            found("SerifHeadline", LONG, BAND, Set.of(OVER_ANOTHER_TEXT, NOT_SEEN), in("SKILLS", "title")),
            found("SerifHeadline", LONG, LEVEL, Set.of(OVER_ANOTHER_TEXT, NOT_SEEN), in("SKILLS", "groups[].entries[].name")),
            found("SerifHeadline", LONG, BESIDE_IT, Set.of(OVER_ANOTHER_TEXT),
                    in("EDUCATION", "entries[].title", "entries[].subtitle", "entries[].date")),
            found("SerifHeadline", LONG, BESIDE_IT, Set.of(OVER_ANOTHER_TEXT), in("EXPERIENCE", "entries[].subtitle")),
            found("SerifHeadline", LONG, BESIDE_IT, Set.of(OVER_ANOTHER_TEXT), in("SKILLS", "groups[].category")),
            found("SerifHeadline", LONG, BESIDE_IT, Set.of(OVER_ANOTHER_TEXT), in("SOFT SKILLS", "title")),

            found("SlateOrange", ORDINARY, MASTHEAD, Set.of(NOT_SEEN), "identity.name.last"),
            found("SlateOrange", LONG, MASTHEAD, Set.of(NOT_SEEN), "identity.contact.address", "identity.links[].label",
                    "identity.name.first", "identity.name.last", "identity.name.middle"),

            found("TealPulse", ORDINARY, HEADING, Set.of(OUT_OF_ITS_BLOCK), in("CERTIFICATIONS", "title")),
            found("TealPulse", ORDINARY, HEADING, Set.of(OUT_OF_ITS_BLOCK), in("EDUCATION", "title")),
            found("TealPulse", LONG, HEADING, Set.of(OUT_OF_ITS_BLOCK, OVER_ANOTHER_TEXT), in("CERTIFICATIONS", "title")),
            found("TealPulse", LONG, HEADING, Set.of(OUT_OF_ITS_BLOCK, OVER_ANOTHER_TEXT), in("EDUCATION", "title")),
            found("TealPulse", LONG, HEADING, Set.of(OVER_ANOTHER_TEXT), in("ADDITIONAL INFORMATION", "title")),
            found("TealPulse", LONG, HEADING, Set.of(OUT_OF_ITS_BLOCK), in("PROFESSIONAL SUMMARY", "title")),
            found("TealPulse", LONG, HEADING, Set.of(OFF_THE_PAGE, OUT_OF_ITS_BLOCK, NOT_SEEN),
                    in("PROFESSIONAL EXPERIENCE", "title")),
            found("TealPulse", LONG, BESIDE_IT, Set.of(OVER_ANOTHER_TEXT), in("ADDITIONAL INFORMATION", "entries[].title")),
            found("TealPulse", LONG, BESIDE_IT, Set.of(OVER_ANOTHER_TEXT), in("CERTIFICATIONS", "entries[].title")),
            found("TealPulse", LONG, BESIDE_IT, Set.of(OVER_ANOTHER_TEXT), in("EDUCATION", "entries[].title")),
            found("TealPulse", LONG, CONTACTS, Set.of(OFF_THE_PAGE, OUT_OF_ITS_BLOCK, NOT_SEEN),
                    "identity.contact.email", "identity.contact.phone", "identity.links[].label"),

            found("ModernReceipt", LONG, PILL, Set.of(NOT_SEEN), "status.label"),

            found("CobaltRota", LONG, PLATE, Set.of(OFF_THE_PAGE, OUT_OF_ITS_BLOCK, CUT_BY_A_FRAME, NOT_SEEN),
                    "groups[].staff[].days[][].text"),
            found("CobaltRota", LONG, PLATE, Set.of(OUT_OF_ITS_BLOCK, CUT_BY_A_FRAME, NOT_SEEN), "legend.entries[].label"),
            found("CobaltRota", LONG, PAGE_FOOTER, Set.of(OVER_ANOTHER_TEXT), "footer.note", "venue.footerName"));

    // ---------------------------------------------------------------- not laid out

    /** A block that is not divided between two pages is higher than one. */
    private static final String HIGHER_THAN_A_PAGE = "AtomicNodeTooLargeException";

    static final List<Refused> REFUSED = List.of(
            shortened("CharcoalGold", HIGHER_THAN_A_PAGE, "0 of 6 words", in("TECHNICAL TOOLS", "body")),
            shortened("CharcoalGold", HIGHER_THAN_A_PAGE, "20 of 24 words", in("EXPERIENCE", "entries[].body")),
            shortened("CharcoalGold", HIGHER_THAN_A_PAGE, "0 of 1 words", in("CERTIFICATIONS", "title")),
            refused("CharcoalGold", LONG, HIGHER_THAN_A_PAGE,
                    fields("identity.contact.email", "identity.jobTitle", "identity.links[] [10 rows]",
                            "identity.links[] [20 rows]", "identity.links[].label", "identity.name.first",
                            "identity.name.last"),
                    in("TECHNICAL TOOLS", "body", "title"),
                    in("ACHIEVEMENTS", "entries[] [10 rows]", "entries[] [20 rows]", "entries[].date",
                            "entries[].subtitle", "entries[].title", "title"),
                    in("CERTIFICATIONS", "entries[] [10 rows]", "entries[] [20 rows]", "entries[].date",
                            "entries[].subtitle", "entries[].title", "title"),
                    in("EDUCATION", "entries[] [10 rows]", "entries[] [20 rows]", "entries[].date",
                            "entries[].subtitle", "entries[].title", "title"),
                    in("EXPERIENCE", "entries[] [10 rows]", "entries[] [20 rows]", "entries[].place",
                            "entries[].subtitle", "entries[].title"),
                    in("SKILLS", "groups[] [10 rows]", "groups[] [20 rows]", "groups[].entries[] [20 rows]",
                            "groups[].entries[].name", "title"),
                    in("LANGUAGES", "rows[] [10 rows]", "rows[] [20 rows]", "rows[].body", "rows[].label", "title")),

            refused("CompactMono", LONG, HIGHER_THAN_A_PAGE,
                    in("EDUCATION", "entries[] [10 rows]", "entries[] [20 rows]"),
                    in("PROFESSIONAL EXPERIENCE", "entries[] [10 rows]", "entries[] [20 rows]"),
                    in("TECHNICAL SKILLS", "groups[] [10 rows]", "groups[] [20 rows]", "groups[].entries[].name"),
                    in("ADDITIONAL INFORMATION", "rows[] [10 rows]", "rows[] [20 rows]", "rows[].label"),
                    in("PROJECTS", "rows[] [10 rows]", "rows[] [20 rows]")),

            refused("EditorialBlue", LONG, COLUMN, in("TECHNICAL SKILLS", "groups[].entries[].name")),

            refused("EngineeringResume", LONG, HIGHER_THAN_A_PAGE, in("TECHNICAL SKILLS", "groups[].entries[].name")),

            shortened("MidnightNavy", HIGHER_THAN_A_PAGE, "24 of 46 words", in("EXPERIENCE", "entries[].body")),
            refused("MidnightNavy", LONG, ROW, in("ACHIEVEMENTS", "entries[] [10 rows]", "entries[] [20 rows]")),
            refused("MidnightNavy", LONG, HIGHER_THAN_A_PAGE,
                    fields("identity.contact.address", "identity.contact.email", "identity.contact.phone",
                            "identity.links[] [10 rows]", "identity.links[] [20 rows]", "identity.links[].label",
                            "identity.name.first", "identity.name.last"),
                    in("ACHIEVEMENTS", "entries[].title"),
                    in("CERTIFICATIONS", "entries[] [10 rows]", "entries[] [20 rows]", "entries[].date",
                            "entries[].subtitle", "entries[].title", "title"),
                    in("EDUCATION", "entries[] [10 rows]", "entries[] [20 rows]", "entries[].date",
                            "entries[].subtitle", "entries[].title", "title"),
                    in("EXPERIENCE", "entries[] [10 rows]", "entries[] [20 rows]", "entries[].body", "entries[].date",
                            "entries[].place", "entries[].title"),
                    in("LANGUAGES", "groups[] [10 rows]", "groups[] [20 rows]", "groups[].entries[] [10 rows]",
                            "groups[].entries[] [20 rows]", "groups[].entries[].name", "title"),
                    in("SKILLS", "groups[] [10 rows]", "groups[] [20 rows]", "groups[].entries[] [20 rows]",
                            "groups[].entries[].name", "title")),

            refused("MintEditorial", LONG, HIGHER_THAN_A_PAGE,
                    fields("identity.links[] [10 rows]", "identity.links[] [20 rows]"),
                    in("EDUCATION", "entries[] [10 rows]", "entries[] [20 rows]", "entries[].date", "entries[].subtitle"),
                    in("PROFESSIONAL EXPERIENCE", "entries[] [10 rows]", "entries[] [20 rows]"),
                    in("TECHNICAL SKILLS", "groups[].category", "groups[].entries[].name")),

            refused("MonogramSidebar", LONG, HIGHER_THAN_A_PAGE,
                    fields("identity.links[] [10 rows]", "identity.links[] [20 rows]", "identity.links[].label",
                            "identity.name.first", "identity.name.last"),
                    in("EDUCATION", "entries[].date", "entries[].subtitle", "entries[].title", "title"),
                    in("PROFESSIONAL EXPERIENCE", "entries[].date"),
                    in("TECHNICAL SKILLS", "groups[].entries[].name"),
                    in("ADDITIONAL INFORMATION", "rows[].body", "rows[].label", "title")),

            shortened("NavySidebar", HIGHER_THAN_A_PAGE, "0 of 1 words", "identity.name.last", "identity.name.middle"),
            shortened("NavySidebar", HIGHER_THAN_A_PAGE, "18 of 22 words", in("ACHIEVEMENTS", "body")),
            shortened("NavySidebar", HIGHER_THAN_A_PAGE, "20 of 28 words", in("SUMMARY", "body")),
            shortened("NavySidebar", HIGHER_THAN_A_PAGE, "18 of 31 words", in("EXPERIENCE", "entries[].body")),
            refused("NavySidebar", LONG, HIGHER_THAN_A_PAGE,
                    fields("identity.contact.address", "identity.contact.email", "identity.contact.phone",
                            "identity.links[] [10 rows]", "identity.links[] [20 rows]", "identity.links[].label",
                            "identity.name.first", "identity.name.last", "identity.name.middle"),
                    in("EDUCATION", "entries[] [10 rows]", "entries[] [20 rows]", "entries[].date", "entries[].place",
                            "entries[].subtitle", "entries[].title", "title"),
                    in("EXPERIENCE", "entries[] [10 rows]", "entries[] [20 rows]", "entries[].body",
                            "entries[].subtitle"),
                    in("SKILLS", "groups[] [10 rows]", "groups[] [20 rows]", "groups[].entries[] [10 rows]",
                            "groups[].entries[] [20 rows]", "groups[].entries[].name", "title"),
                    in("LANGUAGES", "rows[] [10 rows]", "rows[] [20 rows]", "title")),

            refused("NordicClean", LONG, HIGHER_THAN_A_PAGE,
                    in("EDUCATION", "entries[] [10 rows]", "entries[] [20 rows]"),
                    in("PROFESSIONAL EXPERIENCE", "entries[] [10 rows]", "entries[] [20 rows]"),
                    in("TECHNICAL SKILLS", "groups[] [10 rows]", "groups[] [20 rows]", "groups[].entries[] [20 rows]",
                            "groups[].entries[].name"),
                    in("ADDITIONAL INFORMATION", "rows[] [10 rows]", "rows[] [20 rows]"),
                    in("PROJECTS", "rows[] [20 rows]")),

            shortened("OrangeOps", HIGHER_THAN_A_PAGE, "42 of 72 words", in("WORK EXPERIENCE", "entries[].body")),
            refused("OrangeOps", LONG, ROW,
                    fields("identity.contact.address", "identity.contact.email", "identity.contact.phone",
                            "identity.links[] [10 rows]", "identity.links[] [20 rows]", "identity.links[].label")),
            refused("OrangeOps", LONG, HIGHER_THAN_A_PAGE,
                    in("ACHIEVEMENTS", "entries[] [10 rows]", "entries[] [20 rows]", "entries[].title", "title"),
                    in("ADDITIONAL INFORMATION", "entries[] [10 rows]", "entries[] [20 rows]", "entries[].body",
                            "entries[].title", "title"),
                    in("CERTIFICATIONS", "entries[] [10 rows]", "entries[] [20 rows]", "entries[].title", "title"),
                    in("KEY KPI SNAPSHOT (RECENT 12 MONTHS)", "entries[] [10 rows]", "entries[] [20 rows]",
                            "entries[].body", "entries[].title", "title"),
                    in("WORK EXPERIENCE", "entries[] [10 rows]", "entries[] [20 rows]", "entries[].body",
                            "entries[].date", "entries[].place"),
                    in("EDUCATION", "entries[].body", "entries[].title"),
                    in("SKILLS", "groups[] [10 rows]", "groups[] [20 rows]", "groups[].entries[] [20 rows]",
                            "groups[].entries[].name")),

            refused("Panel", LONG, HIGHER_THAN_A_PAGE,
                    in("EDUCATION", "entries[] [10 rows]", "entries[] [20 rows]", "entries[].date", "entries[].title"),
                    in("PROFESSIONAL EXPERIENCE", "entries[] [10 rows]", "entries[] [20 rows]", "entries[].date",
                            "entries[].subtitle", "entries[].title"),
                    in("TECHNICAL SKILLS", "groups[] [10 rows]", "groups[] [20 rows]", "groups[].entries[] [10 rows]",
                            "groups[].entries[] [20 rows]", "groups[].entries[].name"),
                    in("ADDITIONAL INFORMATION", "rows[] [10 rows]", "rows[] [20 rows]", "rows[].body", "rows[].label"),
                    in("PROJECTS", "rows[] [10 rows]", "rows[] [20 rows]")),

            refused("ProfessionalSidebar", LONG, HIGHER_THAN_A_PAGE,
                    fields("identity.links[] [10 rows]", "identity.links[] [20 rows]", "identity.name.last",
                            "identity.name.middle"),
                    in("EDUCATION", "entries[] [10 rows]", "entries[] [20 rows]"),
                    in("LANGUAGES", "groups[] [20 rows]", "groups[].entries[] [10 rows]", "groups[].entries[] [20 rows]"),
                    in("SKILLS", "groups[] [10 rows]", "groups[] [20 rows]")),

            refused("SerifHeadline", LONG, HIGHER_THAN_A_PAGE,
                    fields("identity.name.last", "identity.name.middle"),
                    in("EDUCATION", "entries[] [10 rows]", "entries[] [20 rows]"),
                    in("EXPERIENCE", "entries[] [10 rows]", "entries[] [20 rows]"),
                    in("SKILLS", "groups[] [10 rows]", "groups[] [20 rows]", "groups[].category",
                            "groups[].entries[] [10 rows]", "groups[].entries[] [20 rows]")),

            shortened("SidebarPortrait", HIGHER_THAN_A_PAGE, "15 of 23 words", in("PROFESSIONAL EXPERIENCE", "entries[].body")),
            refused("SidebarPortrait", LONG, HIGHER_THAN_A_PAGE,
                    fields("identity.contact.address", "identity.contact.email", "identity.links[] [10 rows]",
                            "identity.links[] [20 rows]", "identity.links[].label", "identity.name.first",
                            "identity.name.last", "identity.name.middle"),
                    in("ADDITIONAL INFORMATION", "rows[].body", "rows[].label"),
                    in("PROFESSIONAL EXPERIENCE", "entries[].body", "entries[].date", "entries[].subtitle",
                            "entries[].title"),
                    in("EDUCATION", "entries[].date", "entries[].subtitle", "entries[].title"),
                    in("TECHNICAL SKILLS", "groups[].entries[].name"),
                    in("PROJECTS", "rows[].label")),

            shortened("SlateOrange", HIGHER_THAN_A_PAGE, "28 of 31 words", in("PROFESSIONAL EXPERIENCE", "entries[].body")),
            refused("SlateOrange", LONG, HIGHER_THAN_A_PAGE,
                    fields("identity.links[] [20 rows]", "identity.name.last", "identity.name.middle"),
                    in("ADDITIONAL INFORMATION", "entries[] [10 rows]", "entries[] [20 rows]", "entries[].title", "title"),
                    in("CERTIFICATIONS & TRAINING", "entries[] [10 rows]", "entries[] [20 rows]", "entries[].title",
                            "title"),
                    in("EDUCATION", "entries[] [10 rows]", "entries[] [20 rows]", "entries[].date",
                            "entries[].subtitle", "entries[].title", "title"),
                    in("PROFESSIONAL EXPERIENCE", "entries[] [10 rows]", "entries[] [20 rows]", "entries[].body",
                            "entries[].date"),
                    in("SELECTED ACHIEVEMENTS", "entries[] [10 rows]", "entries[] [20 rows]", "entries[].title"),
                    in("SKILLS", "entries[] [20 rows]", "entries[].title"),
                    in("LANGUAGES", "groups[] [10 rows]", "groups[] [20 rows]", "groups[].entries[] [10 rows]",
                            "groups[].entries[] [20 rows]", "groups[].entries[].name", "groups[].entries[].note",
                            "title")),

            refused("TealPulse", LONG, HIGHER_THAN_A_PAGE,
                    fields("identity.name.last", "identity.name.middle"),
                    in("ADDITIONAL INFORMATION", "entries[] [10 rows]", "entries[] [20 rows]"),
                    in("CERTIFICATIONS", "entries[] [20 rows]"),
                    in("EDUCATION", "entries[] [10 rows]", "entries[] [20 rows]"),
                    in("PROFESSIONAL EXPERIENCE", "entries[] [10 rows]", "entries[] [20 rows]"),
                    in("SKILLS", "groups[] [10 rows]", "groups[] [20 rows]", "groups[].entries[].name")),

            refused("TerracottaRail", LONG, HIGHER_THAN_A_PAGE,
                    fields("identity.links[] [20 rows]", "identity.name.last"),
                    in("ADDITIONAL INFORMATION", "entries[] [10 rows]", "entries[] [20 rows]"),
                    in("CERTIFICATIONS", "entries[] [20 rows]"),
                    in("EDUCATION", "entries[] [10 rows]", "entries[] [20 rows]"),
                    in("SKILLS", "groups[] [10 rows]", "groups[] [20 rows]"),
                    in("SOFTWARE", "groups[] [10 rows]", "groups[] [20 rows]")),

            refused("TimelineMinimal", LONG, HIGHER_THAN_A_PAGE,
                    in("EDUCATION", "entries[].date", "entries[].subtitle"),
                    in("TECHNICAL SKILLS", "groups[].entries[].name"),
                    in("ADDITIONAL INFORMATION", "rows[].body")),

            refused("VioletGrid", LONG, ROW, in("EDUCATION", "title"), in("LANGUAGES", "title")),
            refused("VioletGrid", LONG, HIGHER_THAN_A_PAGE,
                    fields("identity.links[] [20 rows]", "identity.name.last"),
                    in("LANGUAGES", "groups[] [10 rows]", "groups[] [20 rows]", "groups[].entries[] [10 rows]",
                            "groups[].entries[] [20 rows]")),

            refused("NordicCleanLetter", LONG, HIGHER_THAN_A_PAGE, fields("identity.name.last")),
            refused("TimelineMinimalLetter", LONG, HIGHER_THAN_A_PAGE, fields("identity.name.last")),

            refused("ModernReceipt", LONG, ROW,
                    fields("detailGroups[].fields[].label", "detailGroups[].fields[].value")),
            refused("ModernReceipt", LONG, HIGHER_THAN_A_PAGE,
                    fields("beneficiary.fields[] [10 rows]", "beneficiary.fields[] [20 rows]",
                            "payer.fields[] [10 rows]", "payer.fields[] [20 rows]", "summaryFields[] [20 rows]")),

            refused("CobaltRota", LONG, COLUMN,
                    fields("groups[].staff[].name", "legend.coversLabel", "legend.label")),
            refused("CobaltRota", LONG, HIGHER_THAN_A_PAGE, fields("days[] [20 rows]", "venue.wordmark")));

    // ---------------------------------------------------------------- not printed

    private static final String FIRST_SIX = "the preset draws the first six skills of all groups together, and drops the "
            + "rest";
    private static final String FIRST_SEVEN = "the preset draws the first seven skills of all groups together, and drops "
            + "the rest";
    private static final String NO_WIDTH_LEFT = "the elements stand side by side, each in an equal share of the width: with "
            + "twenty of them the share leaves no width for a text, and their icons alone are drawn";

    /**
     * Fields that are not on the page, or not every word of them. They are lost in the way that
     * {@link CvLetterReceiptRotaDecisions#LOSSES} says for one number of rows, and are here with that of these documents.
     */
    static final List<NotPrinted> NOT_PRINTED = List.of(
            printed("MintEditorial", ORDINARY, FIRST_SIX, "6 of 32 words",
                    in("TECHNICAL SKILLS", "groups[].entries[].name")),
            printed("MintEditorial", LONG, FIRST_SIX, "6 of 400 words",
                    in("TECHNICAL SKILLS", "groups[].entries[].name")),
            printed("MonogramSidebar", ORDINARY, FIRST_SEVEN, "7 of 32 words",
                    in("TECHNICAL SKILLS", "groups[].entries[].name")),
            printed("MonogramSidebar", LONG, FIRST_SEVEN, "7 of 400 words",
                    in("TECHNICAL SKILLS", "groups[].entries[].name")),
            printed("SidebarPortrait", ORDINARY, LANGUAGES_ONLY, "15 of 20 words", in("ADDITIONAL INFORMATION", "rows[].body")),
            printed("SidebarPortrait", ORDINARY, LANGUAGES_ONLY, "3 of 4 words", in("ADDITIONAL INFORMATION", "rows[].label")),
            printed("SidebarPortrait", LONG, LANGUAGES_ONLY, "15 of 100 words", in("ADDITIONAL INFORMATION", "rows[].body")),
            printed("SidebarPortrait", LONG, LANGUAGES_ONLY, "3 of 20 words", in("ADDITIONAL INFORMATION", "rows[].label")),
            printed("SerifHeadline", LONG, NO_WIDTH_LEFT, "0 of 160 words",
                    in("ACHIEVEMENTS", "entries[].body", "entries[].link", "entries[].title")),
            printed("SerifHeadline", LONG, NO_WIDTH_LEFT, "0 of 220 words", in("PROJECTS", "entries[].body")),
            printed("SerifHeadline", LONG, NO_WIDTH_LEFT, "0 of 160 words",
                    in("PROJECTS", "entries[].link", "entries[].subtitle", "entries[].title")),
            printed("SerifHeadline", LONG, NO_WIDTH_LEFT, "0 of 160 words", in("CERTIFICATIONS", "rows[].body", "rows[].label")));

    // ---------------------------------------------------------------- little is known of

    /**
     * Fields that keep the sample's value in both documents, by the preset, as
     * {@link InvoiceProposalVisibilityDecisions#FILLED_IN_NEITHER} says of its own.
     */
    static final Map<String, List<String>> FILLED_IN_NEITHER = Map.of(
            "CharcoalGold", List.of("placements[].section.body [in TECHNICAL TOOLS]",
                    "placements[].section.entries[].date [in ACHIEVEMENTS]",
                    "placements[].section.entries[].date [in CERTIFICATIONS]", "placements[].section.title [in CERTIFICATIONS]"),
            "MidnightNavy", List.of("identity.name.first", "placements[].section.entries[].date [in CERTIFICATIONS]"),
            "NavySidebar", List.of("identity.name.last", "identity.name.middle"),
            "OrangeOps", List.of("placements[].section.entries[].title [in KEY KPI SNAPSHOT (RECENT 12 MONTHS)]"),
            "ProfessionalSidebar", List.of("identity.name.last"),
            "CobaltRota", List.of("groups[].staff[].name", "venue.wordmark"));

    /**
     * The CVs whose long document has one page. The page is one block that is not divided, or all below its header is, so
     * what does not fit is not drawn on a second page but refused, and is in {@link #REFUSED}. MonogramSidebar and
     * SidebarPortrait drop rows after the first few as well, which {@link CvLetterReceiptRotaDecisions#LOSSES} says. What
     * these presets do at a page's end is not seen.
     */
    static final Set<String> ON_ONE_PAGE = Set.of("CharcoalGold", "MidnightNavy", "MonogramSidebar", "NavySidebar",
            "SidebarPortrait");

    /** The lists together, as a reading of the presets asks them. */
    static final Lists LISTS = new Lists("CvLetterReceiptRotaVisibilityDecisions", CvLetterReceiptRotaDecisions.LISTS,
            NOT_VISIBLE, REFUSED, FILLED_IN_NEITHER, NOT_PRINTED, ON_ONE_PAGE);

    private CvLetterReceiptRotaVisibilityDecisions() {
    }

    /** These fields, those in no section and those in each of some sections. */
    private static Refused refused(String preset, Texts texts, String message, String[]... fields) {
        return VisibilityDecisions.refused(preset, texts, message, Stream.of(fields).flatMap(Stream::of).toArray(String[]::new));
    }

    /** These fields, which are in no section of a CV. */
    private static String[] fields(String... fields) {
        return fields;
    }

    /** These fields of the section with this title, a list with its number of rows behind it, as the documents name them. */
    private static String[] in(String section, String... fields) {
        return Stream.of(fields).map(field -> {
            int rows = field.indexOf(" [");
            String name = rows < 0 ? field : field.substring(0, rows);
            return "placements[].section." + name + " [in " + section + "]" + field.substring(name.length());
        }).toArray(String[]::new);
    }
}
