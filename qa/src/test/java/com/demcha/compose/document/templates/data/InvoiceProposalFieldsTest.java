package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.ShippedPresetLayoutSnapshotCoverageTest;
import com.demcha.compose.document.templates.data.FieldDecisions.Exempt;
import com.demcha.compose.document.templates.data.FieldDecisions.Exemption;
import com.demcha.compose.document.templates.data.FieldDecisions.Lists;
import com.demcha.compose.document.templates.data.FieldDecisions.Loss;
import com.demcha.compose.document.templates.data.FieldDecisions.Refusal;
import com.demcha.compose.document.templates.data.InvoiceProposalDecisions.NamedInWords;
import com.demcha.compose.document.templates.data.RecordFields.Field;
import com.demcha.compose.document.templates.data.RecordFields.ListField;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every field of an invoice's or a proposal's data is printed by every preset that takes it, or is
 * on a list that says why not.
 *
 * <p>The presets come from the scan of the shipped sources, the fields from the data's own records, so
 * a new preset fails until it has a sample document, and a new field is checked, or fails for want of a
 * decision, without anyone adding it here. Each text and number is given a mark of its own and the mark
 * is looked for in the drawn PDF ({@link FieldSurvey}); pictures are looked for among the page's pixels
 * and line numbers among its numbers. A list whose rows print a text is drawn with forty rows, or with
 * twelve, five or as many as the sample has where the preset refuses more, and each refusal is noted
 * ({@link PresetReading}). What is not found is compared with {@link InvoiceProposalDecisions}
 * both ways: a loss that is not listed fails, and so does a listed one that is gone.</p>
 *
 * <p>What this does not see:</p>
 * <ul>
 *   <li>a field that is printed only when another one is filled. It passes when it is printed in the
 *       sample, in the document with every mark, or with the blank fields round it filled; that the
 *       author who fills it alone loses it is not reported. Nor is a field that another one hides,
 *       other than the brand's name, qualifier and tagline behind its logo;</li>
 *   <li>what a preset prints for an empty field: a caption or a placeholder that stands there with no
 *       value is not looked for;</li>
 *   <li>whether a printed text can be read. A mark under a shape, in the colour of its ground or
 *       outside the page counts as printed, and so does one that is only a link's address;</li>
 *   <li>whether a number is printed whole or a long text to its end: a number's mark has two decimal
 *       places, so a finer price that is rounded passes, and a text's has five letters;</li>
 *   <li>a field left out only for some of its values, a zero or a negative number among them: each is
 *       tried with five letters or a positive number;</li>
 *   <li>whether a flag or a choice changes the page: the lists name those fields, and nothing draws
 *       them both ways. In some presets {@code emphasized} and {@code role} change nothing, and that
 *       is not among the losses, which are texts, numbers and pictures;</li>
 *   <li>whether an icon a preset knows by name is drawn, where it refuses every other name;</li>
 *   <li>the elements between the first and the last of a list, but for one text in each of many
 *       rows;</li>
 *   <li>the most rows a list may have, and rows dropped without an error at a size that is not tried:
 *       above forty, or between the size refused and the size drawn.</li>
 * </ul>
 */
class InvoiceProposalFieldsTest {

    private static final Path PRESET_SOURCES = Path.of("..", "templates", "src", "main", "java",
            "com", "demcha", "compose", "document", "templates");

    private static List<PresetDocument> presets;
    private static PresetReading reading;

    @BeforeAll
    static void readEveryPreset() {
        presets = InvoiceProposalDecisions.SAMPLES.entrySet().stream()
                .map(sample -> PresetDocument.of(sample.getKey(), sample.getValue())).toList();
        reading = PresetDocument.withRefusalsUnlogged(
                () -> PresetReading.of(presets, InvoiceProposalDecisions.LISTS, Runtime.getRuntime().availableProcessors()));
    }

    @Test
    void everyShippedInvoiceAndProposalHasASampleDocument() throws IOException {
        everyShippedPresetHasASample(InvoiceProposalDecisions.LISTS,
                preset -> preset.startsWith("invoice/") || preset.startsWith("proposal/"));
    }

    /** Holds the presets of these families that ship against those the lists have a sample document for. */
    static void everyShippedPresetHasASample(Lists lists, Predicate<String> families) throws IOException {
        Set<String> shipped = new TreeSet<>(ShippedPresetLayoutSnapshotCoverageTest.shippedPresets());
        shipped.removeIf(families.negate());

        assertThat(lists.samples().keySet())
                .describedAs("the presets with a sample document, against those that ship. A preset without one is "
                        + "not checked at all: name its sample in %s.SAMPLES", lists.named())
                .isEqualTo(shipped);
    }

    @Test
    void theDataOfEveryPresetIsDecidedOn() {
        dataIsDecidedOn(presets, InvoiceProposalDecisions.LISTS);
    }

    static void dataIsDecidedOn(Collection<PresetDocument> presets, Lists lists) {
        Set<Class<?>> taken = new HashSet<>();
        presets.forEach(preset -> taken.add(preset.data().getClass()));

        assertThat(taken).describedAs("the data types the presets take, against those the lists are about, "
                        + "%s.DATA", lists.named())
                .isEqualTo(lists.data());
    }

    @Test
    void everyFieldThatTakesNoMarkIsDecidedOn() {
        unmarkedFieldsAreDecidedOn(presets, InvoiceProposalDecisions.LISTS);
    }

    static void unmarkedFieldsAreDecidedOn(Collection<PresetDocument> presets, Lists lists) {
        Set<String> unmarked = new TreeSet<>();
        for (PresetDocument preset : presets) {
            for (Field field : RecordFields.of(preset.data())) {
                if (!FieldSurvey.takesAMark(field) && field.kind() != RecordFields.Kind.PICTURE) {
                    unmarked.add(field.name());
                }
            }
        }

        assertThat(unmarked).describedAs("the counts, flags and choices of the data, which no mark can stand in: "
                        + "say in %s.WITHOUT_TEXT how each is checked", lists.named())
                .isEqualTo(new TreeSet<>(lists.withoutText().keySet()));
    }

    @Test
    void nothingIsLeftUnread() {
        assertThat(reading.unread()).describedAs("what could not be checked, and why").isEmpty();
    }

    @Test
    void theFieldsNotPrintedAreTheListedLosses() {
        lossesAreListed(reading, InvoiceProposalDecisions.LISTS);
    }

    static void lossesAreListed(PresetReading reading, Lists lists) {
        assertSame(reading.lost(), entries(lists, "LOSSES", lists.losses(), Loss::field, Loss::presets),
                "filled and not printed: the author fills the field and the reader never gets it. Print it",
                "a listed loss that is mended. Take it off " + lists.named() + ".LOSSES");
    }

    @Test
    void theFieldsLeftOutByAnExemptionAreTheListedOnes() {
        exemptionsAreListed(reading, InvoiceProposalDecisions.LISTS);
    }

    static void exemptionsAreListed(PresetReading reading, Lists lists) {
        assertSame(reading.exempt(), entries(lists, "EXEMPT", lists.exempt(), Exempt::field, Exempt::presets),
                "left out under an exemption that is not listed in " + lists.named() + ".EXEMPT",
                "a listed exemption the preset does not use. Take it off " + lists.named() + ".EXEMPT");
    }

    @Test
    void anExemptionIsListedOnlyForThePresetsAndFieldsItWasApprovedFor() {
        exemptionsAreApproved(InvoiceProposalDecisions.LISTS);

        // Those approved for named presets, asked of a preset that is not one of them.
        assertThat(Exemption.NAME_BESIDE_LOGO.covers("MerchantInvoice", "brand.name")).isFalse();
        assertThat(Exemption.EVIDENT_CAPTION.covers("MerchantInvoice", "serviceLines.columns.index")).isFalse();
        assertThat(Exemption.EVIDENT_CAPTION.covers("EditorialProposal", "investment.itemHeader")).isFalse();
        assertThat(Exemption.EVIDENT_CAPTION.covers("EditorialProposal", "investment.amountHeader")).isFalse();
        assertThat(Exemption.EVIDENT_CAPTION.covers("IndigoProposal", "glance.heading")).isFalse();
        assertThat(Exemption.NUMBER_BY_PLACE.covers("ConsultingInvoice", "serviceLines.lines[].lineNumber")).isFalse();
    }

    static void exemptionsAreApproved(Lists lists) {
        assertThat(lists.exempt()).allSatisfy(exempt -> assertThat(exempt.presets())
                .allSatisfy(preset -> assertThat(exempt.why().covers(preset, exempt.field()))
                        .describedAs("FieldDecisions.Exemption.%s is approved for %s of %s",
                                exempt.why(), exempt.field(), preset).isTrue()));
    }

    @Test
    void whatAPresetRefusesIsTheListedRefusals() {
        refusalsAreListed(reading, InvoiceProposalDecisions.LISTS);
    }

    static void refusalsAreListed(PresetReading reading, Lists lists) {
        assertSame(reading.refused().keySet(),
                entries(lists, "REFUSALS", lists.refusals(), Refusal::field, Refusal::presets),
                "a value or a number of rows the preset does not draw the document with, and which "
                        + lists.named() + ".REFUSALS does not name",
                "a listed refusal the preset no longer makes. Take it off " + lists.named() + ".REFUSALS");
        for (Refusal refusal : lists.refusals()) {
            for (String preset : refusal.presets()) {
                assertThat(reading.refused().get(preset + " " + refusal.field()))
                        .describedAs("what %s says when it refuses %s, against %s.REFUSALS",
                                preset, refusal.field(), lists.named())
                        .allSatisfy(message -> assertThat(message).contains(refusal.message()));
            }
        }
    }

    @Test
    void aPresetsJavadocNamesItsExemptions() throws IOException {
        Set<String> exemptions = entries(InvoiceProposalDecisions.LISTS, "EXEMPT",
                InvoiceProposalDecisions.EXEMPT, Exempt::field, Exempt::presets);
        assertThat(InvoiceProposalDecisions.NAMED_IN_WORDS).allSatisfy(named -> assertThat(exemptions)
                .describedAs("the exemptions that InvoiceProposalDecisions.NAMED_IN_WORDS says are stated in words")
                .containsAll(named.fields().stream().map(field -> named.preset() + " " + field).toList()));

        Set<String> silent = new TreeSet<>();
        for (PresetDocument preset : presets) {
            String javadoc = classJavadoc(preset.name());
            Set<String> inWords = new TreeSet<>();
            for (NamedInWords named : InvoiceProposalDecisions.NAMED_IN_WORDS) {
                if (named.preset().equals(preset.name())) {
                    assertThat(javadoc).describedAs("the Javadoc of %s, against InvoiceProposalDecisions.NAMED_IN_WORDS",
                            preset.name()).contains(named.words());
                    inWords.addAll(named.fields());
                }
            }
            for (Exempt exempt : InvoiceProposalDecisions.EXEMPT) {
                if (exempt.presets().contains(preset.name()) && !inWords.contains(exempt.field())
                        && !Pattern.compile("(?<![\\w.])" + Pattern.quote(exempt.field()) + "(?!\\w|\\[|\\.\\w)")
                                .matcher(javadoc).find()) {
                    silent.add(preset.name() + " " + exempt.field());
                }
            }
        }

        Set<String> listed = new TreeSet<>();
        InvoiceProposalDecisions.NOT_NAMED_IN_JAVADOC.forEach((preset, fields) ->
                fields.forEach(field -> listed.add(preset + " " + field)));
        assertSame(silent, listed,
                "an exemption the preset's class Javadoc does not state. Write the field's path there",
                "a listed gap the Javadoc has closed. Take it off InvoiceProposalDecisions.NOT_NAMED_IN_JAVADOC");
    }

    @Test
    void theBrandsNameMayBeLeftOutOnlyBesideALogoAndALegalName() {
        Object both = sampleOf("ConsultingInvoice");
        Object noLogo = with(both, "brand.logo", null);
        Object noLegalName = with(both, "supplier.legalName", "");

        assertThat(holds(Exemption.NAME_BESIDE_LOGO, "brand.name", both)).isTrue();
        assertThat(holds(Exemption.NAME_BESIDE_LOGO, "brand.name", noLogo)).isFalse();
        assertThat(holds(Exemption.NAME_BESIDE_LOGO, "brand.name", noLegalName)).isFalse();
    }

    @Test
    void aCaptionMayBeLeftOutOnlyWhereItsValueIsPrinted() {
        Object data = sampleOf("ObsidianInvoice");

        assertThat(Exemption.EVIDENT_CAPTION.holds("billTo.emailLabel", data, field -> true)).isTrue();
        assertThat(Exemption.EVIDENT_CAPTION.holds("billTo.emailLabel", data,
                field -> !field.equals("billTo.email"))).isFalse();
    }

    @Test
    void theEmphasisMayBeLeftOutOnlyWhereTheNoticeSaysIt() {
        Object data = with(sampleOf("ObsidianInvoice"), "payment.dueNotice", "Pay by 1 May please");
        Exemption inside = Exemption.EMPHASIS_INSIDE_NOTICE;

        assertThat(holds(inside, "payment.dueNoticeEmphasis", with(data, "payment.dueNoticeEmphasis", "1 May"))).isTrue();
        assertThat(holds(inside, "payment.dueNoticeEmphasis", with(data, "payment.dueNoticeEmphasis", ""))).isTrue();
        assertThat(holds(inside, "payment.dueNoticeEmphasis", with(data, "payment.dueNoticeEmphasis", "2 May"))).isFalse();
    }

    @Test
    void theNamedLinesOfATitleAreTheFirstThreeOfItsFive() {
        for (String preset : List.of("EditorialProposal", "IndigoProposal", "NorthlineProposal")) {
            Object sample = sampleOf(preset);
            Object five = RecordFields.withList(sample, RecordFields.list(sample, "title.lines[]"),
                    List.of("One", "Two", "Three", "Four", "Five"));

            assertThat(RecordFields.get(five, RecordFields.field(five, "title.lead"))).isEqualTo("One");
            assertThat(RecordFields.get(five, RecordFields.field(five, "title.second"))).isEqualTo("Two");
            assertThat(RecordFields.get(five, RecordFields.field(five, "title.third"))).isEqualTo("Three");
            assertThat(holds(Exemption.LINE_OF_THE_TITLE, "title.lead", five)).isTrue();
            assertThat(Exemption.LINE_OF_THE_TITLE.holds("title.lead", five, field -> !field.equals("title.lines[]")))
                    .describedAs("the title's lines are not printed").isFalse();
        }
    }

    @Test
    void aLinesNumberMayBeLeftOutOnlyWhereItIsTheLinesPlace() {
        assertThat(numberedByPlace(1, 2, 3)).isTrue();
        assertThat(numberedByPlace(0, 0, 0)).describedAs("no number set").isTrue();
        assertThat(numberedByPlace(10, 20, 30)).isFalse();
        assertThat(numberedByPlace(1, 2, 7)).isFalse();
    }

    private static boolean numberedByPlace(int... numbers) {
        Object data = sampleOf("PaymentsInvoice");
        ListField lines = RecordFields.list(data, "serviceLines.lines[]");
        Object line = RecordFields.elementsOrSample(data, lines).get(0);
        List<Object> rows = Arrays.stream(numbers).mapToObj(number -> with(line, "lineNumber", number)).toList();
        return holds(Exemption.NUMBER_BY_PLACE, "serviceLines.lines[].lineNumber", RecordFields.withList(data, lines, rows));
    }

    private static boolean holds(Exemption exemption, String field, Object data) {
        return exemption.holds(field, data, any -> true);
    }

    private static Object sampleOf(String preset) {
        return presets.stream().filter(document -> document.name().equals(preset)).findFirst().orElseThrow().data();
    }

    private static Object with(Object data, String name, Object value) {
        return RecordFields.with(data, RecordFields.field(data, name), value);
    }

    /** Holds what was measured against a list both ways, and names only the entries that differ. */
    static void assertSame(Set<String> measured, Set<String> listed, String notListed, String notMeasured) {
        Set<String> more = new TreeSet<>(measured);
        more.removeAll(listed);
        Set<String> fewer = new TreeSet<>(listed);
        fewer.removeAll(measured);
        SoftAssertions.assertSoftly(softly -> {
            softly.assertThat(more).describedAs(notListed).isEmpty();
            softly.assertThat(fewer).describedAs(notMeasured).isEmpty();
        });
    }

    /** The entries of a list of decisions, one for each preset and field. The same pair twice is a mistake in the list. */
    private static <T> Set<String> entries(Lists lists, String list, List<T> decisions, Function<T, String> field,
                                           Function<T, List<String>> presets) {
        List<String> entries = decisions.stream()
                .flatMap(decision -> presets.apply(decision).stream().map(preset -> preset + " " + field.apply(decision)))
                .toList();
        assertThat(entries).describedAs("%s.%s names a preset's field once", lists.named(), list)
                .doesNotHaveDuplicates();
        return new TreeSet<>(entries);
    }

    /** The preset's class Javadoc as running text. */
    private static String classJavadoc(String preset) throws IOException {
        String family = preset.endsWith("Invoice") ? "invoice" : "proposal";
        String source = Files.readString(PRESET_SOURCES.resolve(family).resolve("presets").resolve(preset + ".java"));
        Matcher javadoc = Pattern.compile("/\\*\\*((?:(?!\\*/).)*)\\*/\\s*(?:@\\w+\\s+)*public final class " + preset + "\\b",
                Pattern.DOTALL).matcher(source);
        assertThat(javadoc.find()).describedAs("a class Javadoc in %s", preset).isTrue();
        return javadoc.group(1).replaceAll("\\s*\\n\\s*\\*\\s?", " ").replaceAll("\\s+", " ");
    }
}
