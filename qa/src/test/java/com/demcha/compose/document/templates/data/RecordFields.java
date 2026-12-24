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
import java.util.List;
import java.util.function.Function;

/**
 * The fields of a document's data, found by walking its record components, and copies of the data
 * with one of them changed.
 *
 * <p>A field is a component that holds a value of its own: a text, a number, a picture, a whole
 * number, a flag, a choice. Records and lists are walked into; a list gives its first and its last
 * element, or one element where it is empty. A component of any other type stops the walk with the
 * component's path, so a new kind of data cannot go by unread.</p>
 */
final class RecordFields {

    /** What a field holds. */
    enum Kind { TEXT, NUMBER, PICTURE, COUNT, FLAG, CHOICE }

    private static final String FIRST = "[0]";
    private static final String LAST = "[-1]";

    /** A field: the components that lead to it, a list's element as {@code [0]} or {@code [-1]}. */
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
        walk(data.getClass(), data, List.of(), fields, new ArrayList<>());
        return List.copyOf(fields);
    }

    /** Every list of the data, in the order the records declare them. */
    static List<ListField> listsOf(Object data) {
        List<ListField> lists = new ArrayList<>();
        walk(data.getClass(), data, List.of(), new ArrayList<>(), lists);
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

    private static void walk(Type type, Object value, List<String> steps, List<Field> fields, List<ListField> lists) {
        Class<?> raw = raw(type);
        if (raw == List.class) {
            List<?> elements = value == null ? List.of() : (List<?>) value;
            lists.add(new ListField(steps, element(type)));
            walk(element(type), elements.isEmpty() ? null : elements.get(0), plus(steps, FIRST), fields, lists);
            if (elements.size() > 1) {
                walk(element(type), elements.get(elements.size() - 1), plus(steps, LAST), fields, lists);
            }
        } else if (raw.isRecord()) {
            for (RecordComponent component : raw.getRecordComponents()) {
                walk(component.getGenericType(), value == null ? null : read(component, value),
                        plus(steps, component.getName()), fields, lists);
            }
        } else {
            fields.add(new Field(steps, kind(raw, steps)));
        }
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

    private static Object get(Object data, List<String> steps) {
        Object at = data;
        for (String step : steps) {
            if (at instanceof List<?> elements) {
                at = elements.isEmpty() ? null : elements.get(step.equals(FIRST) ? 0 : elements.size() - 1);
            } else if (at != null) {
                at = read(component(at.getClass(), step), at);
            }
        }
        return at;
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
     * icon stays blank: it takes a preset's own words only.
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
        if (steps.isEmpty()) {
            return change.apply(value);
        }
        List<String> rest = steps.subList(1, steps.size());
        if (raw(type) == List.class) {
            List<Object> elements = new ArrayList<>(value == null ? List.of() : (List<?>) value);
            if (elements.isEmpty()) {
                elements.add(sample(element(type)));
            }
            int index = steps.get(0).equals(FIRST) ? 0 : elements.size() - 1;
            elements.set(index, replaced(element(type), elements.get(index), rest, change, fill));
            return List.copyOf(elements);
        }
        List<Object> values = new ArrayList<>();
        for (RecordComponent component : raw(type).getRecordComponents()) {
            Object old = value == null ? null : read(component, value);
            if (component.getName().equals(steps.get(0))) {
                values.add(replaced(component.getGenericType(), old, rest, change, fill));
            } else if (fill && steps.size() <= 3 && blank(old) && carriesContent(component)
                    && !component.getName().equals("icon")) {
                values.add(sample(component.getGenericType()));
            } else {
                values.add(old);
            }
        }
        return create(raw(type), values);
    }

    /** A flag, a count or a choice is never blank and says nothing about whether its record is. */
    private static boolean carriesContent(RecordComponent component) {
        Class<?> type = component.getType();
        return !type.isPrimitive() && !type.isEnum();
    }

    /** A value of the type with something in every text and number; no picture. */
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
        if (raw == List.class) {
            return List.of(sample(element(type)));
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

    private static Type element(Type list) {
        return ((ParameterizedType) list).getActualTypeArguments()[0];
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
        return join(steps).replace(FIRST, "[]").replace(LAST, "[]");
    }
}
