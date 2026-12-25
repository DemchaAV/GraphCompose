package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.data.FilledDocument.Texts;
import com.demcha.compose.document.templates.data.VisibleText.Fault;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.demcha.compose.document.templates.data.FilledDocument.Texts.LONG;
import static com.demcha.compose.document.templates.data.FilledDocument.Texts.ORDINARY;
import static com.demcha.compose.document.templates.data.VisibleText.Fault.CUT_BY_A_FRAME;
import static com.demcha.compose.document.templates.data.VisibleText.Fault.NOT_SEEN;
import static com.demcha.compose.document.templates.data.VisibleText.Fault.OFF_THE_PAGE;
import static com.demcha.compose.document.templates.data.VisibleText.Fault.OUT_OF_ITS_BLOCK;
import static com.demcha.compose.document.templates.data.VisibleText.Fault.OVER_ANOTHER_TEXT;

/**
 * The texts of the invoices and proposals that a reader does not see right today, and those the presets do not lay out.
 *
 * <p>{@link #NOT_VISIBLE} and {@link #REFUSED} are of defects and may only get shorter: an entry added to them would be a
 * text that is lost on the page, or a document that is not drawn, accepted without a decision. {@link #FILLED_IN_NEITHER}
 * is of the fields the two say little of. What each field is filled with is said by {@link FilledDocument}, and what a
 * fault is by {@link VisibleText}.</p>
 *
 * <p>An entry is a record of what a preset does today, never an approval of it, whatever its cause says of the design.
 * It goes when the preset is mended.</p>
 *
 * <p>A field is named by its path in the preset's data. Words the preset adds itself, and a sample's value that was
 * not filled, stand in quotation marks as the page has them, with # for a number, and it is said where they are the
 * page's header or footer.</p>
 */
final class InvoiceProposalVisibilityDecisions {

    /**
     * Fields a reader does not see right in one of a preset's two documents.
     *
     * @param preset the preset
     * @param texts  what its fields are filled with
     * @param cause  why
     * @param faults everything that is wrong with one of their letters or more
     * @param fields the fields
     */
    record NotVisible(String preset, Texts texts, String cause, Set<Fault> faults, List<String> fields) {
    }

    /**
     * Fields a preset does not lay out one of its two documents with.
     *
     * @param preset  the preset
     * @param texts   what its fields are filled with
     * @param message what is in the message of every one of these refusals, and says why
     * @param fields  the fields, or lists with their number of rows
     */
    record Refused(String preset, Texts texts, String message, List<String> fields) {
    }

    // ---------------------------------------------------------------- not seen right

    private static final String BAND = "the text stands in a band of a fixed height, which is not drawn round it and "
            + "does not grow: from the second line on it goes over what is above and below. Where it begins some way "
            + "into the band it is still broken to the band's whole width, and goes past the right edge by as much";
    private static final String BESIDE_IT = "the text is where it belongs, and one beside it, listed here too, goes over it";
    private static final String CLOSE_LINES = "the lines stand at a fixed distance, smaller than the letters of two "
            + "lines need and too small for a line that is broken: what does not fit goes over the next one";
    private static final String FRAME = "the text is centred in a disc or a tile of a fixed size, which cuts off what "
            + "does not fit";
    private static final String SIDEBAR = "the lines of the sidebar stand at fixed heights and are not broken to its "
            + "width less where they begin: a longer one goes over the next, and the sidebar cuts off the rest";
    private static final String PAGE_FOOTER = "the page's footer is one line that is never broken. Its parts do not "
            + "make room for each other, and what is longer than the page is off it";
    private static final String RULE = "the rule below the header is moved up by a fixed distance, and an issuer's "
            + "block of more lines reaches down to it";

    static final List<NotVisible> NOT_VISIBLE = List.of(
            found("ConsultingInvoice", ORDINARY, BAND, Set.of(OUT_OF_ITS_BLOCK), "payment.dueNotice"),
            found("ConsultingInvoice", LONG, BAND, Set.of(OUT_OF_ITS_BLOCK), "payment.dueNotice"),
            found("ConsultingInvoice", LONG, BAND, Set.of(OUT_OF_ITS_BLOCK, OVER_ANOTHER_TEXT),
                    "masthead.entries[].label", "supplier.addressLines[]", "supplier.email", "supplier.phone",
                    "supplier.website", "totals.totalLabel"),
            found("ConsultingInvoice", LONG, BAND,
                    Set.of(OFF_THE_PAGE, OUT_OF_ITS_BLOCK, OVER_ANOTHER_TEXT, NOT_SEEN), "masthead.entries[].value"),
            found("ConsultingInvoice", LONG, BAND, Set.of(OVER_ANOTHER_TEXT),
                    "payment.fields[].label", "totals.rows[].amount", "totals.totalAmount"),
            found("ConsultingInvoice", LONG, BAND, Set.of(OUT_OF_ITS_BLOCK, OVER_ANOTHER_TEXT, NOT_SEEN),
                    "payment.fields[].value"),
            found("ConsultingInvoice", LONG, BAND, Set.of(OVER_ANOTHER_TEXT, NOT_SEEN), "totals.rows[].label"),
            found("ConsultingInvoice", LONG, BESIDE_IT, Set.of(OVER_ANOTHER_TEXT), "notes.paragraphs[]"),
            found("ConsultingInvoice", LONG, PAGE_FOOTER, Set.of(OFF_THE_PAGE, NOT_SEEN), "supplier.legalName"),
            found("ConsultingInvoice", LONG, PAGE_FOOTER, Set.of(OFF_THE_PAGE, OVER_ANOTHER_TEXT, NOT_SEEN),
                    "supplier.registrationNumber"),
            found("ConsultingInvoice", LONG, PAGE_FOOTER, Set.of(OVER_ANOTHER_TEXT),
                    "\"Page#/#\" in " + VisibleText.HEADER_OR_FOOTER),

            found("LumaStudioInvoice", ORDINARY, BAND, Set.of(OVER_ANOTHER_TEXT), "masthead.title"),
            found("LumaStudioInvoice", ORDINARY, BESIDE_IT, Set.of(OVER_ANOTHER_TEXT), "masthead.entries[].label"),
            found("LumaStudioInvoice", LONG, SIDEBAR, Set.of(OVER_ANOTHER_TEXT), "brand.name"),
            found("LumaStudioInvoice", LONG, SIDEBAR,
                    Set.of(OUT_OF_ITS_BLOCK, CUT_BY_A_FRAME, OVER_ANOTHER_TEXT, NOT_SEEN),
                    "brand.monogramBottom", "brand.tagline"),
            found("LumaStudioInvoice", LONG, SIDEBAR,
                    Set.of(OFF_THE_PAGE, OUT_OF_ITS_BLOCK, CUT_BY_A_FRAME, OVER_ANOTHER_TEXT, NOT_SEEN),
                    "brand.monogramTop"),
            found("LumaStudioInvoice", LONG, BAND, Set.of(OVER_ANOTHER_TEXT),
                    "masthead.entries[].label", "supplier.phone", "totals.rows[].amount", "totals.totalAmount"),
            found("LumaStudioInvoice", LONG, BAND,
                    Set.of(OFF_THE_PAGE, OUT_OF_ITS_BLOCK, OVER_ANOTHER_TEXT, NOT_SEEN), "masthead.entries[].value"),
            found("LumaStudioInvoice", LONG, BAND, Set.of(OFF_THE_PAGE, OVER_ANOTHER_TEXT, NOT_SEEN), "masthead.title"),
            found("LumaStudioInvoice", LONG, BAND, Set.of(OUT_OF_ITS_BLOCK, NOT_SEEN), "notes.heading"),
            found("LumaStudioInvoice", LONG, BAND, Set.of(OUT_OF_ITS_BLOCK, OVER_ANOTHER_TEXT, NOT_SEEN),
                    "payment.fields[].label", "totals.rows[].label"),
            found("LumaStudioInvoice", LONG, BAND, Set.of(OUT_OF_ITS_BLOCK, OVER_ANOTHER_TEXT),
                    "payment.fields[].value", "supplier.email", "supplier.website", "totals.totalLabel"),

            found("MerchantInvoice", LONG, FRAME, Set.of(OUT_OF_ITS_BLOCK, CUT_BY_A_FRAME, NOT_SEEN),
                    "brand.monogramBottom", "brand.monogramTop"),

            found("MeteredInvoice", LONG, PAGE_FOOTER, Set.of(OFF_THE_PAGE, OVER_ANOTHER_TEXT, NOT_SEEN),
                    "supplier.addressLines[]"),
            found("MeteredInvoice", LONG, PAGE_FOOTER, Set.of(OVER_ANOTHER_TEXT),
                    "\"Page#of#\" in " + VisibleText.HEADER_OR_FOOTER),

            found("ObsidianInvoice", ORDINARY, FRAME, Set.of(CUT_BY_A_FRAME, NOT_SEEN), "brand.monogramBottom"),
            found("ObsidianInvoice", LONG, FRAME, Set.of(OFF_THE_PAGE, OUT_OF_ITS_BLOCK, CUT_BY_A_FRAME, NOT_SEEN),
                    "brand.monogramBottom"),
            found("ObsidianInvoice", LONG, FRAME, Set.of(OUT_OF_ITS_BLOCK, CUT_BY_A_FRAME, NOT_SEEN),
                    "brand.monogramTop"),

            found("PaymentsInvoice", LONG, RULE, Set.of(NOT_SEEN),
                    "supplier.taxRegistrationLabel", "supplier.taxRegistrationNumber"),

            found("EditorialProposal", ORDINARY, CLOSE_LINES, Set.of(OVER_ANOTHER_TEXT),
                    "brand.nameLine1", "brand.nameLine2"),
            found("EditorialProposal", LONG, CLOSE_LINES, Set.of(OVER_ANOTHER_TEXT, NOT_SEEN), "brand.nameLine1"),
            found("EditorialProposal", LONG, CLOSE_LINES, Set.of(OVER_ANOTHER_TEXT), "brand.nameLine2", "title.lines[]"),
            found("EditorialProposal", LONG, BESIDE_IT, Set.of(OVER_ANOTHER_TEXT),
                    "meta.date", "meta.preparedBy", "meta.preparedFor"),
            found("EditorialProposal", LONG, BAND, Set.of(OUT_OF_ITS_BLOCK, OVER_ANOTHER_TEXT),
                    "glance.facts[].label", "glance.facts[].note", "glance.facts[].value"),
            found("EditorialProposal", LONG, PAGE_FOOTER, Set.of(OFF_THE_PAGE, OVER_ANOTHER_TEXT, NOT_SEEN),
                    "brand.website"),
            found("EditorialProposal", LONG, PAGE_FOOTER, Set.of(OVER_ANOTHER_TEXT),
                    "\"#\" in " + VisibleText.HEADER_OR_FOOTER),

            found("IndigoProposal", LONG, FRAME, Set.of(OUT_OF_ITS_BLOCK, CUT_BY_A_FRAME, NOT_SEEN),
                    "scope.items[].number"),

            found("NorthlineProposal", LONG, FRAME, Set.of(OFF_THE_PAGE, OUT_OF_ITS_BLOCK, CUT_BY_A_FRAME, NOT_SEEN),
                    "brand.monogram", "scope.items[].number"),
            found("NorthlineProposal", LONG, CLOSE_LINES, Set.of(OFF_THE_PAGE, OVER_ANOTHER_TEXT, NOT_SEEN),
                    "title.lines[]"),
            found("NorthlineProposal", LONG, BESIDE_IT, Set.of(OVER_ANOTHER_TEXT),
                    "brand.footerName", "meta.date", "meta.preparedBy", "meta.preparedFor", "terms.items[]"),
            found("NorthlineProposal", LONG, BAND, Set.of(OUT_OF_ITS_BLOCK), "acceptance.heading"),
            found("NorthlineProposal", LONG, BAND, Set.of(OUT_OF_ITS_BLOCK, NOT_SEEN),
                    "executiveSummary.heading", "goals.heading"),
            found("NorthlineProposal", LONG, BAND, Set.of(NOT_SEEN), "investment.heading"),
            found("NorthlineProposal", LONG, BAND, Set.of(OUT_OF_ITS_BLOCK, OVER_ANOTHER_TEXT),
                    "glance.facts[].label", "glance.facts[].note", "glance.facts[].value", "terms.heading"),
            found("NorthlineProposal", LONG, PAGE_FOOTER, Set.of(OFF_THE_PAGE, OVER_ANOTHER_TEXT, NOT_SEEN),
                    "brand.website"),
            found("NorthlineProposal", LONG, PAGE_FOOTER, Set.of(OVER_ANOTHER_TEXT),
                    "\"#\" in " + VisibleText.HEADER_OR_FOOTER));

    // ---------------------------------------------------------------- not laid out

    /** A column of a table has a fixed width, and its texts are not broken into lines. */
    private static final String COLUMN = "is smaller than required natural width";
    /** The one column of a table that grows makes the table wider than the page, and its texts are not broken either. */
    private static final String TABLE = "exceeds available width";
    /** A row whose columns take their texts' whole width has more of them than room. */
    private static final String ROW = "fixed and auto columns need";
    /** A block that is not divided between two pages is higher than one. */
    private static final String HIGHER_THAN_A_PAGE = "requires outer height";
    /**
     * The table of phases has four columns, and the document is not drawn with another number of headers. The message says
     * so, and the author still gets no document. The Javadoc of the data says that a preset checks the number,
     * which approves nothing.
     */
    private static final String FOUR_HEADERS = "needs exactly one header per column";

    static final List<Refused> REFUSED = List.of(
            refused("ClassicInvoice", LONG, COLUMN, "lineItems[].amount", "lineItems[].quantity",
                    "lineItems[].unitPrice", "summaryRows[].label", "summaryRows[].value"),
            refused("ClassicInvoice", LONG, TABLE, "lineItems[].description"),

            refused("ConsultingInvoice", LONG, COLUMN, "currencyCode", "serviceLines.columns.amount",
                    "serviceLines.columns.description", "serviceLines.columns.index", "serviceLines.columns.quantity",
                    "serviceLines.columns.servicePeriod", "serviceLines.columns.unitPrice",
                    "serviceLines.lines[].servicePeriod", "serviceLines.lines[].unit"),

            refused("LumaStudioInvoice", LONG, COLUMN, "currencyCode", "serviceLines.lines[].vatRate"),
            refused("LumaStudioInvoice", LONG, HIGHER_THAN_A_PAGE, "notes.paragraphs[] [20 rows]",
                    "shipTo.addressLines[] [20 rows]"),

            refused("MerchantInvoice", LONG, COLUMN, "currencyCode", "serviceLines.columns.amount",
                    "serviceLines.columns.description", "serviceLines.columns.quantity",
                    "serviceLines.columns.servicePeriod", "serviceLines.columns.unitPrice"),
            refused("MerchantInvoice", LONG, HIGHER_THAN_A_PAGE, "masthead.entries[] [20 rows]", "totals.rows[] [20 rows]"),

            refused("MeteredInvoice", ORDINARY, ROW, "payment.fields[].value"),
            refused("MeteredInvoice", LONG, ROW, "billTo.registrationNumber", "masthead.entries[].value",
                    "payment.dueNotice", "payment.dueNoticeEmphasis", "payment.fields[].value", "payment.heading",
                    "shipTo.heading", "shipTo.registrationNumber", "supplier.email", "supplier.phone",
                    "supplier.taxRegistrationNumber", "supplier.website"),
            refused("MeteredInvoice", LONG, HIGHER_THAN_A_PAGE, "masthead.entries[] [10 rows]",
                    "masthead.entries[] [20 rows]", "payment.fields[] [20 rows]", "totals.rows[] [10 rows]",
                    "totals.rows[] [20 rows]"),

            refused("ModernInvoice", LONG, COLUMN, "lineItems[].amount", "lineItems[].quantity",
                    "lineItems[].unitPrice", "summaryRows[].label", "summaryRows[].value"),
            refused("ModernInvoice", LONG, TABLE, "lineItems[].description"),
            refused("ModernInvoice", LONG, HIGHER_THAN_A_PAGE, "notes[] [20 rows]", "paymentTerms[] [20 rows]"),

            refused("ObsidianInvoice", LONG, HIGHER_THAN_A_PAGE, "notes.paragraphs[] [20 rows]",
                    "payment.fields[] [20 rows]", "totals.rows[] [10 rows]", "totals.rows[] [20 rows]"),

            refused("PaymentsInvoice", LONG, HIGHER_THAN_A_PAGE, "masthead.entries[].label",
                    "masthead.entries[] [10 rows]", "masthead.entries[] [20 rows]", "payment.fields[] [20 rows]",
                    "supplier.addressLines[] [20 rows]", "totals.rows[] [10 rows]", "totals.rows[] [20 rows]"),

            refused("PlatformInvoice", LONG, COLUMN, "currencyCode", "serviceLines.columns.amount",
                    "serviceLines.columns.description", "serviceLines.columns.quantity", "serviceLines.columns.region",
                    "serviceLines.columns.servicePeriod", "serviceLines.columns.unitPrice",
                    "serviceLines.lines[].region", "serviceLines.lines[].servicePeriod", "serviceLines.lines[].unit"),
            refused("PlatformInvoice", LONG, HIGHER_THAN_A_PAGE, "masthead.entries[] [20 rows]",
                    "payment.fields[] [20 rows]", "totals.rows[] [20 rows]"),

            refused("SubscriptionInvoice", LONG, COLUMN, "currencyCode", "serviceLines.lines[].title",
                    "serviceLines.lines[].vatRate", "totals.rows[].label", "totals.totalLabel"),
            refused("SubscriptionInvoice", LONG, ROW, "brand.name"),
            refused("SubscriptionInvoice", LONG, HIGHER_THAN_A_PAGE, "masthead.entries[] [10 rows]",
                    "masthead.entries[] [20 rows]", "notes.paragraphs[] [20 rows]", "payment.fields[] [20 rows]",
                    "supplier.addressLines[] [20 rows]"),

            refused("WorkspaceInvoice", LONG, HIGHER_THAN_A_PAGE, "billTo.addressLines[] [20 rows]",
                    "masthead.entries[] [10 rows]", "masthead.entries[] [20 rows]", "payment.fields[] [10 rows]",
                    "payment.fields[] [20 rows]", "shipTo.addressLines[] [20 rows]", "totals.rows[] [10 rows]",
                    "totals.rows[] [20 rows]"),

            refused("EditorialProposal", LONG, COLUMN, "investment.amountHeader", "investment.itemHeader",
                    "investment.rows[].amount", "investment.rows[].label", "investment.totalAmount",
                    "investment.totalLabel", "timeline.columnHeaders[]", "timeline.phases[].duration",
                    "timeline.phases[].name", "timeline.phases[].number"),
            refused("EditorialProposal", LONG, ROW, "acceptance.fields[]", "acceptance.fields[] [10 rows]",
                    "acceptance.fields[] [20 rows]", "goals.items[] [20 rows]"),
            refused("EditorialProposal", LONG, HIGHER_THAN_A_PAGE, "deliverables.rightColumn[] [20 rows]",
                    "executiveSummary.paragraphs[] [10 rows]", "executiveSummary.paragraphs[] [20 rows]",
                    "glance.facts[] [20 rows]", "terms.items[] [10 rows]", "terms.items[] [20 rows]"),
            refused("EditorialProposal", LONG, FOUR_HEADERS, "timeline.columnHeaders[] [10 rows]",
                    "timeline.columnHeaders[] [20 rows]"),

            refused("IndigoProposal", LONG, ROW, "glance.facts[] [10 rows]", "glance.facts[] [20 rows]"),
            refused("IndigoProposal", LONG, HIGHER_THAN_A_PAGE, "brand.monogram", "investment.rows[] [20 rows]",
                    "meta.entries[] [10 rows]", "meta.entries[] [20 rows]", "scope.items[] [20 rows]",
                    "terms.items[] [10 rows]", "terms.items[] [20 rows]", "title.lines[] [10 rows]",
                    "title.lines[] [20 rows]", "title.standfirst[] [10 rows]", "title.standfirst[] [20 rows]"),

            refused("ModernProposal", ORDINARY, COLUMN, "timeline[].duration"),
            refused("ModernProposal", LONG, COLUMN, "pricingRows[].amount", "pricingRows[].label",
                    "timeline[].duration", "timeline[].phase"),
            refused("ModernProposal", LONG, TABLE, "pricingRows[].description", "timeline[].details"),

            refused("NorthlineProposal", LONG, COLUMN, "investment.amountHeader", "investment.itemHeader",
                    "investment.rows[].amount", "investment.rows[].label", "investment.totalAmount",
                    "investment.totalLabel", "timeline.columnHeaders[]", "timeline.phases[].duration",
                    "timeline.phases[].name", "timeline.phases[].number"),
            refused("NorthlineProposal", LONG, ROW, "acceptance.fields[] [10 rows]", "acceptance.fields[] [20 rows]",
                    "goals.items[] [20 rows]"),
            refused("NorthlineProposal", LONG, HIGHER_THAN_A_PAGE, "executiveSummary.paragraphs[] [10 rows]",
                    "executiveSummary.paragraphs[] [20 rows]", "glance.facts[] [20 rows]", "terms.items[] [20 rows]"),
            refused("NorthlineProposal", LONG, FOUR_HEADERS, "timeline.columnHeaders[] [10 rows]",
                    "timeline.columnHeaders[] [20 rows]"));

    // ---------------------------------------------------------------- not filled

    /**
     * Fields that keep the sample's value in both documents, by the preset. In the long one their text is refused, and
     * is in {@link #REFUSED}. In the ordinary one it is refused too, or the sample's value has one to four letters and
     * no room for a word. The letters of that value are looked at, but a fault there is not listed under the field's name,
     * and that the value is printed is not asked. A field comes off when its preset draws a longer text.
     */
    static final Map<String, List<String>> FILLED_IN_NEITHER = Map.ofEntries(
            Map.entry("ClassicInvoice", List.of("lineItems[].quantity")),
            Map.entry("ConsultingInvoice", List.of("currencyCode", "serviceLines.columns.index",
                    "serviceLines.columns.quantity", "serviceLines.lines[].unit")),
            Map.entry("LumaStudioInvoice", List.of("currencyCode", "serviceLines.lines[].vatRate")),
            Map.entry("MerchantInvoice", List.of("currencyCode", "serviceLines.columns.quantity")),
            Map.entry("MeteredInvoice", List.of("payment.fields[].value")),
            Map.entry("ModernInvoice", List.of("lineItems[].quantity")),
            Map.entry("PlatformInvoice", List.of("currencyCode")),
            Map.entry("SubscriptionInvoice", List.of("currencyCode", "serviceLines.lines[].vatRate")),
            Map.entry("EditorialProposal", List.of("investment.itemHeader", "timeline.phases[].number")),
            Map.entry("IndigoProposal", List.of("brand.monogram")),
            Map.entry("ModernProposal", List.of("timeline[].duration")),
            Map.entry("NorthlineProposal", List.of("investment.itemHeader", "timeline.phases[].number")));

    private InvoiceProposalVisibilityDecisions() {
    }

    private static NotVisible found(String preset, Texts texts, String cause, Set<Fault> faults, String... fields) {
        return new NotVisible(preset, texts, cause, faults, List.of(fields));
    }

    private static Refused refused(String preset, Texts texts, String message, String... fields) {
        return new Refused(preset, texts, message, List.of(fields));
    }
}
