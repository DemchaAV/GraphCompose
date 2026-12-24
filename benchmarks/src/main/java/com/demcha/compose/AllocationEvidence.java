package com.demcha.compose;

import jdk.jfr.EventType;
import jdk.jfr.consumer.RecordedEvent;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a JFR recording says about how it was made, and so what its allocation events are worth.
 *
 * @param jvms          how many JVMs the file describes, zero when it says nothing about them
 * @param useTlab       the values of the {@code UseTLAB} flag in the file, empty when it has none
 * @param statedTlabOff whether the caller stated that the JVM ran with {@code -XX:-UseTLAB}
 * @param inlineEden    Serial or Parallel GC on a JVM that allocates from compiled code without an event
 * @param outside       {@code ObjectAllocationOutsideTLAB} events on all threads
 * @param smallOutside  those of 32 bytes or less
 * @param inNewTlab     {@code ObjectAllocationInNewTLAB} events on all threads
 * @param samples       {@code ObjectAllocationSample} events on all threads
 * @param lostBytes     bytes of events JFR reports as lost
 * @param missingStart  how long the recording had run at the first allocation, zero when the file has its start
 * @param notKnown      what the file leaves open about missing events, one sentence each
 */
record AllocationEvidence(int jvms,
                          Set<Boolean> useTlab,
                          boolean statedTlabOff,
                          boolean inlineEden,
                          long outside,
                          long smallOutside,
                          long inNewTlab,
                          long samples,
                          long lostBytes,
                          Duration missingStart,
                          List<String> notKnown) {

    static final String OUTSIDE_TLAB = "jdk.ObjectAllocationOutsideTLAB";
    static final String IN_NEW_TLAB = "jdk.ObjectAllocationInNewTLAB";
    static final String SAMPLE = "jdk.ObjectAllocationSample";

    /** The largest object still called small when a stated {@code --tlab-off} is checked. */
    private static final int SMALL_OBJECT_BYTES = 32;
    /** Before this version Serial and Parallel GC allocate in compiled code without an event. */
    private static final int FIRST_VERSION_WITHOUT_INLINE_EDEN = 20;
    /**
     * JFR itself allocates when a recording starts, so the first allocation comes within some 20 ms, though
     * a starved machine can take longer. Past this the start counts as dropped: better one refusal too many.
     */
    static final Duration LATE_START = Duration.ofMillis(100);

    private static final Pattern FEATURE_VERSION = Pattern.compile("\\((\\d+)");

    /** What the figures of a recording are worth. */
    enum Kind {
        EVERY_OBJECT,
        SAMPLED
    }

    /**
     * Names the kind, or refuses: a recording that cannot prove "every object" is never called exact.
     *
     * @return the kind of the recording
     * @throws IllegalStateException when the recording cannot give an honest answer
     */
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
            throw new IllegalStateException(String.format(Locale.ROOT, "The first object comes %,d ms after the start"
                    + " of the recording, so the start is probably missing and the counts too low. JFR drops the oldest"
                    + " events past maxsize (250 MB by default) and maxage: record with maxsize=0, and dump without a"
                    + " limit. If it had no limit, the machine was too busy: record again.", missingStart.toMillis()));
        }
        if (useTlab.isEmpty() && smallOutside * 100 < outside) {
            throw new IllegalStateException("--tlab-off looks wrong: fewer than one object in a hundred is "
                    + SMALL_OBJECT_BYTES + " bytes or smaller, as when only what misses a TLAB is recorded.");
        }
        return Kind.EVERY_OBJECT;
    }

    static int featureVersion(String jvmVersion) {
        Matcher matcher = FEATURE_VERSION.matcher(jvmVersion == null ? "" : jvmVersion);
        return matcher.find() ? Integer.parseInt(matcher.group(1)) : 0;
    }

    /** Collects the evidence while the events of a file go by, in any order. */
    static final class Reader {
        private final Duration lateStart;
        private final Set<Boolean> useTlab = new HashSet<>();
        private final Set<String> jvms = new HashSet<>();
        private final Set<Long> enabledEventTypes = new HashSet<>();
        private final TreeSet<Instant> recordingStarts = new TreeSet<>();
        // Only allocations show when a file begins: some other events carry a time before it.
        private Instant firstObject;
        private Instant firstSample;
        private boolean serialOrParallelGc;
        private int javaVersion;
        private long outside;
        private long smallOutside;
        private long inNewTlab;
        private long samples;
        private long lostBytes;

        /**
         * @param lateStart how long after the start of the recording the first allocation may come,
         *                  {@link #LATE_START} except in tests, which cannot tell how slow their machine is
         */
        Reader(Duration lateStart) {
            this.lateStart = lateStart;
        }

        void read(RecordedEvent event) {
            switch (event.getEventType().getName()) {
                case OUTSIDE_TLAB -> readObject(event.getStartTime(), event.getLong("allocationSize"));
                case SAMPLE -> {
                    samples++;
                    firstSample = earlier(firstSample, event.getStartTime());
                }
                case IN_NEW_TLAB -> inNewTlab++;
                case "jdk.DataLoss" -> lostBytes += event.getLong("amount");
                case "jdk.BooleanFlag" -> readFlag(event.getString("name"), event.getBoolean("value"));
                case "jdk.ActiveRecording" -> readRecordingStart(event.getInstant("recordingStart"));
                case "jdk.JVMInformation" -> {
                    jvms.add(event.getLong("pid") + " " + event.getInstant("jvmStartTime"));
                    javaVersion = featureVersion(event.getString("jvmVersion"));
                }
                case "jdk.ActiveSetting" -> {
                    if ("enabled".equals(event.getString("name")) && "true".equals(event.getString("value"))) {
                        enabledEventTypes.add(event.getLong("id"));
                    }
                }
                default -> {
                    // says nothing about how the recording was made
                }
            }
        }

        private static Instant earlier(Instant known, Instant time) {
            return known == null || time.isBefore(known) ? time : known;
        }

        void readObject(Instant time, long size) {
            outside++;
            firstObject = earlier(firstObject, time);
            if (size <= SMALL_OBJECT_BYTES) {
                smallOutside++;
            }
        }

        void readRecordingStart(Instant start) {
            recordingStarts.add(start);
        }

        void readFlag(String name, boolean value) {
            if ("UseTLAB".equals(name)) {
                useTlab.add(value);
            } else if ("UseSerialGC".equals(name) || "UseParallelGC".equals(name)) {
                serialOrParallelGc |= value;
            }
        }

        AllocationEvidence evidence(boolean statedTlabOff, List<EventType> eventTypes) {
            // The events the figures come from: the other kind may have been enabled earlier or later.
            boolean everyObject = firstObject != null && (statedTlabOff || useTlab.contains(false));
            Instant first = everyObject ? firstObject : firstSample;
            return new AllocationEvidence(jvms.size(), Set.copyOf(useTlab), statedTlabOff,
                    serialOrParallelGc && javaVersion < FIRST_VERSION_WITHOUT_INLINE_EDEN,
                    outside, smallOutside, inNewTlab, samples, lostBytes,
                    missingStart(first), notKnown(first, eventTypes));
        }

        /**
         * The file lists every recording that ran in the JVM, not which of them it is. The last one to
         * start before the first allocation is the only one whose start can be here.
         */
        private Duration missingStart(Instant first) {
            return first == null ? Duration.ZERO : delay(recordingStarts.floor(first.plus(lateStart)), first);
        }

        /** The time from the start of a recording to the first allocation, or zero when it is short. */
        private Duration delay(Instant start, Instant first) {
            Duration gap = start == null ? Duration.ZERO : Duration.between(start, first);
            return gap.compareTo(lateStart) > 0 ? gap : Duration.ZERO;
        }

        private List<String> notKnown(Instant first, List<EventType> eventTypes) {
            List<String> open = new ArrayList<>();
            if (eventTypes.stream().noneMatch(type ->
                    "jdk.DataLoss".equals(type.getName()) && enabledEventTypes.contains(type.getId()))) {
                open.add("whether JFR lost events, because the file does not show that jdk.DataLoss was enabled.");
            }
            if (recordingStarts.isEmpty()) {
                open.add("whether the start of the recording is here, because the file has no jdk.ActiveRecording events.");
            } else if (first != null && missingStart(first).isZero()
                    && !delay(recordingStarts.first(), first).isZero()) {
                open.add("which recording this is. Several ran in the JVM; the allocations begin with a later one,"
                        + " and if it belongs to an earlier one, its start is missing.");
            }
            return List.copyOf(open);
        }
    }
}
