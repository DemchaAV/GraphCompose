package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.image.DocumentImageData;

import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The fields of a document's data, found by walking its record components, and copies of the data
 * with one of them changed.
 *
 * <p>A field is a component that holds a value of its own: a text, a number, a picture, a whole
 * number, a flag, a choice, a level. Records, lists and optional values are walked into. A list gives its
 * first and its last element, or one element where it is empty. A value of a sealed type is walked by
 * the shape it has, so a list whose elements are of such a type, or hold one at any depth, gives every
 * element. A component of any other type stops the walk with the component's path, and so does a value of
 * a sealed type that is not there: a new kind of data cannot go by unread.</p>
 */
final class RecordFields {

    /** What a field holds. */
    enum Kind { TEXT, NUMBER, PICTURE, COUNT, FLAG, CHOICE, LEVEL }

    /** The steps to a list's first element and to its last. */
    static final String FIRST = "[0]";
    static final String LAST = "[-1]";
    /** More steps than any document's data has. */
    private static final int MOST_STEPS = 30;
    private static final Pattern ELEMENT = Pattern.compile("\\[(-?\\d+)]");

    /** The components that stay blank among filled neighbours: each takes words of its own kind only. */
    private static final List<String> WORDS_OF_ITS_OWN = List.of("icon", "link");

    /** A field: the components that lead to it, a list's element by its place, the last of two as {@code [-1]}. */
    record Field(List<String> steps, Kind kind) {

        /** Where the field stands, as {@code serviceLines.lines[0].title}. */
        String path() {
            return join(steps);
        }

        /** The path with a list's elements folded together, as {@code serviceLines.lines[].title}. */
        String name() {
            return folded(steps);
        }
    }

    /** A list, by the components that lead to it, and the type of its elements. */
    record ListField(List<String> steps, Type element) {

        /** Where the list stands, as {@code groups[0].staff}. */
        String path() {
            return join(steps);
        }

        /** What the list's elements are called, as {@code serviceLines.lines[]}. */
        String rows() {
            return folded(steps) + "[]";
        }
    }

    private RecordFields() {
    }

    /** Every field of the data, in the order the records declare them. */
    static List<Field> of(Object data) {
        List<Field> fields = new ArrayList<>();
        walk(data.getClass(), data, List.of(), fields, new ArrayList<>(), false);
        return List.copyOf(fields);
    }

    /** Every field of the data, those of every element of its lists too. */
    static List<Field> ofEveryElement(Object data) {
        List<Field> fields = new ArrayList<>();
        walk(data.getClass(), data, List.of(), fields, new ArrayList<>(), true);
        return List.copyOf(fields);
    }

    /** Every list of the data, in the order the records declare them. */
    static List<ListField> listsOf(Object data) {
        List<ListField> lists = new ArrayList<>();
        walk(data.getClass(), data, List.of(), new ArrayList<>(), lists, false);
        return List.copyOf(lists);
    }

    /** The first field of the data with this path or this name. */
    static Field field(Object data, String pathOrName) {
        return of(data).stream().filter(field -> field.path().equals(pathOrName) || field.name().equals(pathOrName))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("no field " + pathOrName));
    }

    /** The first list of the data whose elements are called this. */
    static ListField list(Object data, String rows) {
        return listsOf(data).stream().filter(list -> list.rows().equals(rows))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("no list " + rows));
    }

    private static void walk(Type type, Object value, List<String> steps, List<Field> fields, List<ListField> lists,
                             boolean everyElement) {
        Class<?> raw = raw(type);
        if (steps.size() > MOST_STEPS) {
            throw new IllegalArgumentException(join(steps) + " is " + steps.size()
                    + " steps down: a type on the way holds itself, and the walk has no end");
        }
        if (raw == List.class) {
            List<?> elements = value == null ? List.of() : (List<?>) value;
            lists.add(new ListField(steps, element(type)));
            if (everyElement || comesInShapes(element(type))) {
                for (int i = 0; i < Math.max(1, elements.size()); i++) {
                    walk(element(type), elements.isEmpty() ? null : elements.get(i), plus(steps, "[" + i + "]"),
                            fields, lists, everyElement);
                }
                return;
            }
            walk(element(type), elements.isEmpty() ? null : elements.get(0), plus(steps, FIRST), fields, lists, false);
            if (elements.size() > 1) {
                walk(element(type), elements.get(elements.size() - 1), plus(steps, LAST), fields, lists, false);
            }
        } else if (raw == Optional.class) {
            walk(element(type), content(value), steps, fields, lists, everyElement);
        } else if (isOfSeveralShapes(raw)) {
            if (value == null) {
                throw new IllegalArgumentException(join(steps) + " is a " + raw.getName()
                        + " of several shapes and holds none: the walk needs a sample that has one there");
            }
            walk(value.getClass(), value, steps, fields, lists, everyElement);
        } else if (raw.isRecord()) {
            for (RecordComponent component : raw.getRecordComponents()) {
                walk(component.getGenericType(), value == null ? null : read(component, value),
                        plus(steps, component.getName()), fields, lists, everyElement);
            }
        } else {
            fields.add(new Field(steps, kind(raw, steps)));
        }
    }

    /** Whether values of the type differ in shape: it is of several shapes, or holds such a type at any depth. */
    static boolean comesInShapes(Type type) {
        return comesInShapes(type, new HashSet<>());
    }

    /** The records on the way are looked into once, so a record that holds itself comes to an end. */
    private static boolean comesInShapes(Type type, Set<Class<?>> seen) {
        Class<?> raw = raw(type);
        if (raw == List.class || raw == Optional.class) {
            return comesInShapes(element(type), seen);
        }
        return isOfSeveralShapes(raw) || raw.isRecord() && seen.add(raw) && Arrays.stream(raw.getRecordComponents())
                .anyMatch(component -> comesInShapes(component.getGenericType(), seen));
    }

    /** Sealed, and not an enum: Java seals an enum too when one of its constants has a body. */
    private static boolean isOfSeveralShapes(Class<?> type) {
        return type.isSealed() && !type.isEnum();
    }

    private static Kind kind(Class<?> type, List<String> steps) {
        if (type == String.class) {
            return Kind.TEXT;
        }
        if (type == BigDecimal.class) {
            return Kind.NUMBER;
        }
        if (type == DocumentImageData.class) {
            return Kind.PICTURE;
        }
        if (type == int.class) {
            return Kind.COUNT;
        }
        if (type == boolean.class) {
            return Kind.FLAG;
        }
        if (type == OptionalDouble.class) {
            return Kind.LEVEL;
        }
        if (type.isEnum()) {
            return Kind.CHOICE;
        }
        throw new IllegalArgumentException(join(steps) + " is a " + type.getName()
                + ", which the walk does not know: decide how a field of this type is checked, "
                + "and give it a RecordFields.Kind");
    }

    /** What the data holds at the field; null where a list on the way is empty. */
    static Object get(Object data, Field field) {
        return get(data, field.steps());
    }

    /** What the data holds where the steps lead; null where a list on the way is empty. */
    static Object get(Object data, List<String> steps) {
        Object at = data;
        for (String step : steps) {
            if (at instanceof List<?> elements) {
                at = elements.isEmpty() ? null : content(elements.get(place(step, elements.size())));
            } else if (at != null) {
                at = content(read(component(at.getClass(), step), at));
            }
        }
        return at;
    }

    /**
     * Every value of a field that the data holds, with those of every element of its lists. Unlike the walk over the
     * fields it also takes data whose list of several shapes is empty: it needs no field there, only what is given.
     */
    static List<Object> valuesOf(Object data) {
        List<Object> values = new ArrayList<>();
        addValues(data, values);
        return values;
    }

    private static void addValues(Object value, List<Object> values) {
        if (value instanceof List<?> elements) {
            elements.forEach(element -> addValues(element, values));
        } else if (value instanceof Optional<?> optional) {
            addValues(content(optional), values);
        } else if (value != null && value.getClass().isRecord()) {
            for (RecordComponent component : value.getClass().getRecordComponents()) {
                addValues(read(component, value), values);
            }
        } else if (value != null) {
            values.add(value);
        }
    }

    /** Which element of a list of this size the step leads to. */
    private static int place(String step, int size) {
        Matcher element = ELEMENT.matcher(step);
        if (!element.matches()) {
            throw new IllegalArgumentException(step + " is no element of a list");
        }
        int place = Integer.parseInt(element.group(1));
        return place < 0 ? size + place : place;
    }

    /** What an optional value holds, or null; any other value as it is. */
    private static Object content(Object value) {
        return value instanceof Optional<?> optional ? optional.orElse(null) : value;
    }

    /** Whether a value says nothing: absent, blank, or made of nothing but such values. */
    static boolean blank(Object value) {
        if (value == null) {
            return true;
        }
        if (value instanceof String text) {
            return text.isBlank();
        }
        if (value instanceof List<?> elements) {
            return elements.stream().allMatch(RecordFields::blank);
        }
        if (value instanceof Optional<?> optional) {
            return blank(content(optional));
        }
        return value.getClass().isRecord() && Arrays.stream(value.getClass().getRecordComponents())
                .filter(RecordFields::carriesContent)
                .allMatch(component -> blank(read(component, value)));
    }

    /** A copy of the data with the field set, and everything else as it was. */
    static <T> T with(T data, Field field, Object value) {
        return replaced(data, field.steps(), old -> value, false);
    }

    /**
     * A copy of the data with the field set and the blank fields round it filled, for a block that
     * is drawn only when more than one of its fields is there. Round it are the field's own record
     * and up to two more steps above, which is the record that holds the list the field is in. An
     * icon and a link stay blank: one takes a preset's own words only, the other an address.
     */
    static <T> T withNeighbours(T data, Field field, Object value) {
        return replaced(data, field.steps(), old -> value, true);
    }

    /** A copy of the data with the list replaced. */
    static <T> T withList(T data, ListField list, List<?> elements) {
        return replaced(data, list.steps(), old -> List.copyOf(elements), false);
    }

    /** What the list holds, or one element of sample values where it is empty. */
    static List<Object> elementsOrSample(Object data, ListField list) {
        List<?> elements = (List<?>) get(data, list.steps());
        return elements == null || elements.isEmpty() ? List.of(sample(list.element())) : List.copyOf(elements);
    }

    @SuppressWarnings("unchecked")
    private static <T> T replaced(T data, List<String> steps, Function<Object, Object> change, boolean fill) {
        return (T) replaced(data.getClass(), data, steps, change, fill);
    }

    private static Object replaced(Type type, Object value, List<String> steps, Function<Object, Object> change,
                                   boolean fill) {
        if (raw(type) == Optional.class) {
            return Optional.ofNullable(replaced(element(type), content(value), steps, change, fill));
        }
        if (steps.isEmpty()) {
            return change.apply(value);
        }
        List<String> rest = steps.subList(1, steps.size());
        if (raw(type) == List.class) {
            List<Object> elements = new ArrayList<>(value == null ? List.of() : (List<?>) value);
            if (elements.isEmpty()) {
                elements.add(sample(element(type)));
            }
            int place = place(steps.get(0), elements.size());
            elements.set(place, replaced(element(type), elements.get(place), rest, change, fill));
            return List.copyOf(elements);
        }
        Class<?> record = raw(type).isSealed() ? value.getClass() : raw(type);
        List<Object> values = new ArrayList<>();
        for (RecordComponent component : record.getRecordComponents()) {
            Object old = value == null ? null : read(component, value);
            if (component.getName().equals(steps.get(0))) {
                values.add(replaced(component.getGenericType(), old, rest, change, fill));
            } else if (fill && steps.size() <= 3 && blank(old) && carriesContent(component)
                    && !WORDS_OF_ITS_OWN.contains(component.getName())) {
                values.add(sample(component.getGenericType()));
            } else {
                values.add(old);
            }
        }
        return create(record, values);
    }

    /** A flag, a count, a choice or a level is never blank and says nothing about whether its record is. */
    private static boolean carriesContent(RecordComponent component) {
        Class<?> type = component.getType();
        return !type.isPrimitive() && !type.isEnum() && type != OptionalDouble.class;
    }

    /** A value of the type with something in every text and number; no picture and no level. */
    private static Object sample(Type type) {
        Class<?> raw = raw(type);
        if (raw == String.class) {
            return "Sample";
        }
        if (raw == BigDecimal.class) {
            return new BigDecimal("1.00");
        }
        if (raw == int.class) {
            return 1;
        }
        if (raw == boolean.class) {
            return false;
        }
        if (raw == OptionalDouble.class) {
            return OptionalDouble.empty();
        }
        if (raw == List.class) {
            return List.of(sample(element(type)));
        }
        if (raw == Optional.class) {
            return Optional.ofNullable(sample(element(type)));
        }
        if (raw.isRecord()) {
            List<Object> values = new ArrayList<>();
            for (RecordComponent component : raw.getRecordComponents()) {
                values.add(sample(component.getGenericType()));
            }
            return create(raw, values);
        }
        return null;
    }

    private static Object create(Class<?> record, List<Object> values) {
        Class<?>[] types = Arrays.stream(record.getRecordComponents())
                .map(RecordComponent::getType).toArray(Class<?>[]::new);
        try {
            Constructor<?> constructor = record.getDeclaredConstructor(types);
            constructor.setAccessible(true);
            return constructor.newInstance(values.toArray());
        } catch (InvocationTargetException refused) {
            throw new IllegalArgumentException(record.getName() + " refused its values", refused.getCause());
        } catch (ReflectiveOperationException broken) {
            throw new IllegalStateException(broken);
        }
    }

    private static Object read(RecordComponent component, Object record) {
        try {
            component.getAccessor().setAccessible(true);
            return component.getAccessor().invoke(record);
        } catch (ReflectiveOperationException broken) {
            throw new IllegalStateException(broken);
        }
    }

    private static RecordComponent component(Class<?> record, String name) {
        return Arrays.stream(record.getRecordComponents())
                .filter(component -> component.getName().equals(name)).findFirst().orElseThrow();
    }

    private static Class<?> raw(Type type) {
        return type instanceof ParameterizedType generic ? (Class<?>) generic.getRawType() : (Class<?>) type;
    }

    /** What a list or an optional value is of. */
    private static Type element(Type type) {
        return ((ParameterizedType) type).getActualTypeArguments()[0];
    }

    private static List<String> plus(List<String> steps, String step) {
        List<String> longer = new ArrayList<>(steps);
        longer.add(step);
        return List.copyOf(longer);
    }

    private static String join(List<String> steps) {
        return String.join(".", steps).replace(".[", "[");
    }

    private static String folded(List<String> steps) {
        return ELEMENT.matcher(join(steps)).replaceAll("[]");
    }
}
