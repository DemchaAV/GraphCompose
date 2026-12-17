package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.layout.LayoutGraph;
import com.demcha.compose.document.layout.payloads.ParagraphFragmentPayload;
import com.demcha.compose.document.layout.payloads.ParagraphLine;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.font.DefaultFonts;
import com.demcha.compose.font.FontFamilyDefinition;
import com.demcha.compose.font.FontName;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the bounds on the font caches of {@link PdfFontLoader}, and that reaching a
 * bound never takes a font away from a session that is still using it.
 *
 * <p>Every test runs its sessions on the test thread, which is the thread whose
 * measurement cache they fill.</p>
 */
class PdfFontLoaderCacheBoundsTest {

    /** A small bundled face, copied to as many distinct custom sources as a test needs. */
    private static final String FACE_RESOURCE = "fonts/google/baijamjuree/BaiJamjuree-Regular.ttf";

    /** The tests fill the shared caches with throwaway sources; later test classes in this JVM need none of them. */
    @AfterAll
    static void dropThrowawaySources() {
        PdfFontLoader.RAW_FONT_CACHE.clear();
        PdfFontLoader.PARSED_FONT_CACHE.clear();
        PdfFontLoader.MEASUREMENT_CONTEXT.remove();
    }

    @Test
    void everyBundledFaceFitsUnderTheBoundSoBundledWorkloadsNeverEvict() {
        Set<String> bundledSources = DefaultFonts.bundledFamilies().stream()
                .flatMap(definition -> definition.fontSourceSet().stream())
                .flatMap(sources -> Stream.of(sources.regular(), sources.bold(), sources.italic(), sources.boldItalic()))
                .map(FontFamilyDefinition.FontBinarySource::description)
                .collect(Collectors.toSet());

        // Derived from the catalog: an empty derivation would make the bound below vacuous.
        assertThat(bundledSources).hasSizeGreaterThan(100);
        assertThat(bundledSources.size())
                .describedAs("one thread measuring every bundled face must not evict a measurement font or raw bytes")
                .isLessThanOrEqualTo(PdfFontLoader.MAX_FONT_SOURCES);
    }

    @Test
    void manyCustomFontSourcesKeepEveryCacheWithinItsBound(@TempDir Path tempDir) throws Exception {
        byte[] face = bundledFaceBytes();
        Path hotFile = tempDir.resolve("hot-face.ttf");
        Files.write(hotFile, face);
        String hotSource = hotFile.toAbsolutePath().toString();
        FontName hotName = FontName.of("HotFace");

        int sources = PdfFontLoader.MAX_FONT_SOURCES + 40;
        List<String> descriptions = new ArrayList<>(sources);
        // Held by the test, the first hot font keeps the thread's context reachable for the whole run.
        Object hotFont = null;
        PdfFontContext context = null;
        for (int i = 0; i < sources; i++) {
            Path file = tempDir.resolve("tenant-font-" + i + ".ttf");
            Files.write(file, face);
            descriptions.add(file.toAbsolutePath().toString());
            FontName name = FontName.of("TenantFont-" + i);
            // Every document also uses one face that stays in use across the whole run.
            try (DocumentSession session = sessionWith(fileFamily(name, file), fileFamily(hotName, hotFile))) {
                addParagraph(session, name, "Tenant " + i);
                addParagraph(session, hotName, "Shared heading " + i);
                session.layoutGraph();
                if (i == 0) {
                    context = currentContext();
                    hotFont = context.fonts.get(hotSource);
                }
            }
        }
        String first = descriptions.get(0);
        String last = descriptions.get(sources - 1);

        assertThat(PdfFontLoader.RAW_FONT_CACHE.size())
                .describedAs("raw font bytes after %d distinct custom sources", sources)
                .isLessThanOrEqualTo(PdfFontLoader.MAX_FONT_SOURCES);
        assertThat(PdfFontLoader.RAW_FONT_CACHE)
                .describedAs("the least recently used custom source has been evicted")
                .doesNotContainKey(first)
                .containsKey(last);

        assertThat(PdfFontLoader.PARSED_FONT_CACHE.size())
                .describedAs("parsed programs shared by every thread after %d distinct custom sources", sources)
                .isLessThanOrEqualTo(PdfFontLoader.MAX_TTF_CACHE_ENTRIES);
        assertThat(PdfFontLoader.PARSED_FONT_CACHE)
                .describedAs("the least recently used program has been evicted")
                .doesNotContainKey(first)
                .containsKey(last);

        assertThat(currentContext())
                .describedAs("a context one of whose fonts is in use stays the thread's context")
                .isSameAs(context);
        Map<String, ?> measurementFonts = context.fonts;
        assertThat(measurementFonts.size())
                .describedAs("measurement fonts cached by the thread after %d distinct custom sources", sources)
                .isLessThanOrEqualTo(PdfFontLoader.MAX_FONT_SOURCES);
        assertThat(measurementFonts)
                .describedAs("least recently used faces leave the cache; the face in use on every document stays")
                .doesNotContainKey(first)
                .containsKey(last)
                .containsKey(hotSource);
        assertThat(hotFont).isNotNull();
        assertThat(measurementFonts.get(hotSource))
                .describedAs("the face in use on every document was never evicted and loaded again")
                .isSameAs(hotFont);

        assertThat(context.getDocument().isClosed())
                .describedAs("eviction never closes the document that owns every font handed out")
                .isFalse();
    }

    @Test
    void sessionKeepsMeasuringAndRenderingItsFaceAfterTheThreadEvictsIt(@TempDir Path tempDir) throws Exception {
        byte[] face = bundledFaceBytes();
        Path file = tempDir.resolve("held-face.ttf");
        Files.write(file, face);
        String heldSource = file.toAbsolutePath().toString();
        FontName name = FontName.of("HeldFace");
        String first = "Ownership survives the bound";
        String second = "Measured again after eviction: QZJ 0123";

        try (DocumentSession holder = sessionWith(fileFamily(name, file))) {
            addParagraph(holder, name, first);
            List<Double> widthsBeforeEviction = lineWidths(holder.layoutGraph());
            // The session holds a font of the context, which keeps the context reachable.
            PdfFontContext context = currentContext();
            Map<String, ?> measurementFonts = context.fonts;
            assertThat(measurementFonts).containsKey(heldSource);

            // Other work on this thread loads more distinct faces than the cache keeps.
            for (int i = 0; i < PdfFontLoader.MAX_FONT_SOURCES; i++) {
                PdfFontLoader.loadMeasurementFont(new BytesSource(face, tempDir.resolve("filler-" + i).toString()));
            }
            assertThat(measurementFonts).doesNotContainKey(heldSource);
            assertThat(currentContext()).isSameAs(context);
            assertThat(context.getDocument().isClosed())
                    .describedAs("eviction never closes the document a held font belongs to")
                    .isFalse();

            addParagraph(holder, name, second);
            List<Double> widthsAfterEviction = lineWidths(holder.layoutGraph());

            assertThat(measurementFonts)
                    .describedAs("the session measured with the font it holds instead of loading the face again")
                    .doesNotContainKey(heldSource);
            assertThat(widthsAfterEviction.get(0)).isEqualTo(widthsBeforeEviction.get(0));
            assertThat(widthsAfterEviction).isEqualTo(freshSessionLineWidths(name, file, first, second));

            try (PDDocument rendered = Loader.loadPDF(holder.toPdfBytes())) {
                String text = new PDFTextStripper().getText(rendered);
                assertThat(text).contains(first).contains(second);
                assertThat(fontNames(rendered.getPage(0))).anyMatch(fontName -> fontName.contains("BaiJamjuree"));
            }
        }
    }

    private static List<Double> freshSessionLineWidths(FontName name, Path file, String... paragraphs)
            throws Exception {
        try (DocumentSession fresh = sessionWith(fileFamily(name, file))) {
            for (String paragraph : paragraphs) {
                addParagraph(fresh, name, paragraph);
            }
            return lineWidths(fresh.layoutGraph());
        }
    }

    /** The test thread's measurement context; the caller holds one of its fonts, which keeps it. */
    private static PdfFontContext currentContext() {
        WeakReference<PdfFontContext> reference = PdfFontLoader.MEASUREMENT_CONTEXT.get();
        assertThat(reference).describedAs("the thread has measured text").isNotNull();
        PdfFontContext context = reference.get();
        assertThat(context).describedAs("the context a held font belongs to").isNotNull();
        return context;
    }

    private static List<Double> lineWidths(LayoutGraph graph) {
        List<Double> widths = graph.fragments().stream()
                .map(fragment -> fragment.payload())
                .filter(ParagraphFragmentPayload.class::isInstance)
                .map(ParagraphFragmentPayload.class::cast)
                .flatMap(payload -> payload.lines().stream())
                .map(ParagraphLine::width)
                .toList();
        assertThat(widths).isNotEmpty();
        return widths;
    }

    private static List<String> fontNames(PDPage page) throws Exception {
        List<String> names = new ArrayList<>();
        for (COSName fontName : page.getResources().getFontNames()) {
            names.add(page.getResources().getFont(fontName).getName());
        }
        return names;
    }

    private static DocumentSession sessionWith(FontFamilyDefinition... families) {
        var builder = GraphCompose.document()
                .pageSize(400, 300)
                .margin(DocumentInsets.of(20));
        for (FontFamilyDefinition family : families) {
            builder.registerFontFamily(family);
        }
        return builder.create();
    }

    private static void addParagraph(DocumentSession session, FontName name, String text) {
        session.pageFlow(flow -> flow.addParagraph(paragraph -> paragraph.text(text)
                .textStyle(DocumentTextStyle.builder().fontName(name).build())));
    }

    private static FontFamilyDefinition fileFamily(FontName name, Path file) {
        return FontFamilyDefinition.files(name, file)
                .boldPath(file)
                .italicPath(file)
                .boldItalicPath(file)
                .build();
    }

    /** An in-memory face under a description of the test's choosing. */
    private record BytesSource(byte[] bytes, String description) implements FontFamilyDefinition.FontBinarySource {
        @Override
        public InputStream openStream() {
            return new ByteArrayInputStream(bytes);
        }
    }

    private static byte[] bundledFaceBytes() throws Exception {
        try (InputStream in = PdfFontLoaderCacheBoundsTest.class.getClassLoader().getResourceAsStream(FACE_RESOURCE)) {
            assertThat(in).describedAs(FACE_RESOURCE).isNotNull();
            return in.readAllBytes();
        }
    }
}
