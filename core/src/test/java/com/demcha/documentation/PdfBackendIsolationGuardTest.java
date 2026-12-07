package com.demcha.documentation;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Architectural guard that keeps PDFBox out of the canonical document API, the
 * layered template surface, non-PDF fixed-layout contracts, and the public font
 * catalog. Templates compose against the canonical DSL and must stay
 * backend-neutral, so a preset or component that reached for a PDFBox type would
 * fail here. The {@code compose.font} package is the logical font catalog — it
 * names fonts, it never loads them (PDFBox loading belongs to the pdf backend
 * factory), so it is guarded too.
 */
class PdfBackendIsolationGuardTest {

    private static final Path PROJECT_ROOT = Path.of("").toAbsolutePath().normalize();
    private static final String PDFBOX_IMPORT_PREFIX = "import org.apache.pdfbox.";
    private static final String PDFBOX_REFERENCE = "org.apache.pdfbox.";
    private static final String DOCUMENT_IMPORT_PREFIX = "import com.demcha.compose.document.";
    private static final String BETA_MARKER_IMPORT = "import com.demcha.compose.document.api.Beta;";

    private static final Path FONT_ROOT =
            PROJECT_ROOT.resolve("src/main/java/com/demcha/compose/font");

    private static final List<Path> CANONICAL_ROOTS = List.of(
            PROJECT_ROOT.resolve("src/main/java/com/demcha/compose/GraphCompose.java"),
            PROJECT_ROOT.resolve("src/main/java/com/demcha/compose/document/api"),
            PROJECT_ROOT.resolve("src/main/java/com/demcha/compose/document/dsl"),
            PROJECT_ROOT.resolve("src/main/java/com/demcha/compose/document/node"),
            PROJECT_ROOT.resolve("src/main/java/com/demcha/compose/document/style"),
            PROJECT_ROOT.resolve("src/main/java/com/demcha/compose/document/table"),
            PROJECT_ROOT.resolve("src/main/java/com/demcha/compose/document/image"),
            PROJECT_ROOT.resolve("src/main/java/com/demcha/compose/document/layout"),
            PROJECT_ROOT.resolve("src/main/java/com/demcha/compose/document/snapshot"),
            PROJECT_ROOT.resolve("src/main/java/com/demcha/compose/document/templates"),
            PROJECT_ROOT.resolve("src/main/java/com/demcha/compose/document/backend/fixed"),
            // The public font catalog names logical fonts; it never loads them.
            // PDFBox loading lives in the graph-compose-render-pdf backend, so
            // compose.font must stay PDFBox-free. (FontShowcase, which authors a
            // preview document, is a document-layer helper under
            // document.showcase, not part of the font catalog.)
            PROJECT_ROOT.resolve("src/main/java/com/demcha/compose/font"));

    @Test
    void pdfboxShouldStayOutOfCanonicalAndNonPdfBackendContracts() throws IOException {
        Map<String, Set<String>> violations = new LinkedHashMap<>();
        for (Path file : canonicalJavaFiles()) {
            if (isPdfBackendFile(file)) {
                continue;
            }
            Set<String> references = pdfBoxReferencesIn(file);
            if (!references.isEmpty()) {
                violations.put(relative(file), references);
            }
        }

        assertThat(violations)
                .describedAs("PDFBox now lives entirely in the graph-compose-render-pdf module; the "
                        + "core must stay PDFBox-free. Canonical API and layout contracts should use "
                        + "document-level value objects such as DocumentPageSize, not PDFBox types.")
                .isEmpty();
    }

    @Test
    void fontCatalogStaysDocumentFree() throws IOException {
        // compose.font is the logical font catalog: it names fonts, it never loads
        // them. It must import nothing from the document layer (backends, options,
        // api) — the machine-checkable form of "the engine -> font -> document
        // cycle is broken". Backends materialize fonts behind the seam
        // (FontMetricsProvider / PdfFontLibraryFactory); the catalog only stores them.
        Map<String, Set<String>> violations = new LinkedHashMap<>();
        try (var stream = Files.walk(FONT_ROOT)) {
            List<Path> files = stream.filter(Files::isRegularFile)
                    .filter(p -> p.toString().endsWith(".java"))
                    .toList();
            for (Path file : files) {
                Set<String> references = documentImportsIn(file);
                if (!references.isEmpty()) {
                    violations.put(relative(file), references);
                }
            }
        }

        assertThat(violations)
                .describedAs("The com.demcha.compose.font catalog must not import "
                        + "com.demcha.compose.document.* — it names logical fonts and never "
                        + "loads them. A render backend (e.g. graph-compose-render-pdf) "
                        + "materializes fonts behind the FontMetricsProvider / "
                        + "PdfFontLibraryFactory seam.")
                .isEmpty();
    }

    private Set<String> documentImportsIn(Path file) throws IOException {
        Set<String> references = new TreeSet<>();
        for (String line : Files.readAllLines(file)) {
            String trimmed = line.trim();
            // The @Beta stability marker is metadata, not a dependency on the document
            // layer: the font catalog may carry it.
            if (trimmed.startsWith(DOCUMENT_IMPORT_PREFIX) && !trimmed.equals(BETA_MARKER_IMPORT)) {
                int semicolon = trimmed.indexOf(';');
                if (semicolon >= 0) {
                    references.add(trimmed.substring("import ".length(), semicolon).trim());
                }
            }
        }
        return references;
    }

    private List<Path> canonicalJavaFiles() throws IOException {
        List<Path> files = new ArrayList<>();
        for (Path root : CANONICAL_ROOTS) {
            if (Files.notExists(root)) {
                continue;
            }
            if (Files.isRegularFile(root)) {
                files.add(root);
                continue;
            }
            try (var stream = Files.walk(root)) {
                stream.filter(Files::isRegularFile)
                        .filter(p -> p.toString().endsWith(".java"))
                        .forEach(files::add);
            }
        }
        return files;
    }

    private boolean isPdfBackendFile(Path file) {
        String relative = relative(file);
        return relative.startsWith("src/main/java/com/demcha/compose/document/backend/fixed/pdf/");
    }

    private Set<String> pdfBoxReferencesIn(Path file) throws IOException {
        Set<String> references = new TreeSet<>();
        for (String line : Files.readAllLines(file)) {
            String trimmed = line.trim();
            if (trimmed.startsWith(PDFBOX_IMPORT_PREFIX)) {
                int semicolon = trimmed.indexOf(';');
                if (semicolon >= 0) {
                    references.add(trimmed.substring("import ".length(), semicolon).trim());
                }
            } else if (trimmed.contains(PDFBOX_REFERENCE)) {
                references.add(trimmed);
            }
        }
        return references;
    }

    private String relative(Path path) {
        return PROJECT_ROOT.relativize(path).toString().replace('\\', '/');
    }
}
