package com.demcha.compose.document.backend.semantic.docx;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.dsl.ParagraphBuilder;
import com.demcha.compose.document.dsl.ShapeContainerBuilder;
import com.demcha.compose.document.node.ListMarker;
import com.demcha.compose.document.node.ParagraphNode;
import com.demcha.compose.document.output.DocumentMetadata;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.document.table.DocumentTableColumn;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * DOCX semantic backend output.
 */
class DocxSemanticBackendTest {

    @Test
    void chartExportsAsAWordChartWithItsDataInTheEmbeddedWorkbook() throws Exception {
        com.demcha.compose.document.chart.ChartData data =
                com.demcha.compose.document.chart.ChartData.builder()
                        .categories("Q1", "Q2")
                        .series("2024", 12.4, 15.1)
                        .series("2025", 14.0, 18.2)
                        .build();
        com.demcha.compose.document.chart.ChartSpec spec =
                com.demcha.compose.document.chart.ChartSpec.bar().data(data).build();

        byte[] docxBytes;
        try (DocumentSession session = GraphCompose.document()
                .pageSize(595, 842)
                .margin(DocumentInsets.of(36))
                .create()) {
            session.dsl().pageFlow().name("Flow")
                    .chart(spec)
                    .build();
            docxBytes = session.export(new DocxSemanticBackend());
        }

        // Read back through POI, as a reader of the file would: the chart part and its workbook.
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(docxBytes))) {
            assertThat(document.getTables()).as("no data table").isEmpty();
            assertThat(document.getCharts()).hasSize(1);
            try (org.apache.poi.xssf.usermodel.XSSFWorkbook book = document.getCharts().get(0).getWorkbook()) {
                org.apache.poi.xssf.usermodel.XSSFSheet sheet = book.getSheetAt(0);
                // Series names across the head, then a row per category, as Word lays out a chart's data.
                assertThat(sheet.getRow(0).getCell(1).getStringCellValue()).isEqualTo("2024");
                assertThat(sheet.getRow(0).getCell(2).getStringCellValue()).isEqualTo("2025");
                assertThat(sheet.getRow(1).getCell(0).getStringCellValue()).isEqualTo("Q1");
                assertThat(sheet.getRow(1).getCell(1).getNumericCellValue()).isEqualTo(12.4);
                assertThat(sheet.getRow(2).getCell(2).getNumericCellValue()).isEqualTo(18.2);
            }
        }
    }

    @Test
    void listsExportAsWordListItems() throws Exception {
        byte[] docxBytes;
        try (DocumentSession session = GraphCompose.document()
                .pageSize(595, 842)
                .margin(DocumentInsets.of(36))
                .create()) {
            session.dsl().pageFlow().name("Flow")
                    .addList("First", "Second")
                    .build();
            docxBytes = session.export(new DocxSemanticBackend());
        }

        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(docxBytes))) {
            List<String> texts = document.getParagraphs().stream()
                    .map(XWPFParagraph::getText).toList();
            // Word owns the marker now, so the item's text is the item and nothing more;
            // that the paragraph is a list item is asserted through w:numPr, in
            // DocxListNumberingTest.
            assertThat(texts).contains("First", "Second");
        }
    }

    @Test
    void nestedListItemsUseListLevelsRatherThanIndentCharacters() throws Exception {
        byte[] docxBytes;
        try (DocumentSession session = GraphCompose.document()
                .pageSize(595, 842)
                .margin(DocumentInsets.of(36))
                .create()) {
            session.dsl().pageFlow().name("Flow")
                    .addList(list -> list
                            .name("Outline")
                            .addItem("Level zero", l1 -> l1
                                    .addItem("Level one", l2 -> l2
                                            .addItem("Level two"))))
                    .build();
            docxBytes = session.export(new DocxSemanticBackend());
        }

        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(docxBytes))) {
            List<String> texts = document.getParagraphs().stream()
                    .map(XWPFParagraph::getText).toList();
            // Nesting is a list level rather than padding characters, so no indent
            // reaches the text. Without per-item markers the export still falls back to
            // the same depth cascade the fixed-layout pipeline uses (• ◦ ▪) — that it
            // does is asserted on the level definitions in DocxListNumberingTest.
            assertThat(texts).contains("Level zero", "Level one", "Level two");
        }
    }

    @Test
    void nestedListItemsKeepTheirCustomMarkers() throws Exception {
        byte[] docxBytes;
        try (DocumentSession session = GraphCompose.document()
                .pageSize(595, 842)
                .margin(DocumentInsets.of(36))
                .create()) {
            session.dsl().pageFlow().name("Flow")
                    .addList(list -> list
                            .marker("→")
                            .markerFor(1, ListMarker.custom("‣"))
                            .addItem("Root", child -> child.addItem("Child")))
                    .build();
            docxBytes = session.export(new DocxSemanticBackend());
        }

        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(docxBytes))) {
            List<String> texts = document.getParagraphs().stream()
                    .map(XWPFParagraph::getText).toList();
            assertThat(texts).contains("Root", "Child");

            // The claim is about which marker each depth gets, and the markers now live
            // in the list definition rather than in the text. The per-depth override
            // survives; the flat-list marker("→") does not leak into nested fallbacks —
            // depth 0 takes the cascade bullet exactly as fixed-layout rendering does
            // (markerFor(0, ...) is the way to control depth 0).
            var levels = document.getNumbering()
                    .getAbstractNum(java.math.BigInteger.ZERO).getAbstractNum().getLvlList();
            assertThat(levels.get(0).getLvlText().getVal()).isEqualTo("•");
            assertThat(levels.get(1).getLvlText().getVal()).isEqualTo("‣");
        }
    }

    @Test
    void aRichListItemKeepsOneWordRunPerAuthoredRun() throws Exception {
        try (XWPFDocument document = new XWPFDocument(
                new ByteArrayInputStream(richListDocx(true, report -> { })))) {
            List<XWPFParagraph> paragraphs = document.getParagraphs().stream()
                    .filter(p -> !p.getText().isBlank())
                    .toList();
            assertThat(paragraphs).hasSize(2);

            // Both items are one Word list's, which draws the marker; the item's text is
            // all there, and which piece of an item is bold is kept as well.
            assertThat(paragraphs.get(0).getText()).isEqualTo("Plain item");
            XWPFParagraph rich = paragraphs.get(1);
            assertThat(rich.getNumID()).isNotNull().isEqualTo(paragraphs.get(0).getNumID());
            assertThat(rich.getText()).isEqualTo("Status: pending");
            assertThat(rich.getRuns().stream().map(XWPFRun::text).toList())
                    .as("one run each")
                    .containsExactly("Status: ", "pending");
            assertThat(rich.getRuns().stream().map(XWPFRun::isBold).toList())
                    .as("and only the bold run is bold")
                    .containsExactly(true, false);
        }
    }

    @Test
    void aRichListItemOptedIntoMarkerGeometryTakesItsColumnAndKeepsItsRunsOtherwise() throws Exception {
        // With the opt-in the layout sets the marker in a column of its own, which the Word
        // list's level takes; without it, the level keeps the stated one. Which runs the item is
        // made of, and their styles, are the same either way, and no marker is among them. The page
        // refuses such an item without the opt-in, so that half is exported with no layout.
        AtomicReference<DocxExportReport> plainReport = new AtomicReference<>();
        AtomicReference<DocxExportReport> optedReport = new AtomicReference<>();
        byte[] plainDocx = richListDocx(false, plainReport::set);
        byte[] optedDocx = richListDocx(true, optedReport::set);
        assertThat(plainReport.get().bySubject().get("measured geometry")).as("not laid out, for want of the opt-in")
                .singleElement().extracting(DocxExportReport.Note::detail).asString().contains("hangingIndent(true)");
        assertThat(optedReport.get().bySubject()).as("laid out").doesNotContainKey("measured geometry");
        List<String> plain = runStructure(plainDocx);
        List<String> opted = runStructure(optedDocx);
        assertThat(plain).isEqualTo(opted)
                .containsExactly("Plain item|bold=false", "Status: |bold=true", "pending|bold=false");
        try (XWPFDocument stated = new XWPFDocument(new ByteArrayInputStream(plainDocx));
             XWPFDocument column = new XWPFDocument(new ByteArrayInputStream(optedDocx))) {
            assertThat(DocxListLevels.column(stated)).isEqualTo(180);
            assertThat(DocxListLevels.column(column)).isNotEqualTo(180);
        }
    }

    @Test
    void aDrawnListMarkerIsItsPictureAndATextMarkerKeepsItsOwnStyle() throws Exception {
        byte[] docxBytes;
        try (DocumentSession session = GraphCompose.document()
                .pageSize(595, 842)
                .margin(DocumentInsets.of(36))
                .create()) {
            session.dsl().pageFlow().name("Flow")
                    .addList(list -> list
                            .hangingIndent(true)
                            .marker(m -> m.dot(4.0, DocumentColor.rgb(0, 0x88, 0x88)))
                            .items("Drawn marker item"))
                    .addList(list -> list
                            .hangingIndent(true)
                            .marker(m -> m.color("•", DocumentColor.rgb(0, 0x88, 0x88)))
                            .items("Coloured marker item"))
                    .build();
            docxBytes = session.export(new DocxSemanticBackend());
        }

        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(docxBytes))) {
            List<XWPFParagraph> paragraphs = document.getParagraphs().stream()
                    .filter(p -> !p.getText().isBlank())
                    .toList();
            assertThat(paragraphs).hasSize(2);

            // A disc is the picture it draws — not a bullet nobody asked for — followed by a
            // tab to where the page starts the item: the disc's width and markerGap past it.
            XWPFParagraph drawn = paragraphs.get(0);
            assertThat(drawn.getText()).isEqualTo("\tDrawn marker item");
            assertThat(drawn.getRuns().stream().filter(run -> !run.getEmbeddedPictures().isEmpty()))
                    .as("the disc").hasSize(1);
            var stops = drawn.getCTP().getPPr().getTabs().getTabArray();
            assertThat(stops).hasSize(1);
            assertThat(DocxTwips.of(stops[0].getPos())).as("the disc's width and the gap after it")
                    .isEqualTo(Math.round((4.0 + com.demcha.compose.document.node.ListNode.DEFAULT_MARKER_GAP) * 20));

            // A marker written as text keeps the colour it was given, because a
            // run colour is something Word holds.
            XWPFParagraph coloured = paragraphs.get(1);
            assertThat(coloured.getText()).isEqualTo("•\tColoured marker item");
            assertThat(coloured.getRuns().stream().map(XWPFRun::text).toList())
                    .containsExactly("", "•", "\t", "Coloured marker item");
            assertThat(coloured.getRuns().get(1).getColor())
                    .as("the marker's own colour")
                    .isEqualTo("008888");
            assertThat(coloured.getRuns().get(3).getColor())
                    .as("and the item's text does not take it")
                    .isNotEqualTo("008888");
        }
    }

    private static byte[] richListDocx(boolean hangingIndent, Consumer<DocxExportReport> report) throws Exception {
        try (DocumentSession session = GraphCompose.document()
                .pageSize(595, 842)
                .margin(DocumentInsets.of(36))
                .create()) {
            session.dsl().pageFlow().name("Flow")
                    .addList(list -> list
                            .dash()
                            .hangingIndent(hangingIndent)
                            .addItem("Plain item")
                            .addItem(t -> t.bold("Status: ").plain("pending")))
                    .build();
            return session.export(new DocxSemanticBackend(report));
        }
    }

    private static List<String> runStructure(byte[] docxBytes) throws Exception {
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(docxBytes))) {
            return document.getParagraphs().stream()
                    .filter(p -> !p.getText().isBlank())
                    .flatMap(p -> p.getRuns().stream())
                    .map(run -> run.text() + "|bold=" + run.isBold())
                    .toList();
        }
    }

    @Test
    void listInsideASectionIsExported() throws Exception {
        byte[] docxBytes;
        try (DocumentSession session = GraphCompose.document()
                .pageSize(595, 842)
                .margin(DocumentInsets.of(36))
                .create()) {
            session.dsl().pageFlow().name("Flow")
                    .addSection("Wrapper", s -> s.addList("Inside section"))
                    .build();
            docxBytes = session.export(new DocxSemanticBackend());
        }

        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(docxBytes))) {
            List<String> texts = document.getParagraphs().stream()
                    .map(XWPFParagraph::getText).toList();
            // writeNode recurses through section/container wrappers, so the
            // nested list is not dropped.
            assertThat(texts).contains("Inside section");
        }
    }

    @Test
    void emptyListExportsNothingAndDoesNotFail() throws Exception {
        byte[] docxBytes;
        try (DocumentSession session = GraphCompose.document()
                .pageSize(595, 842)
                .margin(DocumentInsets.of(36))
                .create()) {
            session.dsl().pageFlow().name("Flow")
                    .addParagraph(paragraph -> paragraph.text("Before"))
                    .addList(list -> list.name("Empty"))
                    .build();
            docxBytes = session.export(new DocxSemanticBackend());
        }

        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(docxBytes))) {
            List<String> texts = document.getParagraphs().stream()
                    .map(XWPFParagraph::getText).toList();
            assertThat(texts).contains("Before");
            assertThat(texts).noneMatch(t -> t.contains("•"));
        }
    }

    @Test
    void exportProducesDocxWithParagraphAndTableContent() throws Exception {
        byte[] docxBytes;
        try (DocumentSession session = GraphCompose.document()
                .pageSize(595, 842)
                .margin(DocumentInsets.of(36))
                .create()) {

            session.dsl()
                    .pageFlow()
                    .name("Flow")
                    .addParagraph(paragraph -> paragraph
                            .name("Title")
                            .text("Hello Word")
                            .textStyle(DocumentTextStyle.builder().size(20).build()))
                    .addTable(table -> table
                            .columns(DocumentTableColumn.auto(), DocumentTableColumn.auto())
                            .row("R1C1", "R1C2")
                            .row("R2C1", "R2C2"))
                    .build();

            docxBytes = session.export(new DocxSemanticBackend());
        }

        assertThat(docxBytes).isNotEmpty();

        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(docxBytes))) {
            List<XWPFParagraph> paragraphs = document.getParagraphs();
            assertThat(paragraphs).isNotEmpty();
            assertThat(paragraphs.stream().map(XWPFParagraph::getText))
                    .anyMatch(text -> text.contains("Hello Word"));

            List<XWPFTable> tables = document.getTables();
            assertThat(tables).hasSize(1);
            XWPFTable table = tables.get(0);
            assertThat(table.getRows()).hasSize(2);
            assertThat(table.getRow(0).getCell(0).getText().trim()).isEqualTo("R1C1");
            assertThat(table.getRow(1).getCell(1).getText().trim()).isEqualTo("R2C2");
        }
    }

    @Test
    void exportPropagatesSessionLevelMetadataIntoCoreProperties() throws Exception {
        byte[] docxBytes;
        try (DocumentSession session = GraphCompose.document()
                .pageSize(595, 842)
                .margin(DocumentInsets.of(36))
                .create()) {

            session.metadata(DocumentMetadata.builder()
                    .title("Q1 Report")
                    .author("Engineering")
                    .subject("Quarterly summary")
                    .keywords("docx, metadata, report")
                    .build());

            session.dsl()
                    .pageFlow()
                    .name("Flow")
                    .addParagraph("Body content", DocumentTextStyle.DEFAULT)
                    .build();

            docxBytes = session.export(new DocxSemanticBackend());
        }

        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(docxBytes))) {
            var props = document.getProperties().getCoreProperties();
            assertThat(props.getTitle()).isEqualTo("Q1 Report");
            assertThat(props.getCreator()).isEqualTo("Engineering");
            assertThat(props.getKeywords()).isEqualTo("docx, metadata, report");
            assertThat(document.getProperties().getExtendedProperties().getApplication())
                    .as("the application that created it, GraphCompose by default, as a PDF's creator")
                    .isEqualTo("GraphCompose");
        }
    }

    @Test
    void theCreatingApplicationIsWrittenAndAProducerApartFromItIsNamed() throws Exception {
        java.util.concurrent.atomic.AtomicReference<DocxExportReport> report = new java.util.concurrent.atomic.AtomicReference<>();
        byte[] docxBytes;
        try (DocumentSession session = GraphCompose.document().pageSize(400, 600).margin(DocumentInsets.of(20)).create()) {
            session.metadata(DocumentMetadata.builder().creator("Billing").producer("Billing PDF").build());
            session.pageFlow(page -> page.addParagraph("Body"));
            docxBytes = session.export(new DocxSemanticBackend(report::set));
        }

        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(docxBytes))) {
            assertThat(document.getProperties().getExtendedProperties().getApplication()).isEqualTo("Billing");
        }
        assertThat(report.get().notes()).filteredOn(note -> note.subject().equals("producer"))
                .extracting(DocxExportReport.Note::severity, DocxExportReport.Note::detail)
                .containsExactly(org.assertj.core.groups.Tuple.tuple(DocxExportReport.Severity.DROPPED,
                        "a Word file names the application that created it, \"Billing\", and has no field for "
                        + "a producer, so \"Billing PDF\" is not in it"));
    }

    @Test
    void aProducerThatIsTheApplicationWrittenOrNoOneSetIsNotNamed() throws Exception {
        // Setting only a creator leaves the producer every metadata starts with, which states nothing.
        for (DocumentMetadata metadata : List.of(DocumentMetadata.builder().title("Defaults").build(),
                DocumentMetadata.builder().creator(null).producer("Billing").build(),
                DocumentMetadata.builder().creator("Billing").build())) {
            java.util.concurrent.atomic.AtomicReference<DocxExportReport> report = new java.util.concurrent.atomic.AtomicReference<>();
            byte[] docxBytes;
            try (DocumentSession session = GraphCompose.document().pageSize(400, 600).margin(DocumentInsets.of(20)).create()) {
                session.metadata(metadata);
                session.pageFlow(page -> page.addParagraph("Body"));
                docxBytes = session.export(new DocxSemanticBackend(report::set));
            }

            try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(docxBytes))) {
                assertThat(document.getProperties().getExtendedProperties().getApplication())
                        .as("with no creator, the producer is the application named")
                        .isEqualTo(metadata.getCreator() != null ? metadata.getCreator() : metadata.getProducer());
            }
            assertThat(report.get().notes()).noneMatch(note -> note.subject().equals("producer"));
        }
    }

    @Test
    void shapeContainerExportsLayersInline() throws Exception {
        // POI/DOCX has no portable equivalent of a graphics-state path
        // clip, so the canonical contract (canonical-legacy-parity.md)
        // is for DocxSemanticBackend to render a ShapeContainer's layers
        // inline, unclipped — the inner paragraph survives. The single
        // capability warning is logged once per export pass.
        ParagraphNode label = new ParagraphBuilder()
                .text("Featured")
                .build();
        byte[] docxBytes;
        try (DocumentSession session = GraphCompose.document()
                .pageSize(595, 842)
                .margin(DocumentInsets.of(36))
                .create()) {

            session.add(new ShapeContainerBuilder()
                    .name("Highlight")
                    .circle(80.0)
                    .fillColor(DocumentColor.rgb(180, 40, 40))
                    .center(label)
                    .build());

            docxBytes = session.export(new DocxSemanticBackend());
        }

        assertThat(docxBytes).isNotEmpty();

        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(docxBytes))) {
            assertThat(document.getParagraphs().stream().map(XWPFParagraph::getText))
                    .as("layer paragraph text survives the ShapeContainer fallback")
                    .anyMatch(text -> text.contains("Featured"));
        }
    }
}
