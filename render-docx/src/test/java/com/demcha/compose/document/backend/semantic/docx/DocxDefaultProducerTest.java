package com.demcha.compose.document.backend.semantic.docx;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.output.DocumentMetadata;
import com.demcha.compose.document.style.DocumentInsets;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The versioned default producer as a Word file sees it.
 *
 * <p>Every metadata starts with the producer {@code "GraphCompose <version>"}. A Word file has no
 * field for a producer, so the export names it only when the caller stated one of their own;
 * the default is not theirs, and stays unreported whatever version it carries. Where the
 * creator is {@code null}, the producer is the application the file names — now the versioned
 * one.</p>
 */
class DocxDefaultProducerTest {

    private static final String DEFAULT_PRODUCER = DocumentMetadata.builder().build().getProducer();

    @Test
    void theDefaultProducerIsVersioned() {
        assertThat(DEFAULT_PRODUCER).startsWith("GraphCompose ").isNotEqualTo("GraphCompose");
    }

    @Test
    void aSessionSettingOnlyItsCreatorGetsNoProducerNote() throws Exception {
        AtomicReference<DocxExportReport> report = new AtomicReference<>();
        byte[] docx = export(DocumentMetadata.builder().creator("Billing").build(), report);

        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(docx))) {
            assertThat(document.getProperties().getExtendedProperties().getApplication()).isEqualTo("Billing");
        }
        assertThat(report.get().notes())
                .describedAs("the versioned default is not a producer the caller stated")
                .noneMatch(note -> note.subject().equals("producer"));
    }

    @Test
    void theBareProductNameStatedAsTheProducerIsTheCallersOwn() throws Exception {
        AtomicReference<DocxExportReport> report = new AtomicReference<>();
        export(DocumentMetadata.builder().creator("Billing").producer("GraphCompose").build(), report);

        assertThat(report.get().notes())
                .describedAs("the bare name is no longer the default, so a caller who set it is told")
                .anyMatch(note -> note.subject().equals("producer"));
    }

    @Test
    void withoutACreatorTheApplicationIsTheVersionedProducer() throws Exception {
        AtomicReference<DocxExportReport> report = new AtomicReference<>();
        byte[] docx = export(DocumentMetadata.builder().creator(null).build(), report);

        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(docx))) {
            assertThat(document.getProperties().getExtendedProperties().getApplication())
                    .isEqualTo(DEFAULT_PRODUCER);
        }
        assertThat(report.get().notes()).noneMatch(note -> note.subject().equals("producer"));
    }

    private static byte[] export(DocumentMetadata metadata, AtomicReference<DocxExportReport> report)
            throws Exception {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(400, 600)
                .margin(DocumentInsets.of(20))
                .create()) {
            session.metadata(metadata);
            session.pageFlow(page -> page.addParagraph("Body"));
            return session.export(new DocxSemanticBackend(report::set));
        }
    }
}
