package com.demcha.compose.architecture;

import com.demcha.compose.document.backend.fixed.pdf.PdfFallbackRuns;
import com.demcha.compose.document.backend.fixed.pdf.PdfFixedLayoutBackend;
import com.demcha.compose.document.backend.fixed.pdf.PdfFontLibraryFactory;
import com.demcha.compose.document.backend.fixed.pdf.PdfMeasurementResources;
import com.demcha.compose.document.backend.fixed.pdf.PdfOutputOptionsTranslator;
import com.demcha.compose.document.backend.fixed.pdf.handlers.BarcodeMatrices;
import com.demcha.compose.document.backend.fixed.pdf.handlers.BarcodeRuns;
import com.demcha.compose.document.backend.fixed.pdf.handlers.InlineSvgRasters;
import com.demcha.compose.document.backend.fixed.pdf.handlers.ParagraphSeating;
import com.demcha.compose.engine.render.pdf.GlyphFallbackLogger;
import com.demcha.compose.engine.render.pdf.PdfFont;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.Dependency;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Cross-module architecture guards, enforced at bytecode level. The engine
 * ({@code graph-compose-core}), the PDF backend ({@code graph-compose-render-pdf}),
 * the PPTX backend ({@code graph-compose-render-pptx}), the DOCX backend
 * ({@code graph-compose-render-docx}), and the built-in templates
 * ({@code graph-compose-templates}) only meet on one classpath here in the qa
 * module, so the boundaries <em>between</em> them can only be asserted from here.
 *
 * <p>These complement the intra-core {@code ModuleBoundaryArchTest} in the engine
 * module. In particular the templates &rarr; engine boundary went unguarded when
 * the templates left the engine jar: {@code PublicApiNoEngineLeakTest} and
 * {@code PdfBackendIsolationGuardTest} scan the engine's own sources only.
 *
 * <p>The PPTX and DOCX backends are built on the PDF backend, and each may use only
 * the classes of it named here ({@link #PDF_CLASSES_DOCX_USES},
 * {@link #PDF_CLASSES_PPTX_USES}). Two uses are not seen: a class read for its
 * compile-time constants alone, which leaves no trace in the bytecode, and a type that
 * is only handed from one call to the next.
 */
class CrossModuleBoundaryArchTest {

    // Every module's production classes on the qa classpath (engine + render-pdf +
    // render-pptx + render-docx + templates + testing). DO_NOT_INCLUDE_TESTS drops
    // qa's own test classes, which legitimately depend on all of them. It knows tests by
    // their folder: in a packaged build the tests jars of core and templates come along.
    private static final JavaClasses MODULE_CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.demcha.compose");

    private static final String TEMPLATES = "com.demcha.compose.document.templates..";
    private static final String[] PDF_BACKEND = {
            "com.demcha.compose.document.backend.fixed.pdf..",
            "com.demcha.compose.engine.render.pdf.."
    };
    private static final String[] PPTX_BACKEND = {
            "com.demcha.compose.document.backend.fixed.pptx..",
            "com.demcha.compose.document.backend.semantic.pptx.."
    };
    private static final String[] DOCX_BACKEND = {
            "com.demcha.compose.document.backend.semantic.docx.."
    };

    // The PDF option types sit in a package of the PDF backend's name but ship in the
    // engine jar, so using them is no use of render-pdf.
    private static final DescribedPredicate<JavaClass> SHIPPED_IN_RENDER_PDF =
            resideInAnyPackage(PDF_BACKEND).and(DescribedPredicate.not(
                    resideInAPackage("com.demcha.compose.document.backend.fixed.pdf.options..")));

    /** The render-pdf classes the DOCX backend may use, nested classes with their outer one. */
    private static final Map<Class<?>, String> PDF_CLASSES_DOCX_USES = Map.of(
            PdfFallbackRuns.class, "which font of a fallback chain draws each piece of a text",
            PdfFontLibraryFactory.class, "the measurement fonts, the ones the layout was measured with",
            PdfFont.class, "the widths, vertical metrics and glyph outlines of a measured face",
            BarcodeMatrices.class, "the same barcode cells as on the PDF page",
            InlineSvgRasters.class, "icons and shapes in a line of text, as pictures",
            ParagraphSeating.class, "how far a line's text is raised to sit by its cap band");

    /** The render-pdf classes the PPTX backend may use, nested classes with their outer one. */
    private static final Map<Class<?>, String> PDF_CLASSES_PPTX_USES = Map.of(
            PdfFixedLayoutBackend.class, "draws the slides and clipped regions carried as pictures",
            PdfMeasurementResources.class, "opens the fonts the slides are measured with",
            PdfOutputOptionsTranslator.class, "hands watermark, header and footer to that PDF render",
            PdfFont.class, "the widths and vertical metrics of a measured face, and the "
                    + "characters it can draw",
            GlyphFallbackLogger.class, "the same replacement for a character a face lacks, in "
                    + "watermark, header and footer",
            BarcodeMatrices.class, "the same barcode cells as on the PDF page",
            BarcodeRuns.class, "those cells merged into few rectangles",
            InlineSvgRasters.class, "the outlines of native paths, and as pictures the icons "
                    + "DrawingML cannot express",
            ParagraphSeating.class, "how far a line's text is raised to sit by its cap band");

    @Test
    void importedTheTemplatesAndEngineModuleClasses() {
        assertThat(MODULE_CLASSES.contain("com.demcha.compose.document.api.DocumentSession"))
                .as("the engine classes must be on the qa classpath")
                .isTrue();
        assertThat(MODULE_CLASSES.stream()
                .anyMatch(c -> c.getPackageName().startsWith("com.demcha.compose.document.templates")))
                .as("the templates classes must be on the qa classpath so the boundary rules have subjects")
                .isTrue();
        assertThat(MODULE_CLASSES.contain("com.demcha.compose.document.backend.fixed.pptx.PptxFixedLayoutBackend"))
                .as("the PPTX backend classes must be on the qa classpath so the POI rules have subjects")
                .isTrue();
    }

    @Test
    void importedTheDocxBackendClasses() {
        assertThat(MODULE_CLASSES.that(resideInAnyPackage(DOCX_BACKEND))
                .contain("com.demcha.compose.document.backend.semantic.docx.DocxSemanticBackend"))
                .as("the DOCX backend must be on the qa classpath, in the package its rules name")
                .isTrue();
    }

    @Test
    void templatesDoNotDependOnTheEngine() {
        ArchRule rule = noClasses()
                .that().resideInAPackage(TEMPLATES)
                .should().dependOnClassesThat().resideInAPackage("com.demcha.compose.engine..")
                .because("the built-in templates compose over the canonical DSL only — they must "
                        + "reach the engine through the public document.* API, never by referencing "
                        + "engine.* internals directly");

        rule.check(MODULE_CLASSES);
    }

    @Test
    void templatesStayBackendNeutral() {
        ArchRule rule = noClasses()
                .that().resideInAPackage(TEMPLATES)
                .should().dependOnClassesThat()
                .resideInAnyPackage("org.apache.pdfbox..", "org.apache.poi..")
                .because("templates are pure authoring code over the canonical DSL; PDFBox and POI "
                        + "live behind the render-backend seams, not in a preset");

        rule.check(MODULE_CLASSES);
    }

    @Test
    void theRenderBackendsDoNotDependOnTemplates() {
        ArchRule rule = noClasses()
                .that().resideInAnyPackage(concat(PDF_BACKEND, PPTX_BACKEND, DOCX_BACKEND))
                .should().dependOnClassesThat().resideInAPackage(TEMPLATES)
                .because("the render backends are template-agnostic — they render the resolved "
                        + "layout graph and know nothing about the built-in presets");

        rule.check(MODULE_CLASSES);
    }

    @Test
    void onlyRenderBackendsDependOnPoi() {
        // The two Office backends write their files with POI. Both are on the qa
        // classpath, and they are the only packages left out of the rule.
        ArchRule rule = noClasses()
                .that().resideOutsideOfPackages(concat(PPTX_BACKEND, DOCX_BACKEND))
                .should().dependOnClassesThat().resideInAPackage("org.apache.poi..")
                .because("POI is a render-backend implementation detail — the engine, the PDF "
                        + "backend, and the templates must stay free of it so the core artifact "
                        + "never drags the POI dependency in");

        rule.check(MODULE_CLASSES);
    }

    @Test
    void thePdfBackendDoesNotDependOnThePptxBackend() {
        // The reverse dependency is by design: the PPTX backend reuses the PDF
        // measurement stack and raster sub-renders for geometry identity.
        ArchRule rule = noClasses()
                .that().resideInAnyPackage(PDF_BACKEND)
                .should().dependOnClassesThat().resideInAnyPackage(PPTX_BACKEND)
                .because("the PDF backend is the reference implementation and must remain "
                        + "deployable without the PPTX artifact");

        rule.check(MODULE_CLASSES);
    }

    @Test
    void thePdfBackendDoesNotDependOnTheDocxBackend() {
        // As with PPTX, the reverse is by design: the DOCX backend measures and
        // draws with the PDF backend's fonts.
        ArchRule rule = noClasses()
                .that().resideInAnyPackage(PDF_BACKEND)
                .should().dependOnClassesThat().resideInAnyPackage(DOCX_BACKEND)
                .because("the PDF backend is the reference implementation and must remain "
                        + "deployable without the DOCX artifact");

        rule.check(MODULE_CLASSES);
    }

    @Test
    void theOfficeBackendsDoNotDependOnEachOther() {
        String reason = "the DOCX and PPTX artifacts are published separately, and neither "
                + "brings the other in";

        noClasses().that().resideInAnyPackage(DOCX_BACKEND)
                .should().dependOnClassesThat().resideInAnyPackage(PPTX_BACKEND)
                .because(reason).check(MODULE_CLASSES);
        noClasses().that().resideInAnyPackage(PPTX_BACKEND)
                .should().dependOnClassesThat().resideInAnyPackage(DOCX_BACKEND)
                .because(reason).check(MODULE_CLASSES);
    }

    @Test
    void theDocxBackendUsesOnlyTheListedPdfClasses() {
        assertUsesOfRenderPdf(DOCX_BACKEND, PDF_CLASSES_DOCX_USES);
    }

    @Test
    void thePptxBackendUsesOnlyTheListedPdfClasses() {
        assertUsesOfRenderPdf(PPTX_BACKEND, PDF_CLASSES_PPTX_USES);
    }

    private static void assertUsesOfRenderPdf(String[] backend, Map<Class<?>, String> listed) {
        // Class of render-pdf -> one place that uses it, for the message.
        Map<String, String> used = new TreeMap<>();
        for (JavaClass user : MODULE_CLASSES.that(resideInAnyPackage(backend))) {
            for (Dependency use : user.getDirectDependenciesFromSelf()) {
                JavaClass target = use.getTargetClass().getBaseComponentType();
                if (SHIPPED_IN_RENDER_PDF.test(target)) {
                    used.putIfAbsent(outermostName(target), use.getDescription());
                }
            }
        }
        TreeSet<String> listedNames = new TreeSet<>();
        listed.keySet().forEach(type -> listedNames.add(type.getName()));

        Map<String, String> unlisted = new TreeMap<>(used);
        unlisted.keySet().removeAll(listedNames);
        assertThat(unlisted)
                .as("render-pdf classes used without being listed: each one ties the two artifacts "
                        + "closer together, so it is listed with what it is needed for, or not used")
                .isEmpty();

        TreeSet<String> unused = new TreeSet<>(listedNames);
        unused.removeAll(used.keySet());
        assertThat(unused)
                .as("listed render-pdf classes nothing uses any more: take them off the list")
                .isEmpty();
    }

    private static String outermostName(JavaClass type) {
        String name = type.getName();
        int nested = name.indexOf('$');
        return nested < 0 ? name : name.substring(0, nested);
    }

    private static String[] concat(String[]... groups) {
        return Arrays.stream(groups).flatMap(Arrays::stream).toArray(String[]::new);
    }
}
