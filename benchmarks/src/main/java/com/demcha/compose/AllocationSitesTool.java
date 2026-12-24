package com.demcha.compose;

import jdk.jfr.consumer.RecordedClass;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordedFrame;
import jdk.jfr.consumer.RecordedStackTrace;
import jdk.jfr.consumer.RecordedThread;
import jdk.jfr.consumer.RecordingFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Reads a JFR recording and prints which allocation sites cost the most, by bytes
 * and by number of objects.
 *
 * <p>A row is an allocated class and its <em>site</em>: the nearest frame outside the
 * JDK. When that frame belongs to another library, the row also names the nearest
 * GraphCompose frame below it, so an array made inside PDFBox can be traced to the
 * call that led to it.</p>
 *
 * <p>Two kinds of recording are told apart and never added together:</p>
 * <ul>
 *   <li><b>Every object</b>: the JVM ran with {@code -XX:-UseTLAB}, so each allocation is
 *       one {@code jdk.ObjectAllocationOutsideTLAB} event. Bytes and counts are exact.</li>
 *   <li><b>Sampled</b>: any other JVM. Bytes are the weights of
 *       {@code jdk.ObjectAllocationSample}, an estimate; objects are not counted, because
 *       a sample does not say how many objects its weight stands for.</li>
 * </ul>
 *
 * <p>The recording itself has to prove the first kind, through its
 * {@code jdk.BooleanFlag} event for {@code UseTLAB}. One that says nothing about the flag
 * is refused unless {@code --tlab-off} states it. A recording of every object is also
 * refused when events are missing from it. The file is read as a stream, so its size does
 * not matter for the heap.</p>
 *
 * <pre>
 *   java ... com.demcha.compose.AllocationSitesTool recording.jfr --thread main --documents 200
 * </pre>
 */
public final class AllocationSitesTool {

    static final String USAGE = """
            Usage:
              java ... com.demcha.compose.AllocationSitesTool <recording.jfr> [options]
                --top <n>         rows per list, 20 by default
                --thread <name>   only this thread; a trailing * matches any ending
                --documents <n>   documents in the recording: every figure becomes per document
                --own             only the sites in GraphCompose's own code
                --tlab-off        states that the JVM ran with -XX:-UseTLAB, for a recording
                                  that does not carry the JVM flags""";

    private static final String OUTSIDE_TLAB = "jdk.ObjectAllocationOutsideTLAB";
    private static final String IN_NEW_TLAB = "jdk.ObjectAllocationInNewTLAB";
    private static final String SAMPLE = "jdk.ObjectAllocationSample";

    private static final String CUT = "(stack cut)";
    private static final String NO_FRAME = "";

    private static final String OWN_PACKAGE = "com.demcha.compose.";
    private static final List<String> JDK_PACKAGES = List.of("java.", "javax.", "jdk.", "sun.", "com.sun.");

    /** The largest object still called small when a stated {@code --tlab-off} is checked. */
    private static final int SMALL_OBJECT_BYTES = 32;
    /** Before this version Serial and Parallel GC allocate in compiled code without an event. */
    private static final int FIRST_VERSION_WITHOUT_INLINE_EDEN = 20;
    /** Stacks are cached by identity; a chunk brings its own, so older ones are dropped at this size. */
    private static final int STACK_CACHE_LIMIT = 100_000;
    private static final double HEAVY_SAMPLE_SHARE = 0.10;
    /**
     * A JVM allocates within some 15 ms of the start of a recording. When JFR drops the oldest
     * chunk to stay under a limit, at least 12 MB of events are gone, which takes far longer.
     */
    private static final Duration LATE_START = Duration.ofMillis(100);
    private static final Duration NO_AGE_LIMIT = Duration.ofDays(36_500);

    private static final Pattern FEATURE_VERSION = Pattern.compile("\\((\\d+)");

    private final Options options;
    private final Tally objects = new Tally();
    private final Tally samples = new Tally();
    private final Map<Long, PendingSample> firstSamples = new HashMap<>();
    private final Map<RecordedStackTrace, Stack> stacks = new IdentityHashMap<>();
    private final Map<String, Long> eventsByThread = new TreeMap<>();

    private final Set<Boolean> useTlab = new HashSet<>();
    private final Set<String> jvms = new HashSet<>();
    private final Set<Long> enabledEventTypes = new HashSet<>();
    private boolean lossRecorded;
    private boolean recordingDescribed;
    private Instant limitedRecordingStart;
    private Instant firstAllocation;
    private boolean serialOrParallelGc;
    private int javaVersion;
    private long outsideEvents;
    private long smallOutsideEvents;
    private long inNewTlabEvents;
    private long sampleEvents;
    private long lostBytes;

    private AllocationSitesTool(Options options) {
        this.options = options;
    }

    public static void main(String[] args) throws Exception {
        System.out.print(report(Options.parse(args)));
    }

    /**
     * Reads the recording and renders the lists.
     *
     * @param options the recording and what to show of it
     * @return the text {@link #main} prints
     * @throws IOException           when the file cannot be read
     * @throws IllegalStateException when the recording cannot give an honest answer
     */
    static String report(Options options) throws IOException {
        AllocationSitesTool tool = new AllocationSitesTool(options);
        tool.read();
        return tool.render();
    }

    private void read() throws IOException {
        if (!Files.isRegularFile(options.recording())) {
            throw new IllegalArgumentException("No such recording: " + options.recording());
        }
        try (RecordingFile file = new RecordingFile(options.recording())) {
            while (file.hasMoreEvents()) {
                RecordedEvent event = file.readEvent();
                switch (event.getEventType().getName()) {
                    case OUTSIDE_TLAB -> readObject(event);
                    case SAMPLE -> readSample(event);
                    case IN_NEW_TLAB -> inNewTlabEvents++;
                    case "jdk.DataLoss" -> lostBytes += event.getLong("amount");
                    case "jdk.BooleanFlag" -> readFlag(event.getString("name"), event.getBoolean("value"));
                    case "jdk.JVMInformation" -> {
                        jvms.add(event.getLong("pid") + " " + event.getInstant("jvmStartTime"));
                        javaVersion = featureVersion(event.getString("jvmVersion"));
                    }
                    case "jdk.ActiveRecording" -> readRecording(event);
                    case "jdk.ActiveSetting" -> {
                        if ("enabled".equals(event.getString("name")) && "true".equals(event.getString("value"))) {
                            enabledEventTypes.add(event.getLong("id"));
                        }
                    }
                    default -> {
                        // not about allocation
                    }
                }
            }
            lossRecorded = file.readEventTypes().stream()
                    .anyMatch(type -> "jdk.DataLoss".equals(type.getName()) && enabledEventTypes.contains(type.getId()));
        }
    }

    /** With a limit on size or age JFR drops the oldest events without a word; without one it cannot. */
    private void readRecording(RecordedEvent event) {
        recordingDescribed = true;
        if (event.getLong("maxSize") > 0 || event.getDuration("maxAge").compareTo(NO_AGE_LIMIT) < 0) {
            limitedRecordingStart = earliest(limitedRecordingStart, event.getInstant("recordingStart"));
        }
    }

    private static Instant earliest(Instant known, Instant other) {
        return known == null || other.isBefore(known) ? other : known;
    }

    /** How long after the start of the recording its first allocation comes, or zero when nothing was dropped. */
    private Duration missingStart() {
        if (limitedRecordingStart == null || firstAllocation == null) {
            return Duration.ZERO;
        }
        Duration gap = Duration.between(limitedRecordingStart, firstAllocation);
        return gap.compareTo(LATE_START) > 0 ? gap : Duration.ZERO;
    }

    private void readFlag(String name, boolean value) {
        if ("UseTLAB".equals(name)) {
            useTlab.add(value);
        } else if ("UseSerialGC".equals(name) || "UseParallelGC".equals(name)) {
            serialOrParallelGc |= value;
        }
    }

    private void readObject(RecordedEvent event) {
        long bytes = event.getLong("allocationSize");
        outsideEvents++;
        firstAllocation = earliest(firstAllocation, event.getStartTime());
        if (bytes <= SMALL_OBJECT_BYTES) {
            smallOutsideEvents++;
        }
        if (threadMatches(event)) {
            Stack stack = stackOf(event);
            objects.add(row(event, stack), stack, bytes);
        }
    }

    /**
     * The weight of a sample is what its thread allocated since the previous one, so the
     * first weight of a thread may reach back to before the recording. The earliest sample of
     * every thread is therefore held back; events of a file are not sorted by time.
     */
    private void readSample(RecordedEvent event) {
        sampleEvents++;
        firstAllocation = earliest(firstAllocation, event.getStartTime());
        if (!threadMatches(event)) {
            return;
        }
        Stack stack = stackOf(event);
        PendingSample sample =
                new PendingSample(event.getStartTime(), row(event, stack), stack, event.getLong("weight"));
        RecordedThread thread = event.getThread("eventThread");
        PendingSample first = firstSamples.putIfAbsent(thread == null ? -1L : thread.getId(), sample);
        if (first == null) {
            return;
        }
        PendingSample counted = sample;
        if (sample.time().isBefore(first.time())) {
            firstSamples.put(thread == null ? -1L : thread.getId(), sample);
            counted = first;
        }
        samples.add(counted.row(), counted.stack(), counted.bytes());
    }

    private boolean threadMatches(RecordedEvent event) {
        RecordedThread thread = event.getThread("eventThread");
        String name = thread == null ? null : thread.getJavaName();
        if (name == null) {
            name = thread == null || thread.getOSName() == null ? "(unnamed)" : thread.getOSName();
        }
        eventsByThread.merge(name, 1L, Long::sum);
        return options.matchesThread(name);
    }

    private Stack stackOf(RecordedEvent event) {
        RecordedStackTrace trace = event.getStackTrace();
        if (trace == null) {
            return Stack.NONE;
        }
        Stack known = stacks.get(trace);
        if (known == null) {
            if (stacks.size() >= STACK_CACHE_LIMIT) {
                stacks.clear();
            }
            known = resolve(trace);
            stacks.put(trace, known);
        }
        return known;
    }

    private static Stack resolve(RecordedStackTrace trace) {
        String site = null;
        for (RecordedFrame frame : trace.getFrames()) {
            String type = frame.getMethod().getType().getName();
            if (isJdkOrGenerated(type)) {
                continue;
            }
            String method = type + "." + frame.getMethod().getName();
            if (type.startsWith(OWN_PACKAGE)) {
                return new Stack(site == null ? method : site, method, false);
            }
            if (site == null) {
                site = method;
            }
        }
        // A cut stack may hide the frame that is missing here, so it must not read as "there is none".
        boolean cut = trace.isTruncated();
        return new Stack(site != null ? site : cut ? CUT : "(JDK only)", cut ? CUT : NO_FRAME, cut);
    }

    private static boolean isJdkOrGenerated(String type) {
        return type.contains("$$Lambda") || type.startsWith("0x") || type.contains("/0x")
                || JDK_PACKAGES.stream().anyMatch(type::startsWith);
    }

    private static Row row(RecordedEvent event, Stack stack) {
        RecordedClass type = event.getClass("objectClass");
        return new Row(type == null ? "(unknown)" : readableClass(type.getName()), stack.site(), stack.own());
    }

    /** {@code [[B} to {@code byte[][]}, and lambda classes without their address, which differs per class. */
    static String readableClass(String name) {
        int depth = 0;
        while (depth < name.length() && name.charAt(depth) == '[') {
            depth++;
        }
        String element = name.substring(depth);
        if (depth > 0) {
            element = switch (element) {
                case "B" -> "byte";
                case "C" -> "char";
                case "D" -> "double";
                case "F" -> "float";
                case "I" -> "int";
                case "J" -> "long";
                case "S" -> "short";
                case "Z" -> "boolean";
                default -> element.startsWith("L") && element.endsWith(";")
                        ? element.substring(1, element.length() - 1) : element;
            };
        }
        int lambda = element.indexOf("$$Lambda");
        if (lambda >= 0) {
            element = element.substring(0, lambda) + "$$Lambda";
        }
        return element + "[]".repeat(depth);
    }

    static int featureVersion(String jvmVersion) {
        Matcher matcher = FEATURE_VERSION.matcher(jvmVersion == null ? "" : jvmVersion);
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : 0;
    }

    private String render() {
        Evidence evidence = new Evidence(jvms.size(), Set.copyOf(useTlab), options.tlabOff(),
                serialOrParallelGc && javaVersion < FIRST_VERSION_WITHOUT_INLINE_EDEN,
                outsideEvents, smallOutsideEvents, inNewTlabEvents, sampleEvents, lostBytes, missingStart());
        Kind kind = evidence.kind();
        Tally tally = kind == Kind.EVERY_OBJECT ? objects : samples;
        if (tally.total.events == 0) {
            throw new IllegalStateException(nothingLeft());
        }

        StringBuilder out = new StringBuilder();
        line(out, "Recording: %s", options.recording());
        if (kind == Kind.EVERY_OBJECT) {
            line(out, "Kind: every object is an event (%s). Bytes and object counts are exact.",
                    useTlab.isEmpty() ? "-XX:-UseTLAB as stated by --tlab-off, the recording does not say"
                            : "the JVM ran with -XX:-UseTLAB");
            if (!lossRecorded || !recordingDescribed) {
                line(out, "Not known: whether JFR lost or dropped events; the recording lacks %s. If it did, the figures are too low.",
                        Stream.of(lossRecorded ? null : "the setting of jdk.DataLoss",
                                        recordingDescribed ? null : "jdk.ActiveRecording")
                                .filter(Objects::nonNull).collect(Collectors.joining(" and ")));
            }
        } else {
            line(out, "Kind: sampled. Bytes are estimates from sample weights, and arrays of 20 KB and more can come out "
                    + "several times too small. Objects are not counted: a sample does not say how many it stands for.");
            line(out, "Threads that end before their second sample are missing, however much they allocate together.");
        }
        line(out, "Threads: %s", options.thread() == null ? "all" : options.thread());
        line(out, "Figures: %s", options.documents() == 1 ? "the whole recording"
                : "per document, " + options.documents() + " documents");
        if (kind == Kind.EVERY_OBJECT) {
            line(out, "Total: %s bytes, %s objects (exact)",
                    perDocument(tally.total.bytes), perDocument(tally.total.events));
        } else {
            line(out, "Total: %s bytes (estimate, %,d samples)", perDocument(tally.total.bytes), tally.total.events);
            long leftOut = firstSamples.values().stream().mapToLong(PendingSample::bytes).sum();
            line(out, "Left out: the first sample of each of %d threads, %s bytes; it can reach back to before the recording.",
                    firstSamples.size(), perDocument(leftOut));
        }
        warn(out, kind, tally);

        list(out, kind, tally, "bytes", Comparator.comparingLong(sum -> sum.bytes));
        if (kind == Kind.EVERY_OBJECT) {
            list(out, kind, tally, "objects", Comparator.comparingLong(sum -> sum.events));
        }
        return out.toString();
    }

    private String nothingLeft() {
        String threads = eventsByThread.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(10)
                .map(entry -> entry.getKey() + " (" + entry.getValue() + ")")
                .collect(Collectors.joining(", "));
        return firstSamples.isEmpty()
                ? "No allocation event on thread " + options.thread() + ". Threads with events: " + threads
                : "Only the first sample of each thread is here, and it cannot be trusted. Record for longer."
                        + " Threads with events: " + threads;
    }

    private void warn(StringBuilder out, Kind kind, Tally tally) {
        if (lostBytes > 0) {
            line(out, "WARNING: JFR lost %,d bytes of events, so sites are missing from these lists.", lostBytes);
        }
        if (!missingStart().isZero()) {
            line(out, "WARNING: the first %,d ms of the recording are missing. Record with maxsize=0.", missingStart().toMillis());
        }
        if (tally.cut.events > 0) {
            line(out, "WARNING: %.1f %% of the bytes have a stack cut before a GraphCompose frame."
                            + " Record with a larger -XX:FlightRecorderOptions=stackdepth.",
                    percent(tally.cut.bytes, tally.total.bytes));
        }
        if (kind == Kind.SAMPLED && tally.heaviest > HEAVY_SAMPLE_SHARE * tally.total.bytes) {
            line(out, "WARNING: one sample carries %.1f %% of the bytes; the order of the rows is not reliable.",
                    percent(tally.heaviest, tally.total.bytes));
        }
    }

    private void list(StringBuilder out, Kind kind, Tally tally, String by, Comparator<Sum> order) {
        List<Map.Entry<Row, Sum>> rows = tally.rows.entrySet().stream()
                .filter(entry -> !options.own() || entry.getKey().isOwn())
                .sorted(Map.Entry.<Row, Sum>comparingByValue(order.reversed())
                        .thenComparing(entry -> entry.getKey().toString()))
                .toList();
        List<Map.Entry<Row, Sum>> shown = rows.subList(0, Math.min(options.top(), rows.size()));
        boolean byBytes = "bytes".equals(by);
        boolean exact = kind == Kind.EVERY_OBJECT;
        long shownSum = shown.stream().mapToLong(e -> byBytes ? e.getValue().bytes : e.getValue().events).sum();

        out.append('\n');
        line(out, "Top %d of %,d %ssites by %s (%s), together %.1f %% of all %s", shown.size(), rows.size(),
                options.own() ? "GraphCompose " : "", by, exact ? "exact" : "estimate",
                percent(shownSum, byBytes ? tally.total.bytes : tally.total.events), by);
        line(out, "%4s %7s %16s %14s  %s", "#", "%", "bytes", exact ? "objects" : "", "class <- site <- GraphCompose frame");
        int position = 1;
        for (Map.Entry<Row, Sum> entry : shown) {
            Sum sum = entry.getValue();
            line(out, "%4d %7.2f %16s %14s  %s", position++,
                    byBytes ? percent(sum.bytes, tally.total.bytes) : percent(sum.events, tally.total.events),
                    perDocument(sum.bytes), exact ? perDocument(sum.events) : "", entry.getKey());
        }
    }

    private String perDocument(long value) {
        return options.documents() == 1
                ? String.format(Locale.ROOT, "%,d", value)
                : String.format(Locale.ROOT, "%,.1f", (double) value / options.documents());
    }

    private static double percent(long part, long whole) {
        return whole == 0 ? 0.0 : 100.0 * part / whole;
    }

    private static void line(StringBuilder out, String format, Object... args) {
        out.append(String.format(Locale.ROOT, format, args).stripTrailing()).append('\n');
    }

    /** What the figures of a recording are worth. */
    enum Kind {
        EVERY_OBJECT,
        SAMPLED
    }

    /**
     * What a recording says about how it was made.
     *
     * @param jvms           how many JVMs the file describes, zero when it says nothing about them
     * @param useTlab        the values of the {@code UseTLAB} flag in the file, empty when it has none
     * @param statedTlabOff  whether the caller stated {@code --tlab-off}
     * @param inlineEden     Serial or Parallel GC on a JVM that allocates from compiled code without an event
     * @param outside        {@code ObjectAllocationOutsideTLAB} events on all threads
     * @param smallOutside   those of 32 bytes or less
     * @param inNewTlab      {@code ObjectAllocationInNewTLAB} events on all threads
     * @param samples        {@code ObjectAllocationSample} events on all threads
     * @param lostBytes      bytes of events JFR reports as lost
     * @param missingStart   how much of the start JFR dropped to stay under a size or age limit
     */
    record Evidence(int jvms,
                    Set<Boolean> useTlab,
                    boolean statedTlabOff,
                    boolean inlineEden,
                    long outside,
                    long smallOutside,
                    long inNewTlab,
                    long samples,
                    long lostBytes,
                    Duration missingStart) {

        /** Names the kind, or refuses: a recording that cannot prove "every object" is never called exact. */
        Kind kind() {
            if (outside == 0 && inNewTlab == 0 && samples == 0) {
                throw new IllegalStateException("The recording has no allocation events. Enable "
                        + SAMPLE + ", or run with -XX:-UseTLAB and enable " + OUTSIDE_TLAB + ".");
            }
            if (jvms > 1 || useTlab.size() > 1) {
                throw new IllegalStateException("The file holds the recordings of several JVMs. Read them one at a time.");
            }
            if (statedTlabOff && (useTlab.contains(true) || inNewTlab > 0)) {
                throw new IllegalStateException("--tlab-off is wrong: the recording shows a JVM with TLABs.");
            }
            boolean tlabOff = statedTlabOff || useTlab.contains(false);
            if (tlabOff && outside > 0) {
                return everyObject();
            }
            if (samples > 0) {
                return Kind.SAMPLED;
            }
            if (useTlab.isEmpty() && inNewTlab == 0) {
                throw new IllegalStateException("The recording does not say whether the JVM had TLABs, so its "
                        + OUTSIDE_TLAB + " events may be every object or only the large ones."
                        + " If it ran with -XX:-UseTLAB, state that with --tlab-off.");
            }
            throw new IllegalStateException("The recording has no " + SAMPLE + " events, and those about TLABs"
                    + " do not show what an ordinary JVM allocated.");
        }

        private Kind everyObject() {
            if (inlineEden) {
                throw new IllegalStateException("Before JDK 20, Serial and Parallel GC allocate from compiled code"
                        + " without an event, so most objects are missing. Record with -XX:+UseG1GC.");
            }
            if (lostBytes > 0) {
                throw new IllegalStateException(String.format(Locale.ROOT, "JFR lost %,d bytes of events, so the counts"
                        + " would be too low. Record fewer documents, or give JFR more memory with"
                        + " -XX:FlightRecorderOptions=memorysize=256m.", lostBytes));
            }
            if (!missingStart.isZero()) {
                throw new IllegalStateException(String.format(Locale.ROOT, "The first %,d ms of the recording are missing,"
                        + " so the counts would be too low: JFR drops the oldest events past maxsize, 250 MB by default."
                        + " Record with maxsize=0.", missingStart.toMillis()));
            }
            if (useTlab.isEmpty() && smallOutside * 100 < outside) {
                throw new IllegalStateException("--tlab-off looks wrong: fewer than one object in a hundred is "
                        + SMALL_OBJECT_BYTES + " bytes or smaller, as when only what misses a TLAB is recorded.");
            }
            return Kind.EVERY_OBJECT;
        }
    }

    /**
     * What to read and what to show.
     *
     * @param recording the {@code .jfr} file
     * @param top       rows per list
     * @param thread    a thread name, a prefix ending in {@code *}, or {@code null} for all threads
     * @param documents what every figure is divided by
     * @param own       whether only GraphCompose's own sites are listed
     * @param tlabOff   whether the caller states that the JVM ran with {@code -XX:-UseTLAB}
     */
    record Options(Path recording, int top, String thread, int documents, boolean own, boolean tlabOff) {

        static Options parse(String... args) {
            Path recording = null;
            int top = 20;
            String thread = null;
            int documents = 1;
            boolean own = false;
            boolean tlabOff = false;
            for (int i = 0; i < args.length; i++) {
                switch (args[i]) {
                    case "--top" -> top = positive(args, ++i);
                    case "--thread" -> thread = value(args, ++i);
                    case "--documents" -> documents = positive(args, ++i);
                    case "--own" -> own = true;
                    case "--tlab-off" -> tlabOff = true;
                    default -> {
                        if (recording != null || args[i].startsWith("--")) {
                            throw new IllegalArgumentException("Unexpected argument: " + args[i] + "\n" + USAGE);
                        }
                        recording = Path.of(args[i]);
                    }
                }
            }
            if (recording == null) {
                throw new IllegalArgumentException(USAGE);
            }
            return new Options(recording, top, thread, documents, own, tlabOff);
        }

        private static String value(String[] args, int index) {
            if (index >= args.length) {
                throw new IllegalArgumentException(args[index - 1] + " needs a value\n" + USAGE);
            }
            return args[index];
        }

        private static int positive(String[] args, int index) {
            String raw = value(args, index);
            try {
                int number = Integer.parseInt(raw);
                if (number > 0) {
                    return number;
                }
            } catch (NumberFormatException ex) {
                // reported below, like zero and negative numbers
            }
            throw new IllegalArgumentException(args[index - 1] + " needs a positive number, not " + raw + "\n" + USAGE);
        }

        boolean matchesThread(String name) {
            if (thread == null) {
                return true;
            }
            return thread.endsWith("*")
                    ? name.startsWith(thread.substring(0, thread.length() - 1)) : name.equals(thread);
        }
    }

    /** The two frames a stack is reduced to; {@code cut} when JFR dropped frames before a GraphCompose one was found. */
    private record Stack(String site, String own, boolean cut) {
        private static final Stack NONE = new Stack("(no stack)", NO_FRAME, false);
    }

    private record Row(String type, String site, String own) {

        private boolean isOwn() {
            return site.equals(own) && site.startsWith(OWN_PACKAGE);
        }

        @Override
        public String toString() {
            return type + " <- " + site + (own.isEmpty() || site.equals(own) ? "" : " <- " + own);
        }
    }

    private record PendingSample(Instant time, Row row, Stack stack, long bytes) {
    }

    private static final class Sum {
        private long bytes;
        private long events;

        private void add(long size) {
            bytes += size;
            events++;
        }
    }

    private static final class Tally {
        private final Map<Row, Sum> rows = new HashMap<>();
        private final Sum total = new Sum();
        private final Sum cut = new Sum();
        private long heaviest;

        private void add(Row row, Stack stack, long bytes) {
            rows.computeIfAbsent(row, key -> new Sum()).add(bytes);
            total.add(bytes);
            if (stack.cut()) {
                cut.add(bytes);
            }
            heaviest = Math.max(heaviest, bytes);
        }
    }
}
