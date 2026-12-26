package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.ShippedPresetLayoutSnapshotCoverageTest;
import com.demcha.compose.document.templates.data.FieldSurvey.Task;
import com.demcha.compose.document.templates.data.OwnContent.Emptied;
import com.demcha.compose.document.templates.data.OwnContentDecisions.Defect;
import com.demcha.compose.document.templates.data.OwnContentDecisions.InPlace;
import com.demcha.compose.document.templates.data.OwnContentDecisions.Own;
import com.demcha.compose.document.templates.data.PresetDocument.Refused;
import com.demcha.compose.document.templates.data.RecordFields.Field;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.demcha.compose.document.templates.data.InvoiceProposalFieldsTest.assertSame;
import static com.demcha.compose.document.templates.data.OwnContentDecisions.NOTHING;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * The page says what the author gave: every word and every picture on it is the author's or stands on a list of
 * the preset's own, and an empty field puts nothing on the page.
 *
 * <p>Each shipped preset draws its sample with a mark in the place of every text and number, and what is left when
 * the marks are taken away is the preset's own ({@link OwnContent}). It is drawn once more with a mark also in what
 * the sample leaves blank, and once with links and payment details that no preset can know. Then every field is
 * emptied alone, of the rows of a list those of the first and the last, and everything at once. All of it is compared
 * with {@link OwnContentDecisions} both ways: what is not listed fails, and so does an entry that is no longer true.
 * The lists record what the presets do today. That a word or a picture is listed does not mean that anybody decided it
 * may stay.</p>
 *
 * <p>What this does not see:</p>
 * <ul>
 *   <li>whether an own word or picture is a claim or a label. The lists tell them apart, and only a reader can
 *       check it;</li>
 *   <li>whether a picture fits the value it stands beside, other than the sign of LinkedIn and the pictures over the
 *       payment's details;</li>
 *   <li>a picture other than those, drawn only beside a link the sample does not have, as the globe of OrangeOps and
 *       TerracottaRail;</li>
 *   <li>that a heading listed for what it also stands over is mended, where the sample does not have that: see the
 *       comment at {@code EDUCATION} in {@link OwnContentDecisions#WORD_DEFECTS};</li>
 *   <li>what comes in the place of a value in a row between the first and the last;</li>
 *   <li>how often a word or a picture of the preset's own is on the page, and where: the same word in a second
 *       place passes;</li>
 *   <li>what a preset prints only for some values, a zero, a negative number or a word it knows, as {@code £} for
 *       {@code GBP}, or only for a section its sample has not or a list of another length;</li>
 *   <li>what comes only when two fields are empty together and the others are not, and the headings that stand over
 *       one row in which everything is empty;</li>
 *   <li>a value of the author's that is printed in the place of another one, and a heading of the author's, over a
 *       list, a column or a section, that is printed over nothing. Only the captions of single values are looked for;</li>
 *   <li>a word of the preset's own that is equal to a value no mark stands in, an icon's name, a link's address
 *       and the fields of {@link OwnContentDecisions#WITHOUT_A_MARK}, and a number that is equal to a mark;</li>
 *   <li>what comes only with an icon, a picture, a link's address, a flag or a level that the sample leaves out;</li>
 *   <li>what a preset draws with its options set otherwise than {@code create()} has them;</li>
 *   <li>a path more or less in a drawing that comes from no file: all paths of one place are one picture;</li>
 *   <li>the signs {@value OwnContent#SEPARATORS} where they stand alone or beside a value. A minus is seen
 *       close before a number or the sign of its currency, and brackets close round them. One with a space, a letter or
 *       more words between is not, nor one behind a letter or a digit or after the number, nor that a number of the
 *       author's has lost its own;</li>
 *   <li>one word of a listed phrase that is left alone in a document with everything empty;</li>
 *   <li>where a link leads and what a QR code says;</li>
 *   <li>rules, panels, bars, bullets, dots of a rating, and what else {@link PageContent} does not take for a
 *       picture. A skill or a language without a level is not tried: MidnightNavy draws it with the lowest one, by its
 *       code;</li>
 *   <li>the document's title, author and bookmarks, which are not on the page.</li>
 * </ul>
 */
class OwnContentTest {

    /**
     * What a preset does.
     *
     * @param words      its own words
     * @param pictures   its own pictures
     * @param inPlace    the empty fields and what comes in their place
     * @param captions   the author's captions over an empty value
     * @param refused    the fields that may not be empty, each with what is said
     * @param unmarked   the fields its marks could not stand in
     * @param stays      the listed words and pictures that stay when what they stand for is empty
     * @param needsField the words and pictures listed for nothing that go with a field
     * @param left       what is left of a document with everything empty, and is not listed
     * @param whatever   the pictures that name a value and are drawn whatever it is
     */
    private record Read(Set<String> words, Set<String> pictures, Set<String> inPlace, Set<String> captions,
                        Map<String, String> refused, Set<String> unmarked, Set<String> stays, Set<String> needsField,
                        Set<String> left, Set<String> whatever) {
    }

    private static final List<Own> ALL_WORDS = with(OwnContentDecisions.WORDS, OwnContentDecisions.WORD_DEFECTS);
    private static final List<Own> ALL_PICTURES = with(OwnContentDecisions.PICTURES, OwnContentDecisions.PICTURE_DEFECTS);
    private static final List<InPlace> ALL_IN_PLACE = Stream.of(OwnContentDecisions.IN_PLACE_OF_A_VALUE,
            OwnContentDecisions.NUMBERS_BY_PLACE).flatMap(List::stream).toList();

    private static final Map<String, Read> READ = new TreeMap<>();

    @BeforeAll
    static void readEveryPreset() {
        List<PresetDocument> presets = new ArrayList<>(CvLetterReceiptRotaFieldsTest.documents().values());
        InvoiceProposalDecisions.SAMPLES.forEach((preset, sample) -> presets.add(PresetDocument.of(preset, sample)));
        List<Task<Read>> tasks = presets.stream().map(preset -> new Task<>(preset.name(), () -> read(preset))).toList();
        List<Read> read = PresetDocument.withRefusalsUnlogged(
                () -> FieldSurvey.onThreads(Runtime.getRuntime().availableProcessors(), tasks));
        for (int i = 0; i < read.size(); i++) {
            READ.put(tasks.get(i).about(), read.get(i));
        }
    }

    @Test
    void everyShippedPresetIsRead() throws IOException {
        assertThat(READ.keySet()).describedAs("the presets with a sample document, against those that ship: name the sample in "
                        + "InvoiceProposalDecisions.SAMPLES or CvLetterReceiptRotaDecisions.SAMPLES")
                .isEqualTo(ShippedPresetLayoutSnapshotCoverageTest.shippedPresets().stream()
                        .map(preset -> preset.replaceAll(".*/", "")).collect(Collectors.toCollection(TreeSet::new)));
    }

    @Test
    void theWordsThatAreNotTheAuthorsAreListed() {
        assertSame(found(Read::words), entries(ALL_WORDS, Own::presets, Own::what),
                "words on the page that the author did not give. Take them off the page; until then they stand in "
                        + "OwnContentDecisions.WORD_DEFECTS, or in OwnContentDecisions.WORDS as a label nobody has decided on. "
                        + "Words that claim anything are a defect",
                "listed words that are not on the page any more. Take them off OwnContentDecisions.WORDS or WORD_DEFECTS");
    }

    @Test
    void thePicturesThatAreNotTheAuthorsAreListed() {
        assertSame(found(Read::pictures), entries(ALL_PICTURES, Own::presets, Own::what),
                "a picture on the page that the author did not give and no field names. Take it off the page; until then it "
                        + "stands in OwnContentDecisions.PICTURE_DEFECTS, or in OwnContentDecisions.PICTURES as an ornament nobody "
                        + "has decided on. A picture that claims anything is a defect",
                "a listed picture that is not on the page any more. Take it off OwnContentDecisions.PICTURES or PICTURE_DEFECTS");
    }

    @Test
    void whatStandsForAValueGoesWithIt() {
        List<Own> stay = Stream.of(OwnContentDecisions.WORD_DEFECTS, OwnContentDecisions.PICTURE_DEFECTS)
                .flatMap(List::stream).filter(Defect::stays).map(Defect::own).toList();

        assertSame(found(Read::stays), entries(stay, Own::presets, OwnContentTest::forWhat),
                "the author left the value empty, and the preset's own words or picture for it are still on the page. Take "
                        + "them away with it; until then they are a defect that stays, in OwnContentDecisions.WORD_DEFECTS or "
                        + "PICTURE_DEFECTS",
                "a listed defect that is mended: it goes with its value now. It is no defect that stays any more: take "
                        + "it off OwnContentDecisions.WORD_DEFECTS or PICTURE_DEFECTS and, where it is still drawn with a value, "
                        + "list it with own(...) in OwnContentDecisions.WORDS or PICTURES, or with defect(...) where it claims "
                        + "anything");
    }

    @Test
    void thePicturesThatDoNotLookAtTheirValueAreListed() {
        List<Own> whatever = OwnContentDecisions.PICTURE_DEFECTS.stream()
                .filter(defect -> Set.of(OwnContentDecisions.LINKEDIN, OwnContentDecisions.BY_ITS_PLACE).contains(defect.cause()))
                .map(Defect::own).toList();

        assertSame(found(Read::whatever), entries(whatever, Own::presets, Own::what),
                "a picture says what stands beside it and is drawn whatever that is. Draw it for what it names; until then it is "
                        + "a defect in OwnContentDecisions.PICTURE_DEFECTS, with the cause LINKEDIN or BY_ITS_PLACE",
                "a listed defect that is mended: the picture looks at the value now. It has another cause or none, in "
                        + "OwnContentDecisions.PICTURE_DEFECTS");
    }

    @Test
    void whatIsListedForNothingGoesWithNoField() {
        assertThat(found(Read::needsField)).describedAs("words or a picture listed for NOTHING, and a field they go with: name "
                + "the field in OwnContentDecisions").isEmpty();
    }

    @Test
    void anEmptyFieldPutsNothingOnThePageOrIsListed() {
        assertSame(found(Read::inPlace), entries(ALL_IN_PLACE, InPlace::presets, entry -> entry.field() + ": " + entry.shows()),
                "the author left the field empty, and this came in its place. The number of a row by its place is not decided "
                        + "and stands in OwnContentDecisions.NUMBERS_BY_PLACE. Anything else is a defect, and until it is mended "
                        + "it stands in OwnContentDecisions.IN_PLACE_OF_A_VALUE",
                "listed, and it does not come any more when the field is empty. Take it off "
                        + "OwnContentDecisions.IN_PLACE_OF_A_VALUE or NUMBERS_BY_PLACE");
    }

    @Test
    void theCaptionsOverAnEmptyValueAreListed() {
        assertSame(found(Read::captions), entries(OwnContentDecisions.CAPTIONS_OVER_NOTHING, OwnContentDecisions.Caption::presets,
                        entry -> entry.caption() + " over " + entry.value()),
                "the author's caption is printed over a value they left empty, and OwnContentDecisions.CAPTIONS_OVER_NOTHING "
                        + "does not name it",
                "a listed caption that goes with its value now. Take it off OwnContentDecisions.CAPTIONS_OVER_NOTHING");
    }

    @Test
    void theFieldsThatMayNotBeEmptyAreListed() {
        assertSame(found(read -> read.refused().entrySet().stream().map(field -> field.getKey() + ": " + field.getValue()).toList()),
                entries(OwnContentDecisions.REFUSALS, FieldDecisions.Refusal::presets, entry -> entry.field() + ": " + entry.message()),
                "there is no document when this field is empty, so nothing is known of what would come in its place. Draw it "
                        + "without the value, or name the refusal in OwnContentDecisions.REFUSALS",
                "a listed refusal that is not made any more, or says something else: OwnContentDecisions.REFUSALS");
    }

    @Test
    void theFieldsWithoutAMarkAreListed() {
        Set<String> listed = new TreeSet<>();
        OwnContentDecisions.WITHOUT_A_MARK.forEach((preset, fields) -> fields.forEach(field -> listed.add(preset + " " + field)));

        assertSame(found(Read::unmarked), listed,
                "the preset refuses the mark in this field, so its own words that are equal to the value are not told: name "
                        + "the field in OwnContentDecisions.WITHOUT_A_MARK",
                "a listed field that has a mark now. Take it off OwnContentDecisions.WITHOUT_A_MARK");
    }

    @Test
    void aDocumentWithEverythingEmptyHasOnlyWhatIsListed() {
        assertThat(found(Read::left)).describedAs("what is on the page when the author left everything empty that may be, and is "
                + "neither among the preset's own words and pictures nor among what comes in the place of a value: "
                + "OwnContentDecisions.WORDS, WORD_DEFECTS, PICTURES, PICTURE_DEFECTS, IN_PLACE_OF_A_VALUE and "
                + "NUMBERS_BY_PLACE").isEmpty();
    }

    @Test
    void everyWordAndEveryPictureIsListedOnce() {
        for (List<Own> list : List.of(ALL_WORDS, ALL_PICTURES)) {
            assertThat(list.stream().flatMap(own -> own.presets().stream().map(preset -> preset + " " + forWhat(own))))
                    .describedAs("the entries of OwnContentDecisions, undecided and defects: each stands in one list, once")
                    .doesNotHaveDuplicates();
        }
    }

    /** Some data to print, with a number the author did not give. */
    private record Bill(String name, String date, BigDecimal price, BigDecimal tax, int line) {
    }

    @Test
    void onlyAValueOfTheDataIsTakenForTheAuthors() {
        Bill bill = new Bill("Ada Bergmann", "2 May 2026", new BigDecimal("1234.50"), new BigDecimal("0.00"), 1);
        SoftAssertions all = new SoftAssertions();

        Stream.of("ADA BERGMANN", "A D A  B E R G M A N N", "• 1,234.50 —", "2 May 2026 · Ada Bergmann", "01", "1")
                .forEach(given -> all.assertThat(OwnContent.own(given, bill)).describedAs(given).isEmpty());
        Map.of("TOTAL DUE 0.00", "TOTAL DUE 0.00", "TOTAL DUE 1,234.50", "TOTAL DUE", "£1,234.50", "£", "1,234.50 EUR", "EUR",
                        "1,234.5", "1,234.5", "31,234.50", "31,234.50", "3 May 2026", "3 May 2026", "02", "02",
                        "Dr Ada Bergmann", "Dr", "Ada Bergmannova", "Ada Bergmannova")
                .forEach((text, own) -> all.assertThat(OwnContent.own(text, bill)).describedAs(text).containsExactly(own));
        // The same digits, and another number.
        Map.of("123.450", "123.450", "12,345.0", "12,345.0", "-1,234.50", "1,234.50", "(1,234.50)", "1,234.50",
                        "–1,234.50", "1,234.50", "-£1,234.50", "£1,234.50", "(£1,234.50)", "£1,234.50")
                .forEach((text, own) -> all.assertThat(OwnContent.own(text, bill)).describedAs(text).containsExactly(own));
        all.assertAll();
    }

    private static Read read(PresetDocument preset) throws Refused {
        OwnContent content = OwnContent.of(preset);
        OwnContent full = OwnContent.withTheBlanksFilled(preset);
        List<Own> words = of(ALL_WORDS, preset);
        List<Own> drawn = of(ALL_PICTURES, preset);
        Object unknown = withWhatNoPresetKnows(content.data());
        PageContent beside = preset.content(unknown);
        Read read = new Read(new TreeSet<>(), new TreeSet<>(), new TreeSet<>(), new TreeSet<>(), new TreeMap<>(),
                new TreeSet<>(), new TreeSet<>(), new TreeSet<>(), new TreeSet<>(),
                whateverIsThere(preset, unknown, beside.pictures()));
        // A link the preset does not know may get a sign made of letters.
        beside.texts().forEach(text -> read.words().addAll(OwnContent.own(text, unknown)));
        for (OwnContent one : List.of(content, full)) {
            read.words().addAll(one.words());
            read.pictures().addAll(one.pictures());
            read.unmarked().addAll(one.unmarked());
            // What the sample leaves blank is emptied in the other document.
            one.fields(field -> one == content || !content.has(field))
                    .forEach(field -> note(read, field.name(), one.emptied(field), Stream.concat(words.stream(), drawn.stream())
                            .filter(own -> own.standsFor().equals(NOTHING)).toList()));
        }
        for (List<Own> listed : List.of(words, drawn)) {
            for (Own own : listed) {
                if (!own.standsFor().equals(NOTHING) && !content.has(own.standsFor()) && !full.has(own.standsFor())) {
                    throw new IllegalStateException(preset.name() + " has no " + own.standsFor() + ", which OwnContentDecisions "
                            + "names for " + own.what());
                }
                // In the document that has both what is listed and what it stands for.
                OwnContent there = Stream.of(content, full)
                        .filter(one -> one.has(own.standsFor()) && allOf(one, own).contains(own.what()))
                        .findFirst().orElse(content);
                if (stays(there, own, listed)) {
                    read.stays().add(forWhat(own));
                }
            }
        }
        for (boolean withRows : new boolean[] {false, true}) {
            OwnContent.Left left = content.bare(withRows);
            left.kept().stream().filter(what -> what.endsWith("[]") && content.emptied(what).refusal() != null)
                    .forEach(list -> read.refused().put(list, said(content.emptied(list))));
            left.kept().stream().filter(what -> !read.refused().containsKey(what))
                    .forEach(what -> read.left().add(what + ", which may be empty alone and not with everything"));
            // Without rows nothing is there for a value but what stays, and what stands for one that may not be empty.
            // With one empty row its headings are there too.
            Set<String> listed = Stream.concat(Stream.concat(words.stream(), drawn.stream())
                                    .filter(own -> withRows || own.standsFor().equals(NOTHING) || read.stays().contains(forWhat(own))
                                            || content.has(own.standsFor()) && content.emptied(own.standsFor()).refusal() != null)
                                    .map(Own::what),
                            ALL_IN_PLACE.stream().filter(entry -> entry.presets().contains(preset.name())).map(InPlace::shows))
                    // A price has no sign before it where the currency is empty too.
                    .flatMap(what -> Stream.concat(Stream.of(what, what.replaceFirst("^\\p{Sc}", "")), Stream.of(what.split(" "))))
                    .collect(Collectors.toSet());
            Stream.concat(left.words().stream(), left.pictures().stream()).filter(what -> !listed.contains(what))
                    .forEach(read.left()::add);
        }
        return read;
    }

    /** Notes what an empty field changes on the page, and which of the words and pictures listed for nothing go with it. */
    private static void note(Read read, String field, Emptied emptied, List<Own> forNothing) {
        if (emptied.refusal() != null) {
            read.refused().put(field, said(emptied));
            return;
        }
        if (!emptied.words().isEmpty()) {
            read.inPlace().add(field + ": " + emptied.words());
        }
        emptied.pictures().forEach(picture -> read.inPlace().add(field + ": " + picture));
        emptied.captions().forEach(caption -> read.captions().add(caption + " over " + field));
        forNothing.stream().filter(own -> ALL_PICTURES.contains(own) ? emptied.picturesGone().contains(own.what())
                        : isGone(own, emptied.wordsGone(), 1))
                .forEach(own -> read.needsField().add(own.what() + ": " + field));
    }

    /** The data with links and payment details that no preset can know. */
    private static Object withWhatNoPresetKnows(Object data) {
        Object unknown = data;
        for (Field field : RecordFields.ofEveryElement(data)) {
            if (Set.of("identity.links[].label", "payment.fields[].label", "payment.fields[].value").contains(field.name())) {
                unknown = RecordFields.with(unknown, field, "Qxv");
            } else if (field.name().equals("identity.links[].url")) {
                unknown = RecordFields.with(unknown, field, "https://qxv.test/");
            }
        }
        return unknown;
    }

    /**
     * The pictures that name what they stand beside and do not look at it: of those drawn beside what no preset can
     * know, the sign of LinkedIn and the ones over the payment's details.
     */
    private static Set<String> whateverIsThere(PresetDocument preset, Object unknown, List<String> drawn) throws Refused {
        Set<String> whatever = drawn.stream().filter(picture -> picture.startsWith("linkedin."))
                .collect(Collectors.toCollection(TreeSet::new));
        for (RecordFields.ListField list : RecordFields.listsOf(unknown)) {
            if (list.rows().equals("payment.fields[]")) {
                whatever.addAll(OwnContent.less(drawn, preset.content(RecordFields.withList(unknown, list, List.of())).pictures()));
            }
        }
        return whatever;
    }

    /** What the author is told, without the exception's name, the token's neighbours and the numbers of this sample. */
    private static String said(Emptied refused) {
        return refused.refusal().replaceFirst("^\\w+Exception: ", "").replaceFirst("(''|blank)\\. .*", "$1")
                .replaceFirst(".*(needs exactly one header per column);.*", "$1");
    }

    /**
     * Whether an entry is still there when what it stands for is empty. The same words may stand for several values,
     * and then each has its share of them. A value that may not be empty is told by the refusals, and an entry that is
     * not on the page at all by the lists of the words and the pictures.
     */
    private static boolean stays(OwnContent content, Own own, List<Own> listed) {
        List<String> there = allOf(content, own);
        if (own.standsFor().equals(NOTHING) || !there.contains(own.what())) {
            return false;
        }
        Emptied emptied = content.emptied(own.standsFor());
        long share = Math.max(1, there.stream().filter(own.what()::equals).count()
                / listed.stream().filter(other -> other.what().equals(own.what())).count());
        boolean gone = ALL_PICTURES.contains(own)
                ? emptied.picturesGone().stream().filter(own.what()::equals).count() >= share
                : isGone(own, emptied.wordsGone(), share);
        return emptied.refusal() == null && !gone;
    }

    /** The preset's own words on the page for a word on the lists, and the pictures for a picture. */
    private static List<String> allOf(OwnContent content, Own own) {
        return ALL_PICTURES.contains(own) ? content.pictures() : content.words();
    }

    private static boolean isGone(Own words, List<String> gone, long times) {
        return Stream.of(words.what().split(" ")).allMatch(word -> gone.stream().filter(word::equals).count() >= times);
    }

    private static String forWhat(Own own) {
        return own.what() + " for " + own.standsFor();
    }

    private static List<Own> with(List<Own> undecided, List<Defect> defects) {
        return Stream.concat(undecided.stream(), defects.stream().map(Defect::own)).toList();
    }

    private static List<Own> of(List<Own> entries, PresetDocument preset) {
        return entries.stream().filter(own -> own.presets().contains(preset.name())).toList();
    }

    /** What the presets do, each with the preset's name before it. */
    private static Set<String> found(Function<Read, Collection<String>> what) {
        Set<String> found = new TreeSet<>();
        READ.forEach((preset, read) -> what.apply(read).forEach(one -> found.add(preset + " " + one)));
        return found;
    }

    /** A list's entries, one for each preset. */
    private static <T> Set<String> entries(List<T> list, Function<T, List<String>> presets, Function<T, String> what) {
        Set<String> entries = new TreeSet<>();
        list.forEach(entry -> presets.apply(entry).forEach(preset -> entries.add(preset + " " + what.apply(entry))));
        return entries;
    }
}
