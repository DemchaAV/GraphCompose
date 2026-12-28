package com.demcha.compose.architecture;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.lang.ref.Reference;
import java.lang.ref.WeakReference;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every static field that holds something that can change is listed here with a reason.
 *
 * <p>Such a field is shared by every document and every thread of a process and is never
 * let go, so a new one is a decision, not a detail of a change. A field counts when it is
 * not final, or when its value is a map or a collection that can be written to, an atomic,
 * a {@link ThreadLocal}, a {@link ClassValue}, a {@link Reference}, a text buffer, a bit
 * set, the engine's {@code BoundedLruCache}, or an array that holds one of these or has a
 * slot nothing was put in yet.</p>
 *
 * <p>The verdict comes from the value, not from the declared type: a field of type
 * {@code Map} is a constant when it holds {@code Map.of()} and a cache when it holds a
 * {@code ConcurrentHashMap}. Reading a value initialises its class, so only fields whose
 * type could hold one of the above are read. A class or a field that cannot be read fails
 * the test.</p>
 *
 * <p>Not seen:</p>
 * <ul>
 *   <li>a cache inside an object that a static field holds, as the icon cache of
 *       {@code EmojiLibrary.DEFAULT} is, or inside a value of an unmodifiable map or
 *       collection;</li>
 *   <li>an object of any other kind that can change, a {@code ByteBuffer} for one;</li>
 *   <li>an array of a primitive type with any value but zero in it, and any other array
 *       with every slot filled: nothing tells it from a table of constants. An array that
 *       fills as it is used is therefore seen only while the tests before this one, in the
 *       same JVM, have not filled it.</li>
 * </ul>
 */
class StaticStateGuardTest {

    private static final String ROOT = "com.demcha.compose.";

    // DO_NOT_INCLUDE_TESTS knows a module's tests by their folder. The tests jars of core
    // and templates are on the qa classpath as well, and have to be left out by name.
    private static final JavaClasses PRODUCTION_CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .withImportOption(location -> !location.contains("-tests.jar"))
            .importPackages("com.demcha.compose");

    private static final List<Class<?>> STORES = List.of(
            Map.class, Collection.class, ThreadLocal.class, ClassValue.class, Reference.class,
            AtomicInteger.class, AtomicLong.class, StringBuilder.class, StringBuffer.class, BitSet.class);
    private static final String ATOMICS = "java.util.concurrent.atomic.";
    private static final String BOUNDED_LRU_CACHE =
            "com.demcha.compose.engine.components.content.BoundedLruCache";

    // The JDK's maps and collections that refuse every write. Any other one counts as
    // writable, so a kind this list does not know is reported, not passed.
    private static final List<String> UNMODIFIABLE = List.of(
            "java.util.ImmutableCollections$", "java.util.Collections$Unmodifiable",
            "java.util.Collections$Empty", "java.util.Collections$Singleton");

    private static final String SAID = "what the log has said in this process, to say it once";
    private static final String SAID_CAPPED = "what the log has said, capped: once full it starts "
            + "over, and the log may say a thing again";
    private static final String MARKS = "the preset's packaged marks, each read and parsed once";
    private static final String IMAGES = "the preset's packaged images, each read once";
    private static final String PROVIDER = "the backend found on the classpath, looked up once";

    /** Field, without the leading {@code com.demcha.compose.}, and why it is there. */
    private static final Map<String, String> LISTED = Map.ofEntries(
            // core
            Map.entry("document.backend.fixed.BackendProviders.fontMetrics", PROVIDER),
            Map.entry("document.backend.fixed.BackendProviders.fixedLayout", PROVIDER),
            Map.entry("document.backend.fixed.BackendProviders.fixedLayoutByFormat", PROVIDER),
            Map.entry("document.backend.semantic.SemanticBackendProviders.byFormat", PROVIDER),
            Map.entry("document.backend.fixed.UnreadSessionOptions.WARNED", SAID),
            Map.entry("font.FontLibrary.WARNED_FACE_ALIASES", SAID),
            Map.entry("engine.components.content.ImageSourceCache.SOURCE_CACHE",
                    "image bytes by source, capped"),
            Map.entry("engine.components.content.ImageSourceCache.METADATA_CACHE",
                    "image width, height and format by content, capped"),
            Map.entry("engine.components.content.ImageSourceCache.METADATA_DECODE_COUNT",
                    "counts the decodes the cache above did not save"),
            Map.entry("engine.measurement.FontLibraryTextMeasurementSystem.GLOBAL_LINE_METRICS_CACHE",
                    "line metrics by font, size and decoration, capped"),
            Map.entry("engine.text.markdown.MarkDownParser.PARSER", "one Markdown parser per thread"),
            Map.entry("engine.text.bidi.ArabicShaper.LETTERS",
                    "a table by code point, filled when the class starts; its free slots are "
                            + "code points it has no entry for"),
            Map.entry("engine.components.content.shape.StrokeColor.DEFAULT_STROKE_COLOR",
                    "a constant that was never declared final"),
            Map.entry("engine.components.content.text.TextStyle.DEFAULT_STYLE",
                    "a constant that was never declared final"),

            // render-pdf
            Map.entry("document.backend.fixed.pdf.PdfFixedLayoutBackend.WARNED_LEFT_OUT", SAID),
            Map.entry("document.backend.fixed.pdf.PdfFontLoader.RAW_FONT_CACHE",
                    "font bytes by source, capped"),
            Map.entry("document.backend.fixed.pdf.PdfFontLoader.PARSED_FONT_CACHE",
                    "parsed fonts by source, capped"),
            Map.entry("document.backend.fixed.pdf.PdfFontLoader.MEASUREMENT_CONTEXT",
                    "each thread's measurement fonts, held weakly"),
            Map.entry("engine.render.pdf.GlyphFallbackLogger.SEEN", SAID_CAPPED),
            Map.entry("engine.render.pdf.GlyphFallbackLogger.DEGRADED_FONTS", SAID_CAPPED),
            Map.entry("engine.render.pdf.GlyphFallbackLogger.ENCODABLE_BY_FONT",
                    "which characters a font can draw, capped"),

            // render-pptx
            Map.entry("document.backend.fixed.pptx.PptxFixedLayoutBackendProvider.WARNED", SAID),
            Map.entry("document.backend.fixed.pptx.handlers.PptxCapabilityNotes.WARNED", SAID),
            Map.entry("document.backend.fixed.pptx.PptxDeckFonts.EMBEDDABLE_BUNDLED",
                    "the bundled families that carry a font file, collected when the class starts"),

            // templates
            Map.entry("document.templates.core.identity.SvgGlyph.CACHE",
                    "one parsed glyph for each resource path asked for, not capped"),
            Map.entry("document.templates.cv.presets.CharcoalGoldIcons.CACHE", MARKS),
            Map.entry("document.templates.cv.presets.MidnightNavyIcons.CACHE", MARKS),
            Map.entry("document.templates.cv.presets.MintEditorial.SVG_CACHE", MARKS),
            Map.entry("document.templates.cv.presets.NavySidebarIcons.CACHE", IMAGES),
            Map.entry("document.templates.cv.presets.OrangeOpsIcons.SOURCES",
                    "the preset's packaged marks as text, each read once"),
            Map.entry("document.templates.cv.presets.OrangeOpsIcons.CACHE", MARKS),
            Map.entry("document.templates.cv.presets.OrangeOpsIcons.BADGES",
                    "the preset's marks on a disc, one for each mark and disc colour, not capped"),
            Map.entry("document.templates.cv.presets.ProfessionalSidebarIcons.CACHE", IMAGES),
            Map.entry("document.templates.cv.presets.SerifHeadlineIcons.CACHE", IMAGES),
            Map.entry("document.templates.cv.presets.SidebarPortrait.PORTRAIT_CACHE",
                    "the preset's placeholder portrait, read and parsed once"),
            Map.entry("document.templates.cv.presets.SlateOrangeIcons.CACHE", MARKS),
            Map.entry("document.templates.cv.presets.TealPulseIcons.CACHE", MARKS),
            Map.entry("document.templates.cv.presets.TerracottaRailIcons.CACHE", MARKS),
            Map.entry("document.templates.cv.presets.VioletGridIcons.CACHE", MARKS),
            Map.entry("document.templates.invoice.presets.ConsultingIcons.CACHE", IMAGES),
            Map.entry("document.templates.invoice.presets.LumaStudioIcons.CACHE", MARKS),
            Map.entry("document.templates.invoice.presets.MerchantIcons.CACHE", MARKS),
            Map.entry("document.templates.invoice.presets.MeteredIcons.CACHE", MARKS),
            Map.entry("document.templates.invoice.presets.ObsidianIcons.CACHE", MARKS),
            Map.entry("document.templates.invoice.presets.PaymentsIcons.CACHE", MARKS),
            Map.entry("document.templates.invoice.presets.PlatformIcons.CACHE", MARKS),
            Map.entry("document.templates.invoice.presets.SubscriptionIcons.CACHE", MARKS),
            Map.entry("document.templates.invoice.presets.WorkspaceIcons.CACHE", MARKS),
            Map.entry("document.templates.proposal.presets.EditorialIcons.CACHE", MARKS),
            Map.entry("document.templates.proposal.presets.IndigoIcons.CACHE", MARKS),
            Map.entry("document.templates.proposal.presets.NorthlineIcons.CACHE", IMAGES),
            Map.entry("document.templates.rota.presets.CobaltIcons.CACHE", MARKS));

    private static Scan production;

    @BeforeAll
    static void readTheProductionClasses() {
        production = scan(PRODUCTION_CLASSES.stream().map(JavaClass::getName).toList());
    }

    @Test
    void readsTheProductionClassesOfEveryModule() {
        List<String> oneOfEachModule = List.of(
                "com.demcha.compose.document.api.DocumentSession",
                "com.demcha.compose.document.backend.fixed.pdf.PdfFixedLayoutBackend",
                "com.demcha.compose.document.backend.fixed.pptx.PptxFixedLayoutBackend",
                "com.demcha.compose.document.backend.semantic.docx.DocxSemanticBackend",
                "com.demcha.compose.document.templates.core.identity.SvgGlyph",
                "com.demcha.compose.testing.layout.LayoutSnapshotAssertions",
                "com.demcha.compose.fonts.GraphComposeFonts",
                "com.demcha.compose.emoji.GraphComposeEmoji");

        assertThat(oneOfEachModule)
                .as("a module that is not imported has no static fields to report")
                .allMatch(PRODUCTION_CLASSES::contain);
    }

    @Test
    void leavesOutTheTestClassesOnTheClasspath() throws ClassNotFoundException {
        List<String> testClasses = List.of(
                "com.demcha.compose.architecture.ModuleBoundaryArchTest",
                "com.demcha.compose.document.templates.core.identity.ContactTest",
                StaticStateGuardTest.class.getName());

        for (String testClass : testClasses) {
            // Throws when the class is not on the classpath: then nothing was left out.
            load(testClass);
            assertThat(PRODUCTION_CLASSES.contain(testClass)).as(testClass).isFalse();
        }
    }

    @Test
    void readsEveryStaticFieldItHasToJudge() {
        assertThat(production.unreadable())
                .as("static fields nobody can vouch for, because reading them failed")
                .isEmpty();
    }

    @Test
    void everyStaticFieldThatCanChangeIsListed() {
        Set<String> unlisted = new TreeSet<>(production.stores());
        unlisted.removeAll(LISTED.keySet());

        assertThat(unlisted)
                .as("static fields that hold something that can change: keep the state in the "
                        + "session or the render instead, or list the field with its reason")
                .isEmpty();
    }

    @Test
    void everyListedFieldStillHoldsSomethingThatCanChange() {
        Set<String> gone = new TreeSet<>(LISTED.keySet());
        gone.removeAll(production.stores());

        assertThat(gone)
                .as("listed fields that are gone or cannot change any more: take them off the list")
                .isEmpty();
    }

    @Test
    void tellsAStoreFromAConstant() {
        Scan stores = scan(List.of(Stores.class.getName()));
        Scan constants = scan(List.of(Constants.class.getName(), Kind.class.getName()));

        assertThat(stores.stores())
                .containsExactlyInAnyOrderElementsOf(Arrays.stream(Stores.class.getDeclaredFields())
                        .filter(field -> !field.isSynthetic())
                        .map(StaticStateGuardTest::nameOf)
                        .toList());
        assertThat(constants.stores()).isEmpty();
        assertThat(stores.unreadable()).isEmpty();
        assertThat(constants.unreadable()).isEmpty();
    }

    @Test
    void reportsAFieldItCannotRead() {
        Scan scan = scan(List.of(FailsToStart.class.getName(), "com.demcha.compose.NoSuchClass"));

        assertThat(scan.unreadable()).hasSize(2);
        assertThat(scan.unreadable().get(0)).contains("FailsToStart.HELD");
        assertThat(scan.unreadable().get(1)).contains("NoSuchClass");
    }

    /**
     * @param stores     the static fields that hold something that can change
     * @param unreadable the classes and fields that could not be read, each with the reason
     */
    private record Scan(Set<String> stores, List<String> unreadable) {
    }

    private static Scan scan(List<String> classNames) {
        Scan scan = new Scan(new TreeSet<>(), new ArrayList<>());
        for (String className : classNames) {
            Field[] fields;
            try {
                fields = load(className).getDeclaredFields();
            } catch (ClassNotFoundException | LinkageError failure) {
                scan.unreadable().add(className + ": " + failure);
                continue;
            }
            for (Field field : fields) {
                // The compiler's own fields (an enum's $VALUES, a switch table, the assertion
                // flag) and the coverage agent's are synthetic.
                if (!Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) {
                    continue;
                }
                try {
                    if (canChange(field)) {
                        scan.stores().add(nameOf(field));
                    }
                } catch (ReflectiveOperationException | LinkageError | RuntimeException failure) {
                    scan.unreadable().add(nameOf(field) + ": " + failure);
                }
            }
        }
        return scan;
    }

    private static Class<?> load(String className) throws ClassNotFoundException {
        return Class.forName(className, false, StaticStateGuardTest.class.getClassLoader());
    }

    private static String nameOf(Field field) {
        return field.getDeclaringClass().getName().substring(ROOT.length()) + "." + field.getName();
    }

    private static boolean canChange(Field field) throws ReflectiveOperationException {
        if (!Modifier.isFinal(field.getModifiers())) {
            return true;
        }
        Class<?> declared = field.getType();
        boolean couldHoldAStore = declared.isArray() || isStoreType(declared)
                || STORES.stream().anyMatch(declared::isAssignableFrom);
        if (!couldHoldAStore) {
            return false;
        }
        field.setAccessible(true);
        return isStore(field.get(null));
    }

    private static boolean isStore(Object value) {
        if (value == null) {
            return false;
        }
        if (value.getClass().isArray()) {
            return isStoringArray(value);
        }
        if (value instanceof Map || value instanceof Collection) {
            return UNMODIFIABLE.stream().noneMatch(value.getClass().getName()::startsWith);
        }
        return isStoreType(value.getClass());
    }

    private static boolean isStoreType(Class<?> type) {
        return STORES.stream().anyMatch(store -> store.isAssignableFrom(type))
                || type.getName().startsWith(ATOMICS)
                || type.getName().equals(BOUNDED_LRU_CACHE);
    }

    /**
     * Whether an array holds a store or waits to be filled: a store or a {@code null} among
     * its elements or in a row of it, or nothing but zeros in an array of a primitive type.
     */
    private static boolean isStoringArray(Object array) {
        int length = Array.getLength(array);
        if (length == 0) {
            return false;
        }
        Object untouched = Array.get(Array.newInstance(array.getClass().getComponentType(), 1), 0);
        if (untouched != null) {
            for (int i = 0; i < length; i++) {
                if (!untouched.equals(Array.get(array, i))) {
                    return false;
                }
            }
            return true;
        }
        boolean nothingButZeros = true;
        for (Object element : (Object[]) array) {
            boolean stores = element == null || isStore(element);
            boolean numbers = element != null && element.getClass().isArray()
                    && element.getClass().getComponentType().isPrimitive();
            if (stores && !numbers) {
                return true;
            }
            // One row of zeros is no sign: a table of constants may well have one.
            nothingButZeros &= stores;
        }
        return nothingButZeros;
    }

    @SuppressWarnings("unused")
    private static final class Stores {
        static final Map<String, String> MAP = new HashMap<>();
        static final Map<String, String> CONCURRENT_MAP = new ConcurrentHashMap<>();
        static final Map<String, String> SYNCHRONIZED_MAP = Collections.synchronizedMap(new HashMap<>());
        static final Set<String> KEY_SET = ConcurrentHashMap.newKeySet();
        static final List<String> LIST = new ArrayList<>();
        static final List<String> LIST_OVER_AN_ARRAY = Arrays.asList("a", "b");
        static final Iterable<String> BEHIND_A_WIDER_TYPE = new ArrayList<>();
        static final Object BEHIND_OBJECT = new HashMap<String, String>();
        static final Number COUNTER = new AtomicInteger();
        static final AtomicReference<String> REFERENCE = new AtomicReference<>();
        static final ThreadLocal<String> PER_THREAD = new ThreadLocal<>();
        static final ClassValue<String> PER_CLASS = new ClassValue<>() {
            @Override
            protected String computeValue(Class<?> type) {
                return type.getName();
            }
        };
        static final WeakReference<String> WEAK = new WeakReference<>("a");
        static final StringBuilder BUFFER = new StringBuilder();
        static final StringBuffer OLD_BUFFER = new StringBuffer();
        static final BitSet BITS = new BitSet();
        static final AtomicInteger[] COUNTERS = {new AtomicInteger(), new AtomicInteger()};
        static final Object[] EMPTY_SLOTS = new Object[4];
        static final Object[][] ONE_EMPTY_SLOT = {{"a", "b"}, {"c", null}};
        static final int[] ZEROS = new int[4];
        static final double[][] ROWS_OF_ZEROS = new double[2][2];
        static String notFinal = "a";
        static int notFinalCount = 1;
    }

    @SuppressWarnings("unused")
    private static final class Constants {
        static final Map<String, String> EMPTY_MAP = Map.of();
        static final Map<String, String> MAP = Map.of("a", "b");
        static final Map<String, String> UNMODIFIABLE_MAP = Collections.unmodifiableMap(new HashMap<>());
        static final Set<String> SET = Set.copyOf(List.of("a", "b"));
        static final List<String> LIST = List.of("a", "b", "c");
        static final List<String> STREAMED = Arrays.asList("a", "b").stream().toList();
        static final List<String> NOTHING = Collections.emptyList();
        static final Object PLAIN = "a";
        static final int[] NO_SLOTS = new int[0];
        static final int[] NUMBERS = {0, 1, 2};
        static final String[] NAMES = {"a", "b"};
        static final double[][] ROWS = {{0, 0}, {1, 2}};
        static final int NUMBER = 3;
    }

    private enum Kind {
        ONE, TWO;

        int number() {
            assert this != TWO || ordinal() == 1;
            return ordinal() + 1;
        }
    }

    @SuppressWarnings("unused")
    private static final class FailsToStart {
        static final Map<String, String> HELD = fail();

        private static Map<String, String> fail() {
            throw new IllegalStateException("no display");
        }
    }
}
