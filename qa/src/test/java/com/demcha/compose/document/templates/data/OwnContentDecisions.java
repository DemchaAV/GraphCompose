package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.data.FieldDecisions.Refusal;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.demcha.compose.document.templates.data.CvLetterReceiptRotaDecisions.CVS;
import static com.demcha.compose.document.templates.data.CvLetterReceiptRotaDecisions.LETTERS;
import static com.demcha.compose.document.templates.data.CvLetterReceiptRotaDecisions.and;
import static com.demcha.compose.document.templates.data.FieldDecisions.refusal;
import static com.demcha.compose.document.templates.data.InvoiceProposalDecisions.structuredInvoices;

/**
 * What the presets put on the page that the author did not give: words, pictures, and what stands in the place
 * of an empty value.
 *
 * <p>The rule is that the page says what the author gave. These lists record where it says more today. Nobody
 * has decided that any of it may stay, and an entry is no approval of what it names. It goes when the preset
 * is mended.</p>
 *
 * <ul>
 *   <li>{@link #WORDS} and {@link #PICTURES}: a label or an ornament of the design, not decided;</li>
 *   <li>{@link #WORD_DEFECTS} and {@link #PICTURE_DEFECTS}: words and pictures that claim something of the author,
 *       of the customer or of the terms, a heading that also stands over a section of another meaning, a face, a heart
 *       and an emblem, and whatever stays when the value it stands for is empty. Each has its cause;</li>
 *   <li>{@link #IN_PLACE_OF_A_VALUE}: what comes when a field is empty. All of it is a defect;</li>
 *   <li>{@link #NUMBERS_BY_PLACE}: the number a row gets by its place when the author gave it none, not decided;</li>
 *   <li>{@link #CAPTIONS_OVER_NOTHING}: the author's own caption, still there when its value is empty, not decided;</li>
 *   <li>{@link #REFUSALS}: the fields that may not be empty at all, and what the author is told.</li>
 * </ul>
 *
 * <p>A word or a picture that promises or claims anything belongs to the defects, however many documents have it. No
 * test can tell one: whoever adds an entry to {@link #WORDS} or {@link #PICTURES} has to read it.</p>
 */
final class OwnContentDecisions {

    /** For what stands for no field of the data. */
    static final String NOTHING = "";

    /**
     * Words or a picture of these presets' own.
     *
     * <p>What they stand for is tried by emptying it. Where the data refuses that, as it does a CV's phone, mail and
     * address, nothing is tried, and another field of the data passes here in its place. A list or a section that goes
     * with words listed for {@link #NOTHING} is not looked for either, only a field.</p>
     *
     * @param what      the words as they are on the page, or the picture as {@link PageContent} calls it
     * @param standsFor what they stand over or beside, as {@link OwnContent#emptied(String)} takes it, or {@link #NOTHING}
     * @param presets   the presets that draw it
     */
    record Own(String what, String standsFor, List<String> presets) {
    }

    /**
     * Words or a picture that should not be there, and why.
     *
     * @param own   the words or the picture
     * @param stays whether it is still there when what it stands for is empty
     * @param cause what is wrong with it. No test reads it, but for LINKEDIN and BY_ITS_PLACE: where a preset is mended in
     *              part and the entry stays, it has to be corrected by hand
     */
    record Defect(Own own, boolean stays, String cause) {
    }

    /**
     * What these presets put in the place of an empty value.
     *
     * @param field   the empty field
     * @param shows   the words, signs and numbers that come, or the picture
     * @param cause   what is wrong with it, or what it is where that is not decided
     * @param presets the presets that do so
     */
    record InPlace(String field, String shows, String cause, List<String> presets) {
    }

    /** The author's caption that these presets print over an empty value. */
    record Caption(String caption, String value, List<String> presets) {
    }

    // The sections of the CVs' samples, by their titles.
    private static final String SUMMARY = "section PROFESSIONAL SUMMARY";
    private static final String EXPERIENCE = "section PROFESSIONAL EXPERIENCE";
    private static final String EDUCATION = "section EDUCATION";
    private static final String SKILLS = "section TECHNICAL SKILLS";
    private static final String PROJECTS = "section PROJECTS";
    private static final String ADDITIONAL = "section ADDITIONAL INFORMATION";
    private static final String CERTIFICATIONS = "section CERTIFICATIONS";

    private static final String PHONE = "identity.contact.phone";
    private static final String EMAIL = "identity.contact.email";
    private static final String ADDRESS = "identity.contact.address";
    private static final String LINKS = "identity.links[]";
    private static final String DUE_NOTICE = "payment.dueNotice + payment.dueNoticeEmphasis";

    // ---------------------------------------------------------------- words

    /** Labels of the design, not decided. */
    static final List<Own> WORDS = List.of(
            // CVs. A heading here stands in the place of the section's own title.
            own("CONTACT", "identity.contact", "CharcoalGold", "MidnightNavy", "MintEditorial", "MonogramSidebar",
                    "NavySidebar", "ProfessionalSidebar"),
            own("PROFILE", SUMMARY, "CompactMono", "MintEditorial", "NordicClean", "Panel"),
            own("EXPERIENCE", EXPERIENCE, "ClassicSerif", "CompactMono", "EditorialBlue", "EngineeringResume",
                    "MintEditorial", "NordicClean", "Panel", "SidebarPortrait"),
            own("SKILLS", SKILLS, "ClassicSerif", "CompactMono", "EditorialBlue", "EngineeringResume",
                    "MintEditorial", "MonogramSidebar", "NordicClean", "Panel", "SidebarPortrait"),
            own("PROJECTS", PROJECTS, "ClassicSerif", "EditorialBlue", "Panel", "SidebarPortrait"),
            own("ADDITIONAL", ADDITIONAL, "ClassicSerif", "CompactMono", "EditorialBlue", "NordicClean", "Panel"),
            own("DETAILS", ADDITIONAL, "EngineeringResume"),

            // CVs and letters: beside a link whose sign the preset does not have
            own("@", LINKS, "TimelineMinimal", "TimelineMinimalLetter"),

            // invoices
            own("Tax ID", "fromParty.taxId", "ModernInvoice"),
            own("Tax ID", "billToParty.taxId", "ModernInvoice"),
            own("Phone", "supplier.phone", "MeteredInvoice"),
            own("Email", "supplier.email", "MeteredInvoice"),
            own("Website", "supplier.website", "MeteredInvoice"),
            own("E", "supplier.email", "SubscriptionInvoice"),
            own("W", "supplier.website", "SubscriptionInvoice"),
            // LumaStudio, Obsidian, Payments and Workspace make the sign from the currency's code too. They take a mark in
            // the code, and a mark has no sign, so nothing is seen of theirs.
            own("£", "currencyCode", "SubscriptionInvoice"),
            own("Page {page} of {pages}", NOTHING, "LumaStudioInvoice", "MerchantInvoice", "MeteredInvoice",
                    "ObsidianInvoice", "PaymentsInvoice", "PlatformInvoice", "SubscriptionInvoice", "WorkspaceInvoice",
                    "ModernReceipt"),
            own("Page {page} / {pages}", NOTHING, "ConsultingInvoice"),

            // proposals
            own("0{page}", NOTHING, "EditorialProposal", "NorthlineProposal"),
            own("Timeline", "timeline[]", "ModernProposal"),
            own("Phase", "timeline[]", "ModernProposal"),
            own("Duration", "timeline[]", "ModernProposal"),
            own("Details", "timeline[]", "ModernProposal"),
            own("Item", "pricingRows[]", "ModernProposal"),
            own("Description", "pricingRows[]", "ModernProposal"),
            own("Amount", "pricingRows[]", "ModernProposal"),

            // the receipt
            own("Generated on", "generatedOn", "ModernReceipt"),
            own("Reference", "reference", "ModernReceipt"),
            // The caller can set another heading in the preset's options.
            own("PAYMENT PROGRESS", "timeline[]", "ModernReceipt"),
            own("NOTES", "notes[]", "ModernReceipt"));

    private static final String STAYS = "it stands there also when the author left empty what it stands for, over nothing "
            + "or beside nothing";
    private static final String SAYS_MORE = "the heading says more of the author than the title they gave the section, and "
            + "that title is not printed";

    /** Words that claim something, and labels that stay when their value is empty. */
    static final List<Defect> WORD_DEFECTS = List.of(
            // CVs
            defect("PROFESSIONAL TITLE", NOTHING, "a placeholder: it stands under every author's name, and the job title "
                    + "the author gave is not printed", "CenteredHeadline"),
            defect("References available upon request.", NOTHING, "a promise in the author's name at the end of every CV. The "
                    + "author did not make it and has no field to take it off", "EditorialBlue"),
            defect("PROFESSIONAL PROFILE", SUMMARY, "the profile is called professional whatever title the author gave the "
                    + "section, and that title is not printed", "ClassicSerif", "EditorialBlue", "SidebarPortrait"),
            // The samples do not show the cause of EDUCATION, LANGUAGES and SOCIAL: they have no section of certifications, and
            // they have a row of languages and a social link. A preset that keeps the heading for these alone is mended, and no
            // test asks for its entry here to go: move it to WORDS by hand. For the first two CvSectionsTest fails, and it
            // asks only for its own table, CvLetterReceiptRotaDecisions.SECTIONS.
            defect("EDUCATION", EDUCATION, "certificates are called education too: the preset takes a section of either name, "
                    + "prints this heading over it, and the author's title is lost", "ClassicSerif", "CompactMono",
                    "EditorialBlue", "EngineeringResume", "NordicClean", "Panel", "SidebarPortrait"),
            defect("LANGUAGES", ADDITIONAL, "rows of the additional information are called languages by the look of them: one "
                    + "with a bracket in it is, whatever it says", "SidebarPortrait"),
            defect("ENGINEERING PROFILE", SUMMARY, SAYS_MORE, "EngineeringResume"),
            defect("TECHNICAL EVIDENCE", PROJECTS, SAYS_MORE, "EngineeringResume"),
            defect("EXPERTISE", SKILLS, SAYS_MORE, "MintEditorial"),
            defect("SOCIAL", LINKS, "every link is called a social one, a portfolio too", "MintEditorial"),
            defect("SELECTED PROJECTS", PROJECTS, SAYS_MORE, "CompactMono", "NordicClean"),

            // invoices
            defect("INVOICE", NOTHING, "the document is called an invoice whatever title the author gave it, and that "
                    + "title is not printed", "ClassicInvoice"),
            stays("TOTAL DUE", "summaryRows[]", STAYS + ". Where there is a total, the amount does not follow it either: the "
                    + "invoice's number and its dates do", "ClassicInvoice"),
            stays("Payment terms", "paymentTerms[]", STAYS + ". It says that there are terms", "ClassicInvoice", "ModernInvoice"),
            stays("Due", "dueDate", STAYS + ". It says that there is a day to pay by", "ClassicInvoice", "ModernInvoice"),
            defect("0.00", "serviceLines.lines[]", "the preset works out a tax for each line and prints it as the author's. "
                    + "The data has no such amount. With no quantity or no price it prints the whole amount as the tax",
                    "ObsidianInvoice"),
            stays("Invoice", "invoiceNumber", STAYS, "ClassicInvoice", "ModernInvoice"),
            stays("Issued", "issueDate", STAYS, "ClassicInvoice", "ModernInvoice"),
            stays("Status", "status", STAYS, "ClassicInvoice", "ModernInvoice"),
            stays("BILL TO", "billToParty", STAYS, "ClassicInvoice", "ModernInvoice"),
            stays("FROM", "fromParty", STAYS, "ClassicInvoice", "ModernInvoice"),
            stays("Description", "lineItems[]", STAYS, "ClassicInvoice", "ModernInvoice"),
            stays("Qty", "lineItems[]", STAYS, "ClassicInvoice", "ModernInvoice"),
            stays("Unit", "lineItems[]", STAYS, "ClassicInvoice", "ModernInvoice"),
            stays("Amount", "lineItems[]", STAYS, "ClassicInvoice", "ModernInvoice"),
            stays("Notes", "notes[]", STAYS, "ClassicInvoice", "ModernInvoice"),
            stays("From", "supplier", STAYS, "ObsidianInvoice"),

            // proposals
            stays("Valid until", "validUntil", STAYS + ". It says that the offer ends on a day", "ModernProposal"),
            defect("Acceptance terms", "acceptanceTerms[]", "it calls what the author wrote there terms, and the author has "
                    + "no say in the name", "ModernProposal"),
            defect("Investment", "pricingRows[]", "it calls the author's prices an investment, and the author has no say in "
                    + "the name", "ModernProposal"),
            stays("Proposal", "proposalNumber", STAYS, "ModernProposal"),
            stays("Prepared", "preparedDate", STAYS, "ModernProposal"),
            stays("Executive summary", "executiveSummary", STAYS, "ModernProposal"),
            stays("FROM", "sender", STAYS, "ModernProposal"),
            stays("TO", "recipient", STAYS, "ModernProposal"));

    // ---------------------------------------------------------------- pictures

    /** Ornaments of the design, not decided. */
    static final List<Own> PICTURES = List.of(
            // CVs and letters
            own("phone.svg", PHONE, "CharcoalGold", "MidnightNavy", "MintEditorial", "MonogramSidebar", "OrangeOps",
                    "SidebarPortrait", "SlateOrange", "TealPulse", "TerracottaRail", "TimelineMinimal",
                    "TimelineMinimalLetter", "VioletGrid"),
            own("email.svg", EMAIL, "CharcoalGold", "MidnightNavy", "MintEditorial", "MonogramSidebar", "OrangeOps",
                    "SidebarPortrait", "SlateOrange", "TealPulse", "TerracottaRail", "TimelineMinimal",
                    "TimelineMinimalLetter", "VioletGrid"),
            own("location.svg", ADDRESS, "CharcoalGold", "MidnightNavy", "MintEditorial", "MonogramSidebar", "OrangeOps",
                    "SidebarPortrait", "SlateOrange", "TealPulse", "TerracottaRail", "TimelineMinimal",
                    "TimelineMinimalLetter", "VioletGrid"),
            own("phone.png", PHONE, "NavySidebar", "ProfessionalSidebar", "SerifHeadline"),
            own("email.png", EMAIL, "NavySidebar", "ProfessionalSidebar", "SerifHeadline"),
            own("location.png", ADDRESS, "NavySidebar", "ProfessionalSidebar", "SerifHeadline"),
            own("linkedin.svg", LINKS, "CharcoalGold", "MidnightNavy", "MintEditorial", "OrangeOps", "TerracottaRail",
                    "TimelineMinimal", "TimelineMinimalLetter", "VioletGrid"),
            own("linkedin.png", LINKS, "ProfessionalSidebar"),
            own("github.svg", LINKS, "MonogramSidebar", "SidebarPortrait", "TimelineMinimal", "TimelineMinimalLetter"),
            own("github.png", LINKS, "SerifHeadline"),
            own("website.svg", LINKS, "CharcoalGold", "MidnightNavy", "MintEditorial", "VioletGrid"),
            own("website.png", LINKS, "ProfessionalSidebar"),
            own("briefcase.png", "section EXPERIENCE", "NavySidebar"),
            own("certificate.png", CERTIFICATIONS, "NavySidebar"),
            own("summary.svg", SUMMARY, "TealPulse"),
            own("experience.svg", EXPERIENCE, "TealPulse"),
            own("education.svg", EDUCATION, "TealPulse"),
            own("additional.svg", ADDITIONAL, "TealPulse"),
            own("square.svg", "section SKILLS", "TerracottaRail"),
            own("quote.svg", "section QUOTE", "VioletGrid"),

            // invoices
            own("location.png", "supplier.addressLines[]", "ConsultingInvoice"),
            own("phone.png", "supplier.phone", "ConsultingInvoice"),
            own("email.png", "supplier.email", "ConsultingInvoice"),
            own("website.png", "supplier.website", "ConsultingInvoice"),
            own("phone.svg", "supplier.phone", "MerchantInvoice", "PlatformInvoice"),
            own("email.svg", "supplier.email", "MerchantInvoice", "PlatformInvoice"),
            own("website.svg", "supplier.website", "PlatformInvoice"),
            own("globe.svg or website.svg", "supplier.website", "MerchantInvoice"),
            own("ship-to.svg", "shipTo", "PaymentsInvoice", "WorkspaceInvoice"),
            own("calendar.svg", DUE_NOTICE, "MerchantInvoice", "MeteredInvoice", "PlatformInvoice", "WorkspaceInvoice"),
            own("info.svg", "payment.instruction", "MerchantInvoice", "WorkspaceInvoice"),
            own("info.svg", "notes", "MerchantInvoice", "MeteredInvoice"),
            own("info-outline.svg or info.svg", "payment.instruction", "PlatformInvoice"),
            own("info-outline.svg or info.svg", "notes", "PlatformInvoice"),
            own("document.svg", "notes", "PaymentsInvoice"),
            own("sprig.svg", NOTHING, "LumaStudioInvoice"),
            own("drawn HeaderBandLayers", NOTHING, "PaymentsInvoice"),

            // the receipt's arrow from the payer to the beneficiary
            own("drawn ParagraphNode", "payer", "ModernReceipt"));

    private static final String MEDICAL_EMBLEM = "a medical emblem stands beside every author's name, whatever their trade "
            + "is";
    private static final String MEDAL = "a medal with ribbons stands beside the certificates, as if they were awards";
    private static final String HEART = "a heart the author did not ask for and has no field to take off";
    static final String LINKEDIN = "the sign of LinkedIn stands beside links that lead elsewhere too, so a portfolio "
            + "is shown as a profile there";
    static final String BY_ITS_PLACE = "the picture says what kind of detail it stands over, and is chosen by the "
            + "place of the detail in the list, whatever the author wrote there";

    /** A face, hearts, emblems, pictures that claim something, and those that stay when what they stand for is empty. */
    static final List<Defect> PICTURE_DEFECTS = List.of(
            // CVs
            defect("portrait.svg", NOTHING, "a cartoon face stands where the author's photograph belongs, and it is drawn "
                    + "also when the author gave one", "SidebarPortrait"),
            defect("brand-heart.svg", NOTHING, MEDICAL_EMBLEM, "TealPulse"),
            defect("brand-pulse.svg", NOTHING, MEDICAL_EMBLEM, "TealPulse"),
            defect("heart.svg", "section TAGLINE", HEART, "TealPulse"),
            stays("drawn RoleBar", "identity.jobTitle", "the bar for the job title stands there empty when the author gave "
                    + "none", "OrangeOps"),
            defect("expertise-badge.svg", SKILLS, "a badge with a tick beside the author's skills, as if somebody had "
                    + "certified them", "MintEditorial"),
            defect("trophy.png", "section ACHIEVEMENTS", "a prize cup stands over the achievements, whether the author won a "
                    + "prize or not", "NavySidebar"),
            defect("medal.png", CERTIFICATIONS, MEDAL, "SerifHeadline"),
            defect("certifications.svg", CERTIFICATIONS, MEDAL, "TealPulse"),
            defect("linkedin.svg", LINKS, LINKEDIN, "MonogramSidebar", "SidebarPortrait", "SlateOrange", "TealPulse"),
            defect("linkedin.png", LINKS, LINKEDIN, "NavySidebar", "SerifHeadline"),

            // invoices
            defect("shield.svg", "payment.signOff + payment.dueNotice", "a shield with a tick beside the thanks and the "
                    + "payment's day, as if somebody vouched for the payment", "SubscriptionInvoice"),
            defect("beneficiary.svg", "payment.fields[]", BY_ITS_PLACE, "SubscriptionInvoice"),
            defect("bank.svg", "payment.fields[]", BY_ITS_PLACE, "SubscriptionInvoice"),
            defect("transfer.svg", "payment.fields[]", BY_ITS_PLACE, "SubscriptionInvoice"),
            defect("card.svg", "payment.fields[]", BY_ITS_PLACE, "SubscriptionInvoice"),
            defect("reference.svg", "payment.fields[]", BY_ITS_PLACE, "SubscriptionInvoice"),
            defect("heart.svg", NOTHING, HEART, "LumaStudioInvoice"),
            stays("phone.svg", "supplier.phone", STAYS, "LumaStudioInvoice"),
            stays("email.svg", "supplier.email", STAYS, "LumaStudioInvoice"),
            stays("website.svg", "supplier.website", STAYS, "LumaStudioInvoice"),
            stays("bill-to.svg", "billTo", STAYS, "MerchantInvoice", "MeteredInvoice", "PaymentsInvoice", "PlatformInvoice",
                    "WorkspaceInvoice"),
            stays("ship-to.svg", "shipTo", STAYS, "MerchantInvoice", "MeteredInvoice", "PlatformInvoice"),
            stays("bank.png", "payment", STAYS, "ConsultingInvoice"),
            stays("bank.svg", "payment", STAYS, "LumaStudioInvoice", "MerchantInvoice", "PaymentsInvoice",
                    "PlatformInvoice", "WorkspaceInvoice"),
            stays("card.svg", "payment", STAYS, "MeteredInvoice"),
            stays("payment.svg", "payment", STAYS, "ObsidianInvoice"),
            stays("payment-calendar.png", "payment.dueNotice", STAYS, "ConsultingInvoice"),
            stays("calendar.svg", DUE_NOTICE, STAYS, "PaymentsInvoice"),
            stays("notes.svg", "notes", STAYS, "LumaStudioInvoice", "ObsidianInvoice"),
            stays("headset.svg or support.svg", "notes", STAYS, "PaymentsInvoice"),
            stays("info.svg", "notes", STAYS, "WorkspaceInvoice"),

            // proposals
            defect("drawn LogoMark", NOTHING, "a logo that is not the author's stands beside the author's brand",
                    "EditorialProposal"));

    // ---------------------------------------------------------------- empty fields

    private static final String ASKS = "a placeholder: it asks the author for a job title, and the reader gets the request";
    private static final String DASH = "a dash stands where there is no value";
    private static final String ZERO = "the data makes a zero of a missing number, and the page says the zero as if the "
            + "author had given it";
    private static final String NAMED_BY_THE_PRESET = "the document gets a title from the preset where the author gave none";
    private static final String BY_THE_ROWS_PLACE = "the row gets the number of its place in the list where the author gave it "
            + "none";
    private static final String GROUND_WITHOUT_ITS_ICON = "the disc is drawn without the icon it is the ground of";

    /** What comes when a field is empty. */
    static final List<InPlace> IN_PLACE_OF_A_VALUE = List.of(
            in("identity.jobTitle", "YOUR PROFESSIONAL TITLE", ASKS, "MonogramSidebar"),
            in("identity.jobTitle", "YOUR PROFESSIONAL TITLE GOES HERE", ASKS, "SidebarPortrait"),
            in("identity.jobTitle", "SECURE BACKEND SYSTEMS / DELIVERY LEADERSHIP", "it reads as the author's own claim "
                    + "of what they do and lead, and the author did not make it", "EngineeringResume"),
            in("placements[].section.entries[].icon", "achievement.svg", "an achievement gets a trophy where the author named "
                    + "no icon", "SlateOrange"),
            in("identity.portrait", "empty disc", "the disc is drawn without the photograph it is the ground of", "NavySidebar"),

            in("title", "Invoice", NAMED_BY_THE_PRESET, "ModernInvoice"),
            in("title", "Proposal", NAMED_BY_THE_PRESET, "ModernProposal"),
            in("status", "—", DASH, "ClassicInvoice", "ModernInvoice"),
            in("brand.logo", "— —", "dashes on both sides of the lettering that stands in for the logo", "ConsultingInvoice"),
            in("billTo.name", "empty disc", "the disc is drawn without the initials it is the ground of", "ObsidianInvoice"),
            in("serviceLines.lines[].quantity", "—", DASH, "MerchantInvoice"),
            in("serviceLines.lines[].quantity", "0", ZERO, "LumaStudioInvoice", "MeteredInvoice", "ObsidianInvoice",
                    "PaymentsInvoice", "PlatformInvoice", "SubscriptionInvoice", "WorkspaceInvoice"),
            in("serviceLines.lines[].quantity", "0.00", ZERO, "ConsultingInvoice", "PlatformInvoice"),
            in("serviceLines.lines[].unitPrice", "0.00", ZERO, "ConsultingInvoice", "LumaStudioInvoice", "MerchantInvoice",
                    "MeteredInvoice", "ObsidianInvoice", "PaymentsInvoice", "PlatformInvoice", "WorkspaceInvoice"),
            in("serviceLines.lines[].unitPrice", "£0.00", ZERO, "SubscriptionInvoice"),
            in("serviceLines.lines[].amount", "0.00", ZERO, "ConsultingInvoice", "LumaStudioInvoice", "MerchantInvoice",
                    "MeteredInvoice", "ObsidianInvoice", "PaymentsInvoice", "PlatformInvoice", "WorkspaceInvoice"),
            in("serviceLines.lines[].amount", "£0.00", ZERO, "SubscriptionInvoice"),
            in("totals.rows[].amount", "0.00", ZERO, "ConsultingInvoice", "LumaStudioInvoice", "MerchantInvoice",
                    "MeteredInvoice", "ObsidianInvoice", "PaymentsInvoice", "PlatformInvoice", "WorkspaceInvoice"),
            in("totals.rows[].amount", "£0.00", ZERO, "SubscriptionInvoice"),
            in("totals.totalAmount", "0.00", ZERO, "ConsultingInvoice", "LumaStudioInvoice", "MerchantInvoice",
                    "MeteredInvoice", "ObsidianInvoice", "PaymentsInvoice", "PlatformInvoice", "WorkspaceInvoice"),
            in("totals.totalAmount", "£0.00", ZERO, "SubscriptionInvoice"),

            // Numbered by its place such a line belongs to NUMBERS_BY_PLACE.
            in("serviceLines.lines[].lineNumber", "0", ZERO, "ConsultingInvoice"),
            in("serviceLines.lines[].lineNumber", "00", ZERO, "LumaStudioInvoice"),
            in("meta.entries[].icon", "empty disc", GROUND_WITHOUT_ITS_ICON, "IndigoProposal"),
            in("executiveSummary.icon", "empty disc", GROUND_WITHOUT_ITS_ICON, "NorthlineProposal"),
            in("goals.icon", "empty disc", GROUND_WITHOUT_ITS_ICON, "NorthlineProposal"),
            in("scope.icon", "empty disc", GROUND_WITHOUT_ITS_ICON, "NorthlineProposal"),
            in("deliverables.icon", "empty disc", GROUND_WITHOUT_ITS_ICON, "NorthlineProposal"),
            in("timeline.icon", "empty disc", GROUND_WITHOUT_ITS_ICON, "NorthlineProposal"),
            in("investment.icon", "empty disc", GROUND_WITHOUT_ITS_ICON, "NorthlineProposal"),
            in("terms.icon", "empty disc", GROUND_WITHOUT_ITS_ICON, "NorthlineProposal"),
            in("acceptance.icon", "empty disc", GROUND_WITHOUT_ITS_ICON, "NorthlineProposal"));

    /**
     * The numbers of rows without one, by their place, not decided. SubscriptionInvoice announces it in its Javadoc. In
     * each sample these are the first row and the last of five.
     */
    static final List<InPlace> NUMBERS_BY_PLACE = List.of(
            in("serviceLines.lines[].lineNumber", "1", BY_THE_ROWS_PLACE, "ObsidianInvoice", "SubscriptionInvoice"),
            in("serviceLines.lines[].lineNumber", "5", BY_THE_ROWS_PLACE, "ObsidianInvoice", "SubscriptionInvoice"),
            in("scope.items[].number", "01", BY_THE_ROWS_PLACE, "IndigoProposal"),
            in("scope.items[].number", "05", BY_THE_ROWS_PLACE, "IndigoProposal"));

    /** The author's captions printed over an empty value, not decided. */
    static final List<Caption> CAPTIONS_OVER_NOTHING = List.of(
            new Caption("placements[].section.rows[].label", "placements[].section.rows[].body", List.of("BlueBanner",
                    "BoxedSections", "CenteredHeadline", "CharcoalGold", "ClassicSerif", "CompactMono", "EditorialBlue",
                    "EngineeringResume", "Executive", "MinimalUnderlined", "ModernProfessional", "MonogramSidebar",
                    "NavySidebar", "NordicClean", "Panel", "SerifHeadline", "SidebarPortrait", "TimelineMinimal")),
            new Caption("masthead.entries[].label", "masthead.entries[].value", structuredInvoices()),
            new Caption("payment.fields[].label", "payment.fields[].value", structuredInvoices()),
            new Caption("supplier.registrationLabel", "supplier.registrationNumber", List.of("ConsultingInvoice",
                    "LumaStudioInvoice")),
            new Caption("supplier.taxRegistrationLabel", "supplier.taxRegistrationNumber", List.of("LumaStudioInvoice")),
            new Caption("totals.totalLabel", "totals.totalAmount", structuredInvoices()),
            new Caption("totals.rows[].label", "totals.rows[].amount", structuredInvoices()),
            new Caption("summaryRows[].label", "summaryRows[].value", List.of("ClassicInvoice", "ModernInvoice")),
            new Caption("glance.facts[].label", "glance.facts[].value", List.of("EditorialProposal", "IndigoProposal",
                    "NorthlineProposal")),
            new Caption("investment.rows[].label", "investment.rows[].amount", List.of("EditorialProposal", "IndigoProposal",
                    "NorthlineProposal")),
            new Caption("investment.totalLabel", "investment.totalAmount", List.of("EditorialProposal", "IndigoProposal",
                    "NorthlineProposal")),
            new Caption("recipient.label", "recipient.name", List.of("IndigoProposal")),
            new Caption("attention.label", "attention.name", List.of("IndigoProposal")),
            new Caption("meta.entries[].label", "meta.entries[].value", List.of("IndigoProposal")),
            new Caption("pricingRows[].label", "pricingRows[].amount", List.of("ModernProposal")),
            new Caption("amountLabel", "amount", List.of("ModernReceipt")),
            new Caption("payer.fields[].label", "payer.fields[].value", List.of("ModernReceipt")),
            new Caption("beneficiary.fields[].label", "beneficiary.fields[].value", List.of("ModernReceipt")),
            new Caption("detailGroups[].fields[].label", "detailGroups[].fields[].value", List.of("ModernReceipt")),
            new Caption("summaryFields[].label", "summaryFields[].value", List.of("ModernReceipt")));

    private static final String SECTION = "placements[].section.";

    /**
     * The fields and lists that may not be empty: there is no document then, and this is what the author is told. The
     * CV's and the letter's data says it, but for the last two, which the preset says.
     */
    static final List<Refusal> REFUSALS = List.of(
            refusal("identity.name.first", "first must not be blank", and(CVS, LETTERS)),
            refusal("identity.name.last", "last must not be blank", and(CVS, LETTERS)),
            refusal(PHONE, "phone must not be blank", and(CVS, LETTERS)),
            refusal(EMAIL, "email must not be blank", and(CVS, LETTERS)),
            refusal(ADDRESS, "address must not be blank", and(CVS, LETTERS)),
            refusal("identity.links[].label", "label must not be blank", and(CVS, LETTERS)),
            refusal("identity.links[].url", "url must not be blank", and(CVS, LETTERS)),
            refusal(SECTION + "title", "title must not be blank", CVS),
            refusal(SECTION + "entries[].title", "title must not be blank", CVS),
            refusal(SECTION + "groups[].category", "category must not be blank", CVS),
            refusal(SECTION + "groups[].entries[].name", "name must not be blank", CVS),
            refusal(SECTION + "rows[].label", "label must not be blank", List.of("BlueBanner", "BoxedSections",
                    "CenteredHeadline", "CharcoalGold", "ClassicSerif", "CompactMono", "EditorialBlue", "EngineeringResume",
                    "Executive", "MinimalUnderlined", "MintEditorial", "ModernProfessional", "MonogramSidebar", "NavySidebar",
                    "NordicClean", "Panel", "SerifHeadline", "SidebarPortrait", "TimelineMinimal")),
            refusal(SECTION + "entries[].icon", "Unknown midnight navy CV icon token ''", List.of("MidnightNavy")),
            refusal("timeline.columnHeaders[]", "needs exactly one header per column", List.of("EditorialProposal",
                    "NorthlineProposal")));

    /**
     * The fields that stand among the marks as the sample has them, for the preset refuses a mark there: it has to know
     * the currency. Words of the preset's own that are equal to such a value are not told.
     */
    static final Map<String, Set<String>> WITHOUT_A_MARK = Map.of("SubscriptionInvoice", Set.of("currencyCode"));

    private OwnContentDecisions() {
    }

    private static Own own(String what, String standsFor, String... presets) {
        return new Own(what, standsFor, List.of(presets));
    }

    private static Defect defect(String what, String standsFor, String cause, String... presets) {
        return new Defect(own(what, standsFor, presets), false, cause);
    }

    private static Defect stays(String what, String standsFor, String cause, String... presets) {
        return new Defect(own(what, standsFor, presets), true, cause);
    }

    private static InPlace in(String field, String shows, String cause, String... presets) {
        return new InPlace(field, shows, cause, List.of(presets));
    }
}
