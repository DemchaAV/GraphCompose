package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.coverletter.data.CoverLetterDocument;
import com.demcha.compose.document.templates.cv.data.CvDocument;
import com.demcha.compose.document.templates.cv.presets.OrangeOps;
import com.demcha.compose.document.templates.data.FieldDecisions.Exempt;
import com.demcha.compose.document.templates.data.FieldDecisions.Exemption;
import com.demcha.compose.document.templates.data.FieldDecisions.Lists;
import com.demcha.compose.document.templates.data.FieldDecisions.Loss;
import com.demcha.compose.document.templates.data.FieldDecisions.Refusal;
import com.demcha.compose.document.templates.data.PresetDocument.MarkedAs;
import com.demcha.compose.document.templates.data.receipt.ReceiptData;
import com.demcha.compose.document.templates.data.rota.StructuredRotaData;
import com.demcha.compose.font.FontFamilyDefinition;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

import static com.demcha.compose.document.templates.data.FieldDecisions.exempt;
import static com.demcha.compose.document.templates.data.FieldDecisions.loss;
import static com.demcha.compose.document.templates.data.FieldDecisions.refusal;
import static com.demcha.compose.document.templates.data.PresetReading.ANY_MARK;
import static com.demcha.compose.document.templates.data.PresetReading.WIDE_MARK;

/**
 * What is decided about the fields and the sections that a CV, a cover letter, the receipt or the rota
 * does not print.
 *
 * <p>The lists of fields are kept as {@link InvoiceProposalDecisions} keeps those of the invoices and the
 * proposals: {@link #EXEMPT} what a design may leave out, {@link #LOSSES} the defects, each with its cause,
 * {@link #REFUSALS} what a preset does not take and says so. {@link #SECTIONS} says which sections each CV
 * prints.</p>
 *
 * <p>The job title is exempt in six letters by a decision of the maintainer of the templates. The icon of a
 * CV's entry is exempt by the Javadoc of the entry, and only in the CVs it speaks of. Any other text or
 * picture that a preset passes by is among the losses, also where the Javadoc of the data lets it.</p>
 *
 * <p>A listed loss or refusal, of a field or of a section, is a record of what a preset does today, never an
 * approval of it. The entry goes when the preset is mended.</p>
 */
final class CvLetterReceiptRotaDecisions {

    /** The CVs that print every section in the main slot, whatever its title and its shape. */
    private static final List<String> ANY_SECTION = List.of("BlueBanner", "BoxedSections", "CenteredHeadline",
            "EditorialBlue", "Executive", "MinimalUnderlined", "ModernProfessional", "TimelineMinimal");

    /** The CVs that look in the main slot for the sections they know, by words in the title. */
    private static final List<String> KNOWN_SECTIONS_IN_MAIN = List.of("ClassicSerif", "CompactMono", "EngineeringResume",
            "MintEditorial", "MonogramSidebar", "NordicClean", "Panel", "SidebarPortrait");

    /** The CVs with a place for each section of their own sample, found in any slot by its title and its shape. */
    private static final List<String> PLACE_FOR_EACH_SECTION = List.of("CharcoalGold", "MidnightNavy", "NavySidebar",
            "OrangeOps", "ProfessionalSidebar", "SerifHeadline", "SlateOrange", "TealPulse", "TerracottaRail", "VioletGrid");

    private static final List<String> MAIN_SLOT_CVS = and(ANY_SECTION, KNOWN_SECTIONS_IN_MAIN);
    static final List<String> CVS = and(MAIN_SLOT_CVS, PLACE_FOR_EACH_SECTION);
    /** Each letter is the pair of a CV, and has its name. */
    static final List<String> LETTERS = MAIN_SLOT_CVS.stream().filter(cv -> !cv.equals("MinimalUnderlined"))
            .map(cv -> cv + "Letter").toList();

    /** Where each preset's sample document comes from. */
    static final Map<String, String> SAMPLES = new TreeMap<>(Map.of(
            "receipt/ModernReceipt", "ReceiptFixtures.canonicalReceipt",
            "rota/CobaltRota", "CobaltRotaFixtures.canonicalRota"));

    static {
        MAIN_SLOT_CVS.forEach(cv -> SAMPLES.put("cv/" + cv, "CvPresetFixtures.canonicalDocument"));
        PLACE_FOR_EACH_SECTION.forEach(cv -> SAMPLES.put("cv/" + cv, cv + "Fixtures.canonicalCv"));
        LETTERS.forEach(letter -> SAMPLES.put("coverletter/" + letter, "CoverLetterPresetFixtures.canonicalLetter"));
    }

    /** The data the lists below are about. A preset that takes other data has no decisions here yet. */
    static final Set<Class<?>> DATA = Set.of(CvDocument.class, CoverLetterDocument.class, ReceiptData.class,
            StructuredRotaData.class);

    /**
     * The fields whose mark is not a plain word. Those marked as an address are the only ones that may be
     * found in a link or a QR code; each is there because a preset sets it nowhere among its words.
     */
    static final Map<String, MarkedAs> MARKED = Map.of(
            "identity.links[].url", MarkedAs.ADDRESS,
            "placements[].section.entries[].link", MarkedAs.ADDRESS,
            "verificationUrl", MarkedAs.ADDRESS_IN_A_CODE,
            // Most CVs look for a section by the words of its title.
            "placements[].section.title", MarkedAs.AFTER_ITS_WORDS);

    /** The families a preset names and leaves to its caller to register. */
    static final Map<String, List<FontFamilyDefinition>> FONTS = Map.of("OrangeOps", List.of(
            FontFamilyDefinition.classpath(OrangeOps.DISPLAY_FONT, "/fonts/oswald/Oswald-Regular.ttf")
                    .wordFamily("Oswald").boldResource("/fonts/oswald/Oswald-SemiBold.ttf").build()));

    /** The slots, flags, levels and choices, which no mark can stand in, and what is done about each. */
    static final Map<String, String> WITHOUT_TEXT = Map.ofEntries(
            Map.entry("placements[].slot", "each slot is tried with a section of its own: MAIN_SLOT_ONLY"),
            Map.entry("placements[].section.style", "a style of the section's rows, whose own texts are checked"),
            Map.entry("placements[].section.groups[].entries[].level",
                    "a bar or a row of dots beside the skill, whose name is checked; not looked for"),
            Map.entry("detailGroups[].fields[].emphasized", "a style of the field, whose own texts are checked"),
            Map.entry("payer.fields[].emphasized", "a style of the field, whose own texts are checked"),
            Map.entry("beneficiary.fields[].emphasized", "a style of the field, whose own texts are checked"),
            Map.entry("summaryFields[].emphasized", "a style of the field, whose own texts are checked"),
            Map.entry("status.tone", "the colour of the status, whose own words are checked"),
            Map.entry("legend.entries[].status", "the colour of the entry, whose own words are checked"),
            Map.entry("groups[].staff[].days[][].status", "the colour of the shift, whose own words are checked"),
            Map.entry("groups[].staff[].days[][].emphasis", "a style of the shift, whose own words are checked"));

    // ---------------------------------------------------------------- exemptions

    /** The CVs that draw the mark an entry names, each in some sections and not in all of them. */
    private static final String[] WITH_MARKS_AT_ENTRIES = {"CharcoalGold", "MidnightNavy", "OrangeOps", "SerifHeadline",
            "SlateOrange", "TerracottaRail", "VioletGrid"};

    /** What a design may leave out. Each {@link Exemption} says what it rests on. */
    static final List<Exempt> EXEMPT = List.of(
            exempt(Exemption.NO_MARKS_AT_THE_ENTRIES, "placements[].section.entries[].icon", but(CVS, WITH_MARKS_AT_ENTRIES)),
            exempt(Exemption.NO_LINE_FOR_THE_JOB_TITLE, "identity.jobTitle", List.of("BlueBannerLetter",
                    "BoxedSectionsLetter", "ClassicSerifLetter", "CompactMonoLetter", "ExecutiveLetter",
                    "ModernProfessionalLetter")));

    /**
     * Where the data's own Javadoc speaks of an exempt field, and in what words. The exemption of an entry's icon
     * rests on these words and on nothing else. That of the job title rests on the maintainer's decision, and the
     * words only agree with it.
     */
    static final Map<Exemption, List<String>> SAID_IN_THE_DATA = Map.of(
            Exemption.NO_MARKS_AT_THE_ENTRIES, List.of("CvEntry", "the presets that draw no marks ignore it"),
            Exemption.NO_LINE_FOR_THE_JOB_TITLE,
            List.of("CvIdentity", "optional professional title rendered by presets that have a subtitle line"));

    // ---------------------------------------------------------------- losses

    // Each cause says what the preset does. None of them is a reason to leave it so.
    private static final String NEVER_READ = "the preset never reads the field";
    private static final String NOT_READ_THERE = "what draws this section never reads the field";
    private static final String OWN_HEADING = "the preset sets a heading of its own in the title's place, and the author's "
            + "title is nowhere on the page";
    private static final String NO_HEADING = "the preset finds the section by its title and prints the content without it, so "
            + "the reader sees no heading over it";
    private static final String FIRST_FEW = "the preset draws the first so many and drops the rest, and nothing on the page "
            + "says there are more";
    private static final String FIRST_ONLY = "the preset draws the first entry and drops the rest, and nothing on the page "
            + "says there are more";
    private static final String LANGUAGES_ONLY = "the preset takes the section for a list of languages: it draws a row only "
            + "where its label says language or its body has a bracket or a bar in it, of the languages in them the first "
            + "three, and drops every other row";
    private static final String NO_WIDTH_LEFT = "the entries stand side by side, each in an equal share of the width; "
            + "with this many the share leaves no width for the text of most, and their icons alone are drawn";
    private static final String NOT_LOOKED_FOR = "the preset does not look for the section, and drops it whole without an error";
    private static final String NO_ROWS_LOOKED_FOR = "the preset looks for none of the sample's sections that have rows, and "
            + "drops those sections whole";

    private static final String ENTRIES = "placements[].section.entries[]";
    private static final String ROWS = "placements[].section.rows[]";
    private static final String GROUPS = "placements[].section.groups[]";
    private static final String SKILLS = GROUPS + ".entries[]";
    private static final String TITLE = "placements[].section.title";

    static final List<Loss> LOSSES = and(List.of(
            // the author
            loss("identity.jobTitle", NEVER_READ, List.of("BlueBanner", "BoxedSections", "ClassicSerif", "CompactMono",
                    "Executive", "MinimalUnderlined", "ModernProfessional")),
            loss("identity.jobTitle", "the words PROFESSIONAL TITLE stand in its place, whatever the author wrote",
                    List.of("CenteredHeadline")),
            loss("identity.name.middle", "the preset sets the first name and the last and never reads the middle one",
                    List.of("CharcoalGold", "MidnightNavy", "MonogramSidebar", "OrangeOps", "VioletGrid")),
            loss("identity.portrait", NEVER_READ, and(but(CVS, "CharcoalGold", "NavySidebar", "SidebarPortrait"), LETTERS)),
            loss("identity.portrait", "the preset draws a cartoon face of its own, whether the author gave a photograph or not",
                    List.of("SidebarPortrait")),
            loss("identity.contact.phone", NEVER_READ, List.of("MintEditorialLetter")),
            loss("identity.contact.email", NEVER_READ, List.of("MintEditorialLetter")),
            loss("identity.contact.address", NEVER_READ, List.of("MintEditorialLetter")),
            loss("identity.links[].label", NEVER_READ, List.of("MintEditorialLetter")),
            loss("identity.links[].url", NEVER_READ, List.of("MintEditorialLetter")),

            // the titles of a CV's sections
            loss(TITLE, OWN_HEADING, List.of("ClassicSerif", "CompactMono", "EditorialBlue", "EngineeringResume",
                    "NordicClean", "Panel", "SidebarPortrait")),
            loss(TITLE + " [in PROFESSIONAL SUMMARY]", OWN_HEADING, List.of("MintEditorial")),
            loss(TITLE + " [in PROFESSIONAL EXPERIENCE]", OWN_HEADING, List.of("MintEditorial")),
            loss(TITLE + " [in TECHNICAL SKILLS]", OWN_HEADING, List.of("MintEditorial", "MonogramSidebar")),
            loss(TITLE + " [in PROJECTS]", NOT_LOOKED_FOR, List.of("MintEditorial")),
            loss(TITLE + " [in ADDITIONAL INFORMATION]", NOT_LOOKED_FOR, List.of("MintEditorial")),
            loss(TITLE + " [in SUMMARY]", NO_HEADING, List.of("CharcoalGold", "NavySidebar", "SerifHeadline", "VioletGrid")),
            loss(TITLE + " [in SPECIALISMS]", NO_HEADING, List.of("SlateOrange")),
            loss(TITLE + " [in TAGLINE]", NO_HEADING, List.of("TealPulse")),
            loss(TITLE + " [in QUOTE]", NO_HEADING, List.of("VioletGrid")),

            // the rows of a CV's sections
            loss(ROWS + ".label", NO_ROWS_LOOKED_FOR, List.of("MintEditorial")),
            loss(ROWS + ".body", NO_ROWS_LOOKED_FOR, List.of("MintEditorial")),
            loss(ENTRIES + " [in PROFESSIONAL EXPERIENCE] [after row 2]", FIRST_FEW,
                    List.of("EngineeringResume", "MonogramSidebar", "SidebarPortrait")),
            loss(ENTRIES + " [in EDUCATION] [after row 1]", FIRST_ONLY, List.of("OrangeOps", "VioletGrid")),
            loss(ENTRIES + " [in EDUCATION] [after row 2]", FIRST_FEW, List.of("MonogramSidebar", "SidebarPortrait")),
            loss(ENTRIES + " [in EDUCATION] [after row 4]", FIRST_FEW, List.of("EngineeringResume")),
            loss(ENTRIES + " [in ACHIEVEMENTS] [0 of 40 rows left]", NO_WIDTH_LEFT, List.of("SerifHeadline")),
            loss(ENTRIES + " [in ACHIEVEMENTS] [1 of 12 rows left]", NO_WIDTH_LEFT, List.of("SerifHeadline")),
            loss(ENTRIES + " [in PROJECTS] [0 of 40 rows left]", NO_WIDTH_LEFT, List.of("SerifHeadline")),
            loss(ENTRIES + " [in PROJECTS] [0 of 12 rows left]", NO_WIDTH_LEFT, List.of("SerifHeadline")),
            loss(ENTRIES + " [in SKILLS] [0 of 40 rows left]", NO_WIDTH_LEFT, List.of("VioletGrid")),
            loss(ROWS + " [in CERTIFICATIONS] [0 of 40 rows left]", NO_WIDTH_LEFT, List.of("SerifHeadline")),
            loss(ROWS + " [in CERTIFICATIONS] [1 of 12 rows left]", NO_WIDTH_LEFT, List.of("SerifHeadline")),
            loss(ROWS + " [in PROJECTS] [after row 2]", FIRST_FEW, List.of("SidebarPortrait")),
            loss(ROWS + " [in PROJECTS] [after row 3]", FIRST_FEW, List.of("MonogramSidebar")),
            loss(ROWS + " [in PROJECTS] [after row 4]", FIRST_FEW, List.of("EngineeringResume")),
            loss(ROWS + " [in ADDITIONAL INFORMATION] [after row 2]", FIRST_FEW, List.of("EngineeringResume")),
            loss(ROWS + " [in ADDITIONAL INFORMATION] [after row 3]", FIRST_FEW, List.of("MonogramSidebar")),
            loss(ROWS + " [in ADDITIONAL INFORMATION] [3 of 40 rows left]", LANGUAGES_ONLY, List.of("SidebarPortrait")),
            loss(ROWS + ".label [in ADDITIONAL INFORMATION] [in the sample's last row]", LANGUAGES_ONLY, List.of("SidebarPortrait")),
            loss(ROWS + ".body [in ADDITIONAL INFORMATION] [in the sample's last row]", LANGUAGES_ONLY, List.of("SidebarPortrait")),
            loss(GROUPS + " [in TECHNICAL SKILLS] [after row 1]", "the preset draws the first five skills of all groups "
                    + "together, and drops the rest", List.of("SidebarPortrait")),
            loss(GROUPS + " [in TECHNICAL SKILLS] [after row 2]", "the preset draws the first seven skills of all groups "
                    + "together, and drops the rest", List.of("MonogramSidebar")),
            loss(SKILLS + ".name [in TECHNICAL SKILLS]", "the preset draws the first six skills of all groups together, "
                    + "and of a later group its name alone, so that group's skills are not on the page", List.of("MintEditorial")),
            loss(GROUPS + " [in TECHNICAL SKILLS] [after row 6]", FIRST_FEW, List.of("MintEditorial")),
            loss(GROUPS + " [in TECHNICAL SKILLS] [after row 7]", FIRST_FEW, List.of("EngineeringResume")),
            loss(SKILLS + " [in TECHNICAL SKILLS] [after row 4]", FIRST_FEW, List.of("CompactMono")),
            loss(SKILLS + " [in TECHNICAL SKILLS] [after row 5]", FIRST_FEW,
                    List.of("EngineeringResume", "SidebarPortrait")),
            loss(SKILLS + " [in TECHNICAL SKILLS] [after row 6]", FIRST_FEW, List.of("MintEditorial")),
            loss(SKILLS + " [in TECHNICAL SKILLS] [after row 7]", FIRST_FEW, List.of("MonogramSidebar")),

            // the fields of a CV's entries and skills that a preset reads in no section
            loss(ENTRIES + ".place", NEVER_READ, and(MAIN_SLOT_CVS, List.of("ProfessionalSidebar", "TealPulse"))),
            loss(ENTRIES + ".link", NEVER_READ, and(MAIN_SLOT_CVS, List.of("NavySidebar", "ProfessionalSidebar"))),
            loss(GROUPS + ".category", "the skills of all groups stand in one list, and what a group is called is dropped",
                    and(but(PLACE_FOR_EACH_SECTION, "SerifHeadline"), List.of("EditorialBlue", "MonogramSidebar", "SidebarPortrait"))),
            loss(SKILLS + ".note", NEVER_READ, but(CVS, "SlateOrange", "VioletGrid")),
            loss(SKILLS + ".note [in TOOLS]", NOT_READ_THERE, List.of("VioletGrid")),

            // the rota
            loss("week.title", NEVER_READ, List.of("CobaltRota")),
            loss("groups[].staff[].days[] [after row 7]", "the preset draws a person's shifts for as many days as "
                    + "the rota has, and drops those of any later day without an error", List.of("CobaltRota"))),

            // the fields of a CV's entries that a preset reads in some sections only
            Stream.of(
                    entriesLose("CharcoalGold", "EXPERIENCE", "icon"),
                    entriesLose("CharcoalGold", "EDUCATION", "body", "icon", "link", "place"),
                    entriesLose("CharcoalGold", "CERTIFICATIONS", "body", "place"),
                    entriesLose("CharcoalGold", "ACHIEVEMENTS", "body", "place"),
                    entriesLose("CompactMono", "EDUCATION", "body"),
                    entriesLose("EngineeringResume", "EDUCATION", "body", "subtitle"),
                    entriesLose("MidnightNavy", "EXPERIENCE", "icon"),
                    entriesLose("MidnightNavy", "EDUCATION", "body", "icon", "place"),
                    entriesLose("MidnightNavy", "CERTIFICATIONS", "body", "icon", "place"),
                    entriesLose("MidnightNavy", "ACHIEVEMENTS", "body", "date", "link", "place", "subtitle"),
                    entriesLose("MintEditorial", "EDUCATION", "body"),
                    entriesLose("MonogramSidebar", "EDUCATION", "body"),
                    entriesLose("NavySidebar", "EXPERIENCE", "place"),
                    entriesLose("NavySidebar", "EDUCATION", "body"),
                    entriesLose("NordicClean", "EDUCATION", "body"),
                    entriesLose("OrangeOps", "WORK EXPERIENCE", "icon"),
                    entriesLose("OrangeOps", "EDUCATION", "date", "place", "subtitle"),
                    entriesLose("OrangeOps", "CERTIFICATIONS", "body", "date", "icon", "place"),
                    entriesLose("OrangeOps", "ACHIEVEMENTS", "date", "place", "subtitle"),
                    entriesLose("OrangeOps", "KEY KPI SNAPSHOT (RECENT 12 MONTHS)", "date", "link", "place", "subtitle"),
                    entriesLose("OrangeOps", "ADDITIONAL INFORMATION", "date", "link", "place", "subtitle"),
                    entriesLose("ProfessionalSidebar", "EDUCATION", "body"),
                    entriesLose("ProfessionalSidebar", "PROJECTS", "subtitle"),
                    entriesLose("SerifHeadline", "EXPERIENCE", "icon"),
                    entriesLose("SerifHeadline", "EDUCATION", "body", "icon"),
                    entriesLose("SerifHeadline", "PROJECTS", "date", "place"),
                    entriesLose("SerifHeadline", "ACHIEVEMENTS", "date", "place", "subtitle"),
                    entriesLose("SidebarPortrait", "EDUCATION", "body"),
                    entriesLose("SlateOrange", "PROFESSIONAL EXPERIENCE", "icon", "place"),
                    entriesLose("SlateOrange", "EDUCATION", "body", "icon"),
                    entriesLose("SlateOrange", "SKILLS", "body", "date", "link", "place", "subtitle"),
                    entriesLose("SlateOrange", "SELECTED ACHIEVEMENTS", "date", "link", "place", "subtitle"),
                    entriesLose("SlateOrange", "CERTIFICATIONS & TRAINING", "body", "date", "icon", "link", "place", "subtitle"),
                    entriesLose("SlateOrange", "ADDITIONAL INFORMATION", "body", "date", "link", "place", "subtitle"),
                    entriesLose("TealPulse", "EDUCATION", "body"),
                    entriesLose("TealPulse", "CERTIFICATIONS", "body", "date", "link", "subtitle"),
                    entriesLose("TealPulse", "ADDITIONAL INFORMATION", "date", "link", "subtitle"),
                    entriesLose("TerracottaRail", "PROFESSIONAL EXPERIENCE", "icon", "place"),
                    entriesLose("TerracottaRail", "SELECTED PROJECTS", "date"),
                    entriesLose("TerracottaRail", "EDUCATION", "body", "icon", "place"),
                    entriesLose("TerracottaRail", "CERTIFICATIONS", "body", "date", "icon", "place", "subtitle"),
                    entriesLose("TerracottaRail", "ADDITIONAL INFORMATION", "date", "link", "place", "subtitle"),
                    entriesLose("VioletGrid", "EXPERIENCE", "icon"),
                    entriesLose("VioletGrid", "SELECTED PROJECTS", "place"),
                    entriesLose("VioletGrid", "EDUCATION", "body"),
                    entriesLose("VioletGrid", "SKILLS", "date", "link", "place", "subtitle"))
                    .flatMap(List::stream).toList());

    // ---------------------------------------------------------------- refusals

    private static final String UNKNOWN_ICON = "icon token 'QZVKX'";
    private static final String BLOCK_TOO_HIGH = "AtomicNodeTooLargeException";
    private static final String ROW_TOO_WIDE = "fixed and auto columns need";

    static final List<Refusal> REFUSALS = and(List.of(
            // The preset knows icons by names of its own and does not draw the document with any other. No mark
            // is drawn, so whether a name the preset knows is drawn is not read here.
            refusal(ENTRIES + ".icon" + ANY_MARK, UNKNOWN_ICON, List.of(WITH_MARKS_AT_ENTRIES)),
            refusal("groups[].icon" + ANY_MARK, UNKNOWN_ICON, List.of("CobaltRota")),

            // The longer name makes the sample higher than its page.
            refusal("identity.name.middle" + WIDE_MARK, BLOCK_TOO_HIGH, List.of("NavySidebar")),

            // The links stand in a block that may not break, and is higher than the page.
            refusal("identity.links[] [40 rows]", BLOCK_TOO_HIGH, and(but(PLACE_FOR_EACH_SECTION, "OrangeOps",
                    "SerifHeadline", "TealPulse"), List.of("MintEditorial", "MonogramSidebar", "SidebarPortrait"))),
            refusal("identity.links[] [12 rows]", BLOCK_TOO_HIGH, List.of("CharcoalGold", "MidnightNavy", "MintEditorial",
                    "MonogramSidebar", "NavySidebar", "SidebarPortrait")),
            refusal("identity.links[] [5 rows]", BLOCK_TOO_HIGH,
                    List.of("CharcoalGold", "MonogramSidebar", "NavySidebar", "SidebarPortrait")),

            // The list's elements stand side by side, and are wider than the page.
            refusal("identity.links[] [40 rows]", ROW_TOO_WIDE, List.of("OrangeOps")),
            refusal("identity.links[] [12 rows]", ROW_TOO_WIDE, List.of("OrangeOps")),
            refusal(ENTRIES + " [in ACHIEVEMENTS] [40 rows]", ROW_TOO_WIDE, List.of("MidnightNavy")),
            refusal(ENTRIES + " [in ACHIEVEMENTS] [12 rows]", ROW_TOO_WIDE, List.of("MidnightNavy"))),

            // The body of the CV, or the section in it, may not break, and is higher than the page.
            Stream.of(
                    tooHigh("CharcoalGold", 5, ENTRIES, "ACHIEVEMENTS", "CERTIFICATIONS", "EDUCATION", "EXPERIENCE"),
                    tooHigh("CharcoalGold", 5, GROUPS, "SKILLS"),
                    tooHigh("CharcoalGold", 12, ROWS, "LANGUAGES"),
                    tooHigh("CharcoalGold", 40, SKILLS, "SKILLS"),
                    tooHigh("CompactMono", 12, ENTRIES, "PROFESSIONAL EXPERIENCE"),
                    tooHigh("CompactMono", 40, ENTRIES, "EDUCATION"),
                    tooHigh("CompactMono", 40, GROUPS, "TECHNICAL SKILLS"),
                    tooHigh("CompactMono", 40, ROWS, "ADDITIONAL INFORMATION", "PROJECTS"),
                    tooHigh("MidnightNavy", 5, ENTRIES, "EDUCATION", "EXPERIENCE"),
                    tooHigh("MidnightNavy", 5, GROUPS, "LANGUAGES", "SKILLS"),
                    tooHigh("MidnightNavy", 12, ENTRIES, "CERTIFICATIONS"),
                    tooHigh("MidnightNavy", 12, SKILLS, "LANGUAGES"),
                    tooHigh("MidnightNavy", 40, SKILLS, "SKILLS"),
                    tooHigh("MintEditorial", 12, ENTRIES, "EDUCATION", "PROFESSIONAL EXPERIENCE"),
                    tooHigh("NavySidebar", 5, ENTRIES, "EDUCATION", "EXPERIENCE"),
                    tooHigh("NavySidebar", 5, GROUPS, "SKILLS"),
                    tooHigh("NavySidebar", 12, ROWS, "LANGUAGES"),
                    tooHigh("NavySidebar", 12, SKILLS, "SKILLS"),
                    tooHigh("NordicClean", 12, ENTRIES, "PROFESSIONAL EXPERIENCE"),
                    tooHigh("NordicClean", 40, ENTRIES, "EDUCATION"),
                    tooHigh("NordicClean", 40, GROUPS, "TECHNICAL SKILLS"),
                    tooHigh("NordicClean", 40, ROWS, "ADDITIONAL INFORMATION", "PROJECTS"),
                    tooHigh("OrangeOps", 5, ENTRIES, "WORK EXPERIENCE"),
                    tooHigh("OrangeOps", 5, GROUPS, "SKILLS"),
                    tooHigh("OrangeOps", 12, ENTRIES, "ACHIEVEMENTS", "CERTIFICATIONS"),
                    tooHigh("OrangeOps", 40, ENTRIES, "ADDITIONAL INFORMATION", "KEY KPI SNAPSHOT (RECENT 12 MONTHS)"),
                    tooHigh("OrangeOps", 40, SKILLS, "SKILLS"),
                    tooHigh("Panel", 12, ENTRIES, "EDUCATION", "PROFESSIONAL EXPERIENCE"),
                    tooHigh("Panel", 12, ROWS, "PROJECTS"),
                    tooHigh("Panel", 40, GROUPS, "TECHNICAL SKILLS"),
                    tooHigh("Panel", 40, ROWS, "ADDITIONAL INFORMATION"),
                    tooHigh("ProfessionalSidebar", 5, GROUPS, "SKILLS"),
                    tooHigh("ProfessionalSidebar", 40, ENTRIES, "EDUCATION"),
                    tooHigh("ProfessionalSidebar", 40, GROUPS, "LANGUAGES"),
                    tooHigh("ProfessionalSidebar", 40, SKILLS, "SKILLS"),
                    tooHigh("SerifHeadline", 12, ENTRIES, "EDUCATION", "EXPERIENCE"),
                    tooHigh("SerifHeadline", 12, GROUPS, "SKILLS"),
                    tooHigh("SerifHeadline", 40, SKILLS, "SKILLS"),
                    tooHigh("SlateOrange", 5, ENTRIES, "EDUCATION"),
                    tooHigh("SlateOrange", 5, GROUPS, "LANGUAGES"),
                    tooHigh("SlateOrange", 12, ENTRIES, "ADDITIONAL INFORMATION", "PROFESSIONAL EXPERIENCE",
                            "SELECTED ACHIEVEMENTS"),
                    tooHigh("SlateOrange", 12, SKILLS, "LANGUAGES"),
                    tooHigh("SlateOrange", 40, ENTRIES, "CERTIFICATIONS & TRAINING", "SKILLS"),
                    tooHigh("TealPulse", 5, GROUPS, "SKILLS"),
                    tooHigh("TealPulse", 12, ENTRIES, "PROFESSIONAL EXPERIENCE"),
                    tooHigh("TealPulse", 40, ENTRIES, "ADDITIONAL INFORMATION", "EDUCATION"),
                    tooHigh("TealPulse", 40, SKILLS, "SKILLS"),
                    tooHigh("TerracottaRail", 5, GROUPS, "SKILLS"),
                    tooHigh("TerracottaRail", 12, GROUPS, "SOFTWARE"),
                    tooHigh("TerracottaRail", 40, ENTRIES, "ADDITIONAL INFORMATION", "EDUCATION"),
                    tooHigh("TimelineMinimal", 40, ENTRIES, "PROFESSIONAL EXPERIENCE"),
                    tooHigh("TimelineMinimal", 40, ROWS, "ADDITIONAL INFORMATION"),
                    tooHigh("VioletGrid", 40, GROUPS, "LANGUAGES"))
                    .flatMap(List::stream).toList());

    /** The lists together, as a reading of the presets asks them. */
    static final Lists LISTS = new Lists("CvLetterReceiptRotaDecisions", SAMPLES, DATA, WITHOUT_TEXT, EXEMPT, LOSSES, REFUSALS);

    // ---------------------------------------------------------------- the sections of a CV

    /** The titles the sections are tried under: a kind of section on each line, in English, Russian and French. */
    static final String TITLES = """
            Summary        | О себе                    | Profil professionnel
            Experience     | Опыт работы               | Expérience professionnelle
            Education      | Образование               | Formation
            Skills         | Навыки                    | Compétences techniques
            Soft Skills    | Личные качества           | Savoir-être
            Projects       | Проекты                   | Projets
            Additional     | Дополнительная информация | Informations complémentaires
            Languages      | Языки                     | Langues
            Certifications | Сертификаты               | Certifications
            Awards         | Награды                   | Distinctions
            Tools          | Инструменты               | Outils
            Interests      | Интересы                  | Centres d’intérêt
            References     | Рекомендации              | Références
            Specialisms    | Специализация             | Spécialités
            Motto          | Девиз                     | Devise
            Metrics        | Ключевые показатели       | Chiffres clés
            Volunteering   | Волонтёрство              | Bénévolat
            """;

    /**
     * Which of these titles each CV prints a section under, by the section's shape. A section under any
     * other of them is lost, title and content, without an error: a defect, whose cause is that the preset
     * looks for the sections it knows by English words in their titles, most of them in one shape only, and
     * never at those that are left. That goes for the last kind above, which no preset knows, and for all
     * but one of the Russian and French titles. ClassicSerif and Panel take a section they know in any
     * shape, but for ClassicSerif's summary; the others take it in the shape of the column. The list may
     * only grow.
     *
     * <p>{@code any} is every title there is, but for those that follow it. In round brackets: the content
     * is printed and the title is not, which is a loss too, of the causes that {@link #LOSSES} gives for
     * the titles. In square brackets: the title is printed as a heading with nothing under it. In curly
     * brackets: neither is printed, and something of the preset's own is left there, a text or a picture. In each
     * one listed it is a heading with nothing under it, "Education" for one, because the preset sets the heading
     * before it looks whether the section has the shape it takes. After an exclamation mark: the document is
     * refused, see {@link #SECTION_REFUSAL}.</p>
     */
    static final String SECTIONS = """
            preset              | ParagraphSection | RowsSection | EntriesSection | SkillsSection
            BlueBanner          | any | any | any | any
            BoxedSections       | any | any | any | any
            CenteredHeadline    | any | any | any | any
            CharcoalGold        | (Summary), Tools | Languages | Experience, Education, Certifications, Awards | Skills, Soft Skills
            ClassicSerif        | (Summary), KNOWN | KNOWN | KNOWN | KNOWN
            CompactMono         | (Summary) | (Projects), (Additional) | (Experience), (Education), (Certifications) | (Skills), (Soft Skills)
            EditorialBlue       | any, (Summary), KNOWN | any, (Summary), KNOWN | any, (Summary), KNOWN | any, (Summary), KNOWN
            EngineeringResume   | (Summary) | (Projects), (Additional) | (Experience), (Education), (Certifications) | (Skills), (Soft Skills)
            Executive           | any | any | any | any
            MidnightNavy        | Summary | | Experience, Education, Certifications, !Awards | Skills, Soft Skills, Languages
            MinimalUnderlined   | any | any | any | any
            MintEditorial       | (Summary) | Awards, Interests, References | (Experience), Education, Certifications | (Skills), (Soft Skills)
            ModernProfessional  | any | any | any | any
            MonogramSidebar     | Summary, [Experience], [Education], [Certifications], [Projects], [Additional], {Skills}, {Soft Skills} \
            | [Summary], [Experience], [Education], [Certifications], Projects, Additional, {Skills}, {Soft Skills} \
            | [Summary], Experience, Education, Certifications, [Projects], [Additional], {Skills}, {Soft Skills} \
            | [Summary], [Experience], [Education], [Certifications], [Projects], [Additional], (Skills), (Soft Skills)
            NavySidebar         | (Summary), Certifications, Awards | Languages | Experience, Education | Skills, Soft Skills
            NordicClean         | (Summary) | (Projects), (Additional) | (Experience), (Education), (Certifications) | (Skills), (Soft Skills)
            OrangeOps           | Summary | | Experience, Education, Certifications, Awards, Additional, Interests, Metrics | Skills, Soft Skills
            Panel               | (Summary), KNOWN | (Summary), KNOWN | (Summary), KNOWN | (Summary), KNOWN
            ProfessionalSidebar | Summary, References | | Experience, Education, Certifications, Projects | Skills, Soft Skills, Languages
            SerifHeadline       | (Summary), Soft Skills | Certifications | Experience, Education, Projects, Awards | Skills, Soft Skills
            SidebarPortrait     | (Summary), {Experience}, {Education}, {Certifications}, {Projects}, {Skills}, {Soft Skills}, {Languages}, {Additional} \
            | (Projects), (Languages), (Additional), {Summary}, {Experience}, {Education}, {Certifications}, {Skills}, {Soft Skills} \
            | (Experience), (Education), (Certifications), {Summary}, {Projects}, {Skills}, {Soft Skills}, {Languages}, {Additional} \
            | (Skills), (Soft Skills), (Languages), (Additional), {Summary}, {Experience}, {Education}, {Certifications}, {Projects}
            SlateOrange         | Summary, (Specialisms) | | Experience, Education, Certifications, Awards, Skills, Soft Skills, Additional | Languages
            TealPulse           | Summary, (Motto) | | Experience, Education, Certifications, Additional | Skills, Soft Skills
            TerracottaRail      | Summary | | Experience, Education, Certifications, Projects, Additional | Skills, Soft Skills, Tools
            TimelineMinimal     | any | any | any | any
            VioletGrid          | (Summary), (Motto) | | Experience, Education, Projects, Skills, Soft Skills | Languages, Tools
            """.replace("KNOWN", "(Experience), (Education), (Skills), (Soft Skills), (Projects), (Additional), (Certifications)");

    /**
     * What MidnightNavy says of an achievement whose icon is blank. The data's Javadoc allows a blank one, and the
     * author gets no document.
     */
    static final String SECTION_REFUSAL = "Unknown midnight navy CV icon token ''";

    /**
     * The CVs whose heading font has no Russian letters: a title under it is on the page with a question
     * mark for each of them, and the reader cannot read it. A defect too, on a list of its own because the
     * section is not dropped.
     */
    static final List<String> NO_RUSSIAN_IN_HEADINGS = List.of("EditorialBlue", "Executive", "ModernProfessional", "TimelineMinimal");

    /**
     * The CVs that print the first of two sections named Experience and lose the second without an error: the
     * search for a title ends with the first it fits. A defect too.
     */
    static final List<String> ONE_SECTION_OF_A_KIND = and(KNOWN_SECTIONS_IN_MAIN, PLACE_FOR_EACH_SECTION);

    /**
     * The CVs that print nothing of a section in the sidebar's or the footer's slot: what the author put there
     * is not on the page, and no error says so. The Javadoc of the slots announces it of some of them:
     * "Single-column presets [...] iterate only MAIN sections; sections placed in SIDEBAR or FOOTER are
     * silently dropped by such presets." It says of presets with more columns that they read the sidebar's
     * slot too. Several here do not, though their own Javadoc gives them two columns:
     * MintEditorial, MonogramSidebar, NordicClean, SidebarPortrait and TimelineMinimal among them. The
     * maintainer has not decided whether a preset may do so. Until then this is a record of what they do, and
     * no approval: that the Javadoc announces it does not make it right.
     */
    static final List<String> MAIN_SLOT_ONLY = MAIN_SLOT_CVS;

    private CvLetterReceiptRotaDecisions() {
    }

    /** These fields of a section's entries, which the preset reads elsewhere and not in this section. */
    private static List<Loss> entriesLose(String preset, String section, String... fields) {
        return Stream.of(fields).map(field -> loss(ENTRIES + "." + field + " [in " + section + "]", NOT_READ_THERE,
                List.of(preset))).toList();
    }

    /** These sections, whose list is refused with this many rows and with every greater number that is tried. */
    private static List<Refusal> tooHigh(String preset, int rows, String list, String... sections) {
        return Stream.of(sections).flatMap(section -> PresetReading.LONG_LISTS.stream().filter(number -> number >= rows)
                .map(number -> refusal(list + " [in " + section + "] [" + number + " rows]", BLOCK_TOO_HIGH, List.of(preset))))
                .toList();
    }

    static <T> List<T> and(List<T> some, List<T> more) {
        return Stream.concat(some.stream(), more.stream()).toList();
    }

    private static List<String> but(List<String> presets, String... others) {
        return presets.stream().filter(preset -> !List.of(others).contains(preset)).toList();
    }
}
