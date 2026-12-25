package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.image.DocumentImageData;
import com.demcha.compose.document.node.DocumentLinkOptions;
import com.demcha.compose.document.templates.api.DocumentTemplate;
import com.demcha.compose.document.templates.cv.data.CvDocument;
import com.demcha.compose.document.templates.cv.data.CvIdentity;
import com.demcha.compose.document.templates.cv.data.ParagraphSection;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** What the reading says of a preset made for the case: one that refuses, drops or fails on purpose. */
class PresetReadingTest {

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

    /** A toy's text that starts with this is not set: the rest of it is the address of a link. */
    private static final String LINK = "opens ";

    private static final Letter LETTER = new Letter("Title", "ab", new Note("Text", "Aside"), List.of("one", "two"));

    @Test
    void aFieldNoMarkWasDrawnInIsToldFromOneThatTakesAShorterMark() {
        PresetReading reading = read(LETTER, letter -> {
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
        PresetReading takesTheMarkOfItsOwnDocument = read(LETTER, letter -> {
            refuseIf(!letter.code().equals("ab") && !letter.code().equals("QZVKX"), "code is a little too wide");
            return everyText(letter);
        });
        PresetReading takesTheOther = read(LETTER, letter -> {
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
        PresetReading reading = read(LETTER, letter -> {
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

        PresetReading noLogoOnly = read(sheet, drawn ->
                List.of(drawn.brand().name(), drawn.brand().logo() == null ? tagline.apply(drawn) : ""));
        PresetReading logoOnly = read(sheet, drawn ->
                List.of(drawn.brand().name(), drawn.brand().logo() != null ? tagline.apply(drawn) : ""));
        PresetReading never = read(sheet, drawn -> List.of(drawn.brand().name()));
        PresetReading besideOthersOnly = read(sheet, drawn ->
                List.of(drawn.brand().name(), drawn.brand().logo() != own ? tagline.apply(drawn) : ""));

        assertThat(noLogoOnly.lost()).containsExactly("Toy brand.logo", "Toy brand.tagline [with a logo]");
        assertThat(logoOnly.lost()).containsExactly("Toy brand.logo", "Toy brand.tagline [with no logo]");
        assertThat(never.lost()).containsExactly("Toy brand.logo", "Toy brand.tagline");
        assertThat(besideOthersOnly.unread()).containsOnlyKeys("Toy brand.tagline");
    }

    @Test
    void aFieldLostInTheSampleStaysLostWhereItsFilledNeighboursAreRefused() {
        Letter blank = new Letter("Title", "ab", new Note("", ""), List.of("one", "two"));

        PresetReading reading = read(blank, letter -> {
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
        PresetReading reading = read(new Fixed("Title", "own"), fixed -> List.of(fixed.title(), fixed.kind()));

        assertThat(reading.unread()).containsOnlyKeys("Toy kind");
    }

    @Test
    void everyNumberOfRowsAListIsRefusedWithIsNoted() {
        PresetReading twelve = read(LETTER, letter -> {
            refuseIf(letter.rows().size() > 12, "too many rows");
            return everyText(letter);
        });
        PresetReading two = read(LETTER, letter -> {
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
        PresetReading reading = read(LETTER, letter -> {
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

        PresetReading printed = read("ObsidianInvoice", bill, valueOnly);
        PresetReading refused = read("ObsidianInvoice", bill, drawn -> {
            refuseIf(!drawn.billTo().email().equals("mail"), "unknown address");
            return valueOnly.apply(drawn);
        });

        assertThat(printed.exempt()).containsExactly("ObsidianInvoice billTo.emailLabel");
        assertThat(refused.lost()).containsExactly("ObsidianInvoice billTo.emailLabel");
        assertThat(refused.exempt()).isEmpty();
    }

    @Test
    void aListCutShortIsLostAfterItsLastRow() {
        PresetReading reading = read(LETTER, letter -> {
            List<String> texts = everyText(letter);
            return texts.subList(0, Math.min(texts.size(), 4 + 7));
        });

        assertThat(reading.lost()).containsExactly("Toy rows[] [after row 7]");
    }

    @Test
    void aLossInTheSamplesLastRowIsNotHiddenByTheRowAfterWhichTheListIsCut() {
        record Row(String what, String when) {
        }
        record Sheet(String title, List<Row> rows) {
        }
        Sheet sheet = new Sheet("Title", List.of(new Row("one", "1 May"), new Row("two", "2 May")));
        PresetReading oneField = read(sheet, drawn -> {
            List<String> texts = new ArrayList<>(List.of(drawn.title()));
            for (int row = 0; row < Math.min(drawn.rows().size(), 7); row++) {
                texts.add(drawn.rows().get(row).what());
                texts.add(row == 1 ? "" : drawn.rows().get(row).when());
            }
            return texts;
        });
        PresetReading theRow = read(LETTER, letter -> {
            List<String> texts = everyText(letter);
            return texts.subList(0, letter.rows().size() == 2 ? 5 : Math.min(texts.size(), 4 + 7));
        });

        assertThat(oneField.lost()).containsExactly("Toy rows[] [after row 7]", "Toy rows[].when");
        assertThat(theRow.lost()).containsExactly("Toy rows[] [after row 7]", "Toy rows[] [in the sample's last row]");
    }

    @Test
    void aLostLastRowIsNotHiddenWhereTheListIsDrawnWithFewerRowsOrCountedOnly() {
        Letter six = new Letter("Title", "ab", new Note("Text", "Aside"), List.of("1", "2", "3", "4", "5", "6"));
        PresetReading fiveDrawn = read(six, letter -> {
            refuseIf(letter.rows().size() > 6, "too many rows");
            return everyText(letter).subList(0, 4 + Math.min(5, letter.rows().size()));
        });
        PresetReading oneOfMany = read(new Letter("Title", "ab", new Note("Text", "Aside"), List.of("1", "2", "3")), letter -> {
            int rows = letter.rows().size();
            return everyText(letter).subList(0, 4 + (rows > 5 ? 1 : Math.min(rows, 2)));
        });
        PresetReading cutBeforeIt = read(six, letter -> everyText(letter).subList(0, Math.min(4 + 5, 4 + letter.rows().size())));

        assertThat(fiveDrawn.lost()).containsExactly("Toy rows[] [in the sample's last row]");
        assertThat(oneOfMany.lost()).contains("Toy rows[] [1 of 40 rows left]", "Toy rows[] [in the sample's last row]");
        assertThat(cutBeforeIt.lost()).containsExactly("Toy rows[] [after row 5]");
    }

    @Test
    void rowsLostOnlyWhereThereAreManyAreCounted() {
        PresetReading none = read(LETTER, letter -> letter.rows().size() > 5 ? everyText(letter).subList(0, 4) : everyText(letter));
        PresetReading some = read(LETTER, letter -> letter.rows().size() > 12 ? everyText(letter).subList(0, 4 + 7) : everyText(letter));

        assertThat(none.lost()).containsExactly("Toy rows[] [0 of 12 rows left]", "Toy rows[] [0 of 40 rows left]");
        assertThat(some.lost()).containsExactly("Toy rows[] [7 of 40 rows left]");
    }

    @Test
    void aFewLostRowsAreNamedByTheirNumbers() {
        PresetReading two = read(LETTER, letter -> {
            List<String> texts = new ArrayList<>(everyText(letter));
            if (letter.rows().size() > 12) {
                texts.set(4 + 2, "");
                texts.set(4 + 6, "");
            }
            return texts;
        });

        assertThat(two.lost()).containsExactly("Toy rows[] [rows [3, 7] of 40]");
    }

    @Test
    void aFieldOfACvLostInOneSectionIsNamedWithTheSectionAndOneLostInAllIsNot() {
        CvDocument cv = CvDocument.builder().identity(CvIdentity.builder().name("Ann", "Lee")
                        .contact("1", "a@b.test", "Town").build())
                .section(new ParagraphSection("First", "one")).section(new ParagraphSection("Second", "two")).build();
        Function<CvDocument, Stream<ParagraphSection>> sections = drawn -> drawn.sections().stream().map(ParagraphSection.class::cast);

        PresetReading first = read(cv, drawn -> sections.apply(drawn).skip(1).map(ParagraphSection::body).toList());
        PresetReading never = read(cv, drawn -> sections.apply(drawn).map(ParagraphSection::title).toList());

        assertThat(first.lost()).contains("Toy placements[].section.body [in FIRST]", "Toy placements[].section.title")
                .doesNotContain("Toy placements[].section.body", "Toy placements[].section.body [in SECOND]");
        assertThat(never.lost()).contains("Toy placements[].section.body");
    }

    @Test
    void anAddressIsLookedForAsAnAddressAndAWordOfATitleAfterTheTitle() {
        Letter letter = new Letter("Title", "https://own.test/", new Note("Text", "Aside"), List.of("one", "two"));
        PresetDocument toy = toy("Toy", letter, drawn -> List.of(
                drawn.code().startsWith("https://") ? drawn.code() : "",
                drawn.title().startsWith("Title") ? drawn.title() : ""));
        Set<String> plain = PresetReading.of(List.of(toy), InvoiceProposalDecisions.LISTS, 2).lost();
        Set<String> written = PresetReading.of(List.of(toy.with(Map.of("code", PresetDocument.MarkedAs.ADDRESS,
                "title", PresetDocument.MarkedAs.AFTER_ITS_WORDS), List.of())), InvoiceProposalDecisions.LISTS, 2).lost();

        assertThat(plain).contains("Toy code", "Toy title");
        assertThat(written).contains("Toy note.text").doesNotContain("Toy code", "Toy title");
    }

    @Test
    void aTextThatIsOnlyInALinksAddressIsLostAndAnAddressThereIsNot() {
        Letter letter = new Letter("Title", "https://own.test/", new Note("Text", "Aside"), List.of("one", "two"));
        Function<Letter, List<String>> linked = drawn -> List.of(LINK + "https://b.test/?to=" + drawn.code(), drawn.note().text(),
                LINK + "mailto:" + drawn.title() + "@b.test", LINK + "https://" + drawn.note().aside() + ".test/", drawn.note().aside(),
                LINK + "https://b.test/" + drawn.rows().get(0), LINK + "https://b.test/" + drawn.rows().get(drawn.rows().size() - 1));
        PresetDocument toy = toy("Toy", letter, linked).with(Map.of("code", PresetDocument.MarkedAs.ADDRESS), List.of());
        PresetReading reading = PresetReading.of(List.of(toy), InvoiceProposalDecisions.LISTS, 2);
        PresetReading unlisted = read(letter, linked);

        assertThat(reading.lost()).containsExactly("Toy rows[]", "Toy title");
        assertThat(reading.unseen()).containsExactly("Toy code");
        assertThat(unlisted.lost()).as("with no field said to be an address").containsExactly("Toy code", "Toy rows[]", "Toy title");
        assertThat(unlisted.unseen()).isEmpty();
    }

    @Test
    void anAddressAmongTheWordsIsNotUnseenThoughALinkOpensItToo() {
        Letter letter = new Letter("Title", "https://own.test/", new Note("Text", "Aside"), List.of("one", "two"));
        PresetDocument toy = toy("Toy", letter, drawn -> Stream.concat(everyText(drawn).stream(), Stream.of(LINK + drawn.code())).toList());

        PresetReading reading = PresetReading.of(List.of(toy.with(Map.of("code", PresetDocument.MarkedAs.ADDRESS), List.of())),
                InvoiceProposalDecisions.LISTS, 2);

        assertThat(reading.lost()).isEmpty();
        assertThat(reading.unseen()).isEmpty();
    }

    @Test
    void aListWithNoPrintedTextThatIsNotListedIsUnread() {
        PresetReading reading = read(LETTER, letter -> everyText(letter).subList(0, 4));

        assertThat(reading.lost()).containsExactly("Toy rows[]");
        assertThat(reading.unread()).containsOnlyKeys("Toy rows[]");
    }

    @Test
    void aListedLossDoesNotExcuseAListWhoseLastRowIsPrinted() {
        FieldDecisions.Lists listed = new FieldDecisions.Lists("Toys", Map.of(), Set.of(), Map.of(), List.of(),
                List.of(FieldDecisions.loss("rows[]", "never read", List.of("Toy"))), List.of());

        PresetReading noRow = PresetReading.of(List.of(toy("Toy", LETTER, letter -> everyText(letter).subList(0, 4))), listed, 2);
        PresetReading lastRow = PresetReading.of(List.of(toy("Toy", LETTER, letter -> {
            List<String> texts = new ArrayList<>(everyText(letter));
            texts.set(4, "");
            return texts;
        })), listed, 2);

        assertThat(noRow.unread()).isEmpty();
        assertThat(lastRow.unread()).containsOnlyKeys("Toy rows[]");
    }

    @Test
    void aSampleThatSaysWhatTheMarksAreToldByIsUnread() {
        Letter letters = new Letter("QZ Ltd", "ab", new Note("Text", "Aside"), List.of("one", "two"));
        Letter digits = new Letter("Title", "ab", new Note("Text", "12.97"), List.of("one", "two"));

        assertThat(read(LETTER, PresetReadingTest::everyText).unread()).as("a sample without them").isEmpty();
        assertThat(read(letters, PresetReadingTest::everyText).unread()).containsOnlyKeys("Toy");
        assertThat(read(digits, PresetReadingTest::everyText).unread()).containsOnlyKeys("Toy");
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

    private static <T> PresetReading read(T sample, Function<T, List<String>> texts) {
        return read("Toy", sample, texts);
    }

    /** What is read of a preset of this name that sets these texts. */
    private static <T> PresetReading read(String name, T sample, Function<T, List<String>> texts) {
        return PresetReading.of(List.of(toy(name, sample, texts)), InvoiceProposalDecisions.LISTS, 2);
    }

    /**
     * A preset of this name that sets these texts, each in a paragraph of its own. One that starts with
     * {@link #LINK} is the address a paragraph of other words opens.
     */
    @SuppressWarnings("unchecked")
    private static <T> PresetDocument toy(String name, T sample, Function<T, List<String>> texts) {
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
                drawn.stream().filter(text -> !text.isEmpty()).forEach(text -> page.addParagraph(paragraph -> {
                    if (text.startsWith(LINK)) {
                        paragraph.text("here").link(new DocumentLinkOptions(text.substring(LINK.length())));
                    } else {
                        paragraph.text(text);
                    }
                }));
                page.build();
            }
        };
        return new PresetDocument(name, sample, template, data -> data, 20);
    }
}
