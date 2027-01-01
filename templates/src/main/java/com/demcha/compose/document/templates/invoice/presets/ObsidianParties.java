package com.demcha.compose.document.templates.invoice.presets;

import com.demcha.compose.document.dsl.ImageBuilder;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.dsl.SectionBuilder;
import com.demcha.compose.document.node.DocumentLinkOptions;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.node.RowVerticalAlign;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentRowColumn;
import com.demcha.compose.document.templates.core.identity.ContactUri;
import com.demcha.compose.document.templates.data.invoice.InvoiceBrand;
import com.demcha.compose.document.templates.data.invoice.InvoiceContactBlock;
import com.demcha.compose.document.templates.data.invoice.InvoiceRecipient;

import java.util.ArrayList;
import java.util.List;

import static com.demcha.compose.document.templates.invoice.presets.ObsidianStyles.ACCENT;
import static com.demcha.compose.document.templates.invoice.presets.ObsidianStyles.BODY_SIZE;
import static com.demcha.compose.document.templates.invoice.presets.ObsidianStyles.CARD_GAP;
import static com.demcha.compose.document.templates.invoice.presets.ObsidianStyles.CARD_GUTTER;
import static com.demcha.compose.document.templates.invoice.presets.ObsidianStyles.CARD_PAD_H;
import static com.demcha.compose.document.templates.invoice.presets.ObsidianStyles.CARD_RADIUS;
import static com.demcha.compose.document.templates.invoice.presets.ObsidianStyles.CARD_STROKE;
import static com.demcha.compose.document.templates.invoice.presets.ObsidianStyles.DISC_CLIENT;
import static com.demcha.compose.document.templates.invoice.presets.ObsidianStyles.DISC_D;
import static com.demcha.compose.document.templates.invoice.presets.ObsidianStyles.DISC_SUPPLIER;
import static com.demcha.compose.document.templates.invoice.presets.ObsidianStyles.HALF;
import static com.demcha.compose.document.templates.invoice.presets.ObsidianStyles.INK;
import static com.demcha.compose.document.templates.invoice.presets.ObsidianStyles.MUTED;
import static com.demcha.compose.document.templates.invoice.presets.ObsidianStyles.PARTY_LABEL_SIZE;
import static com.demcha.compose.document.templates.invoice.presets.ObsidianStyles.PARTY_NAME_SIZE;
import static com.demcha.compose.document.templates.invoice.presets.ObsidianStyles.PARTY_TEXT_INDENT;
import static com.demcha.compose.document.templates.invoice.presets.ObsidianStyles.SURFACE;
import static com.demcha.compose.document.templates.invoice.presets.ObsidianStyles.bold;
import static com.demcha.compose.document.templates.invoice.presets.ObsidianStyles.capGap;
import static com.demcha.compose.document.templates.invoice.presets.ObsidianStyles.capTop;
import static com.demcha.compose.document.templates.invoice.presets.ObsidianStyles.plain;
import static com.demcha.compose.document.templates.invoice.presets.ObsidianStyles.px;
import static com.demcha.compose.document.templates.invoice.presets.ObsidianWidgets.initials;
import static com.demcha.compose.document.templates.invoice.presets.ObsidianWidgets.initialsDisc;
import static com.demcha.compose.document.templates.invoice.presets.ObsidianWidgets.layeredRow;

/**
 * The party cards: the issuer beside the billed party, and the delivery party under
 * both where the invoice names one. Each opens with a filled disc.
 */
final class ObsidianParties {

    /** The first three address lines' measured cap tops; the first is taken off the name. */
    private static final double[] LINE_AT = {420, 446, 471};

    /** From the last line of a group, such as the address, to the first of the next. */
    private static final double GROUP_GAP = 504 - 471;

    private ObsidianParties() {
    }

    /**
     * The parties row, and the delivery card under it where the invoice names a delivery party.
     *
     * @param page     the page flow
     * @param brand    the issuer's brand, whose logo the supplier's disc carries
     * @param supplier the issuer
     * @param billTo   the billed party
     * @param shipTo   the party the work or the goods went to; a card of its own where it has
     *                 anything beside its heading, and nothing otherwise
     */
    static void render(PageFlowBuilder page, InvoiceBrand brand, InvoiceContactBlock supplier,
                       InvoiceRecipient billTo, InvoiceRecipient shipTo) {
        page.addRow("PartiesRow", row -> {
            row.spacing(CARD_GUTTER).verticalAlign(RowVerticalAlign.TOP).weights(HALF, HALF);
            row.addSection("SupplierCard", cell -> renderCard(cell, "Supplier", "From",
                    supplierDisc(brand, supplier), supplier.legalName(), supplierLines(supplier)));
            row.addSection("BillToCard", cell -> renderRecipient(cell, "BillTo", billTo));
        });
        if (isGiven(shipTo)) {
            page.addSection("ShipToCard", cell -> {
                renderRecipient(cell, "ShipTo", shipTo);
                cell.margin(new DocumentInsets(CARD_GAP, 0, 0, 0));
            });
        }
    }

    private static boolean isGiven(InvoiceRecipient party) {
        return !party.name().isBlank() || !party.subline().isBlank() || !party.addressLines().isEmpty()
                || !party.email().isBlank() || party.hasRegistration();
    }

    private static void renderRecipient(SectionBuilder cell, String id, InvoiceRecipient party) {
        List<CardLine> lines = new ArrayList<>();
        addAddress(lines, party.subline(), party.addressLines());
        addGroup(lines, CardLine.of("Contact", party.email(), ContactUri.mailLink(party.email())));
        addGroup(lines, CardLine.of("Registration",
                RegistrationLine.of(party.registrationLabel(), party.registrationNumber()), null));
        renderCard(cell, id, party.heading(),
                lettersDisc(id + "Disc", DISC_CLIENT, initials(party.name())), party.name(), lines);
    }

    private static List<CardLine> supplierLines(InvoiceContactBlock supplier) {
        List<CardLine> lines = new ArrayList<>();
        addAddress(lines, "", supplier.addressLines());
        addGroup(lines,
                CardLine.of("Contact", supplier.email(), ContactUri.mailLink(supplier.email())),
                CardLine.of("Phone", supplier.phone(), ContactUri.telLink(supplier.phone())),
                CardLine.of("Website", supplier.website(), ContactUri.webLink(supplier.website())));
        addGroup(lines,
                CardLine.of("Registration",
                        RegistrationLine.of(supplier.registrationLabel(), supplier.registrationNumber()), null),
                CardLine.of("Registration", RegistrationLine.of(supplier.taxRegistrationLabel(),
                        supplier.taxRegistrationNumber()), null));
        addGroup(lines, CardLine.of("LegalFootnote", supplier.legalFootnote(), null));
        return lines;
    }

    /** The attention line, where there is one, and every address line, at the address's pitch. */
    private static void addAddress(List<CardLine> lines, String subline, List<String> addressLines) {
        double fromName = capGap(LINE_AT[0] - 392, PARTY_NAME_SIZE, true, BODY_SIZE, false);
        if (!subline.isBlank()) {
            lines.add(new CardLine("Subline", subline, null, fromName));
        }
        for (int i = 0; i < addressLines.size(); i++) {
            double above = i == 0
                    ? lines.isEmpty() ? fromName : lineGap(LINE_AT[1] - LINE_AT[0])
                    : lineGap(i < LINE_AT.length ? LINE_AT[i] - LINE_AT[i - 1] : LINE_AT[1] - LINE_AT[0]);
            lines.add(new CardLine("AddressLine_" + i, addressLines.get(i), null, above));
        }
    }

    /** The lines that say something, the first set off from what is above and the rest at the address's pitch. */
    private static void addGroup(List<CardLine> lines, CardLine... group) {
        boolean first = true;
        for (CardLine line : group) {
            if (!line.text().isBlank()) {
                lines.add(line.under(lineGap(first ? GROUP_GAP : LINE_AT[1] - LINE_AT[0])));
                first = false;
            }
        }
    }

    private static double lineGap(double capToCap) {
        return capGap(capToCap, BODY_SIZE, false, BODY_SIZE, false);
    }

    /** One line under a party's name. */
    private record CardLine(String name, String text, DocumentLinkOptions link, double gapAbove) {

        static CardLine of(String name, String text, DocumentLinkOptions link) {
            return new CardLine(name, text, link, 0);
        }

        CardLine under(double gap) {
            return new CardLine(name, text, link, gap);
        }
    }

    /**
     * The issuer's disc: the caller's logo when there is one, the brand's own
     * monogram when it states one, and initials taken from the name otherwise.
     *
     * <p>This design carries the issuer's mark here rather than in the masthead,
     * where it sets the name as type instead — so a caller with a drawing to show
     * has exactly one place to put it.</p>
     */
    private static DocumentNode supplierDisc(InvoiceBrand brand, InvoiceContactBlock supplier) {
        if (brand.logo() != null) {
            return ObsidianWidgets.disc("SupplierDisc", DISC_SUPPLIER,
                    new ImageBuilder()
                            .name("SupplierDiscLogo")
                            .source(brand.logo())
                            .width(ObsidianStyles.DISC_GLYPH)
                            .build(),
                    DISC_D);
        }
        String monogram = (brand.monogramTop() + brand.monogramBottom()).trim();
        String letters = monogram.isBlank()
                ? initials(brand.name().isBlank() ? supplier.legalName() : brand.name())
                : monogram;
        return lettersDisc("SupplierDisc", DISC_SUPPLIER, letters);
    }

    /** The disc under its letters, or nothing where there are none for it to carry. */
    private static DocumentNode lettersDisc(String name, DocumentColor tone, String letters) {
        return letters.isBlank() ? null : initialsDisc(name, tone, letters);
    }

    private static void renderCard(SectionBuilder cell, String id, String label,
                                   DocumentNode disc, String name, List<CardLine> lines) {
        cell.spacing(0)
                .fillColor(SURFACE)
                .stroke(CARD_STROKE)
                .cornerRadius(CARD_RADIUS)
                .padding(new DocumentInsets(0, CARD_PAD_H, px(26), CARD_PAD_H))
                .keepTogether();
        cell.addParagraph(p -> p
                .name(id + "Label")
                .text(label)
                .textStyle(bold(PARTY_LABEL_SIZE, ACCENT))
                .margin(capTop(355 - 325, PARTY_LABEL_SIZE, true)));
        layeredRow(cell, id + "Body", row -> {
            row.spacing(0)
                    .verticalAlign(RowVerticalAlign.TOP)
                    .margin(new DocumentInsets(
                            capGap(388 - 355, PARTY_LABEL_SIZE, true, 0, false), 0, 0, 0))
                    .columns(DocumentRowColumn.fixed(PARTY_TEXT_INDENT),
                            DocumentRowColumn.weight(1));
            row.addSection(id + "Disc", cell2 -> {
                cell2.spacing(0);
                if (disc != null) {
                    cell2.add(disc);
                }
            });
            row.addSection(id + "Text", text -> {
                text.spacing(0);
                text.addParagraph(p -> p
                        .name(id + "Name")
                        .text(name)
                        .textStyle(bold(PARTY_NAME_SIZE, INK))
                        .margin(capTop(392 - 388, PARTY_NAME_SIZE, true)));
                for (CardLine line : lines) {
                    text.addParagraph(p -> {
                        p.name(id + line.name())
                                .margin(new DocumentInsets(Math.max(0, line.gapAbove()), 0, 0, 0));
                        if (line.link() == null) {
                            p.text(line.text()).textStyle(plain(BODY_SIZE, MUTED));
                        } else {
                            p.inlineText(line.text(), plain(BODY_SIZE, MUTED), line.link());
                        }
                    });
                }
            });
        });
    }

    /** The disc colour the issuer's card uses, for the closing band to match. */
    static DocumentColor supplierTone() {
        return DISC_SUPPLIER;
    }
}
