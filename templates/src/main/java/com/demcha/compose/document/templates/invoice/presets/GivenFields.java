package com.demcha.compose.document.templates.invoice.presets;

import com.demcha.compose.document.dsl.SectionBuilder;
import com.demcha.compose.document.node.DocumentLinkOptions;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.document.templates.core.identity.ContactUri;
import com.demcha.compose.document.templates.data.invoice.InvoiceNotesBlock;
import com.demcha.compose.document.templates.data.invoice.InvoicePaymentBlock;
import com.demcha.compose.document.templates.data.invoice.InvoiceRecipient;

import java.util.List;
import java.util.stream.Stream;

/** What an author gave that a sheet has to print: one answer for every preset that asks. */
final class GivenFields {

    private GivenFields() {
    }

    /**
     * Whether the party is there at all.
     *
     * @param party the party, blank in every field where the invoice has none
     * @return {@code true} when it has anything beside its heading
     */
    static boolean isGiven(InvoiceRecipient party) {
        return !party.name().isBlank() || !party.subline().isBlank() || !party.addressLines().isEmpty()
                || !party.email().isBlank() || party.hasRegistration();
    }

    /**
     * A text that needs a line of its own.
     *
     * @param text  the text, such as the address a query goes to
     * @param prose the paragraphs that may say it
     * @return the text, or an empty one when it is not given or one of them says it
     */
    static String unsaid(String text, List<String> prose) {
        return prose.stream().anyMatch(paragraph -> paragraph.contains(text)) ? "" : text;
    }

    /**
     * Whom the money is paid to, where the payment fields do not name it: many invoices have the payee among them.
     *
     * @param payment the payment block
     * @return the account holder, empty when there is none or a field has it
     */
    static String unnamedHolder(InvoicePaymentBlock payment) {
        String holder = payment.accountHolder();
        return payment.fields().stream().anyMatch(field -> field.value().equals(holder)) ? "" : holder;
    }

    /**
     * The ways to reach someone that the notes give beside their text and do not say in it.
     *
     * @param notes the notes
     * @return the email and the phone, without those a paragraph says
     */
    static List<Contact> unsaidContacts(InvoiceNotesBlock notes) {
        return Contact.given(Contact.email(unsaid(notes.contactEmail(), notes.paragraphs())),
                Contact.phone(unsaid(notes.contactPhone(), notes.paragraphs())));
    }

    /** A way to reach someone, with the link a reader follows; the link is {@code null} where none can be made. */
    record Contact(String name, String text, DocumentLinkOptions link) {

        static Contact email(String email) {
            return new Contact("Email", email, ContactUri.mailLink(email));
        }

        static Contact phone(String phone) {
            return new Contact("Phone", phone, ContactUri.telLink(phone));
        }

        static Contact website(String website) {
            return new Contact("Website", website, ContactUri.webLink(website));
        }

        /** Adds it as a line of its own, named {@code prefix} and what it is. */
        void addTo(SectionBuilder block, String prefix, DocumentTextStyle style, DocumentInsets margin) {
            block.addParagraph(p -> {
                p.name(prefix + name).margin(margin);
                if (link == null) {
                    p.text(text).textStyle(style);
                } else {
                    p.inlineText(text, style, link);
                }
            });
        }

        /** Those of them that are given, in their order. */
        static List<Contact> given(Contact... contacts) {
            return Stream.of(contacts).filter(contact -> !contact.text().isBlank()).toList();
        }
    }
}
