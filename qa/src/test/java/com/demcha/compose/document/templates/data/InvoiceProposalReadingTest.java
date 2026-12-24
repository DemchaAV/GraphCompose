package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.image.DocumentImageData;
import com.demcha.compose.document.templates.api.DocumentTemplate;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** What the reading says of a preset made for the case: one that refuses, drops or fails on purpose. */
class InvoiceProposalReadingTest {

    private record Note(String text, String aside) {
    }

    private record Letter(String title, String code, Note note, List<String> rows) {
    }

    /** A record that sets one of its fields itself. */
    private record Fixed(String title, String kind) {
        private Fixed {
            kind = "always this";
        }
    }

    private static final Letter LETTER = new Letter("Title", "ab", new Note("Text", "Aside"), List.of("one", "two"));

    @Test
    void aFieldNoMarkWasDrawnInIsToldFromOneThatTakesAShorterMark() {
        InvoiceProposalReading reading = read(LETTER, letter -> {
            refuseIf(letter.code().length() > 3, "code is too wide");
            refuseIf(!letter.note().text().equals("Text"), "unknown note");
            return everyText(letter);
        });

        assertThat(reading.refused().keySet())
                .containsExactly("Toy code [a wide mark]", "Toy note.text [any mark]");
        assertThat(reading.lost()).isEmpty();
    }

    @Test
    void aFieldThatRefusesOneOfItsTwoMarksStaysOutOfTheDocumentWithEveryMark() {
        InvoiceProposalReading takesTheMarkOfItsOwnDocument = read(LETTER, letter -> {
            refuseIf(!letter.code().equals("ab") && !letter.code().equals("QZVKX"), "code is a little too wide");
            return everyText(letter);
        });
        InvoiceProposalReading takesTheOther = read(LETTER, letter -> {
            refuseIf(letter.code().equals("QZVKX"), "code is a little too wide");
            return everyText(letter);
        });

        assertThat(takesTheMarkOfItsOwnDocument.unread()).isEmpty();
        assertThat(takesTheMarkOfItsOwnDocument.refused()).isEmpty();
        assertThat(takesTheMarkOfItsOwnDocument.lost()).isEmpty();
        assertThat(takesTheOther.refused()).containsOnlyKeys("Toy code [a wide mark]");
    }

    @Test
    void aPresetThatRefusesTheDocumentWithEveryMarkIsUnread() {
        InvoiceProposalReading reading = read(LETTER, letter -> {
            refuseIf(!letter.title().equals("Title") && !letter.code().equals("ab"), "one of the two only");
            return everyText(letter);
        });

        assertThat(reading.unread()).containsOnlyKeys("Toy [every mark]");
        assertThat(reading.unread().get("Toy [every mark]")).contains("one of the two only");
        assertThat(reading.lost()).isEmpty();
    }

    @Test
    void aBrandsTextIsReadWithALogoAndWithout() {
        record Brand(String name, String tagline, DocumentImageData logo) {
        }
        record Sheet(Brand brand) {
        }
        DocumentImageData own = DocumentImageData.fromBytes(new byte[] {1});
        Sheet sheet = new Sheet(new Brand("Name", "Tagline", own));
        Function<Sheet, String> tagline = drawn -> drawn.brand().tagline();

        InvoiceProposalReading noLogoOnly = read(sheet, drawn ->
                List.of(drawn.brand().name(), drawn.brand().logo() == null ? tagline.apply(drawn) : ""));
        InvoiceProposalReading logoOnly = read(sheet, drawn ->
                List.of(drawn.brand().name(), drawn.brand().logo() != null ? tagline.apply(drawn) : ""));
        InvoiceProposalReading never = read(sheet, drawn -> List.of(drawn.brand().name()));
        InvoiceProposalReading besideOthersOnly = read(sheet, drawn ->
                List.of(drawn.brand().name(), drawn.brand().logo() != own ? tagline.apply(drawn) : ""));

        assertThat(noLogoOnly.lost()).containsExactly("Toy brand.logo", "Toy brand.tagline [with a logo]");
        assertThat(logoOnly.lost()).containsExactly("Toy brand.logo", "Toy brand.tagline [with no logo]");
        assertThat(never.lost()).containsExactly("Toy brand.logo", "Toy brand.tagline");
        assertThat(besideOthersOnly.unread()).containsOnlyKeys("Toy brand.tagline");
    }

    @Test
    void aFieldLostInTheSampleStaysLostWhereItsFilledNeighboursAreRefused() {
        Letter blank = new Letter("Title", "ab", new Note("", ""), List.of("one", "two"));

        InvoiceProposalReading reading = read(blank, letter -> {
            refuseIf(!letter.note().aside().isEmpty(), "no asides");
            List<String> texts = everyText(letter);
            texts.remove(letter.note().text());
            return texts;
        });

        assertThat(reading.lost()).containsExactly("Toy note.text");
        assertThat(reading.refused().keySet()).containsExactly("Toy note.aside [any mark]");
        assertThat(reading.unread()).containsOnlyKeys("Toy note.text [its neighbours filled]");
    }

    @Test
    void aFieldItsRecordFillsInItselfIsUnread() {
        InvoiceProposalReading reading = read(new Fixed("Title", "own"), fixed -> List.of(fixed.title(), fixed.kind()));

        assertThat(reading.unread()).containsOnlyKeys("Toy kind");
    }

    @Test
    void everyNumberOfRowsAListIsRefusedWithIsNoted() {
        InvoiceProposalReading twelve = read(LETTER, letter -> {
            refuseIf(letter.rows().size() > 12, "too many rows");
            return everyText(letter);
        });
        InvoiceProposalReading two = read(LETTER, letter -> {
            refuseIf(letter.rows().size() > 2, "too many rows");
            return everyText(letter);
        });

        assertThat(twelve.refused().keySet()).containsExactly("Toy rows[] [40 rows]");
        assertThat(two.refused().keySet())
                .containsExactly("Toy rows[] [12 rows]", "Toy rows[] [40 rows]", "Toy rows[] [5 rows]");
        assertThat(two.refused().values()).allSatisfy(messages ->
                assertThat(messages).singleElement().asString().contains("too many rows"));
    }

    @Test
    void aListsFirstAndLastElementKeepTheMessageOfEach() {
        InvoiceProposalReading reading = read(LETTER, letter -> {
            refuseIf(!letter.rows().get(0).equals("one"), "wrong at the head");
            refuseIf(!letter.rows().get(letter.rows().size() - 1).equals("two"), "wrong at the foot");
            return everyText(letter);
        });

        assertThat(reading.refused().get("Toy rows[] [any mark]")).hasSize(2)
                .anySatisfy(message -> assertThat(message).contains("wrong at the head"))
                .anySatisfy(message -> assertThat(message).contains("wrong at the foot"));
    }

    @Test
    void aCaptionIsLostWhereNothingIsKnownOfItsValue() {
        record Party(String email, String emailLabel) {
        }
        record Bill(Party billTo) {
        }
        Bill bill = new Bill(new Party("mail", "Mail to"));
        Function<Bill, List<String>> valueOnly = drawn -> List.of(drawn.billTo().email());

        InvoiceProposalReading printed = read("ObsidianInvoice", bill, valueOnly);
        InvoiceProposalReading refused = read("ObsidianInvoice", bill, drawn -> {
            refuseIf(!drawn.billTo().email().equals("mail"), "unknown address");
            return valueOnly.apply(drawn);
        });

        assertThat(printed.exempt()).containsExactly("ObsidianInvoice billTo.emailLabel");
        assertThat(refused.lost()).containsExactly("ObsidianInvoice billTo.emailLabel");
        assertThat(refused.exempt()).isEmpty();
    }

    @Test
    void aListCutShortIsLostAfterItsLastRow() {
        InvoiceProposalReading reading = read(LETTER, letter -> {
            List<String> texts = everyText(letter);
            return texts.subList(0, Math.min(texts.size(), 4 + 7));
        });

        assertThat(reading.lost()).containsExactly("Toy rows[] [after row 7]");
    }

    @Test
    void aListWithNoPrintedTextThatIsNotListedIsUnread() {
        InvoiceProposalReading reading = read(LETTER, letter -> everyText(letter).subList(0, 4));

        assertThat(reading.lost()).containsExactly("Toy rows[]");
        assertThat(reading.unread()).containsOnlyKeys("Toy rows[]");
    }

    @Test
    void aSampleThatSaysWhatTheMarksAreToldByIsUnread() {
        Letter letters = new Letter("QZ Ltd", "ab", new Note("Text", "Aside"), List.of("one", "two"));
        Letter digits = new Letter("Title", "ab", new Note("Text", "12.97"), List.of("one", "two"));

        assertThat(read(LETTER, InvoiceProposalReadingTest::everyText).unread()).as("a sample without them").isEmpty();
        assertThat(read(letters, InvoiceProposalReadingTest::everyText).unread()).containsOnlyKeys("Toy");
        assertThat(read(digits, InvoiceProposalReadingTest::everyText).unread()).containsOnlyKeys("Toy");
    }

    @Test
    void aFailureNamesThePresetAndTheField() {
        assertThatThrownBy(() -> read(LETTER, letter -> {
            if (!letter.note().aside().equals("Aside")) {
                throw new AssertionError("broken");
            }
            return everyText(letter);
        })).hasMessageContaining("Toy note.aside").hasMessageContaining("broken");
    }

    private static void refuseIf(boolean refused, String why) {
        if (refused) {
            throw new IllegalArgumentException(why);
        }
    }

    private static List<String> everyText(Letter letter) {
        List<String> texts = new ArrayList<>(
                List.of(letter.title(), letter.code(), letter.note().text(), letter.note().aside()));
        texts.addAll(letter.rows());
        return texts;
    }

    private static <T> InvoiceProposalReading read(T sample, Function<T, List<String>> texts) {
        return read("Toy", sample, texts);
    }

    /** What is read of a preset of this name that sets these texts, each in a paragraph of its own. */
    @SuppressWarnings("unchecked")
    private static <T> InvoiceProposalReading read(String name, T sample, Function<T, List<String>> texts) {
        DocumentTemplate<Object> template = new DocumentTemplate<>() {
            @Override
            public String id() {
                return "toy";
            }

            @Override
            public String displayName() {
                return "Toy";
            }

            @Override
            public void compose(DocumentSession session, Object data) {
                List<String> drawn = texts.apply((T) data);
                PageFlowBuilder page = session.pageFlow();
                drawn.stream().filter(text -> !text.isEmpty()).forEach(page::addParagraph);
                page.build();
            }
        };
        return InvoiceProposalReading.of(List.of(new PresetDocument(name, sample, template, data -> data, 20)), 2);
    }
}
