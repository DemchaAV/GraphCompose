package com.demcha.compose.document.backend.fixed.pdf;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.MultiSectionDocument;
import com.demcha.compose.document.backend.fixed.pdf.options.PdfMetadataOptions;
import com.demcha.compose.document.output.DocumentMetadata;
import com.demcha.compose.document.output.DocumentProtection;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentLetterSpacing;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSString;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;

import static com.demcha.compose.document.backend.fixed.pdf.LetterSpacedPdf.letterSpacedResources;
import static com.demcha.compose.document.backend.fixed.pdf.LetterSpacedPdf.style;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Every PDF names the GraphCompose build that produced it, and never over what its author set.
 *
 * <p>Without metadata the information dictionary holds exactly one entry, the producer
 * {@code "GraphCompose <version>"}. With metadata the options decide: each field they set is
 * written as given, and a {@code null} one — the producer included — is left out, which is the
 * opt-out. Each case is read back from the saved file with PDFBox, on every path a render takes to
 * disk: one save or two, encrypted or not, one section or several, deterministic or not, and
 * through each public entry point.</p>
 */
class PdfProducerTest {

    private static final String DEFAULT_PRODUCER = DocumentMetadata.builder().build().getProducer();
    private static final String PASSWORD = "keep-out";
    private static final COSName PRODUCER = COSName.PRODUCER;
    private static final COSName CREATOR = COSName.CREATOR;

    @TempDir
    Path tempDir;

    // --- the default -------------------------------------------------------------------------

    @Test
    void theDefaultProducerNamesThisBuildsVersion() {
        // The test classpath carries core's filtered version descriptor, so the default must be
        // the versioned name, never the bare fallback a build without the resource gets.
        assertThat(DEFAULT_PRODUCER)
                .startsWith("GraphCompose ")
                .isNotEqualTo("GraphCompose")
                .doesNotContain("${");
    }

    @Test
    void aDocumentWithoutMetadataNamesOnlyTheDefaultProducer() throws Exception {
        byte[] pdf = render(session -> { });

        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDDocumentInformation info = document.getDocumentInformation();
            assertThat(info.getProducer()).isEqualTo(DEFAULT_PRODUCER);
            assertThat(infoKeys(info))
                    .describedAs("no creator, title or date is invented for a document without metadata")
                    .containsExactly("Producer");
        }
    }

    @Test
    void metadataWithOnlyATitleKeepsTheDefaultCreatorAndProducer() throws Exception {
        byte[] pdf = render(session -> session.metadata(DocumentMetadata.builder().title("Quarterly").build()));

        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDDocumentInformation info = document.getDocumentInformation();
            assertThat(info.getTitle()).isEqualTo("Quarterly");
            assertThat(info.getCreator()).isEqualTo("GraphCompose");
            assertThat(info.getProducer()).isEqualTo(DEFAULT_PRODUCER);
            assertThat(infoKeys(info)).containsExactly("Creator", "Producer", "Title");
        }
    }

    // --- explicit values win ------------------------------------------------------------------

    @Test
    void anExplicitProducerIsWrittenVerbatim() throws Exception {
        byte[] pdf = render(session -> session.metadata(DocumentMetadata.builder()
                .producer("Acme Reports 4.2").build()));

        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(document.getDocumentInformation().getProducer()).isEqualTo("Acme Reports 4.2");
        }
    }

    @Test
    void anExplicitCreatorKeepsTheDefaultProducer() throws Exception {
        byte[] pdf = render(session -> session.metadata(DocumentMetadata.builder()
                .creator("Acme Reports").build()));

        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDDocumentInformation info = document.getDocumentInformation();
            assertThat(info.getCreator()).isEqualTo("Acme Reports");
            assertThat(info.getProducer()).isEqualTo(DEFAULT_PRODUCER);
        }
    }

    @Test
    void handBuiltBackendOptionsKeepTheirOwnProducer() throws Exception {
        // Options built for the backend directly are explicit too: the default producer
        // applies only when no options are set at all.
        PdfMetadataOptions options = PdfMetadataOptions.builder().title("Direct").build();
        byte[] pdf = renderWith(PdfFixedLayoutBackend.builder().metadata(options).build());

        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(document.getDocumentInformation().getProducer()).isEqualTo(options.getProducer());
        }
    }

    // --- the opt-out --------------------------------------------------------------------------

    @Test
    void aNullProducerWritesNoProducer() throws Exception {
        byte[] pdf = render(session -> session.metadata(DocumentMetadata.builder().producer(null).build()));

        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDDocumentInformation info = document.getDocumentInformation();
            assertThat(info.getCOSObject().containsKey(PRODUCER))
                    .describedAs("producer(null) opts out: no default fills the gap")
                    .isFalse();
            assertThat(info.getCreator()).isEqualTo("GraphCompose");
        }
    }

    @Test
    void aNullCreatorAndProducerLeaveNeither() throws Exception {
        byte[] pdf = render(session -> session.metadata(DocumentMetadata.builder()
                .creator(null).producer(null).build()));

        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDDocumentInformation info = document.getDocumentInformation();
            assertThat(info.getCOSObject().containsKey(PRODUCER)).isFalse();
            assertThat(info.getCOSObject().containsKey(CREATOR)).isFalse();
            assertThat(infoKeys(info)).isEmpty();
        }
    }

    // --- encryption, on one save and on two ----------------------------------------------------

    @Test
    void anEncryptedSingleSaveDocumentNamesTheDefaultProducer() throws Exception {
        byte[] pdf = render(session -> session.protect(
                DocumentProtection.builder().userPassword(PASSWORD).build()));

        try (PDDocument document = Loader.loadPDF(pdf, PASSWORD)) {
            assertThat(document.isEncrypted()).isTrue();
            assertThat(letterSpacedResources(document.getPage(0)))
                    .describedAs("plain text: the document is saved once")
                    .isEmpty();
            assertThat(document.getDocumentInformation().getProducer()).isEqualTo(DEFAULT_PRODUCER);
        }
    }

    @Test
    void anEncryptedDoubleSaveDocumentNamesTheDefaultProducer() throws Exception {
        // Letter-spaced text is finished between two saves, with protection deferred to the second.
        byte[] pdf;
        try (DocumentSession session = GraphCompose.document()
                .pageSize(300, 160)
                .margin(DocumentInsets.of(20))
                .create()) {
            session.protect(DocumentProtection.builder().userPassword(PASSWORD).build());
            session.pageFlow(page -> page.addParagraph(p -> p
                    .text("TRACKED HEADING").textStyle(style(true, 10, DocumentLetterSpacing.points(1.8)))));
            pdf = session.toPdfBytes();
        }

        try (PDDocument document = Loader.loadPDF(pdf, PASSWORD)) {
            assertThat(document.isEncrypted()).isTrue();
            assertThat(letterSpacedResources(document.getPage(0)))
                    .describedAs("a letter-spaced resource: the document took the two-save path")
                    .hasSize(1);
            assertThat(new PDFTextStripper().getText(document).trim()).isEqualTo("TRACKED HEADING");
            assertThat(document.getDocumentInformation().getProducer()).isEqualTo(DEFAULT_PRODUCER);
        }
    }

    // --- several sections ----------------------------------------------------------------------

    @Test
    void sectionsWithoutMetadataNameTheDefaultProducer() throws Exception {
        byte[] pdf;
        try (MultiSectionDocument document = GraphCompose.documents()
                .section(section("Cover", null))
                .section(section("Body", null))
                .create()) {
            pdf = document.toPdfBytes();
        }

        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(document.getDocumentInformation().getProducer()).isEqualTo(DEFAULT_PRODUCER);
            assertThat(infoKeys(document.getDocumentInformation())).containsExactly("Producer");
        }
    }

    @Test
    void theFirstSectionWithMetadataDecidesTheProducer() throws Exception {
        byte[] pdf;
        try (MultiSectionDocument document = GraphCompose.documents()
                .section(section("Cover", null))
                .section(section("Body", DocumentMetadata.builder().producer(null).build()))
                .section(section("Appendix", DocumentMetadata.builder().producer("Appendix Producer").build()))
                .create()) {
            pdf = document.toPdfBytes();
        }

        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(document.getDocumentInformation().getCOSObject().containsKey(PRODUCER))
                    .describedAs("the body's metadata is the first stated, and it opts out")
                    .isFalse();
        }
    }

    @Test
    void anExplicitSectionProducerIsWrittenVerbatim() throws Exception {
        byte[] pdf;
        try (MultiSectionDocument document = GraphCompose.documents()
                .section(section("Cover", DocumentMetadata.builder().producer("Cover Producer").build()))
                .section(section("Body", null))
                .create()) {
            pdf = document.toPdfBytes();
        }

        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(document.getDocumentInformation().getProducer()).isEqualTo("Cover Producer");
        }
    }

    // --- deterministic output ------------------------------------------------------------------

    @Test
    void deterministicOutputWithTheDefaultProducerIsByteIdenticalAndIdentifiedByIt() throws Exception {
        byte[] first = renderWith(PdfFixedLayoutBackend.builder().deterministic(true).build());
        byte[] second = renderWith(PdfFixedLayoutBackend.builder().deterministic(true).build());

        assertThat(second).isEqualTo(first);
        assertIdentifiedByItsInfoWithTheDefaultProducer(first);
    }

    @Test
    void deterministicSectionsAreIdentifiedByTheDefaultProducer() throws Exception {
        byte[] pdf;
        try (MultiSectionDocument document = GraphCompose.documents()
                .section(section("Cover", null))
                .section(section("Body", null))
                .create()) {
            pdf = document.toPdfBytes(PdfFixedLayoutBackend.builder().deterministic(true).build());
        }

        assertIdentifiedByItsInfoWithTheDefaultProducer(pdf);
    }

    /**
     * The {@code /ID} of a deterministic render hashes the information dictionary, so it is
     * derived from the one that carries the producer only if the producer was written first.
     */
    private static void assertIdentifiedByItsInfoWithTheDefaultProducer(byte[] pdf) throws Exception {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDDocumentInformation info = document.getDocumentInformation();
            assertThat(info.getProducer()).isEqualTo(DEFAULT_PRODUCER);
            byte[] expected = PdfDeterminismWriter.documentId(info, Instant.parse("2000-01-01T00:00:00Z"));
            COSArray id = document.getDocument().getTrailer().getCOSArray(COSName.ID);
            assertThat(((COSString) id.getObject(0)).getBytes())
                    .describedAs("the /ID is derived from the dictionary that names the producer")
                    .isEqualTo(expected);
        }
    }

    // --- every entry point ---------------------------------------------------------------------

    @Test
    void everySessionEntryPointNamesTheDefaultProducer() throws Exception {
        Path defaultFile = tempDir.resolve("default.pdf");
        Path explicitFile = tempDir.resolve("explicit.pdf");
        byte[] bytes;
        byte[] streamed;
        byte[] rendered;
        try (DocumentSession session = GraphCompose.document(defaultFile)
                .pageSize(300, 160)
                .margin(DocumentInsets.of(20))
                .create()) {
            session.pageFlow(page -> page.addParagraph("Entry points"));
            bytes = session.toPdfBytes();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            session.writePdf(out);
            streamed = out.toByteArray();
            session.buildPdf();
            session.buildPdf(explicitFile);
            rendered = session.render(new PdfFixedLayoutBackend());
        }

        assertDefaultProducer("toPdfBytes", bytes);
        assertDefaultProducer("writePdf(OutputStream)", streamed);
        assertDefaultProducer("buildPdf()", Files.readAllBytes(defaultFile));
        assertDefaultProducer("buildPdf(Path)", Files.readAllBytes(explicitFile));
        assertDefaultProducer("render(backend)", rendered);
    }

    @Test
    void everyMultiSectionEntryPointNamesTheDefaultProducer() throws Exception {
        Path defaultFile = tempDir.resolve("sections-default.pdf");
        Path explicitFile = tempDir.resolve("sections-explicit.pdf");
        byte[] bytes;
        byte[] streamed;
        byte[] withBackend;
        try (MultiSectionDocument document = GraphCompose.documents(defaultFile)
                .section(section("Cover", null))
                .section(section("Body", null))
                .create()) {
            bytes = document.toPdfBytes();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.writePdf(out);
            streamed = out.toByteArray();
            document.buildPdf();
            document.buildPdf(explicitFile);
            withBackend = document.toPdfBytes(new PdfFixedLayoutBackend());
        }

        assertDefaultProducer("toPdfBytes", bytes);
        assertDefaultProducer("writePdf(OutputStream)", streamed);
        assertDefaultProducer("buildPdf()", Files.readAllBytes(defaultFile));
        assertDefaultProducer("buildPdf(Path)", Files.readAllBytes(explicitFile));
        assertDefaultProducer("toPdfBytes(backend)", withBackend);
    }

    // --- helpers -------------------------------------------------------------------------------

    private static void assertDefaultProducer(String entryPoint, byte[] pdf) throws Exception {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(document.getDocumentInformation().getProducer())
                    .describedAs(entryPoint)
                    .isEqualTo(DEFAULT_PRODUCER);
        }
    }

    private static Set<String> infoKeys(PDDocumentInformation info) {
        Set<String> keys = new TreeSet<>();
        info.getCOSObject().keySet().forEach(key -> keys.add(key.getName()));
        return keys;
    }

    private static byte[] render(Consumer<DocumentSession> configure) {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(300, 160)
                .margin(DocumentInsets.of(20))
                .create()) {
            configure.accept(session);
            session.pageFlow(page -> page.addParagraph("Producer"));
            return session.toPdfBytes();
        }
    }

    private static byte[] renderWith(PdfFixedLayoutBackend backend) throws Exception {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(300, 160)
                .margin(DocumentInsets.of(20))
                .create()) {
            session.pageFlow(page -> page.addParagraph("Producer"));
            return session.render(backend);
        }
    }

    private static DocumentSession section(String text, DocumentMetadata metadata) {
        DocumentSession section = GraphCompose.document()
                .pageSize(300, 160)
                .margin(DocumentInsets.of(20))
                .create();
        if (metadata != null) {
            section.metadata(metadata);
        }
        section.pageFlow(page -> page.addParagraph(text));
        return section;
    }
}
