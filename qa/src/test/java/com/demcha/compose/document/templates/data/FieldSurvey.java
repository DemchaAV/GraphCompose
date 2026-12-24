package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.data.RecordFields.Field;
import com.demcha.compose.document.templates.data.RecordFields.Kind;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.BiFunction;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Which text and number fields of a preset's data reach the page.
 *
 * <p>One document is drawn with a different mark in every field, and the marks its page or its links
 * carry are found. A field whose mark is not there is then drawn alone, in the sample as it is and,
 * where the sample leaves it blank, once more with the fields round it filled. Only a field that
 * its own documents do not show is {@link State#LOST}: a document with every mark at once can hide a
 * field that a real one shows, a text that stands in another one's place among them.</p>
 *
 * <p>A preset can refuse a mark as too wide for its column, and whether it does depends on what the
 * sample has beside it. So every field is first laid out alone with the full mark; nothing is drawn
 * for that. One that is refused stays out of the document with every mark. A refusal is not a loss:
 * the field is drawn with shorter marks until one fits, and the refusal is kept beside what that mark
 * showed. A field no mark was drawn in is {@link State#REFUSED}.</p>
 */
final class FieldSurvey {

    enum State {
        /** The field's mark is on the page or in a link. */
        PRINTED,
        /** The document is drawn and the mark is nowhere in it. */
        LOST,
        /** The document is not drawn with any mark in the field. */
        REFUSED
    }

    /**
     * What became of one field.
     *
     * @param field      the field
     * @param state      whether its mark was found
     * @param refusal    why the preset would not draw the full mark, or null where it did
     * @param neighbours why the preset would not draw the field with the blank ones round it filled, or
     *                   null. The sample took the mark and did not show it, so the field is lost all the same
     */
    record Outcome(Field field, State state, String refusal, String neighbours) {
    }

    /**
     * A piece of work and what it is about, which its failure names.
     *
     * @param about what the work is about
     * @param work  the work
     */
    record Task<T>(String about, Callable<T> work) {
    }

    /** What every text mark opens with. The two letters stand in no sample, and nowhere else in a mark. */
    static final String TEXT_MARK = "QZ";

    /** What every number mark ends with, which no sample has either. */
    private static final String NUMBER_MARK = ".97";

    /** The mark of a field that is drawn alone, and the shorter ones tried when it does not fit. */
    private static final List<String> ALONE = List.of("QZVKX", "QZVK", "QZV", "QZ");
    private static final List<BigDecimal> ALONE_NUMBERS =
            List.of(new BigDecimal("7531.97"), new BigDecimal("731.97"), new BigDecimal("73.97"));
    private static final String LETTERS = "VKXHNBERTP";

    private FieldSurvey() {
    }

    /** The outcome of every text and number field of every preset, by preset. */
    static Map<String, List<Outcome>> of(List<PresetDocument> presets, int threads) {
        Map<PresetDocument, List<Field>> fields = new LinkedHashMap<>();
        for (PresetDocument preset : presets) {
            fields.put(preset, RecordFields.of(preset.data()).stream().filter(FieldSurvey::takesAMark).toList());
        }
        Map<PresetDocument, List<Boolean>> fit = forEach(fields, threads, FieldSurvey::takesTheFullMark);

        List<Task<Set<Field>>> together = new ArrayList<>();
        fields.forEach((preset, marked) -> together.add(new Task<>(preset.name() + " with every mark",
                () -> foundTogether(preset, IntStream.range(0, marked.size())
                        .filter(fit.get(preset)::get).mapToObj(marked::get).toList()))));
        Iterator<Set<Field>> shown = onThreads(threads, together).iterator();
        Map<PresetDocument, Set<Field>> found = new HashMap<>();
        fields.keySet().forEach(preset -> found.put(preset, shown.next()));

        Map<String, List<Outcome>> outcomes = new LinkedHashMap<>();
        forEach(fields, threads, (preset, field) -> found.get(preset).contains(field)
                ? new Outcome(field, State.PRINTED, null, null) : alone(preset, field))
                .forEach((preset, each) -> outcomes.put(preset.name(), each));
        return outcomes;
    }

    /** Asks the question about every field, and gives the answers by preset in the fields' order. */
    private static <T> Map<PresetDocument, List<T>> forEach(Map<PresetDocument, List<Field>> fields, int threads,
                                                            BiFunction<PresetDocument, Field, T> question) {
        List<Task<T>> questions = new ArrayList<>();
        fields.forEach((preset, all) -> all.forEach(field -> questions.add(
                new Task<>(preset.name() + " " + field.path(), () -> question.apply(preset, field)))));
        List<T> answers = onThreads(threads, questions);
        Map<PresetDocument, List<T>> byPreset = new LinkedHashMap<>();
        int from = 0;
        for (Map.Entry<PresetDocument, List<Field>> each : fields.entrySet()) {
            int to = from + each.getValue().size();
            byPreset.put(each.getKey(), List.copyOf(answers.subList(from, to)));
            from = to;
        }
        return byPreset;
    }

    /**
     * What the preset's own sample says that every mark of a kind has in it. Where there is any, a mark
     * could be found that is not there.
     */
    static List<String> marksInTheSample(PresetDocument preset) throws PresetDocument.Refused {
        String text = preset.text(preset.data());
        return Stream.of(TEXT_MARK, NUMBER_MARK).filter(text::contains).toList();
    }

    /** Whether a field can carry a mark a reader of the page would find. */
    static boolean takesAMark(Field field) {
        return field.kind() == Kind.TEXT || field.kind() == Kind.NUMBER;
    }

    /** The marks a field is given when it is drawn alone, the full one first. */
    private static List<?> marksAlone(Field field) {
        return field.kind() == Kind.TEXT ? ALONE : ALONE_NUMBERS;
    }

    private static boolean takesTheFullMark(PresetDocument preset, Field field) {
        return preset.refusal(RecordFields.with(preset.data(), field, marksAlone(field).get(0))) == null;
    }

    /** The fields of these whose marks a document with all of them shows; none where it is refused. */
    private static Set<Field> foundTogether(PresetDocument preset, List<Field> fields) {
        Map<Field, String> marks = new LinkedHashMap<>();
        Object data = preset.data();
        for (Field field : fields) {
            int ordinal = marks.size();
            String mark = field.kind() == Kind.TEXT ? textMark(ordinal) : numberMark(ordinal).toPlainString();
            marks.put(field, mark);
            data = RecordFields.with(data, field, field.kind() == Kind.TEXT ? mark : numberMark(ordinal));
        }
        try {
            String text = preset.text(data);
            marks.values().removeIf(mark -> !text.contains(mark));
            return Set.copyOf(marks.keySet());
        } catch (PresetDocument.Refused refused) {
            return Set.of();
        }
    }

    /** A mark of five letters. Every mark differs from the others and no two of them spell a third. */
    static String textMark(int ordinal) {
        int base = LETTERS.length();
        if (ordinal >= base * base * base) {
            throw new IllegalArgumentException("no mark number " + ordinal);
        }
        return TEXT_MARK + LETTERS.charAt(ordinal / base / base) + LETTERS.charAt(ordinal / base % base)
                + LETTERS.charAt(ordinal % base);
    }

    /** A number of four digits and two places, as wide as a price, and no other mark's. */
    static BigDecimal numberMark(int ordinal) {
        if (ordinal > 428) {
            throw new IllegalArgumentException("no mark number " + ordinal);
        }
        return new BigDecimal("7001.97").add(BigDecimal.valueOf(ordinal * 7L));
    }

    private static Outcome alone(PresetDocument preset, Field field) {
        boolean blank = RecordFields.blank(RecordFields.get(preset.data(), field));
        String refusal = null;
        for (Object mark : marksAlone(field)) {
            boolean shown;
            try {
                shown = preset.text(RecordFields.with(preset.data(), field, mark)).contains(mark.toString());
            } catch (PresetDocument.Refused refused) {
                refusal = refusal == null ? refused.getMessage() : refusal;
                continue;
            }
            if (!shown && blank) {
                try {
                    shown = preset.text(RecordFields.withNeighbours(preset.data(), field, mark)).contains(mark.toString());
                } catch (PresetDocument.Refused neighbours) {
                    return new Outcome(field, State.LOST, refusal, neighbours.getMessage());
                }
            }
            return new Outcome(field, shown ? State.PRINTED : State.LOST, refusal, null);
        }
        return new Outcome(field, State.REFUSED, refusal, null);
    }

    /** Runs the tasks on this many threads and gives their results in the tasks' order. */
    static <T> List<T> onThreads(int threads, List<Task<T>> tasks) {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<T> results = new ArrayList<>();
        try {
            for (Future<T> result : pool.invokeAll(tasks.stream().map(Task::work).toList())) {
                results.add(result.get());
            }
            return results;
        } catch (ExecutionException failed) {
            // The first task without a result is the one that failed.
            throw new IllegalStateException(tasks.get(results.size()).about() + ": " + failed.getCause(), failed.getCause());
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(stopped);
        } finally {
            pool.shutdownNow();
        }
    }
}
