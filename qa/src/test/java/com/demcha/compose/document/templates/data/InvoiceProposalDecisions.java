package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.data.invoice.InvoiceData;
import com.demcha.compose.document.templates.data.invoice.InvoiceServiceLines;
import com.demcha.compose.document.templates.data.invoice.StructuredInvoiceData;
import com.demcha.compose.document.templates.data.proposal.ProposalData;
import com.demcha.compose.document.templates.data.proposal.ProposalTitleLines;
import com.demcha.compose.document.templates.data.proposal.StructuredProposalData;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static com.demcha.compose.document.templates.data.InvoiceProposalReading.ANY_MARK;
import static com.demcha.compose.document.templates.data.InvoiceProposalReading.NOT_IN_THE_NOTES;
import static com.demcha.compose.document.templates.data.InvoiceProposalReading.NOT_IN_THE_NOTICE;
import static com.demcha.compose.document.templates.data.InvoiceProposalReading.WIDE_MARK;

/**
 * What is decided about the fields an invoice or a proposal preset does not print.
 *
 * <p>The rule is that every field the author fills is printed. A field that is not is on one of these
 * lists, or on both where its exemption holds for one document and not for another:</p>
 * <ul>
 *   <li>{@link #EXEMPT}: the design may leave it out. Only the maintainer of the templates approves an
 *       exemption, and each holds only while its condition does.</li>
 *   <li>{@link #LOSSES}: a defect, with its cause. The list may only get shorter: a field added to it
 *       would be a loss accepted without a decision.</li>
 * </ul>
 * <p>{@link #REFUSALS} are the values and the numbers of rows a preset does not take, and says so by
 * not drawing the document; {@link #NOT_NAMED_IN_JAVADOC} the exemptions a preset's Javadoc does not
 * tell its reader about. Neither approves anything.</p>
 *
 * <p>A field is written by its path, a list's elements folded into {@code []}. What stands in square
 * brackets after a space is the case the entry is about, where it is not every case.</p>
 */
final class InvoiceProposalDecisions {

    /** Where each preset's sample document comes from. */
    static final Map<String, String> SAMPLES = new TreeMap<>(Map.ofEntries(
            Map.entry("invoice/ClassicInvoice", "InvoicePresetFixtures.canonicalInvoice"),
            Map.entry("invoice/ConsultingInvoice", "ConsultingInvoiceFixtures.canonicalInvoice"),
            Map.entry("invoice/LumaStudioInvoice", "LumaStudioInvoiceFixtures.canonicalInvoice"),
            Map.entry("invoice/MerchantInvoice", "MerchantInvoiceFixtures.invoice"),
            Map.entry("invoice/MeteredInvoice", "MeteredInvoiceFixtures.invoice"),
            Map.entry("invoice/ModernInvoice", "InvoicePresetFixtures.canonicalInvoice"),
            Map.entry("invoice/ObsidianInvoice", "ObsidianInvoiceFixtures.invoice"),
            Map.entry("invoice/PaymentsInvoice", "PaymentsInvoiceFixtures.canonicalInvoice"),
            Map.entry("invoice/PlatformInvoice", "PlatformInvoiceFixtures.invoice"),
            Map.entry("invoice/SubscriptionInvoice", "SubscriptionInvoiceFixtures.invoice"),
            Map.entry("invoice/WorkspaceInvoice", "WorkspaceInvoiceFixtures.canonicalInvoice"),
            Map.entry("proposal/EditorialProposal", "EditorialProposalFixtures.canonicalProposal"),
            Map.entry("proposal/IndigoProposal", "IndigoProposalFixtures.canonicalProposal"),
            Map.entry("proposal/ModernProposal", "ProposalDocxCorpus.modern"),
            Map.entry("proposal/NorthlineProposal", "NorthlineProposalFixtures.canonicalProposal")));

    /** The data the lists below are about. A preset that takes other data has no decisions here yet. */
    static final Set<Class<?>> DATA = Set.of(InvoiceData.class, StructuredInvoiceData.class,
            ProposalData.class, StructuredProposalData.class);

    /** The counts, flags and choices, which no mark can stand in, and what is done about each. */
    static final Map<String, String> WITHOUT_TEXT = Map.of(
            "serviceLines.lines[].lineNumber", "checked with four numberings, by the numbers on the page",
            "masthead.entries[].emphasized", "a style of the entry, whose own texts are checked",
            "summaryRows[].emphasized", "a style of the row, whose own texts are checked",
            "pricingRows[].emphasized", "a style of the row, whose own texts are checked",
            "investment.rows[].role", "a style of the row, whose own texts are checked");

    // ---------------------------------------------------------------- exemptions

    /** Why a design may leave a field out, of which presets and fields that is approved, and under what condition. */
    enum Exemption {
        /** An icon's name picks a mark that repeats what the text beside it says. */
        DECORATIVE_ICON("\\w+ (.+\\.)?icon", (field, data, printed) -> true),

        /** The initials stand for the brand's name, which has its own field. */
        BRAND_INITIALS("\\w+ brand\\.monogram(Top|Bottom)?", (field, data, printed) -> true),

        /** The brand's name, where both its logo and the supplier's legal name are there. */
        NAME_BESIDE_LOGO("ConsultingInvoice brand\\.name", (field, data, printed) -> {
            StructuredInvoiceData invoice = (StructuredInvoiceData) data;
            return invoice.brand().hasLogo() && !invoice.supplier().legalName().isBlank();
        }),

        /** A caption that is plain from the value it stands over, where that value is printed. */
        EVIDENT_CAPTION("\\w+ (billTo|shipTo)\\.emailLabel|LumaStudioInvoice serviceLines\\.columns\\.index"
                        + "|IndigoProposal investment\\.(itemHeader|amountHeader)|EditorialProposal glance\\.heading",
                (field, data, printed) -> printed.test(captioned(field))),

        /**
         * The part of the due notice a design sets apart, where the notice says the same words. The notice
         * has to be printed in full; that is not asked here, because a notice that is not printed is a loss
         * of its own.
         */
        EMPHASIS_INSIDE_NOTICE("\\w+ payment\\.dueNoticeEmphasis", (field, data, printed) -> {
            StructuredInvoiceData invoice = (StructuredInvoiceData) data;
            return invoice.payment().dueNotice().contains(invoice.payment().dueNoticeEmphasis());
        }),

        /**
         * The title's first three lines under names of their own, where the lines are printed. The record
         * takes the three from the lines whatever it is given, so they never hold a text of their own and
         * no mark can stand in them.
         */
        LINE_OF_THE_TITLE("\\w+ title\\.(lead|second|third)", (field, data, printed) -> {
            ProposalTitleLines title = ((StructuredProposalData) data).title();
            List<String> named = Stream.of(title.lead(), title.second(), title.third())
                    .filter(line -> !line.isEmpty()).toList();
            return printed.test("title.lines[]")
                    && named.equals(title.lines().subList(0, Math.min(3, title.lines().size())));
        }),

        /** A line's number, where it says no more than the line's place does: every number its place, or unset. */
        NUMBER_BY_PLACE("(Merchant|Metered|Payments|Platform|Workspace)Invoice serviceLines\\.lines\\[]\\.lineNumber",
                (field, data, printed) -> {
                    List<InvoiceServiceLines.Line> lines = ((StructuredInvoiceData) data).serviceLines().lines();
                    for (int i = 0; i < lines.size(); i++) {
                        if (lines.get(i).lineNumber() != 0 && lines.get(i).lineNumber() != i + 1) {
                            return false;
                        }
                    }
                    return true;
                });

        private final String approved;
        private final Condition condition;

        /**
         * @param approved  a pattern of what it is approved for: the preset's name, a space and the field
         * @param condition when the design may leave the field out
         */
        Exemption(String approved, Condition condition) {
            this.approved = approved;
            this.condition = condition;
        }

        /** Whether the exemption was approved for this field of this preset. */
        boolean covers(String preset, String field) {
            return (preset + " " + field).matches(approved);
        }

        /** Whether the field may be left out of a document of this data, of which these fields are printed. */
        boolean holds(String field, Object data, Predicate<String> printed) {
            return condition.holds(field, data, printed);
        }
    }

    private interface Condition {
        boolean holds(String field, Object data, Predicate<String> printed);
    }

    /** The value a caption stands over. */
    private static String captioned(String caption) {
        return switch (caption) {
            case "billTo.emailLabel" -> "billTo.email";
            case "shipTo.emailLabel" -> "shipTo.email";
            case "serviceLines.columns.index" -> "serviceLines.lines[].lineNumber";
            case "investment.itemHeader" -> "investment.rows[].label";
            case "investment.amountHeader" -> "investment.rows[].amount";
            case "glance.heading" -> "glance.facts[].value";
            default -> throw new IllegalArgumentException("no value is known that " + caption
                    + " captions: name it in InvoiceProposalDecisions.captioned");
        };
    }

    /** A field whose own value these presets need not print, by an exemption. */
    record Exempt(Exemption why, String field, List<String> presets) {
    }

    static final List<Exempt> EXEMPT = List.of(
            exempt(Exemption.DECORATIVE_ICON, "serviceLines.lines[].icon",
                    invoices("Consulting", "LumaStudio", "Obsidian", "Subscription")),
            exempt(Exemption.DECORATIVE_ICON, "meta.entries[].icon", proposals("Editorial", "Northline")),
            exempt(Exemption.DECORATIVE_ICON, "executiveSummary.icon", proposals("Editorial", "Indigo")),
            exempt(Exemption.DECORATIVE_ICON, "goals.icon", proposals("Indigo")),
            exempt(Exemption.DECORATIVE_ICON, "goals.items[].icon", proposals("Indigo")),
            exempt(Exemption.DECORATIVE_ICON, "scope.icon", proposals("Editorial", "Indigo")),
            exempt(Exemption.DECORATIVE_ICON, "deliverables.icon", proposals("Editorial", "Indigo")),
            exempt(Exemption.DECORATIVE_ICON, "timeline.icon", proposals("Editorial", "Indigo")),
            exempt(Exemption.DECORATIVE_ICON, "investment.icon", proposals("Editorial", "Indigo")),
            exempt(Exemption.DECORATIVE_ICON, "terms.icon", proposals("Editorial", "Indigo")),
            exempt(Exemption.DECORATIVE_ICON, "acceptance.icon", proposals("Editorial", "Indigo")),
            exempt(Exemption.BRAND_INITIALS, "brand.monogram", proposals("Editorial")),
            exempt(Exemption.BRAND_INITIALS, "brand.monogramTop",
                    invoices("Consulting", "Metered", "Payments", "Platform", "Subscription", "Workspace")),
            exempt(Exemption.BRAND_INITIALS, "brand.monogramBottom",
                    invoices("Consulting", "Metered", "Payments", "Platform", "Subscription", "Workspace")),
            exempt(Exemption.NAME_BESIDE_LOGO, "brand.name", invoices("Consulting")),
            exempt(Exemption.EVIDENT_CAPTION, "billTo.emailLabel", invoices("Obsidian")),
            exempt(Exemption.EVIDENT_CAPTION, "serviceLines.columns.index", invoices("LumaStudio")),
            exempt(Exemption.EVIDENT_CAPTION, "investment.itemHeader", proposals("Indigo")),
            exempt(Exemption.EVIDENT_CAPTION, "investment.amountHeader", proposals("Indigo")),
            exempt(Exemption.EVIDENT_CAPTION, "glance.heading", proposals("Editorial")),
            exempt(Exemption.EMPHASIS_INSIDE_NOTICE, "payment.dueNoticeEmphasis",
                    invoices("Consulting", "LumaStudio", "Obsidian", "Subscription")),
            exempt(Exemption.LINE_OF_THE_TITLE, "title.lead", proposals("Editorial", "Indigo", "Northline")),
            exempt(Exemption.LINE_OF_THE_TITLE, "title.second", proposals("Editorial", "Indigo", "Northline")),
            exempt(Exemption.LINE_OF_THE_TITLE, "title.third", proposals("Editorial", "Indigo", "Northline")),
            exempt(Exemption.NUMBER_BY_PLACE, "serviceLines.lines[].lineNumber",
                    invoices("Merchant", "Metered", "Payments", "Platform", "Workspace")));

    // ---------------------------------------------------------------- losses

    /** A field these presets lose, and why. */
    record Loss(String field, String cause, List<String> presets) {
    }

    private static final String NEVER_READ = "the preset never reads the field";
    private static final String WITHOUT_LOGO_ONLY = "read only for the lettering that stands in for a logo, "
            + "and the document has a logo";
    private static final String LINKED_ONLY = "looked for in the words of the notes, to make a link of it there; "
            + "where they do not say it, it is dropped";
    private static final String CAPTION_OF_A_LOSS = "the address it captions is not printed either, "
            + "so leaving out the caption is not covered by its exemption";
    private static final String NO_NUMBER_COLUMN = "the design has no column for the number, "
            + "and here the number is not the line's place";

    static final List<Loss> LOSSES = List.of(
            // brand
            loss("brand.qualifier [with a logo]", WITHOUT_LOGO_ONLY, invoices("Consulting")),
            loss("brand.qualifier", NEVER_READ, invoices("LumaStudio", "Merchant", "Metered", "Obsidian", "Payments",
                    "Platform", "Subscription", "Workspace")),
            loss("brand.tagline [with a logo]", WITHOUT_LOGO_ONLY, invoices("Consulting")),
            loss("brand.tagline", NEVER_READ, invoices("Merchant", "Metered", "Obsidian", "Payments", "Platform",
                    "Subscription", "Workspace")),
            loss("brand.logo", "the sidebar sets the brand's monogram, name and tagline and never reads the logo",
                    invoices("LumaStudio")),
            loss("brand.name [with a logo]", "a logo takes the name's place wherever the name is printed",
                    invoices("Merchant", "Metered", "Payments", "Platform")),
            loss("brand.name [with a logo and no legal name]",
                    "the logo hides the brand's name whether or not the supplier's legal name is there to say who bills",
                    invoices("Consulting")),

            // supplier
            loss("supplier.addressLines[] [after row 3]", "the card has places for three address lines and drops the rest",
                    invoices("Obsidian")),
            loss("supplier.phone", NEVER_READ, invoices("Obsidian", "Payments", "Workspace")),
            loss("supplier.phone" + NOT_IN_THE_NOTICE, "looked for in the words of the due notice, to make a link "
                    + "of it there; where the notice does not say it, it is dropped", invoices("Subscription")),
            loss("supplier.email", NEVER_READ, invoices("Payments", "Workspace")),
            loss("supplier.website", NEVER_READ, invoices("Obsidian", "Payments")),
            loss("supplier.registrationLabel", NEVER_READ,
                    invoices("Merchant", "Metered", "Obsidian", "Platform", "Subscription", "Workspace")),
            loss("supplier.registrationNumber", NEVER_READ,
                    invoices("Merchant", "Metered", "Obsidian", "Platform", "Subscription", "Workspace")),
            loss("supplier.taxRegistrationLabel", NEVER_READ, invoices("Consulting", "Obsidian")),
            loss("supplier.taxRegistrationNumber", NEVER_READ, invoices("Consulting", "Obsidian")),
            loss("supplier.legalFootnote", NEVER_READ, invoices("Consulting", "LumaStudio", "Merchant", "Obsidian",
                    "Payments", "Platform", "Subscription", "Workspace")),

            // masthead
            loss("masthead.entries[] [after row 5]", "the stack has places for five entries and drops the rest",
                    invoices("Obsidian")),

            // billed-to and shipped-to parties
            loss("billTo.subline", NEVER_READ, invoices("Merchant", "Metered", "Obsidian", "Platform")),
            loss("billTo.addressLines[] [after row 3]", "the card has places for three address lines and drops the rest",
                    invoices("Obsidian")),
            loss("billTo.email", NEVER_READ, invoices("LumaStudio", "Merchant", "Metered", "Payments", "Platform",
                    "Subscription", "Workspace")),
            loss("billTo.emailLabel", CAPTION_OF_A_LOSS, invoices("LumaStudio", "Merchant", "Metered", "Payments",
                    "Platform", "Subscription", "Workspace")),
            loss("billTo.registrationLabel", NEVER_READ, invoices("Consulting", "LumaStudio", "Obsidian", "Payments")),
            loss("billTo.registrationNumber", NEVER_READ, invoices("Consulting", "LumaStudio", "Obsidian", "Payments")),
            loss("shipTo.heading", NEVER_READ, invoices("Consulting", "Obsidian")),
            loss("shipTo.name", NEVER_READ, invoices("Consulting", "Obsidian")),
            loss("shipTo.subline", NEVER_READ, invoices("Consulting", "Merchant", "Metered", "Obsidian", "Platform")),
            loss("shipTo.addressLines[]", NEVER_READ, invoices("Consulting", "Obsidian")),
            loss("shipTo.email", NEVER_READ, structuredInvoices()),
            loss("shipTo.emailLabel", CAPTION_OF_A_LOSS, structuredInvoices()),
            loss("shipTo.registrationLabel", NEVER_READ, invoices("Consulting", "LumaStudio", "Obsidian", "Payments")),
            loss("shipTo.registrationNumber", NEVER_READ, invoices("Consulting", "LumaStudio", "Obsidian", "Payments")),

            // summary
            loss("summary.heading", NEVER_READ, structuredInvoicesBut("Consulting")),
            loss("summary.intro", NEVER_READ, structuredInvoicesBut("Consulting")),
            loss("summary.servicePeriod", NEVER_READ, structuredInvoicesBut("Consulting")),

            // service lines
            loss("serviceLines.columns.index", NEVER_READ,
                    invoices("Merchant", "Metered", "Payments", "Platform", "Workspace")),
            loss("serviceLines.columns.servicePeriod", NEVER_READ,
                    invoices("LumaStudio", "Obsidian", "Payments", "Subscription")),
            loss("serviceLines.columns.vat", NEVER_READ,
                    invoices("Consulting", "Merchant", "Metered", "Platform", "Workspace")),
            loss("serviceLines.columns.region", NEVER_READ, structuredInvoicesBut("Platform")),
            loss("serviceLines.lines[].lineNumber [numbered 10, 20, 30]", NO_NUMBER_COLUMN,
                    invoices("Merchant", "Metered", "Payments", "Platform", "Workspace")),
            loss("serviceLines.lines[].lineNumber [numbered 1, 2, 7]", NO_NUMBER_COLUMN,
                    invoices("Merchant", "Metered", "Payments", "Platform", "Workspace")),
            loss("serviceLines.lines[].lineNumber [no number set]",
                    "every line is numbered 0 or 00 on the page, where a line without a number takes its place's",
                    invoices("Consulting", "LumaStudio")),
            loss("serviceLines.lines[].description", NEVER_READ, invoices("Subscription")),
            loss("serviceLines.lines[].servicePeriod", NEVER_READ,
                    invoices("LumaStudio", "Obsidian", "Payments", "Subscription")),
            loss("serviceLines.lines[].unit", NEVER_READ,
                    invoices("LumaStudio", "Merchant", "Obsidian", "Payments", "Subscription")),
            loss("serviceLines.lines[].vatRate", NEVER_READ,
                    invoices("Consulting", "Merchant", "Metered", "Obsidian", "Platform", "Workspace")),
            loss("serviceLines.lines[].region", NEVER_READ, structuredInvoicesBut("Platform")),

            // payment and notes
            loss("payment.instruction", NEVER_READ, invoices("Metered")),
            loss("payment.dueNoticeEmphasis" + NOT_IN_THE_NOTICE, "looked for in the due notice, to set it apart "
                    + "there; where the notice does not say it, it is dropped", invoices("Consulting", "Obsidian")),
            loss("payment.dueNoticeEmphasis" + NOT_IN_THE_NOTICE, NEVER_READ, invoices("LumaStudio", "Subscription")),
            loss("payment.accountHolder", NEVER_READ, structuredInvoicesBut("LumaStudio")),
            loss("payment.signOff", NEVER_READ, invoices("Consulting", "Merchant", "Metered", "Platform", "Workspace")),
            loss("notes.paragraphs[] [after row 1]", "the closing words are the first paragraph only",
                    invoices("Workspace")),
            loss("notes.contactEmail" + NOT_IN_THE_NOTES, LINKED_ONLY,
                    invoices("Consulting", "Merchant", "Metered", "Platform", "Workspace")),
            loss("notes.contactEmail", NEVER_READ, invoices("LumaStudio", "Obsidian", "Subscription")),
            loss("notes.contactPhone" + NOT_IN_THE_NOTES, LINKED_ONLY, invoices("Consulting", "Metered", "Platform")),
            loss("notes.contactPhone", NEVER_READ,
                    invoices("LumaStudio", "Merchant", "Obsidian", "Subscription", "Workspace")),

            // the invoice of ready-made texts
            loss("title", "the header always says INVOICE, and the preset's Javadoc says so", invoices("Classic")),
            loss("reference", NEVER_READ, invoices("Classic", "Modern")),
            loss("fromParty.taxId", NEVER_READ + ", and its Javadoc says so", invoices("Classic")),
            loss("billToParty.taxId", NEVER_READ + ", and its Javadoc says so", invoices("Classic")),
            loss("lineItems[].details", "left out on purpose: a long text in the description's column, which takes "
                    + "the width of its text, would make the table wider than the page", invoices("Classic", "Modern")),

            // proposals: brand, title and addressees
            loss("brand.nameLine2", NEVER_READ, proposals("Indigo")),
            loss("brand.website", NEVER_READ, proposals("Indigo")),
            loss("brand.footerName", NEVER_READ, proposals("Indigo")),
            loss("title.eyebrow", NEVER_READ, proposals("Editorial", "Indigo", "Northline")),
            loss("title.lines[] [after row 3]", "the preset reads the title's three named lines, never the list",
                    proposals("Editorial", "Northline")),
            loss("title.standfirst[]", NEVER_READ, proposals("Editorial", "Northline")),
            loss("meta.preparedFor", NEVER_READ, proposals("Indigo")),
            loss("meta.preparedBy", NEVER_READ, proposals("Indigo")),
            loss("meta.date", NEVER_READ, proposals("Indigo")),
            loss("meta.entries[].label", NEVER_READ, proposals("Editorial", "Northline")),
            loss("meta.entries[].value", NEVER_READ, proposals("Editorial", "Northline")),
            loss("recipient.label", NEVER_READ, proposals("Editorial", "Northline")),
            loss("recipient.name", NEVER_READ, proposals("Editorial", "Northline")),
            loss("recipient.addressLines[]", NEVER_READ, proposals("Editorial", "Northline")),
            loss("attention.label", NEVER_READ, proposals("Editorial", "Northline")),
            loss("attention.name", NEVER_READ, proposals("Editorial", "Northline")),
            loss("attention.role", NEVER_READ, proposals("Editorial", "Northline")),
            loss("attention.email", NEVER_READ, proposals("Editorial", "Northline")),
            loss("attention.phone", NEVER_READ, proposals("Editorial", "Northline")),
            loss("footer.name", NEVER_READ, proposals("Editorial", "Northline")),
            loss("footer.addressLines[]", NEVER_READ, proposals("Editorial", "Northline")),
            loss("footer.contacts[]", NEVER_READ, proposals("Editorial", "Northline")),
            loss("footer.confidentiality", NEVER_READ, proposals("Editorial", "Northline")),

            // proposals: sections
            loss("executiveSummary.heading", NEVER_READ, proposals("Indigo")),
            loss("executiveSummary.paragraphs[]", NEVER_READ, proposals("Indigo")),
            loss("glance.facts[].note", NEVER_READ, proposals("Indigo")),
            loss("glance.intro", NEVER_READ, proposals("Editorial", "Northline")),
            loss("goals.heading", NEVER_READ, proposals("Indigo")),
            loss("goals.items[].text", NEVER_READ, proposals("Indigo")),
            loss("goals.intro", NEVER_READ, proposals("Editorial", "Indigo", "Northline")),
            loss("scope.intro", NEVER_READ, proposals("Editorial", "Northline")),
            loss("deliverables.heading", NEVER_READ, proposals("Indigo")),
            loss("deliverables.leftColumn[]", NEVER_READ, proposals("Indigo")),
            loss("deliverables.rightColumn[]", NEVER_READ, proposals("Indigo")),
            loss("timeline.heading", NEVER_READ, proposals("Indigo")),
            loss("timeline.columnHeaders[]", NEVER_READ, proposals("Indigo")),
            loss("timeline.phases[].number", NEVER_READ, proposals("Indigo")),
            loss("timeline.phases[].name", NEVER_READ, proposals("Indigo")),
            loss("timeline.phases[].focus", NEVER_READ, proposals("Indigo")),
            loss("timeline.phases[].duration", NEVER_READ, proposals("Indigo")),
            loss("timeline.phases[].output", NEVER_READ, proposals("Indigo")),
            loss("acceptance.heading", NEVER_READ, proposals("Indigo")),
            loss("acceptance.statement", NEVER_READ, proposals("Indigo")),
            loss("acceptance.fields[]", NEVER_READ, proposals("Indigo")));

    // ---------------------------------------------------------------- refusals

    /**
     * A field these presets would not draw a value of, or a list they would not draw this many rows of,
     * and what their message says about it.
     */
    record Refusal(String field, String message, List<String> presets) {
    }

    private static final String UNKNOWN_ICON = "icon token 'QZVKX'";
    private static final String COLUMN_TOO_NARROW = "is smaller than required natural width";
    private static final String BLOCK_TOO_HIGH = "requires outer height";
    private static final String ROW_TOO_WIDE = "fixed and auto columns need";
    private static final String ONE_FOR_EACH_COLUMN = "needs exactly one header per column";

    static final List<Refusal> REFUSALS = List.of(
            // An icon is one of the preset's own names, and any other is an error that says so. No mark is
            // drawn, so whether a name the preset knows is drawn is not read here.
            refusal("serviceLines.lines[].icon" + ANY_MARK, UNKNOWN_ICON,
                    invoices("Merchant", "Metered", "Payments", "Platform", "Workspace")),
            refusal("meta.entries[].icon" + ANY_MARK, UNKNOWN_ICON, proposals("Indigo")),
            refusal("glance.facts[].icon" + ANY_MARK, UNKNOWN_ICON, proposals("Editorial", "Indigo", "Northline")),
            refusal("goals.icon" + ANY_MARK, UNKNOWN_ICON, proposals("Editorial", "Northline")),
            refusal("goals.items[].icon" + ANY_MARK, UNKNOWN_ICON, proposals("Editorial", "Northline")),
            refusal("executiveSummary.icon" + ANY_MARK, UNKNOWN_ICON, proposals("Northline")),
            refusal("scope.icon" + ANY_MARK, UNKNOWN_ICON, proposals("Northline")),
            refusal("deliverables.icon" + ANY_MARK, UNKNOWN_ICON, proposals("Northline")),
            refusal("timeline.icon" + ANY_MARK, UNKNOWN_ICON, proposals("Northline")),
            refusal("investment.icon" + ANY_MARK, UNKNOWN_ICON, proposals("Northline")),
            refusal("terms.icon" + ANY_MARK, UNKNOWN_ICON, proposals("Northline")),
            refusal("acceptance.icon" + ANY_MARK, UNKNOWN_ICON, proposals("Northline")),

            // Five capitals are wider than the column, which does not grow and does not wrap. Fewer are drawn.
            refusal("lineItems[].quantity" + WIDE_MARK, COLUMN_TOO_NARROW, invoices("Classic", "Modern")),
            refusal("serviceLines.columns.index" + WIDE_MARK, COLUMN_TOO_NARROW, invoices("Consulting")),
            refusal("currencyCode" + WIDE_MARK, COLUMN_TOO_NARROW, invoices("Platform", "Subscription")),
            refusal("timeline.phases[].number" + WIDE_MARK, COLUMN_TOO_NARROW, proposals("Editorial")),

            // The rows are in a block that may not break, and are higher than the page.
            refusal("masthead.entries[] [40 rows]", BLOCK_TOO_HIGH,
                    invoices("Consulting", "LumaStudio", "Merchant", "Metered", "Subscription", "Workspace")),
            refusal("totals.rows[] [40 rows]", BLOCK_TOO_HIGH,
                    invoices("Merchant", "Metered", "Obsidian", "Payments", "Subscription", "Workspace")),
            refusal("notes.paragraphs[] [40 rows]", BLOCK_TOO_HIGH, invoices("Obsidian", "Subscription")),
            refusal("title.lines[] [40 rows]", BLOCK_TOO_HIGH, proposals("Indigo")),
            refusal("executiveSummary.paragraphs[] [40 rows]", BLOCK_TOO_HIGH, proposals("Editorial", "Northline")),
            refusal("glance.facts[] [40 rows]", BLOCK_TOO_HIGH, proposals("Editorial", "Northline")),
            refusal("scope.items[] [40 rows]", BLOCK_TOO_HIGH, proposals("Indigo")),
            refusal("deliverables.leftColumn[] [40 rows]", BLOCK_TOO_HIGH, proposals("Editorial")),
            refusal("deliverables.rightColumn[] [40 rows]", BLOCK_TOO_HIGH, proposals("Editorial")),
            refusal("investment.rows[] [40 rows]", BLOCK_TOO_HIGH, proposals("Editorial", "Indigo", "Northline")),
            refusal("terms.items[] [40 rows]", BLOCK_TOO_HIGH, proposals("Editorial")),

            // The list's elements stand side by side, and are wider than the page.
            refusal("goals.items[] [40 rows]", ROW_TOO_WIDE, proposals("Editorial", "Northline")),
            refusal("acceptance.fields[] [40 rows]", ROW_TOO_WIDE, proposals("Editorial", "Northline")),
            refusal("acceptance.fields[] [12 rows]", ROW_TOO_WIDE, proposals("Editorial", "Northline")),
            refusal("glance.facts[] [40 rows]", ROW_TOO_WIDE, proposals("Indigo")),
            refusal("glance.facts[] [12 rows]", ROW_TOO_WIDE, proposals("Indigo")),
            refusal("glance.facts[] [5 rows]", ROW_TOO_WIDE, proposals("Indigo")),

            // The timeline has four columns and takes a header for each, no more and no fewer.
            refusal("timeline.columnHeaders[] [40 rows]", ONE_FOR_EACH_COLUMN, proposals("Editorial", "Northline")),
            refusal("timeline.columnHeaders[] [12 rows]", ONE_FOR_EACH_COLUMN, proposals("Editorial", "Northline")),
            refusal("timeline.columnHeaders[] [5 rows]", ONE_FOR_EACH_COLUMN, proposals("Editorial", "Northline")));

    // ---------------------------------------------------------------- Javadoc

    /**
     * An exemption a preset's Javadoc states without the field's path: the words that state it.
     */
    record NamedInWords(String words, String preset, List<String> fields) {
    }

    static final List<NamedInWords> NAMED_IN_WORDS = List.of(
            new NamedInWords("so the data's section icon tokens are not drawn", "EditorialProposal",
                    List.of("executiveSummary.icon", "scope.icon", "deliverables.icon", "timeline.icon",
                            "investment.icon", "terms.icon", "acceptance.icon")),
            new NamedInWords("the brand mark is drawn from vector paths rather than set as a monogram letter",
                    "EditorialProposal", List.of("brand.monogram")),
            new NamedInWords("the fact card is untitled, so its heading is not drawn either",
                    "EditorialProposal", List.of("glance.heading")));

    /**
     * The exemptions a preset's Javadoc should state and does not. A gap in the documentation and
     * nothing more: it neither makes nor widens an exemption. The list may only get shorter.
     */
    static final Map<String, List<String>> NOT_NAMED_IN_JAVADOC = Map.ofEntries(
            Map.entry("ConsultingInvoice", List.of("brand.monogramTop", "brand.monogramBottom", "brand.name",
                    "payment.dueNoticeEmphasis", "serviceLines.lines[].icon")),
            Map.entry("LumaStudioInvoice", List.of("payment.dueNoticeEmphasis", "serviceLines.columns.index",
                    "serviceLines.lines[].icon")),
            Map.entry("MerchantInvoice", List.of("serviceLines.lines[].lineNumber")),
            Map.entry("MeteredInvoice", List.of("brand.monogramTop", "brand.monogramBottom",
                    "serviceLines.lines[].lineNumber")),
            Map.entry("ObsidianInvoice", List.of("billTo.emailLabel", "payment.dueNoticeEmphasis",
                    "serviceLines.lines[].icon")),
            Map.entry("PaymentsInvoice", List.of("brand.monogramTop", "brand.monogramBottom",
                    "serviceLines.lines[].lineNumber")),
            Map.entry("PlatformInvoice", List.of("brand.monogramTop", "brand.monogramBottom",
                    "serviceLines.lines[].lineNumber")),
            Map.entry("SubscriptionInvoice", List.of("brand.monogramTop", "brand.monogramBottom",
                    "payment.dueNoticeEmphasis", "serviceLines.lines[].icon")),
            Map.entry("WorkspaceInvoice", List.of("brand.monogramTop", "brand.monogramBottom",
                    "serviceLines.lines[].lineNumber")),
            Map.entry("EditorialProposal", List.of("meta.entries[].icon", "title.lead", "title.second", "title.third")),
            Map.entry("IndigoProposal", List.of("executiveSummary.icon", "goals.icon", "goals.items[].icon",
                    "scope.icon", "deliverables.icon", "timeline.icon", "investment.icon", "terms.icon",
                    "acceptance.icon", "investment.itemHeader", "investment.amountHeader",
                    "title.lead", "title.second", "title.third")),
            Map.entry("NorthlineProposal", List.of("meta.entries[].icon", "title.lead", "title.second", "title.third")));

    private InvoiceProposalDecisions() {
    }

    /** The exemption a preset leaves the field out by, or null where it has none. */
    static Exemption exemptionOf(String preset, String field) {
        return EXEMPT.stream().filter(entry -> entry.field().equals(field) && entry.presets().contains(preset))
                .map(Exempt::why).findFirst().orElse(null);
    }

    /** Whether the field is on the list of exemptions, or on the list of losses without a case of its own. */
    static boolean isNotPrinted(String preset, String field) {
        return exemptionOf(preset, field) != null || LOSSES.stream()
                .anyMatch(loss -> loss.field().equals(field) && loss.presets().contains(preset));
    }

    private static Exempt exempt(Exemption why, String field, List<String> presets) {
        return new Exempt(why, field, presets);
    }

    private static Loss loss(String field, String cause, List<String> presets) {
        return new Loss(field, cause, presets);
    }

    private static Refusal refusal(String field, String message, List<String> presets) {
        return new Refusal(field, message, presets);
    }

    private static List<String> invoices(String... names) {
        return Stream.of(names).map(name -> name + "Invoice").toList();
    }

    private static List<String> proposals(String... names) {
        return Stream.of(names).map(name -> name + "Proposal").toList();
    }

    private static List<String> structuredInvoices() {
        return invoices("Consulting", "LumaStudio", "Merchant", "Metered", "Obsidian", "Payments", "Platform",
                "Subscription", "Workspace");
    }

    private static List<String> structuredInvoicesBut(String name) {
        List<String> others = new ArrayList<>(structuredInvoices());
        others.remove(name + "Invoice");
        return List.copyOf(others);
    }
}
