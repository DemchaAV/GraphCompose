package com.demcha.compose.document.templates.data;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentPageSize;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.templates.api.DocumentTemplate;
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
import java.util.List;
import java.util.Locale;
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
 */
record PresetDocument(String name, Object data, DocumentTemplate<Object> template, UnaryOperator<Object> spec,
                      double margin) {

    private static final String PACKAGE = "com.demcha.compose.document.templates.";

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
        try (PDDocument document = Loader.loadPDF(pdf(data))) {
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

    /** What the document says when it is drawn with this data: see {@link #textOf(byte[])}. */
    String text(Object data) throws Refused {
        return textOf(pdf(data));
    }

    /** The words of a PDF and the addresses its links open, in capitals, with no spaces and no thousands separators. */
    static String textOf(byte[] pdf) {
        return wordsOf(pdf).replaceAll("[\\s,\\u00A0\\u202F]+", "").toUpperCase(Locale.ROOT);
    }

    /** The words of a PDF and the addresses its links open, as they stand. */
    static String wordsOf(byte[] pdf) {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            StringBuilder words = new StringBuilder(new PDFTextStripper().getText(document));
            for (PDPage page : document.getPages()) {
                for (PDAnnotation annotation : page.getAnnotations()) {
                    if (annotation instanceof PDAnnotationLink link && link.getAction() instanceof PDActionURI address) {
                        words.append(' ').append(address.getURI());
                    }
                }
            }
            return words.toString();
        } catch (IOException broken) {
            throw new UncheckedIOException(broken);
        }
    }
}
