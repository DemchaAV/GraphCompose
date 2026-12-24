package com.demcha.compose;

import com.demcha.library.LibraryAllocator;
import jdk.jfr.Configuration;
import jdk.jfr.Event;
import jdk.jfr.Name;
import jdk.jfr.Recording;
import jdk.jfr.consumer.RecordingFile;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Records {@link Program}, whose arrays are counted in advance, in JVMs of its own. The arrays are
 * {@code long[]} and {@code double[]} because the JVM allocates neither while it links a method.
 */
class AllocationSitesToolTest {

    private static final String OWN_ROW = "long[] <- " + Program.class.getName() + ".own";
    private static final String LIBRARY_ROW = "double[] <- " + LibraryAllocator.class.getName() + ".make <- "
            + Program.class.getName() + ".viaLibrary";
    private static final int EVERY_ROW = 1_000_000;
    /** Instead of a number of lost bytes: end the first chunks of the recording before anything is counted. */
    private static final long CUT_START = -1;
    /** Instead of a number of lost bytes: record the arrays into a file of the program's own as well. */
    private static final long SECOND_RECORDING = -2;
    /** The limit for a complete recording: on a busy machine its first object can come later than the tool allows. */
    private static final Duration ANY_DELAY = Duration.ofDays(1);

    @TempDir
    static Path recordings;

    private static Path everyObject;
    private static Path sampled;

    @BeforeAll
    static void record() throws Exception {
        everyObject = recordProgram("every-object", 0,
                "-XX:+UseG1GC", "-XX:-UseTLAB", "jdk.ObjectAllocationOutsideTLAB#enabled=true");
        // Small, fixed TLABs and no throttle: a sample at least every 64 KB, so no site is missed by chance.
        sampled = recordProgram("sampled", 77,
                "-XX:+UseG1GC", "-XX:TLABSize=64k", "-XX:-ResizeTLAB",
                "jdk.ObjectAllocationSample#enabled=true", "jdk.ObjectAllocationSample#throttle=off");
    }

    @Test
    void shouldCountEveryObjectExactlyPerDocument() throws Exception {
        String report = report(everyObject, "--thread", "documents", "--documents", "" + Program.DOCUMENTS);

        assertThat(report).contains("Bytes and object counts are exact.")
                .contains("per document, 200 documents")
                .doesNotContain("estimate", "WARNING", "Not known");
        // An array of 125 longs or doubles: 16 bytes of header and 1000 of data.
        assertThat(rows(report, OWN_ROW)).hasSize(2)
                .allSatisfy(row -> assertThat(row).containsSubsequence("304,800.0", "300.0"));
        assertThat(rows(report, LIBRARY_ROW)).hasSize(2)
                .allSatisfy(row -> assertThat(row).containsSubsequence("101,600.0", "100.0"));
    }

    @Test
    void shouldCountOnlyTheThreadsAskedFor() throws Exception {
        assertThat(rows(report(everyObject), OWN_ROW)).allSatisfy(row -> assertThat(row).contains(" 60,700 "));
        assertThat(rows(report(everyObject, "--thread", "other"), OWN_ROW))
                .hasSize(2).allSatisfy(row -> assertThat(row).contains(" 700 "));
        assertThat(rows(report(everyObject, "--thread", "docu*"), OWN_ROW))
                .hasSize(2).allSatisfy(row -> assertThat(row).contains(" 60,000 "));

        assertThatThrownBy(() -> report(everyObject, "--thread", "docu"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("No allocation event on thread docu")
                .hasMessageContaining("documents (");
    }

    @Test
    void shouldListOnlyOwnSitesAndKeepTheSharesOfTheWholeRecording() throws Exception {
        String all = report(everyObject, "--thread", "documents");
        String own = report(everyObject, "--thread", "documents", "--own");

        assertThat(rows(own, OWN_ROW)).hasSize(2);
        assertThat(rows(own, OWN_ROW).get(0).substring(4)).isEqualTo(rows(all, OWN_ROW).get(0).substring(4));
        assertThat(own).contains("GraphCompose sites").doesNotContain(LIBRARY_ROW);
    }

    @Test
    void shouldShowTheMostExpensiveRowsFirst() throws Exception {
        List<String> report = AllocationSitesTool.report(
                AllocationSitesTool.Options.parse(everyObject.toString(), "--thread", "documents", "--top", "1"), ANY_DELAY)
                .lines().toList();

        assertThat(report.stream().filter(line -> line.startsWith("   1 "))).hasSize(2)
                .allSatisfy(row -> assertThat(row).endsWith(OWN_ROW));
        assertThat(report).noneMatch(line -> line.startsWith("   2 "));
    }

    @Test
    void shouldCallAnOrdinaryRecordingAnEstimateAndCountNoObjects() throws Exception {
        String report = report(sampled, "--thread", "documents");

        assertThat(report).contains("Kind: sampled.", "Objects are not counted", "by bytes (estimate)",
                        "Left out: the first sample of each of 1 threads")
                .doesNotContain("exact", "by objects");
        assertThat(rows(report, OWN_ROW)).hasSize(1);
        assertThat(rows(report, LIBRARY_ROW)).hasSize(1);
        assertThat(report).contains("WARNING: JFR lost 77 bytes of events",
                "What a thread allocates after its last sample is in no figure.");
        // 200 documents of 400 arrays are 81,280,000 bytes; a sample every 64 KB leaves little out.
        String total = report.lines().filter(line -> line.startsWith("Total: ")).findFirst().orElseThrow();
        assertThat(Long.parseLong(total.split(" ")[1].replace(",", ""))).isBetween(77_000_000L, 85_000_000L);

        assertThatThrownBy(() -> report(sampled, "--tlab-off"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("--tlab-off is wrong");
    }

    @Test
    void shouldRefuseToCountObjectsWhenEventsWereLost() throws Exception {
        Path lossy = recordProgram("lossy", 77,
                "-XX:+UseG1GC", "-XX:-UseTLAB", "jdk.ObjectAllocationOutsideTLAB#enabled=true");

        assertThatThrownBy(() -> report(lossy))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("JFR lost 77 bytes of events");
    }

    @Test
    void shouldRefuseToCountObjectsWhenTheStartWasDropped() throws Exception {
        Path cut = recordProgram("cut", CUT_START,
                "-XX:+UseG1GC", "-XX:-UseTLAB", "jdk.ObjectAllocationOutsideTLAB#enabled=true", "#maxsize=1k");

        // With the tool's own limit: the program waits five times as long before its last chunk.
        assertThatThrownBy(() -> AllocationSitesTool.report(AllocationSitesTool.Options.parse(cut.toString())))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("ms after the start of the recording");

        // The same chunks under a limit they fit in: nothing is dropped.
        Path whole = recordProgram("whole", CUT_START,
                "-XX:+UseG1GC", "-XX:-UseTLAB", "jdk.ObjectAllocationOutsideTLAB#enabled=true", "#maxsize=100m");
        // The first object comes before the other recording starts, or the first chunk is not here.
        TreeSet<Instant> starts = times(whole, "jdk.ActiveRecording", "recordingStart");
        String report = report(Duration.between(starts.first(), starts.last()), whole);
        assertThat(rows(report, OWN_ROW)).hasSize(2).allSatisfy(row -> assertThat(row).contains(" 60,700 "));
        assertThat(report).doesNotContain("Not known");
    }

    @Test
    void shouldWarnWhenTheStartOfAnEstimateWasDropped() throws Exception {
        Path cut = recordProgram("cut-sampled", CUT_START,
                "-XX:+UseG1GC", "-XX:TLABSize=64k", "-XX:-ResizeTLAB",
                "jdk.ObjectAllocationSample#enabled=true", "jdk.ObjectAllocationSample#throttle=off", "#maxsize=1k");

        assertThat(AllocationSitesTool.report(AllocationSitesTool.Options.parse(cut.toString())))
                .containsPattern("WARNING: the first sample comes [0-9,]+ ms after the start of the recording");
        assertThat(report(fromTheLastStart(sampled, AllocationEvidence.SAMPLE), sampled))
                .doesNotContain("after the start of the recording");
    }

    @Test
    void shouldTakeAFirstObjectAfterMoreThanTheLimitForAMissingStart() throws Exception {
        assertThat(firstObjectAt(100, 0).kind()).isEqualTo(AllocationEvidence.Kind.EVERY_OBJECT);
        assertThatThrownBy(() -> firstObjectAt(101, 0).kind())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("The first object comes 101 ms after");

        // Of several recordings, the last one to start no later than the limit after the first object counts.
        assertThatThrownBy(() -> firstObjectAt(700, 0, 500).kind())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("The first object comes 200 ms after");
        assertThat(firstObjectAt(20, 0, 500).notKnown()).noneMatch(open -> open.startsWith("which recording"));
        for (long first : new long[]{520, 480}) {
            AllocationEvidence evidence = firstObjectAt(first, 0, 500);
            assertThat(evidence.kind()).isEqualTo(AllocationEvidence.Kind.EVERY_OBJECT);
            assertThat(evidence.notKnown()).anyMatch(open -> open.startsWith("which recording"));
        }

        // The tool's own limit on a complete recording: which side it is on depends on the machine.
        AllocationSitesTool.Options options = AllocationSitesTool.Options.parse(everyObject.toString());
        if (fromTheLastStart(everyObject, AllocationEvidence.OUTSIDE_TLAB).compareTo(AllocationEvidence.LATE_START) > 0) {
            assertThatThrownBy(() -> AllocationSitesTool.report(options)).hasMessageContaining("The first object comes");
        } else {
            assertThat(AllocationSitesTool.report(options)).contains("Bytes and object counts are exact.");
        }
    }

    @Test
    void shouldRefuseTheRecordingsOfSeveralJvms() throws Exception {
        Path second = recordProgram("second", 0,
                "-XX:+UseG1GC", "-XX:-UseTLAB", "jdk.ObjectAllocationOutsideTLAB#enabled=true");
        // A recording is a row of self-contained chunks, so two files put together are a valid one.
        Path both = recordings.resolve("both.jfr");
        Files.write(both, Files.readAllBytes(everyObject));
        Files.write(both, Files.readAllBytes(second), StandardOpenOption.APPEND);

        assertThatThrownBy(() -> report(both))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("several JVMs");
    }

    @Test
    void shouldSayWhenTheRecordingCannotShowALoss() throws Exception {
        Path bare = recordProgram("bare", 0, "-XX:+UseG1GC", "-XX:-UseTLAB",
                "jdk.ObjectAllocationOutsideTLAB#enabled=true", "jdk.DataLoss#enabled=false",
                "jdk.ActiveRecording#enabled=false");

        assertThat(report(bare)).contains("Not known: whether JFR lost events",
                "Not known: whether the start of the recording is here");
    }

    @Test
    void shouldReadARecordingThatStartedAfterAnotherOne() throws Exception {
        Path second = secondOf(recordProgram("two", SECOND_RECORDING,
                "-XX:+UseG1GC", "-XX:-UseTLAB", "jdk.ObjectAllocationOutsideTLAB#enabled=true"));

        String report = report(fromTheLastStart(second, AllocationEvidence.OUTSIDE_TLAB), second);
        assertThat(rows(report, OWN_ROW)).hasSize(2).allSatisfy(row -> assertThat(row).contains(" 60,700 "));
        assertThat(report).contains("Not known: which recording this is.");
    }

    @Test
    void shouldNotTakeAnotherRecordingsObjectsForAWholeOne() throws Exception {
        // Its own settings record samples only; every object is there from when the second recording asks for it.
        Path first = recordProgram("partly", SECOND_RECORDING, "-XX:+UseG1GC", "-XX:-UseTLAB");

        assertThat(report(fromTheLastStart(first, AllocationEvidence.OUTSIDE_TLAB), first))
                .contains("Not known: which recording this is.");
    }

    @Test
    void shouldWarnWhenStacksAreCutOrOneSampleDecides() throws Exception {
        Path shallow = recordProgram("shallow", 0, "-XX:+UseG1GC", "-XX:-UseTLAB",
                "-XX:FlightRecorderOptions=stackdepth=1", "jdk.ObjectAllocationOutsideTLAB#enabled=true");
        String report = report(shallow, "--thread", "documents");
        assertThat(rows(report, "long[] <- (stack cut)")).hasSize(2);
        assertThat(rows(report, "double[] <- " + LibraryAllocator.class.getName() + ".make <- (stack cut)")).hasSize(2);
        assertThat(report).contains("of the bytes have a stack cut before a GraphCompose frame.");

        // 700 arrays are 711 KB: a handful of samples, so each one is a large share. A collection would end a
        // TLAB early and add a sample; the young generation holds everything the program allocates.
        Path few = recordProgram("few", 0, "-XX:+UseG1GC", "-Xmn160m", "-XX:TLABSize=128k", "-XX:-ResizeTLAB",
                "jdk.ObjectAllocationSample#enabled=true", "jdk.ObjectAllocationSample#throttle=off");
        assertThat(report(few, "--thread", "other")).contains("WARNING: one sample carries");
        assertThat(report(sampled, "--thread", "documents")).doesNotContain("WARNING: one sample carries");
    }

    @Test
    void shouldRefuseSerialGcWhereCompiledCodeAllocatesWithoutAnEvent() throws Exception {
        Path serial = recordProgram("serial", 0,
                "-XX:+UseSerialGC", "-XX:-UseTLAB", "jdk.ObjectAllocationOutsideTLAB#enabled=true");

        if (Runtime.version().feature() < 20) {
            assertThatThrownBy(() -> report(serial))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("Before JDK 20");
        } else {
            assertThat(rows(report(serial), OWN_ROW)).hasSize(2)
                    .allSatisfy(row -> assertThat(row).contains(" 60,700 "));
        }
    }

    @Test
    void shouldRefuseARecordingWithoutAllocationEvents() throws Exception {
        Path empty = recordHere("jdk.JVMInformation", "jdk.ActiveRecording");

        assertThatThrownBy(() -> report(empty))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("no allocation events");
    }

    @Test
    void shouldRefuseLargeObjectsOnlyWhateverTheCallerStates() throws Exception {
        Path silent = recordHere("jdk.ObjectAllocationOutsideTLAB");
        assertThatThrownBy(() -> report(silent))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("does not say whether the JVM had TLABs");
        assertThatThrownBy(() -> report(silent, "--tlab-off"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("--tlab-off looks wrong");

        Path ordinary = recordHere("jdk.ObjectAllocationOutsideTLAB", "jdk.BooleanFlag");
        assertThatThrownBy(() -> report(ordinary))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("no jdk.ObjectAllocationSample events");
        assertThatThrownBy(() -> report(ordinary, "--tlab-off"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("--tlab-off is wrong");
    }

    @Test
    void shouldAcceptAStatedFlagOnlyWhereNothingContradictsIt() {
        assertThat(evidence(Set.of(), true, 1000, 500, 0, 0).kind())
                .isEqualTo(AllocationEvidence.Kind.EVERY_OBJECT);
        assertThatThrownBy(() -> evidence(Set.of(), true, 1000, 500, 3, 0).kind())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("--tlab-off is wrong");
        assertThatThrownBy(() -> evidence(Set.of(true, false), false, 1000, 500, 0, 9).kind())
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("several JVMs");
        // No flag, but samples: an estimate is honest without knowing about the TLABs.
        assertThat(evidence(Set.of(), false, 1000, 500, 0, 9).kind()).isEqualTo(AllocationEvidence.Kind.SAMPLED);
        // TLABs off, but only samples were recorded.
        assertThat(evidence(Set.of(false), false, 0, 0, 0, 9).kind()).isEqualTo(AllocationEvidence.Kind.SAMPLED);
    }

    @Test
    void shouldNameClassesTheSameOnEveryJvm() {
        assertThat(AllocationSitesTool.readableClass("[B")).isEqualTo("byte[]");
        assertThat(AllocationSitesTool.readableClass("[[Ljava.lang.String;")).isEqualTo("java.lang.String[][]");
        assertThat(AllocationSitesTool.readableClass("java.lang.String")).isEqualTo("java.lang.String");
        assertThat(AllocationSitesTool.readableClass("a.B$$Lambda$30+0x000002788106f138.237061348"))
                .isEqualTo(AllocationSitesTool.readableClass("a.B$$Lambda.0x000001f224074800"))
                .isEqualTo("a.B$$Lambda");
        assertThat(AllocationEvidence.featureVersion("OpenJDK 64-Bit Server VM (17.0.12+7-LTS) for linux")).isEqualTo(17);
        assertThat(AllocationEvidence.featureVersion(null)).isZero();
    }

    @Test
    void shouldRejectArgumentsItDoesNotKnow() {
        assertThatThrownBy(() -> AllocationSitesTool.Options.parse()).hasMessageContaining("Usage:");
        assertThatThrownBy(() -> AllocationSitesTool.Options.parse("a.jfr", "--topp", "3"))
                .hasMessageContaining("Unexpected argument: --topp");
        assertThatThrownBy(() -> AllocationSitesTool.Options.parse("a.jfr", "--documents", "0"))
                .hasMessageContaining("--documents needs a positive number, not 0");
        assertThatThrownBy(() -> AllocationSitesTool.Options.parse("a.jfr", "--thread"))
                .hasMessageContaining("--thread needs a value");
        assertThatThrownBy(() -> report(recordings.resolve("absent.jfr"))).hasMessageContaining("No such recording");
    }

    private static AllocationEvidence evidence(Set<Boolean> useTlab, boolean stated, long outside,
                                               long small, long inNewTlab, long samples) {
        return new AllocationEvidence(1, useTlab, stated, false, outside, small, inNewTlab, samples, 0,
                Duration.ZERO, List.of());
    }

    /** A recording of every object under the tool's own limit; the times are milliseconds. */
    private static AllocationEvidence firstObjectAt(long firstObject, long... recordingStarts) {
        AllocationEvidence.Reader reader = new AllocationEvidence.Reader(AllocationEvidence.LATE_START);
        reader.readFlag("UseTLAB", false);
        for (long start : recordingStarts) {
            reader.readRecordingStart(Instant.ofEpochMilli(start));
        }
        reader.readObject(Instant.ofEpochMilli(firstObject + 1), 1016);
        reader.readObject(Instant.ofEpochMilli(firstObject), 1016);
        return reader.evidence(false, List.of());
    }

    /**
     * From the last start of a recording to the first of these allocation events. As the limit it always accepts
     * that event, but no later one, nor the start of another recording half a second earlier.
     */
    private static Duration fromTheLastStart(Path recording, String event) throws Exception {
        return Duration.between(times(recording, "jdk.ActiveRecording", "recordingStart").last(),
                times(recording, event, "startTime").first());
    }

    private static TreeSet<Instant> times(Path recording, String event, String field) throws Exception {
        return RecordingFile.readAllEvents(recording).stream()
                .filter(recorded -> event.equals(recorded.getEventType().getName()))
                .map(recorded -> recorded.getInstant(field))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    /** The report with every row, so that a row is absent only when the recording does not have it. */
    private static String report(Path recording, String... options) throws Exception {
        return report(ANY_DELAY, recording, options);
    }

    private static String report(Duration lateStart, Path recording, String... options) throws Exception {
        List<String> args = new ArrayList<>(List.of(recording.toString(), "--top", "" + EVERY_ROW));
        args.addAll(List.of(options));
        return AllocationSitesTool.report(AllocationSitesTool.Options.parse(args.toArray(String[]::new)), lateStart);
    }

    private static List<String> rows(String report, String site) {
        return report.lines().filter(line -> line.endsWith("  " + site)).toList();
    }

    /** Where {@link Program} puts the recording it makes itself, see {@link #SECOND_RECORDING}. */
    private static Path secondOf(Path recording) {
        return recording.resolveSibling("second-of-" + recording.getFileName());
    }

    /**
     * Runs {@link Program} in a JVM of its own.
     *
     * @param mode    how many lost bytes the recording reports, or one of the negative constants
     * @param options JVM options; those with a {@code #} go to the recording
     */
    private static Path recordProgram(String name, long mode, String... options) throws Exception {
        Path file = recordings.resolve(name + ".jfr");
        List<String> command = new ArrayList<>(List.of(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Xmx256m"));
        StringBuilder start = new StringBuilder("-XX:StartFlightRecording:settings=default,filename=" + file);
        for (String option : options) {
            if (option.contains("#")) {
                start.append(',').append(option.startsWith("#") ? option.substring(1) : option);
            } else {
                command.add(option);
            }
        }
        if (start.indexOf("maxsize") < 0) {
            start.append(",maxsize=0");
        }
        command.add(start.toString());
        command.add("-cp");
        command.add(Path.of(Program.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString());
        command.add(Program.class.getName());
        command.add("" + mode);
        command.add(secondOf(file).toString());

        Path log = recordings.resolve(name + ".log");
        Process process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile()).start();
        // Only against a JVM that hangs. It needs seconds, but over two minutes on one core shared with six busy loops.
        if (!process.waitFor(10, TimeUnit.MINUTES)) {
            process.destroyForcibly();
            throw new IllegalStateException(name + " did not end: " + Files.readString(log));
        }
        assertThat(process.exitValue()).as(Files.readString(log)).isZero();
        return file;
    }

    /** Records this JVM, which has TLABs, while it allocates arrays too large for one. */
    private static Path recordHere(String... events) throws Exception {
        Path file = Files.createTempFile(recordings, "here", ".jfr");
        try (Recording recording = new Recording()) {
            for (String event : events) {
                recording.enable(event);
            }
            recording.start();
            for (int i = 0; i < 500; i++) {
                Program.sink = new long[1_000_000];
            }
            recording.stop();
            recording.dump(file);
        }
        return file;
    }

    /** What is recorded: a known number of arrays of a known size, on two threads. */
    static final class Program {
        static final int DOCUMENTS = 200;
        private static final int LENGTH = 125;
        private static final long[] NOTHING = {};
        static volatile Object sink;

        public static void main(String[] args) throws Exception {
            long mode = Long.parseLong(args[0]);
            if (mode == CUT_START) {
                // Another recording begins a chunk when it starts and when it stops, and JFR drops what is over
                // the limit then. The wait keeps the last chunk away from the start of either recording.
                try (Recording other = new Recording()) {
                    other.start();
                    Thread.sleep(500);
                }
            }
            if (mode == SECOND_RECORDING) {
                Thread.sleep(500);
                try (Recording second = new Recording(Configuration.getConfiguration("default"))) {
                    second.enable("jdk.ObjectAllocationOutsideTLAB").withStackTrace();
                    second.start();
                    allocate();
                    second.stop();
                    second.dump(Path.of(args[1]));
                }
                return;
            }
            allocate();
            if (mode > 0) {
                DataLoss loss = new DataLoss();
                loss.amount = mode;
                loss.commit();
            }
        }

        private static void allocate() throws InterruptedException {
            Thread documents = new Thread(() -> {
                for (int document = 0; document < DOCUMENTS; document++) {
                    for (int i = 0; i < 300; i++) {
                        own();
                    }
                    for (int i = 0; i < 100; i++) {
                        viaLibrary();
                    }
                }
            }, "documents");
            Thread other = new Thread(() -> {
                for (int i = 0; i < 700; i++) {
                    own();
                }
            }, "other");
            documents.start();
            other.start();
            documents.join();
            other.join();
        }

        /** Allocates inside the JDK, so the site is not the innermost frame. */
        private static void own() {
            sink = Arrays.copyOf(NOTHING, LENGTH);
        }

        private static void viaLibrary() {
            sink = LibraryAllocator.make(LENGTH);
        }
    }

    /** Has the name and the field of the event JFR writes when it loses data, which cannot be provoked reliably. */
    @Name("jdk.DataLoss")
    static final class DataLoss extends Event {
        long amount;
    }
}
