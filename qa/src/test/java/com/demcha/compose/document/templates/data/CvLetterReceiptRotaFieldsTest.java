package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.data.FieldDecisions.Exemption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static com.demcha.compose.document.templates.data.CvLetterReceiptRotaDecisions.LISTS;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every field of the data of a CV, a cover letter, the receipt and the rota is printed by every preset
 * that takes it, or is on a list that says why not.
 *
 * <p>The check is that of the invoices and proposals, with its limits: {@link InvoiceProposalFieldsTest}
 * says how the fields are found, marked and looked for. What is not found is compared with
 * {@link CvLetterReceiptRotaDecisions} both ways. The address of a page is marked by an address, and may be
 * in a link that shows other words, the receipt's in its QR code; every other text, an e-mail address
 * among them, has to be in the words. A family of presets that neither test names has no sample
 * document here, and fails.</p>
 *
 * <p>What this does not see, beside that:</p>
 * <ul>
 *   <li>the order of the parts, the job title after the name and before the contacts among them;</li>
 *   <li>what a level, a slot, a style or a status changes on the page: the lists name those fields;</li>
 *   <li>whether a preset that sets the address of a page among its words goes on doing so, where it makes a
 *       link of it too;</li>
 *   <li>that a CV draws an entry's icon, where it passes by a name it does not know without an error: it
 *       counts as one that draws none;</li>
 *   <li>a section, or a field in one, that no sample has. {@link CvSectionsTest} draws the sections a CV may
 *       have beside those of its sample;</li>
 *   <li>a row between the first and the last of a sample's list, where a preset picks rows by what they
 *       say: the many rows drawn to count them say what the sample's rows say, and where most are lost,
 *       only how many are left is listed;</li>
 *   <li>how a list of fewer rows comes out where some rows of a longer one are left.</li>
 * </ul>
 */
class CvLetterReceiptRotaFieldsTest {

    private static final Path CV_DATA = Path.of("..", "templates", "src", "main", "java",
            "com", "demcha", "compose", "document", "templates", "cv", "data");

    private static Map<String, PresetDocument> presets;
    private static PresetReading reading;

    /** The document of every preset the decisions are about, by the preset's name. */
    static Map<String, PresetDocument> documents() {
        return LISTS.samples().entrySet().stream().map(sample -> PresetDocument.of(sample.getKey(), sample.getValue()))
                .map(preset -> preset.with(CvLetterReceiptRotaDecisions.MARKED,
                        CvLetterReceiptRotaDecisions.FONTS.getOrDefault(preset.name(), List.of())))
                .collect(Collectors.toMap(PresetDocument::name, preset -> preset));
    }

    @BeforeAll
    static void readEveryPreset() {
        presets = documents();
        reading = PresetDocument.withRefusalsUnlogged(() -> PresetReading.of(List.copyOf(presets.values()), LISTS,
                Runtime.getRuntime().availableProcessors()));
    }

    @Test
    void everyShippedPresetThatIsNoInvoiceAndNoProposalHasASampleDocument() throws IOException {
        InvoiceProposalFieldsTest.everyShippedPresetHasASample(LISTS,
                preset -> !preset.startsWith("invoice/") && !preset.startsWith("proposal/"));
    }

    @Test
    void theDataOfEveryPresetIsDecidedOn() {
        InvoiceProposalFieldsTest.dataIsDecidedOn(presets.values(), LISTS);
    }

    @Test
    void everyFieldThatTakesNoMarkIsDecidedOn() {
        InvoiceProposalFieldsTest.unmarkedFieldsAreDecidedOn(presets.values(), LISTS);
    }

    @Test
    void everyMarkAndFontOfItsOwnIsForAFieldAndAPresetThatAreThere() {
        assertThat(presets.keySet()).describedAs("the presets, against CvLetterReceiptRotaDecisions.FONTS")
                .containsAll(CvLetterReceiptRotaDecisions.FONTS.keySet());
        assertThat(presets.values().stream().flatMap(preset -> RecordFields.of(preset.data()).stream())
                .map(RecordFields.Field::name).collect(Collectors.toSet()))
                .describedAs("the fields of the data, against CvLetterReceiptRotaDecisions.MARKED")
                .containsAll(CvLetterReceiptRotaDecisions.MARKED.keySet());
    }

    @Test
    void everyListedAddressIsOnlyInALinkOrACodeOfSomePreset() {
        Set<String> listed = CvLetterReceiptRotaDecisions.MARKED.entrySet().stream()
                .filter(field -> field.getValue() != PresetDocument.MarkedAs.AFTER_ITS_WORDS)
                .map(Map.Entry::getKey).collect(Collectors.toSet());
        // A field that is not listed and is only in a link is lost, and theFieldsNotPrintedAreTheListedLosses says so.
        listed.removeIf(field -> reading.unseen().stream().anyMatch(entry -> entry.endsWith(" " + field)));

        assertThat(listed).describedAs("the addresses of CvLetterReceiptRotaDecisions.MARKED that no preset has only in a "
                + "link or a QR code. One that every preset sets among its words comes off that list, for a preset that "
                + "drops the words and keeps the link has to fail; one that is printed nowhere is a loss").isEmpty();
    }

    @Test
    void nothingIsLeftUnread() {
        assertThat(reading.unread()).describedAs("what could not be checked, and why").isEmpty();
    }

    @Test
    void theFieldsNotPrintedAreTheListedLosses() {
        InvoiceProposalFieldsTest.lossesAreListed(reading, LISTS);
    }

    @Test
    void theFieldsLeftOutByAnExemptionAreTheListedOnes() {
        InvoiceProposalFieldsTest.exemptionsAreListed(reading, LISTS);
    }

    @Test
    void whatAPresetRefusesIsTheListedRefusals() {
        InvoiceProposalFieldsTest.refusalsAreListed(reading, LISTS);
    }

    @Test
    void anExemptionIsListedOnlyForThePresetsAndFieldsItCovers() throws IOException {
        InvoiceProposalFieldsTest.exemptionsCoverWhatTheyAreListedFor(LISTS);

        Exemption jobTitle = Exemption.NO_LINE_FOR_THE_JOB_TITLE;
        assertThat(presets.keySet().stream().filter(preset -> jobTitle.covers(preset, "identity.jobTitle")))
                .describedAs("the presets that may leave out the job title: six letters and no CV").hasSize(6)
                .allSatisfy(preset -> assertThat(preset).endsWith("Letter"));

        String icon = "placements[].section.entries[].icon";
        assertThat(presets.keySet().stream().filter(preset -> Exemption.NO_MARKS_AT_THE_ENTRIES.covers(preset, icon))
                .filter(preset -> reading.refused().containsKey(preset + " " + icon + PresetReading.ANY_MARK)))
                .describedAs("the CVs that refuse an icon's name, so they read it and draw marks, and that "
                        + "FieldDecisions.Exemption.NO_MARKS_AT_THE_ENTRIES covers as if they drew none").isEmpty();

        assertThat(CvLetterReceiptRotaDecisions.SAID_IN_THE_DATA.keySet())
                .isEqualTo(LISTS.exempt().stream().map(FieldDecisions.Exempt::why).collect(Collectors.toSet()));
        for (List<String> said : CvLetterReceiptRotaDecisions.SAID_IN_THE_DATA.values()) {
            String source = Files.readString(CV_DATA.resolve(said.get(0) + ".java"));
            assertThat(source.replaceAll("\\s*\\n\\s*\\*\\s?", " ").replaceAll("\\s+", " "))
                    .describedAs("%s.java, against CvLetterReceiptRotaDecisions.SAID_IN_THE_DATA", said.get(0))
                    .contains(said.get(1));
        }
    }

    @Test
    void theJobTitleMayBeLeftOutOnlyWhereTheNameIsPrinted() {
        Exemption jobTitle = Exemption.NO_LINE_FOR_THE_JOB_TITLE;
        Object letter = presets.get("PanelLetter").data();

        assertThat(jobTitle.holds("identity.jobTitle", letter, field -> true)).isTrue();
        assertThat(jobTitle.holds("identity.jobTitle", letter, field -> !field.equals("identity.name.first"))).isFalse();
        assertThat(jobTitle.holds("identity.jobTitle", letter, field -> !field.equals("identity.name.last"))).isFalse();
    }

    @Test
    void theReceiptsCodeSaysItsAddress() throws PresetDocument.Refused {
        PresetDocument receipt = presets.get("ModernReceipt");
        RecordFields.Field address = RecordFields.field(receipt.data(), "verificationUrl");
        String other = "https://receipts.example.test/check?number=2048&amount=17.50";

        assertThat(receipt.code(receipt.data())).isNotBlank().isEqualTo(RecordFields.get(receipt.data(), address));
        assertThat(receipt.code(RecordFields.with(receipt.data(), address, other))).isEqualTo(other);
    }

    @Test
    void aResumeWithNoJobTitleIsDrawnWithItsNameAndContacts() throws PresetDocument.Refused {
        PresetDocument resume = presets.get("EngineeringResume");
        String text = resume.text(RecordFields.with(resume.data(), RecordFields.field(resume.data(), "identity.jobTitle"), ""));

        assertThat(List.of("name.first", "name.last", "contact.phone", "contact.email", "contact.address"))
                .allSatisfy(field -> assertThat(text).describedAs("EngineeringResume with no job title: %s", field)
                        .contains(PresetDocument.asRead(RecordFields.get(resume.data(),
                                RecordFields.field(resume.data(), "identity." + field)).toString())));
    }
}
