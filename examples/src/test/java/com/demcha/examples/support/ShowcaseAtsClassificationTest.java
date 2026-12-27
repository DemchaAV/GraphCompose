package com.demcha.examples.support;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Keeps the "ATS-friendly" badge on the showcase honest.
 *
 * <p>The badge is a public claim about a template, so it is earned and never defaulted. Every CV
 * card carries a classification, only the two earned statuses show the badge, the badged presets
 * and their statuses match the samples an ATS check certified — recorded with the hash of the
 * exact PDF each check read in {@code ats-validated-samples.properties} — and the docs list
 * exactly those presets. Awarding a badge takes the register, the recorded evidence and the docs
 * together.</p>
 */
class ShowcaseAtsClassificationTest {

    /** The module directory is the working directory; the repository is its parent. */
    private static final Path REPO_ROOT = Path.of("..").toAbsolutePath().normalize();

    /** A row of the ATS-friendly table in the templates guide. */
    private static final Pattern GUIDE_ROW = Pattern.compile("^\\| `(\\w+)\\.create\\(\\)` \\|");

    private static final Pattern ISO_DAY = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

    /** The day the guide gives for every preset it names no other day for. */
    private static final Pattern GUIDE_DAY = Pattern.compile("last on (" + ISO_DAY + ")");

    /** A preset the guide gives a day of its own. */
    private static final Pattern GUIDE_DAY_OF_A_PRESET = Pattern.compile("`(\\w+)` on (" + ISO_DAY + ")");

    private static final Pattern IN_CODE = Pattern.compile("`([^`]*)`");

    /** Where the CV presets live; a certification names one of them. */
    private static final String CV_PRESETS = "com.demcha.compose.document.templates.cv.presets.";

    @Test
    void everyCvCardIsClassifiedAndNoOtherCardIs() {
        Set<String> cvCards = new TreeSet<>();
        ShowcaseMetadata.registeredEntries().forEach((id, entry) -> {
            if (!entry.tags().isEmpty() && entry.tags().get(0).equals("cv")) {
                cvCards.add(id);
            }
        });

        assertThat(cvCards)
                .describedAs("no CV card is registered — the guard would have nothing to check")
                .isNotEmpty();
        assertThat(ShowcaseMetadata.registeredAts().keySet())
                .describedAs("a CV card without a classification publishes no verdict at all, and a "
                        + "classification on any other card describes a document no parser checked")
                .containsExactlyInAnyOrderElementsOf(cvCards);
    }

    @Test
    void theBadgedPresetsAreExactlyTheValidatedSamples() throws IOException {
        Map<String, ShowcaseMetadata.AtsStatus> badged = new TreeMap<>();
        ShowcaseMetadata.registeredAts().forEach((id, ats) -> {
            if (ats.status().earnsBadge()) {
                badged.put(id, ats.status());
            }
        });
        Map<String, ShowcaseMetadata.AtsStatus> validated = new TreeMap<>();
        ShowcaseAtsEvidence.certifications().forEach((id, certification) ->
                validated.put(id, certification.status()));

        assertThat(validated)
                .describedAs("no certified sample is recorded — the guard would have nothing to compare")
                .isNotEmpty();
        assertThat(badged)
                .describedAs("a badge, and the status it shows, stand only on a sample a parser check "
                        + "validated: the register and ats-validated-samples.properties change together")
                .isEqualTo(validated);
    }

    @Test
    void everyCertificationNamesItsPresetAndTheDayTheBadgeShows() throws IOException {
        Set<String> mismatched = new TreeSet<>();
        for (Map.Entry<String, ShowcaseAtsEvidence.Certification> entry
                : ShowcaseAtsEvidence.certifications().entrySet()) {
            String id = entry.getKey();
            ShowcaseAtsEvidence.Certification certification = entry.getValue();
            var card = ShowcaseMetadata.registeredEntries().get(id);
            ShowcaseMetadata.Ats ats = ShowcaseMetadata.ats(id);
            if (card == null || ats == null) {
                mismatched.add(id + " — certified, but not a classified card");
                continue;
            }
            String preset = card.title().replace(" ", "");
            if (!certification.preset().equals(preset)) {
                mismatched.add(id + " — certifies " + certification.preset()
                        + ", but the card shows " + preset);
            } else if (!isCvPreset(preset)) {
                mismatched.add(id + " — " + preset + " is not a CV preset");
            }
            if (!certification.validatedAt().toString().equals(ats.lastValidated())) {
                mismatched.add(id + " — checked on " + certification.validatedAt()
                        + ", but the badge says " + ats.lastValidated());
            }
        }

        assertThat(mismatched)
                .describedAs("a certification names the preset its sample renders and the day its check "
                        + "ran, and the badge shows that day")
                .isEmpty();
    }

    @Test
    void onlyTheTwoEarnedStatusesShowTheBadge() {
        Set<ShowcaseMetadata.AtsStatus> earning = Arrays.stream(ShowcaseMetadata.AtsStatus.values())
                .filter(ShowcaseMetadata.AtsStatus::earnsBadge)
                .collect(Collectors.toSet());

        assertThat(earning)
                .describedAs("only a certified preset, or one held back by a proven parser limitation "
                        + "alone, earns the badge")
                .containsExactlyInAnyOrder(
                        ShowcaseMetadata.AtsStatus.ATS_CERTIFIED,
                        ShowcaseMetadata.AtsStatus.ATS_COMPATIBLE_WITH_KNOWN_PARSER_LIMITATIONS);
    }

    @Test
    void everyClassificationSaysWhatItWasCheckedWithAndWhatItCosts() {
        Set<String> incomplete = new TreeSet<>();
        ShowcaseMetadata.registeredAts().forEach((id, ats) -> {
            if (ats.tested().size() < 2) {
                incomplete.add(id + " — names fewer than two parsers, and the claim is about several");
            }
            try {
                LocalDate.parse(ats.lastValidated());
            } catch (DateTimeParseException | NullPointerException notADate) {
                incomplete.add(id + " — last validated is not an ISO date: " + ats.lastValidated());
            }
            boolean certified = ats.status() == ShowcaseMetadata.AtsStatus.ATS_CERTIFIED;
            boolean written = ats.knownLimitations().stream().anyMatch(line -> !line.isBlank());
            if (!certified && !written) {
                incomplete.add(id + " — " + ats.status() + " without a written limitation");
            }
            if (certified && !ats.knownLimitations().isEmpty()) {
                incomplete.add(id + " — certified, yet lists a limitation");
            }
        });

        assertThat(incomplete)
                .describedAs("a classification says when and with what it was checked, and anything "
                        + "short of certified says what the parsers still get wrong")
                .isEmpty();
    }

    @Test
    void theManifestMarksTheBadgeOnlyForAnEarnedStatus() {
        String designFirst = ShowcaseSync.atsJson(ShowcaseMetadata.ats("cv-sidebar-portrait-v2"), "");
        String compatible = ShowcaseSync.atsJson(ShowcaseMetadata.ats("cv-modern-professional-v2"), "");

        assertThat(designFirst)
                .contains("\"status\": \"DESIGN_FIRST\"")
                .contains("\"badge\": false");
        assertThat(compatible)
                .contains("\"status\": \"ATS_COMPATIBLE_WITH_KNOWN_PARSER_LIMITATIONS\"")
                .contains("\"badge\": true")
                .contains("Professional Experience")
                .contains("\"details\": \"" + ShowcaseMetadata.ATS_DETAILS_URL + "\"");
        assertThat(ShowcaseMetadata.ATS_DETAILS_URL)
                .describedAs("the chip links to the section that states the claim and its caveats")
                .endsWith("/docs/templates/v2-layered/using-templates.md#ats-friendly-presets");
        assertThat(ShowcaseMetadata.ats("invoice-cinematic"))
                .describedAs("only a CV card carries a classification")
                .isNull();
    }

    @Test
    void theDocsNameExactlyTheBadgedPresets() throws IOException {
        Set<String> badgedClasses = new TreeSet<>();
        List<String> badgedTitles = new ArrayList<>();
        ShowcaseMetadata.registeredAts().forEach((id, ats) -> {
            if (ats.status().earnsBadge()) {
                String title = ShowcaseMetadata.registeredEntries().get(id).title();
                badgedTitles.add(title);
                badgedClasses.add(title.replace(" ", ""));
            }
        });

        String guide = read(REPO_ROOT.resolve("docs/templates/v2-layered/using-templates.md"));
        int table = guide.indexOf("| ATS-friendly preset |");
        assertThat(table)
                .describedAs("the ATS-friendly table is gone from using-templates.md")
                .isNotNegative();
        Set<String> listed = new TreeSet<>();
        for (String line : guide.substring(table).split("\n")) {
            if (!line.startsWith("|")) {
                break;
            }
            Matcher row = GUIDE_ROW.matcher(line);
            if (row.find()) {
                listed.add(row.group(1));
            }
        }
        assertThat(listed)
                .describedAs("the templates guide lists the ATS-friendly presets; it names exactly the "
                        + "presets the register badges")
                .isEqualTo(badgedClasses);

        String paragraph = paragraphContaining(read(REPO_ROOT.resolve("examples/README.md")),
                "**ATS-friendly**");
        assertThat(paragraph)
                .describedAs("the examples README introduces the ATS-friendly presets")
                .isNotEmpty();
        for (String title : badgedTitles) {
            assertThat(paragraph)
                    .describedAs("the examples README names every ATS-friendly preset")
                    .contains(title);
        }
    }

    @Test
    void theGuideDatesEveryCardsCheckByTheDayTheCardShows() throws IOException {
        String checked = paragraphContaining(
                read(REPO_ROOT.resolve("docs/templates/v2-layered/using-templates.md")), "last on ");
        Matcher everyOther = GUIDE_DAY.matcher(checked);
        assertThat(everyOther.find())
                .describedAs("the guide dates the check the badges rest on")
                .isTrue();
        Map<String, String> named = new TreeMap<>();
        Matcher own = GUIDE_DAY_OF_A_PRESET.matcher(checked);
        while (own.find()) {
            named.put(own.group(1), own.group(2));
        }

        Map<String, String> onTheCards = new TreeMap<>();
        Map<String, String> inTheGuide = new TreeMap<>();
        Set<String> presets = new TreeSet<>();
        ShowcaseMetadata.registeredAts().forEach((id, ats) -> {
            String preset = ShowcaseMetadata.registeredEntries().get(id).presetClass();
            preset = preset.substring(preset.lastIndexOf('.') + 1);
            presets.add(preset);
            onTheCards.put(id, ats.lastValidated());
            inTheGuide.put(id, named.getOrDefault(preset, everyOther.group(1)));
        });
        assertThat(inTheGuide)
                .describedAs("the guide gives the day of the last check, and a preset checked by itself its own: "
                        + "for every card the day the card shows")
                .isEqualTo(onTheCards);
        assertThat(presets)
                .describedAs("a preset the guide gives a day of its own has a card")
                .containsAll(named.keySet());
        List<String> days = ISO_DAY.matcher(checked).results().map(MatchResult::group).toList();
        assertThat(new TreeSet<>(days))
                .describedAs("the days in the guide's paragraph are those of the cards and no other")
                .isEqualTo(new TreeSet<>(onTheCards.values()));
        // What the two patterns above do not read would be a claim no card is held to.
        assertThat(days)
                .describedAs("the guide's paragraph has the day of the last check once and one for each preset "
                        + "it names, written as `Preset` on DAY")
                .hasSize(1 + named.size());
        assertThat(IN_CODE.matcher(checked).results().map(name -> name.group(1)).toList())
                .describedAs("every preset the guide's paragraph names has its day beside it")
                .containsExactlyInAnyOrderElementsOf(named.keySet());
    }

    private static boolean isCvPreset(String preset) {
        try {
            Class.forName(CV_PRESETS + preset, false, ShowcaseAtsClassificationTest.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException missing) {
            return false;
        }
    }

    private static String read(Path file) throws IOException {
        return Files.readString(file, StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    /** The blank-line-delimited paragraph holding {@code marker}, its whitespace collapsed. */
    private static String paragraphContaining(String markdown, String marker) {
        for (String paragraph : markdown.split("\n\\s*\n")) {
            if (paragraph.contains(marker)) {
                return paragraph.replaceAll("\\s+", " ");
            }
        }
        return "";
    }
}
