package com.demcha.compose.document.templates.invoice.presets;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.templates.data.invoice.InvoiceContactBlock;
import com.demcha.compose.document.templates.data.invoice.InvoiceNotesBlock;
import com.demcha.compose.document.templates.data.invoice.InvoicePaymentBlock;
import com.demcha.compose.document.templates.data.invoice.InvoiceRecipient;
import com.demcha.compose.document.templates.data.invoice.StructuredInvoiceData;
import com.demcha.compose.document.templates.data.invoice.StructuredInvoiceDocumentSpec;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** What the author says about the parties, the payment and the notes is on the page, whole. */
class InvoicePartiesTest {

    enum Preset {
        CONSULTING {
            @Override
            void compose(DocumentSession session, StructuredInvoiceData data) {
                ConsultingInvoice.create().compose(session, StructuredInvoiceDocumentSpec.from(data));
            }

            @Override
            StructuredInvoiceData sample() {
                return ConsultingInvoiceFixtures.canonicalInvoice().invoice();
            }
        },
        MERCHANT {
            @Override
            void compose(DocumentSession session, StructuredInvoiceData data) {
                MerchantInvoice.create().compose(session, data);
            }

            @Override
            StructuredInvoiceData sample() {
                return MerchantInvoiceFixtures.invoice();
            }
        },
        METERED {
            @Override
            void compose(DocumentSession session, StructuredInvoiceData data) {
                MeteredInvoice.create().compose(session, data);
            }

            @Override
            StructuredInvoiceData sample() {
                return MeteredInvoiceFixtures.invoice();
            }
        },
        PLATFORM {
            @Override
            void compose(DocumentSession session, StructuredInvoiceData data) {
                PlatformInvoice.create().compose(session, data);
            }

            @Override
            StructuredInvoiceData sample() {
                return PlatformInvoiceFixtures.invoice();
            }
        },
        SUBSCRIPTION {
            @Override
            void compose(DocumentSession session, StructuredInvoiceData data) {
                SubscriptionInvoice.create().compose(session, data);
            }

            @Override
            StructuredInvoiceData sample() {
                return SubscriptionInvoiceFixtures.invoice();
            }
        },
        LUMA_STUDIO {
            @Override
            void compose(DocumentSession session, StructuredInvoiceData data) {
                LumaStudioInvoice.create().compose(session, StructuredInvoiceDocumentSpec.from(data));
            }

            @Override
            StructuredInvoiceData sample() {
                return LumaStudioInvoiceFixtures.canonicalInvoice().invoice();
            }
        },
        PAYMENTS {
            @Override
            void compose(DocumentSession session, StructuredInvoiceData data) {
                PaymentsInvoice.create().compose(session, data);
            }

            @Override
            StructuredInvoiceData sample() {
                return PaymentsInvoiceFixtures.canonicalInvoice();
            }
        },
        WORKSPACE {
            @Override
            void compose(DocumentSession session, StructuredInvoiceData data) {
                WorkspaceInvoice.create().compose(session, data);
            }

            @Override
            StructuredInvoiceData sample() {
                return WorkspaceInvoiceFixtures.canonicalInvoice();
            }
        };

        abstract void compose(DocumentSession session, StructuredInvoiceData data);

        abstract StructuredInvoiceData sample();
    }

    @ParameterizedTest
    @EnumSource(Preset.class)
    void contactsAndFootnotesOfThePartiesArePrintedAndLinked(Preset preset) throws Exception {
        StructuredInvoiceData sample = preset.sample();
        InvoiceContactBlock supplier = new InvoiceContactBlock("Kestrel Business", List.of("7 Harbourside Walk", "Bristol"),
                "+44 117 496 0100", "ar@kestrel.example", "www.kestrel.example", "Company No.", "09876543", "VAT No.",
                "GB 205 6722 12", "Part of Kestrel Group");
        Printed page = print(preset, with(sample, supplier,
                party("Bill to", "Northline Consulting", "ap@northline.example"),
                party("Ship to", "Northline Warehouse", "goods@northline.example"), sample.payment(), sample.notes()));

        assertThat(page.text()).contains("+44 117 496 0100", "ar@kestrel.example", "www.kestrel.example",
                "Company No. 09876543", "GB 205 6722 12", "Part of Kestrel Group", "ap@northline.example",
                "goods@northline.example");
        assertThat(page.links()).contains("tel:+441174960100", "mailto:ar@kestrel.example",
                "mailto:ap@northline.example", "mailto:goods@northline.example");
    }

    @ParameterizedTest
    @EnumSource(Preset.class)
    void aDeliveryPartyWithoutANameIsPrinted(Preset preset) throws Exception {
        StructuredInvoiceData sample = preset.sample();
        InvoiceRecipient nameless = new InvoiceRecipient("Ship to", "", "", List.of("Unit 4, Dock Road", "Tilbury"), "", "");

        assertThat(print(preset, with(sample, sample.supplier(), sample.billTo(), nameless, sample.payment(),
                sample.notes())).text()).contains("Unit 4, Dock Road", "Tilbury");
    }

    @ParameterizedTest
    @EnumSource(Preset.class)
    void theAccountHolderIsPrinted(Preset preset) throws Exception {
        StructuredInvoiceData sample = preset.sample();

        assertThat(print(preset, withHolder(sample, "Kestrel Collections Ltd")).text()).contains("Kestrel Collections Ltd");
    }

    /** {@code LumaStudioInvoice} has a line for who is paid, over the fields, and prints it whatever they say. */
    @ParameterizedTest
    @EnumSource(value = Preset.class, mode = EnumSource.Mode.EXCLUDE, names = "LUMA_STUDIO")
    void anAccountHolderAFieldNamesIsNotPrintedAgain(Preset preset) throws Exception {
        StructuredInvoiceData sample = preset.sample();
        String named = sample.payment().fields().get(0).value();

        assertThat(print(preset, withHolder(sample, named)).text()).isEqualTo(print(preset, withHolder(sample, "")).text());
    }

    @ParameterizedTest
    @EnumSource(Preset.class)
    void everyParagraphAndContactOfTheNotesIsPrinted(Preset preset) throws Exception {
        StructuredInvoiceData sample = preset.sample();
        Printed page = print(preset, with(sample, sample.supplier(), sample.billTo(), sample.shipTo(), sample.payment(),
                new InvoiceNotesBlock("Notes", List.of("The first.", "The second.", "The third."),
                        "help@kestrel.example", "+44 117 496 0199")));

        assertThat(page.text()).contains("The first.", "The second.", "The third.")
                .containsOnlyOnce("help@kestrel.example").containsOnlyOnce("+44 117 496 0199");
        assertThat(page.links()).contains("mailto:help@kestrel.example", "tel:+441174960199");
    }

    private static InvoiceRecipient party(String heading, String name, String email) {
        return new InvoiceRecipient(heading, name, "", List.of("21 Jubilee Way", "London"), "Email", email);
    }

    private static StructuredInvoiceData withHolder(StructuredInvoiceData sample, String holder) {
        InvoicePaymentBlock given = sample.payment();
        return with(sample, sample.supplier(), sample.billTo(), sample.shipTo(), new InvoicePaymentBlock(given.heading(),
                given.fields(), given.instruction(), given.dueNotice(), given.dueNoticeEmphasis(), holder,
                given.signOff()), sample.notes());
    }

    private static StructuredInvoiceData with(StructuredInvoiceData sample, InvoiceContactBlock supplier,
                                              InvoiceRecipient billTo, InvoiceRecipient shipTo,
                                              InvoicePaymentBlock payment, InvoiceNotesBlock notes) {
        return new StructuredInvoiceData(sample.brand(), supplier, sample.masthead(), billTo, shipTo, sample.summary(),
                sample.serviceLines(), sample.totals(), payment, notes, sample.currencyCode());
    }

    private record Printed(String text, List<String> links) {
    }

    private static Printed print(Preset preset, StructuredInvoiceData data) throws Exception {
        try (DocumentSession session = GraphCompose.document().create()) {
            preset.compose(session, data);
            try (PDDocument document = Loader.loadPDF(session.toPdfBytes())) {
                List<String> links = new ArrayList<>();
                for (PDPage page : document.getPages()) {
                    for (PDAnnotation annotation : page.getAnnotations()) {
                        if (annotation instanceof PDAnnotationLink link && link.getAction() instanceof PDActionURI uri) {
                            links.add(uri.getURI());
                        }
                    }
                }
                return new Printed(new PDFTextStripper().getText(document).replaceAll("[ \u00A0]+", " "), links);
            }
        }
    }
}
