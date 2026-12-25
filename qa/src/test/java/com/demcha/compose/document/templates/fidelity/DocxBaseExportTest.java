package com.demcha.compose.document.templates.fidelity;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * An export is held to an earlier one only when the two can be compared, and then fails on any
 * difference: the property is refused where nothing reads it, and an earlier export made in another
 * environment, or that does not say in which, is refused rather than compared.
 */
class DocxBaseExportTest {

    private static final Map<String, String> PARTS = Map.of("word/document.xml", "<w:p/>");

    /** Read once: it digests every bundled font, and the day in it may change while the tests run. */
    private static DocxExportEnvironment thisRun;

    @TempDir
    Path dir;

    private Path earlier;
    private Path export;

    @BeforeAll
    static void readTheEnvironment() throws Exception {
        thisRun = DocxExportEnvironment.ofThisRun();
    }

    @BeforeEach
    void twoExportsAlike() throws Exception {
        earlier = Files.createDirectories(dir.resolve("earlier"));
        export = Files.createDirectories(dir.resolve("work").resolve("engine"));
        byte[] docx = DocxFixtures.docx(PARTS);
        for (Path folder : new Path[]{earlier, export}) {
            Files.write(folder.resolve("probe.docx"), docx);
            thisRun.writeTo(folder);
        }
    }

    @Test
    void twoExportsOfTheSameDocumentsPassAndAreCounted() throws Exception {
        assertThat(new DocxBaseExport(earlier).assertSameAs(export)).isEqualTo(1);

        // Built once: a package carries the time it was made at, so two would differ now and then.
        byte[] second = DocxFixtures.docx(PARTS);
        for (Path folder : new Path[]{earlier, export}) {
            Files.write(folder.resolve("second.docx"), second);
        }
        assertThat(new DocxBaseExport(earlier).assertSameAs(export)).isEqualTo(2);
    }

    @Test
    void aDifferenceFailsNamingTheDocumentAndThePart() throws Exception {
        Files.write(export.resolve("probe.docx"), DocxFixtures.docx(Map.of("word/document.xml", "<w:p w:x=\"1\"/>")));

        assertThatThrownBy(() -> new DocxBaseExport(earlier).assertSameAs(export)).isInstanceOf(AssertionError.class)
                .hasMessageContaining("probe.docx, word/document.xml: ").hasMessageContaining("<w:p w:x=\"1\"/>");
    }

    @Test
    void aDocumentOnlyOneSideHasFails() throws Exception {
        Files.write(export.resolve("added.docx"), DocxFixtures.docx(PARTS));

        assertThatThrownBy(() -> new DocxBaseExport(earlier).assertSameAs(export)).isInstanceOf(AssertionError.class)
                .hasMessageContaining("added.docx, " + DocxPackageComparison.DOCUMENT);
    }

    @Test
    void anEarlierExportMadeInAnotherEnvironmentIsRefusedNamingWhatDiffers() throws Exception {
        for (String fact : thisRun.facts().keySet()) {
            Map<String, String> facts = new TreeMap<>(thisRun.facts());
            String here = facts.put(fact, "another");
            new DocxExportEnvironment(facts).writeTo(earlier);

            assertThatThrownBy(() -> new DocxBaseExport(earlier).assertSameAs(export)).as(fact)
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("another environment")
                    .hasMessageEndingWith("the code's: " + fact + ": another before, " + here + " now");
        }
    }

    @Test
    void aFactOnlyOneSideRecordedIsADifference() {
        DocxExportEnvironment one = new DocxExportEnvironment(Map.of("JDK", "17"));
        DocxExportEnvironment both = new DocxExportEnvironment(Map.of("JDK", "17", "locale", "en"));

        assertThat(both.differencesFrom(one)).containsExactly("locale: not recorded before, en now");
        assertThat(one.differencesFrom(both)).containsExactly("locale: en before, not recorded now");
    }

    @Test
    void theEnvironmentNamesAllAnExportDependsOnAndIsReadBackAsWritten() throws Exception {
        assertThat(thisRun.facts()).containsOnlyKeys("JDK", "operating system", "locale", "time zone",
                "default encoding", "graphcompose.renderDate", "day a {date} token prints", "fonts", "emoji");
        assertThat(thisRun.facts().get("fonts")).matches("[0-9a-f]{64}(, [0-9a-f]{64})*");
        assertThat(thisRun.facts().get("emoji")).matches("[0-9a-f]{64}(, [0-9a-f]{64})*")
                .isNotEqualTo(thisRun.facts().get("fonts"));
        assertThat(DocxExportEnvironment.readFrom(export)).isEqualTo(thisRun);
    }

    @Test
    void theEnvironmentIsTheOneTheRunIsIn() throws Exception {
        Locale locale = Locale.getDefault();
        Locale formats = Locale.getDefault(Locale.Category.FORMAT);
        Locale display = Locale.getDefault(Locale.Category.DISPLAY);
        TimeZone zone = TimeZone.getDefault();
        String date = System.getProperty("graphcompose.renderDate");
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Chatham"));
            System.setProperty("graphcompose.renderDate", "2001-02-03");
            Map<String, String> elsewhere = DocxExportEnvironment.ofThisRun().facts();

            assertThat(elsewhere.get("locale")).isEqualTo("tr-TR, formats tr-TR, display tr-TR");
            assertThat(elsewhere).containsEntry("time zone", "Pacific/Chatham")
                    .containsEntry("graphcompose.renderDate", "2001-02-03")
                    .containsEntry("day a {date} token prints", "2001-02-03");
            for (String same : new String[]{"JDK", "operating system", "default encoding", "fonts", "emoji"}) {
                assertThat(elsewhere).containsEntry(same, thisRun.facts().get(same));
            }
        } finally {
            // The first of the three sets the other two as well, which need not have been the same.
            Locale.setDefault(locale);
            Locale.setDefault(Locale.Category.FORMAT, formats);
            Locale.setDefault(Locale.Category.DISPLAY, display);
            TimeZone.setDefault(zone);
            if (date == null) {
                System.clearProperty("graphcompose.renderDate");
            } else {
                System.setProperty("graphcompose.renderDate", date);
            }
        }
    }

    @Test
    void theDigestOfAFolderChangesWithAnyByteOrNameInIt() throws Exception {
        Path fonts = Files.createDirectories(dir.resolve("fonts").resolve("google"));
        Files.writeString(fonts.resolve("a.ttf"), "one");
        String digest = DocxExportEnvironment.digestOf(dir.resolve("fonts"));
        assertThat(DocxExportEnvironment.digestOf(dir.resolve("fonts"))).isEqualTo(digest);

        Files.writeString(fonts.resolve("a.ttf"), "two");
        assertThat(DocxExportEnvironment.digestOf(dir.resolve("fonts"))).isNotEqualTo(digest);
        Files.writeString(fonts.resolve("a.ttf"), "one");
        Files.move(fonts.resolve("a.ttf"), fonts.resolve("b.ttf"));
        assertThat(DocxExportEnvironment.digestOf(dir.resolve("fonts"))).isNotEqualTo(digest);
    }

    @Test
    void anEarlierExportThatDoesNotSayItsEnvironmentIsRefused() throws Exception {
        Files.delete(earlier.resolve(DocxExportEnvironment.FILE));

        assertThatThrownBy(() -> new DocxBaseExport(earlier).assertSameAs(export))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining(DocxExportEnvironment.FILE);
        assertThatThrownBy(() -> new DocxBaseExport(dir.resolve("missing")).assertSameAs(export))
                .isInstanceOf(IllegalStateException.class).hasMessageStartingWith("no folder of exported documents");
    }

    @Test
    void anEarlierExportWithoutDocumentsIsRefused() throws Exception {
        Files.delete(earlier.resolve("probe.docx"));

        assertThatThrownBy(() -> new DocxBaseExport(earlier).assertSameAs(export))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("holds no exported document");
    }

    @Test
    void thePropertyIsRefusedWhereNothingReadsItAndWhereItNamesNothing() throws Exception {
        Path work = dir.resolve("work");
        assertThat(DocxBaseExport.asked(false, null, work)).isEmpty();
        assertThat(DocxBaseExport.asked(true, null, work)).isEmpty();
        assertThat(DocxBaseExport.asked(true, earlier.toString(), work)).contains(new DocxBaseExport(earlier));

        assertThatThrownBy(() -> DocxBaseExport.asked(false, earlier.toString(), work))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining(DocxBaseExport.PROPERTY)
                .hasMessageContaining("would be ignored");
        assertThatThrownBy(() -> DocxBaseExport.asked(true, " ", work))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("names no folder");
    }

    @Test
    void anEarlierExportTheRunWouldWriteOverIsRefusedBeforeItIsGone() {
        Path work = dir.resolve("work");
        for (Path within : new Path[]{export, work, earlier.resolve("..").resolve("work").resolve("engine")}) {
            assertThatThrownBy(() -> DocxBaseExport.asked(true, within.toString(), work)).as(within.toString())
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("writes over");
        }
        // As after a clean build, when the run has yet to make the folder it is told to compare with.
        Path cleaned = dir.resolve("cleaned");
        assertThatThrownBy(() -> DocxBaseExport.asked(true, cleaned.resolve("engine").toString(), cleaned))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("writes over");
        assertThatThrownBy(() -> new DocxBaseExport(export).assertSameAs(export))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("the same folder");
    }
}
