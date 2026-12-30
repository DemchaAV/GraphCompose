package com.demcha.compose.document.templates.data;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentPageSize;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.templates.api.DocumentTemplate;
import com.demcha.compose.document.templates.data.RecordFields.Field;
import com.demcha.compose.font.FontFamilyDefinition;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.DecodeHintType;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.NotFoundException;
import com.google.zxing.RGBLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.LoggerFactory;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * A shipped preset with the sample document its own gates render, ready to be drawn with other data.
 *
 * <p>The data is what the author fills in. A preset may take it inside a one-component record, a
 * document spec: that record is taken off here and put back when the document is drawn, so the
 * same field has the same path in every preset.</p>
 *
 * @param name     the preset's class name
 * @param data     the sample document's data
 * @param template the preset
 * @param spec     makes what the preset takes out of the data
 * @param margin   the session margin the preset asks its caller for, negative where it sets its own
 * @param marked   how a mark is written in the fields that do not take a plain word, by the field's name
 * @param fonts    the families the preset names and leaves to its caller to register
 */
record PresetDocument(String name, Object data, DocumentTemplate<Object> template, UnaryOperator<Object> spec,
                      double margin, Map<String, MarkedAs> marked, List<FontFamilyDefinition> fonts) {

    private static final String PACKAGE = "com.demcha.compose.document.templates.";

    /** How a mark is written in a field that does not take a plain word, and where it may be if not in the words. */
    enum MarkedAs {
        /** The address of a page: a preset may make a link of the field and set no text for it. */
        ADDRESS {
            @Override
            String of(Object sample, String mark) {
                return "https://" + mark + ".test/";
            }

            @Override
            String besideTheWords(Said said) {
                return said.links();
            }
        },
        /** An address that the page says in a QR code, which is read where a field is marked so. */
        ADDRESS_IN_A_CODE {
            @Override
            String of(Object sample, String mark) {
                return ADDRESS.of(sample, mark);
            }

            @Override
            String besideTheWords(Said said) {
                return said.code();
            }
        },
        /** After the sample's own words: a preset that chooses what it draws by them still finds them. */
        AFTER_ITS_WORDS {
            @Override
            String of(Object sample, String mark) {
                return sample + " " + mark;
            }
        };

        abstract String of(Object sample, String mark);

        /** What a mark written so may stand in where the words do not say it: nothing, for a text. */
        String besideTheWords(Said said) {
            return "";
        }
    }

    /**
     * What a drawn document says, each part in capitals and without spaces, as {@link #asRead} gives it.
     *
     * @param words the words of its pages, which a reader sees
     * @param links the addresses its links open, which a page need not show
     * @param code  what its QR code says; empty where no field is marked as an address in a code
     */
    record Said(String words, String links, String code) {

        String everything() {
            return words + " " + links + " " + code;
        }
    }

    /** A document whose every field takes a plain word, of a preset that brings its own fonts. */
    PresetDocument(String name, Object data, DocumentTemplate<Object> template, UnaryOperator<Object> spec, double margin) {
        this(name, data, template, spec, margin, Map.of(), List.of());
    }

    /**
     * The same document, with these fonts registered and these fields, where its data has them, marked
     * otherwise than by a plain word.
     */
    PresetDocument with(Map<String, MarkedAs> marks, List<FontFamilyDefinition> families) {
        Map<String, MarkedAs> own = new HashMap<>(marks);
        own.keySet().retainAll(RecordFields.of(data).stream().map(Field::name).toList());
        return new PresetDocument(name, data, template, spec, margin, own, families);
    }

    /** A copy of this document's data, or of a copy of it, with the mark in the field, written as the field takes it. */
    Object marked(Object copy, Field field, Object mark) {
        return RecordFields.with(copy, field, written(field, mark));
    }

    /** The mark as the field takes it. */
    Object written(Field field, Object mark) {
        MarkedAs as = marked.get(field.name());
        return as == null ? mark : as.of(RecordFields.get(data, field), mark.toString());
    }

    /** Whether the field takes the address of a page, which has no spaces and need not be among the words. */
    boolean isAnAddress(Field field) {
        return marked.get(field.name()) == MarkedAs.ADDRESS || marked.get(field.name()) == MarkedAs.ADDRESS_IN_A_CODE;
    }

    /** The preset would not draw the document, and why. */
    static final class Refused extends Exception {

        Refused(RuntimeException cause) {
            super(cause.getClass().getSimpleName() + ": " + cause.getMessage(), cause);
        }
    }

    /**
     * The preset and its sample.
     *
     * @param preset the preset as {@code family/Preset}
     * @param sample where its sample comes from, as {@code Fixtures.method} in the family's presets package
     */
    @SuppressWarnings("unchecked")
    static PresetDocument of(String preset, String sample) {
        String family = PACKAGE + preset.substring(0, preset.indexOf('/')) + ".presets.";
        String name = preset.substring(preset.indexOf('/') + 1);
        try {
            Method create = Class.forName(family + name).getMethod("create");
            Method fixture = Class.forName(family + sample.substring(0, sample.indexOf('.')))
                    .getDeclaredMethod(sample.substring(sample.indexOf('.') + 1));
            fixture.setAccessible(true);
            Object taken = fixture.invoke(null);
            Class<?> takes = (Class<?>) ((ParameterizedType) create.getGenericReturnType()).getActualTypeArguments()[0];
            if (takes != taken.getClass()) {
                throw new IllegalStateException(preset + " takes " + takes.getName() + ", its sample is " + taken.getClass());
            }
            RecordComponent[] components = takes.getRecordComponents();
            DocumentTemplate<Object> template = (DocumentTemplate<Object>) create.invoke(null);
            if (components.length > 1) {
                return new PresetDocument(name, taken, template, data -> data, margin(create.getDeclaringClass()));
            }
            return new PresetDocument(name, components[0].getAccessor().invoke(taken), template,
                    data -> wrapped(takes, components[0].getType(), data), margin(create.getDeclaringClass()));
        } catch (ReflectiveOperationException missing) {
            throw new IllegalStateException(preset + " has no sample " + sample, missing);
        }
    }

    private static Object wrapped(Class<?> spec, Class<?> type, Object data) {
        try {
            return spec.getConstructor(type).newInstance(data);
        } catch (ReflectiveOperationException broken) {
            throw new IllegalStateException(broken);
        }
    }

    private static double margin(Class<?> preset) throws IllegalAccessException {
        try {
            return preset.getField("RECOMMENDED_MARGIN").getDouble(null);
        } catch (NoSuchFieldException none) {
            return -1;
        }
    }

    /** The document drawn with this data, as a PDF. */
    byte[] pdf(Object data) throws Refused {
        return composed(data, DocumentSession::toPdfBytes);
    }

    /** The document drawn with this data, and where its layout put everything on it. */
    DrawnDocument drawn(Object data) throws Refused {
        return composed(data, DrawnDocument::of);
    }

    /** The texts and the pictures of the document drawn with this data. */
    PageContent content(Object data) throws Refused {
        return composed(data, session -> session.render(PageContent.reader(name)));
    }

    /** Why the preset would not lay out the document with this data, or null where it does. Nothing is drawn. */
    String refusal(Object data) {
        try {
            composed(data, DocumentSession::layoutGraph);
            return null;
        } catch (Refused refused) {
            return refused.getMessage();
        }
    }

    /**
     * Does the work with the session's error log off. A session logs a document it cannot draw as an
     * error, with its stack; in a reading of what the presets refuse those are the answers.
     */
    static <T> T withRefusalsUnlogged(Supplier<T> work) {
        Logger lifecycle = (Logger) LoggerFactory.getLogger("com.demcha.compose.document.lifecycle");
        Level level = lifecycle.getLevel();
        lifecycle.setLevel(Level.OFF);
        try {
            return work.get();
        } finally {
            lifecycle.setLevel(level);
        }
    }

    private interface Use<T> {
        T of(DocumentSession session) throws Exception;
    }

    private <T> T composed(Object data, Use<T> use) throws Refused {
        GraphCompose.DocumentBuilder document = GraphCompose.document();
        if (margin >= 0) {
            document.pageSize(DocumentPageSize.A4).margin(DocumentInsets.of(margin));
        }
        try (DocumentSession session = document.create()) {
            fonts.forEach(session::registerFontFamily);
            template.compose(session, spec.apply(data));
            return use.of(session);
        } catch (RuntimeException refused) {
            throw new Refused(refused);
        } catch (Exception broken) {
            throw new IllegalStateException(broken);
        }
    }

    /** The pages of the document drawn with this data, at two pixels to the point. */
    List<BufferedImage> pages(Object data) throws Refused {
        return pagesOf(pdf(data));
    }

    private static List<BufferedImage> pagesOf(byte[] pdf) {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDFRenderer renderer = new PDFRenderer(document);
            List<BufferedImage> pages = new ArrayList<>();
            for (int page = 0; page < document.getNumberOfPages(); page++) {
                pages.add(renderer.renderImage(page, 2));
            }
            return pages;
        } catch (IOException broken) {
            throw new UncheckedIOException(broken);
        }
    }

    /** The words of the pages when the document is drawn with this data, in capitals and without spaces. */
    String text(Object data) throws Refused {
        return said(data).words();
    }

    /** The words of the pages when the document is drawn with this data, as they stand. */
    String words(Object data) throws Refused {
        try (PDDocument document = Loader.loadPDF(pdf(data))) {
            return new PDFTextStripper().getText(document);
        } catch (IOException broken) {
            throw new UncheckedIOException(broken);
        }
    }

    /** What the document says when it is drawn with this data, in its words and beside them. */
    Said said(Object data) throws Refused {
        byte[] pdf = pdf(data);
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return new Said(asRead(new PDFTextStripper().getText(document)), asRead(linksOf(document)),
                    marked.containsValue(MarkedAs.ADDRESS_IN_A_CODE) ? asRead(codeOf(pdf)) : "");
        } catch (IOException broken) {
            throw new UncheckedIOException(broken);
        }
    }

    /** The addresses this preset's document has beside its words: those its links open and the one in its QR code. */
    String addressesIn(byte[] pdf) {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return linksOf(document) + (marked.containsValue(MarkedAs.ADDRESS_IN_A_CODE) ? " " + codeOf(pdf) : "");
        } catch (IOException broken) {
            throw new UncheckedIOException(broken);
        }
    }

    /**
     * Whether the document says the field's mark where it has to: a text in the words of a page, an address
     * there or as {@link MarkedAs#besideTheWords} says.
     */
    boolean isTold(Field field, Object mark, Said said) {
        return said.words().contains(mark.toString()) || isToldBesideTheWords(field, mark, said);
    }

    /** Whether the field is an address whose mark is only in a link or in the QR code, and not in the words. */
    boolean isToldBesideTheWords(Field field, Object mark, Said said) {
        MarkedAs as = marked.get(field.name());
        return as != null && !said.words().contains(mark.toString()) && as.besideTheWords(said).contains(mark.toString());
    }

    /** What the document's QR code says when it is drawn with this data; nothing where no page has one that can be read. */
    String code(Object data) throws Refused {
        return codeOf(pdf(data));
    }

    private static String codeOf(byte[] pdf) {
        for (BufferedImage page : pagesOf(pdf)) {
            int width = page.getWidth();
            RGBLuminanceSource light = new RGBLuminanceSource(width, page.getHeight(),
                    page.getRGB(0, 0, width, page.getHeight(), null, 0, width));
            try {
                return new MultiFormatReader().decode(new BinaryBitmap(new HybridBinarizer(light)),
                        Map.of(DecodeHintType.TRY_HARDER, true,
                                DecodeHintType.POSSIBLE_FORMATS, List.of(BarcodeFormat.QR_CODE))).getText();
            } catch (NotFoundException none) {
                // The next page may have it.
            }
        }
        return "";
    }

    /** Words in capitals, with no spaces and no thousands separators: as {@link Said} holds them, to be looked for there. */
    static String asRead(String words) {
        return words.replaceAll("[\\s,\\u00A0\\u202F]+", "").toUpperCase(Locale.ROOT);
    }

    private static String linksOf(PDDocument document) throws IOException {
        StringBuilder links = new StringBuilder();
        for (PDPage page : document.getPages()) {
            for (PDAnnotation annotation : page.getAnnotations()) {
                if (annotation instanceof PDAnnotationLink link && link.getAction() instanceof PDActionURI address) {
                    links.append(' ').append(address.getURI());
                }
            }
        }
        return links.toString();
    }
}
