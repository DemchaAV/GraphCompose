package com.demcha.compose.document.backend.semantic.docx;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.font.FontName;
import org.apache.poi.openxml4j.opc.ZipPackage;
import org.apache.poi.util.TempFile;
import org.apache.poi.util.TempFileCreationStrategy;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.Isolated;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowable;

/**
 * The package a document is built in is written once and let go of without being saved again.
 *
 * <p>Closing a package POI made in memory saves every part into a buffer of the package's own,
 * so an export that closed its document after writing it deflated every part twice — an embedded
 * font's included, about two fifths of a Lato export's time. What the closing did besides is
 * still owed: where POI is set to keep a package's parts in temporary files, each part's file is
 * deleted.</p>
 *
 * <p>The parts are put in files here, so what reads them can be seen. The report is handed over
 * once the bytes exist; a part's file deleted then is one nothing may read again, and a second
 * save would read every one of them. Keeping parts in files is a setting of POI's for the whole
 * JVM, so these tests run alone.</p>
 *
 * @author Artem Demchyshyn
 */
@Isolated
class DocxPackageReleaseTest {

    @TempDir
    Path folder;

    private final List<File> partFiles = new ArrayList<>();
    private boolean partsInFilesBefore;

    @BeforeEach
    void keepThePartsInFiles() {
        partsInFilesBefore = ZipPackage.useTempFilePackageParts();
        ZipPackage.setUseTempFilePackageParts(true);
        TempFile.setThreadLocalTempFileCreationStrategy(new Recorded(false));
    }

    @AfterEach
    void restore() {
        TempFile.setThreadLocalTempFileCreationStrategy(null);
        ZipPackage.setUseTempFilePackageParts(partsInFilesBefore);
    }

    @Test
    void thePackageIsNotSavedAgainOnceItsBytesAreHandedOver() throws Exception {
        List<File> deleted = new ArrayList<>();

        byte[] docx = export(report -> {
            for (File part : partFiles) {
                try {
                    Files.delete(part.toPath());
                } catch (IOException failure) {
                    throw new IllegalStateException(
                            "a part's file cannot be deleted (on Windows: it is still held open): " + part, failure);
                }
                deleted.add(part);
            }
        });

        assertThat(deleted).as("the parts were held in files, and every one was deleted").isNotEmpty();
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(docx))) {
            assertThat(DocxFontTableFixtures.fontParts(document))
                    .as("the bytes are the whole package, the embedded font included").isNotEmpty();
        }
    }

    @Test
    void everyPartIsLetGoOfOnceTheExportEnds() throws Exception {
        export(report -> {
        });

        assertThat(partFiles).as("the parts were held in files").isNotEmpty()
                .noneMatch(File::exists);
    }

    @Test
    void everyPartIsLetGoOfWhenTheExportFailsAfterItsBytesExist() {
        IllegalStateException refused = new IllegalStateException("the caller's sink refused the report");

        assertThatThrownBy(() -> export(report -> {
            throw refused;
        })).isSameAs(refused);

        assertThat(partFiles).as("the parts were held in files").isNotEmpty()
                .noneMatch(File::exists);
    }

    @Test
    void everyPartIsLetGoOfWhenTheExportFailsBeforeItsBytesExist() {
        // The document's own part, made first, cannot be written: the export fails on it, with
        // the parts made after it held.
        TempFile.setThreadLocalTempFileCreationStrategy(new Recorded(true));

        Throwable failure = catchThrowable(() -> export(report -> {
        }));

        assertThat(failure).as("the export failed writing the part that cannot be written").isNotNull();
        assertThat(causes(failure)).anySatisfy(cause -> assertThat(cause)
                .isInstanceOfSatisfying(FileSystemException.class,
                        denied -> assertThat(Path.of(denied.getFile())).isEqualTo(partFiles.get(0).toPath())));
        assertThat(partFiles).as("parts were made before the export failed").hasSizeGreaterThan(1)
                .noneMatch(File::exists);
    }

    private static List<Throwable> causes(Throwable failure) {
        List<Throwable> chain = new ArrayList<>();
        for (Throwable at = failure; at != null && !chain.contains(at); at = at.getCause()) {
            chain.add(at);
        }
        return chain;
    }

    private static byte[] export(Consumer<DocxExportReport> sink) throws Exception {
        DocumentTextStyle lato = DocumentTextStyle.builder().fontName(FontName.LATO).size(11).build();
        try (DocumentSession session = GraphCompose.document().pageSize(400, 600)
                .margin(DocumentInsets.of(20)).create()) {
            session.pageFlow(page -> page.addParagraph("Set in a face the document embeds", lato));
            return session.export(DocxSemanticBackend.builder().deterministic(true).reportSink(sink).build());
        }
    }

    /**
     * Makes each part's file in the test's folder and keeps a list of them. Where asked, the first
     * is a folder in place of a file, which a part can be made on but not written to.
     */
    private final class Recorded implements TempFileCreationStrategy {
        private final boolean firstUnwritable;

        Recorded(boolean firstUnwritable) {
            this.firstUnwritable = firstUnwritable;
        }

        @Override
        public File createTempFile(String prefix, String suffix) throws IOException {
            File file = firstUnwritable && partFiles.isEmpty()
                    ? Files.createTempDirectory(folder, prefix).toFile()
                    : Files.createTempFile(folder, prefix, suffix).toFile();
            partFiles.add(file);
            return file;
        }

        @Override
        public File createTempDirectory(String prefix) throws IOException {
            return Files.createTempDirectory(folder, prefix).toFile();
        }
    }
}
