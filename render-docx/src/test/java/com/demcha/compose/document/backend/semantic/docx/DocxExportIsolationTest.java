package com.demcha.compose.document.backend.semantic.docx;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.MultiSectionDocument;
import com.demcha.compose.document.backend.semantic.docx.probe.EditableExportFixtures;
import com.demcha.compose.document.chart.ChartData;
import com.demcha.compose.document.chart.ChartSpec;
import com.demcha.compose.document.dsl.ParagraphBuilder;
import com.demcha.compose.document.dsl.TimelineMarker;
import com.demcha.compose.document.image.DocumentImageData;
import com.demcha.compose.document.node.DocumentBookmarkOptions;
import com.demcha.compose.document.output.DocumentHeaderFooter;
import com.demcha.compose.document.output.DocumentHeaderFooterZone;
import com.demcha.compose.document.output.DocumentPageZone;
import com.demcha.compose.document.style.DocumentColor;
import com.demcha.compose.document.style.DocumentCornerRadius;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.font.FontFamilyDefinition;
import com.demcha.compose.font.FontName;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static com.demcha.compose.document.backend.semantic.docx.DocxFontTableFixtures.MONO_REGULAR;
import static com.demcha.compose.document.backend.semantic.docx.DocxFontTableFixtures.SHIPPED_MONO;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * One export's state stays in that export.
 *
 * <p>The backend keeps what an export is in the middle of — the spacing still owed, the
 * bookmark names handed out, the list definitions written, the kinds already warned about —
 * in its own fields. A backend used for a second document has to start that document as a
 * fresh one would, and sessions exporting at the same moment must not see each other at all.
 * Deterministic output is what makes both checkable to the byte: the same document has to be
 * the same file however many exports came before it and however many run beside it.</p>
 *
 * @author Artem Demchyshyn
 */
class DocxExportIsolationTest {

    private static final DocumentTextStyle CHIP_TEXT = DocumentTextStyle.builder().size(10).build();

    private static final String RIGHT_SLOT = "Quayside Bar  |  31 Aug - 6 Sep 2026";

    @Test
    void aBackendUsedBeforeExportsTheSameBytesAsAFreshOne() throws Exception {
        byte[] freshCorpus = exportCorpus(deterministic());
        byte[] freshBusy = exportBusyDocument(deterministic());

        // Everything the busy document does leaves state behind if it is not reset: an
        // anchor claims a bookmark name, a list writes a numbering definition, a chart and a
        // dropped line are warned about once. Each document is exported again afterwards,
        // because state only shows in a document that uses it — the corpus has no bookmark,
        // so a leaked name would never reach its bytes.
        DocxSemanticBackend reused = deterministic();
        exportCorpus(reused);
        exportBusyDocument(reused);
        byte[] busyAgain = exportBusyDocument(reused);
        byte[] corpusAgain = exportCorpus(reused);

        assertThat(busyAgain).isEqualTo(freshBusy);
        assertThat(corpusAgain).isEqualTo(freshCorpus);
    }

    @Test
    void anExportThatFailsHalfwayLeavesNothingForTheNextOne() throws Exception {
        // A service that catches the failure and exports the next document on the same
        // backend: the half-written one stopped with spacing owed, a paragraph remembered
        // and a panel's paint pushed.
        byte[] fresh = exportCorpus(deterministic());

        DocxSemanticBackend reused = deterministic();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> exportFailingDocument(reused))
                .isInstanceOf(Exception.class);
        byte[] after = exportCorpus(reused);

        assertThat(after).isEqualTo(fresh);
    }

    @Test
    void anExportAfterOneThatFailedAtAPictureBesideAChipWritesWhatAFreshBackendWrites() throws Exception {
        // It fails before its section's chips are named, with a chip's run written: the runs of a
        // document that threw are its own, and the next document's chips and report are a fresh
        // backend's.
        Reporting reused = new Reporting();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> {
            try (DocumentSession session = chipThenPicture()) {
                session.export(reused.backend);
            }
        }).as("the fixture fails in the backend").satisfies(DocxExportIsolationTest::thrownByTheBackend);

        Exported again = reused.export(DocxExportIsolationTest::chipsInTheFlowAndInAZone);
        Exported fresh = new Reporting().export(DocxExportIsolationTest::chipsInTheFlowAndInAZone);

        assertThat(again.bytes()).isEqualTo(fresh.bytes());
        assertThat(again.notes()).isEqualTo(fresh.notes());
    }

    @Test
    void aZonesChipIsNamedAfterAnExportThatFailedOnceItsChipsWereNamed() throws Exception {
        // A section's chips are named once it is written, a page zone's — with no path — once
        // between them all; the export then fails in the section after it.
        Reporting reused = new Reporting();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> {
            try (MultiSectionDocument document = GraphCompose.documents()
                    .section(chipsInTheFlowAndInAZone())
                    .section(chipThenPicture())
                    .create()) {
                document.export(reused.backend);
            }
        }).as("the fixture fails in the backend").satisfies(DocxExportIsolationTest::thrownByTheBackend);

        Exported again = reused.export(DocxExportIsolationTest::chipsInTheFlowAndInAZone);
        Exported fresh = new Reporting().export(DocxExportIsolationTest::chipsInTheFlowAndInAZone);

        assertThat(fresh.notes()).as("the fixture names a page zone's chip").anySatisfy(note -> {
            assertThat(note.subject()).isEqualTo("inline chip");
            assertThat(note.path()).isNull();
            assertThat(note.detail()).contains("LibreOffice draws none of them");
        });
        assertThat(again.notes()).isEqualTo(fresh.notes());
        assertThat(again.bytes()).isEqualTo(fresh.bytes());
    }

    @Test
    void theReportOfAReusedBackendIsTheReportOfAFreshOne() throws Exception {
        AtomicReference<DocxExportReport> freshReport = new AtomicReference<>();
        exportBusyDocument(DocxSemanticBackend.builder().reportSink(freshReport::set).build());

        List<DocxExportReport> reports = new ArrayList<>();
        DocxSemanticBackend reused = DocxSemanticBackend.builder().reportSink(reports::add).build();
        exportBusyDocument(reused);
        exportBusyDocument(reused);

        assertThat(freshReport.get().notes()).isNotEmpty();
        assertThat(reports).hasSize(2);
        assertThat(reports.get(1).notes())
                .as("the second export reports what it lost, not what the first one did")
                .isEqualTo(freshReport.get().notes());
    }

    @Test
    void aRailLeftDrawnIsNamedInEveryExportOfOneBackend() throws Exception {
        // A drawn rail is named once a section, under a path every rail shares: remembered past the
        // export that named it, the path would keep the note out of the next document's report. The
        // busy document cannot show that, since its rail is written along its cells and never named.
        Exported fresh = new Reporting().export(DocxExportIsolationTest::timelineWithItsRailDrawn);
        assertThat(fresh.notes()).as("the fixture's rail is drawn, and named").anySatisfy(note -> {
            assertThat(note.subject()).isEqualTo("timeline rail");
            assertThat(note.detail()).startsWith("drawn as a filled bar");
        });
        assertThat(fresh.notes()).as("the fixture is laid out")
                .noneMatch(note -> note.subject().equals("measured geometry"));

        Reporting reused = new Reporting();
        reused.export(DocxExportIsolationTest::timelineWithItsRailDrawn);
        Exported again = reused.export(DocxExportIsolationTest::timelineWithItsRailDrawn);

        assertThat(again.notes()).as("the notes of the second export").isEqualTo(fresh.notes());
        assertThat(again.bytes()).as("the bytes of the second export").isEqualTo(fresh.bytes());
    }

    @Test
    void aFooterIsMeasuredInTheFontsOfItsOwnSession() throws Exception {
        // The export loads the fonts it measures with when it first needs them. Kept for the next
        // session, they would not hold a family that session registers, and its footer's right slot,
        // whose letters are spaced by its measured width, would be left as Word sets it.
        Exported freshHelvetica = new Reporting().export(() -> footerWithARightSlot(FontName.HELVETICA));
        Exported freshOwn = new Reporting().export(() -> footerWithARightSlot(SHIPPED_MONO));
        for (Exported fresh : List.of(freshHelvetica, freshOwn)) {
            assertThat(fresh.notes()).as("the fixture is laid out")
                    .noneMatch(note -> note.subject().equals("measured geometry"));
        }
        assertThat(rightSlotSpacing(freshHelvetica)).as("the fixture's slot is spaced in Helvetica").isNotZero();
        assertThat(rightSlotSpacing(freshOwn)).as("and otherwise in the family its session registers")
                .isNotZero().isNotEqualTo(rightSlotSpacing(freshHelvetica));

        Reporting reused = new Reporting();
        Exported helvetica = reused.export(() -> footerWithARightSlot(FontName.HELVETICA));
        Exported own = reused.export(() -> footerWithARightSlot(SHIPPED_MONO));

        assertThat(rightSlotSpacing(own)).as("the slot's spacing in the second export")
                .isEqualTo(rightSlotSpacing(freshOwn));
        assertThat(helvetica.notes()).as("the notes of the first export").isEqualTo(freshHelvetica.notes());
        assertThat(helvetica.bytes()).as("the bytes of the first export").isEqualTo(freshHelvetica.bytes());
        assertThat(own.notes()).as("the notes of the second export").isEqualTo(freshOwn.notes());
        assertThat(own.bytes()).as("the bytes of the second export").isEqualTo(freshOwn.bytes());
    }

    @Test
    void sessionsExportingAtTheSameMomentDoNotSeeEachOther() throws Exception {
        byte[] alone = exportCorpus(deterministic());

        int sessions = 8;
        ExecutorService pool = Executors.newFixedThreadPool(sessions);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<byte[]>> results = new ArrayList<>();
            for (int index = 0; index < sessions; index++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return exportCorpus(deterministic());
                }));
            }
            start.countDown();
            for (Future<byte[]> result : results) {
                assertThat(result.get(2, TimeUnit.MINUTES))
                        .as("an export that ran beside seven others")
                        .isEqualTo(alone);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private static DocxSemanticBackend deterministic() {
        return DocxSemanticBackend.builder().deterministic(true).build();
    }

    private static byte[] exportCorpus(DocxSemanticBackend backend) throws Exception {
        try (DocumentSession session = EditableExportFixtures.mixedTwoPager(Path.of("target", "isolation.pdf"))) {
            return session.export(backend);
        }
    }

    private static void exportFailingDocument(DocxSemanticBackend backend) throws Exception {
        // Bytes no image reader accepts: the image writer does not catch the failure, so the
        // export stops inside a card, with the paragraph above still owed the space below it
        // and an inner section's top edge still waiting for a paragraph that never came.
        byte[] notAnImage = {1, 2, 3, 4, 5, 6, 7, 8};
        try (DocumentSession session = GraphCompose.document()
                .pageSize(420, 600)
                .margin(DocumentInsets.of(20))
                .create()) {
            session.pageFlow(page -> page
                    .addSection("Card", card -> card
                            .fillColor(DocumentColor.rgb(238, 243, 249))
                            .addParagraph(p -> p.text("Before").margin(DocumentInsets.bottom(12)))
                            .addSection("Inner", inner -> inner
                                    .padding(DocumentInsets.top(10))
                                    .addImage(image -> image
                                            .source(com.demcha.compose.document.image.DocumentImageData.fromBytes(notAnImage))
                                            .width(40)
                                            .height(20)))));
            session.export(backend);
        }
    }

    /** A paragraph closed by a chip, then a picture whose bytes no image reader accepts. */
    private static DocumentSession chipThenPicture() {
        DocumentSession session = GraphCompose.document().pageSize(300, 300).margin(DocumentInsets.of(20)).create();
        session.pageFlow(page -> page
                .addParagraph(p -> p.inlineText("TAG", CHIP_TEXT)
                        .inlineHighlight("  ", CHIP_TEXT, DocumentColor.rgb(220, 230, 240), 0, DocumentInsets.zero()))
                .addImage(image -> image.source(DocumentImageData.fromBytes(new byte[] {1, 2, 3, 4, 5, 6, 7, 8}))
                        .width(40).height(20)));
        return session;
    }

    /** A paragraph and a header, each closed by a chip of spaces, which the report names. */
    private static DocumentSession chipsInTheFlowAndInAZone() {
        DocumentSession session = GraphCompose.document().pageSize(300, 300).margin(DocumentInsets.of(30)).create();
        session.chrome().zone(DocumentPageZone.header(24, page -> new ParagraphBuilder()
                .inlineText("Draft", CHIP_TEXT)
                .inlineHighlight("  ", CHIP_TEXT, DocumentColor.WHITE, 0, DocumentInsets.zero()).build()));
        session.pageFlow(page -> page.addParagraph(p -> p.inlineText("HEADING", CHIP_TEXT)
                .inlineHighlight("   ", CHIP_TEXT, DocumentColor.WHITE, 0, DocumentInsets.zero())));
        return session;
    }

    /** A timeline whose entries each have a body below their row, which keeps its rail a drawing. */
    private static DocumentSession timelineWithItsRailDrawn() {
        DocumentSession session = GraphCompose.document().pageSize(400, 600).margin(DocumentInsets.of(30)).create();
        session.pageFlow(page -> page.addTimeline(timeline -> timeline
                .connector(DocumentColor.rgb(200, 60, 40), 1.5)
                .entry(TimelineMarker.dot(8, DocumentColor.BLACK),
                        entry -> entry.title("Role 1").body("A body below the row."))
                .entry(TimelineMarker.dot(8, DocumentColor.BLACK),
                        entry -> entry.title("Role 2").body("A body below the row."))));
        return session;
    }

    /**
     * A page whose footer has a right slot at a size Word rounds, in Helvetica or in
     * {@code SHIPPED_MONO}, a name no session knows but the one that registers it.
     */
    private static DocumentSession footerWithARightSlot(FontName family) {
        DocumentSession session = GraphCompose.document().pageSize(400, 300).margin(DocumentInsets.of(30)).create();
        if (family.equals(SHIPPED_MONO)) {
            session.registerFontFamily(FontFamilyDefinition.classpath(SHIPPED_MONO, MONO_REGULAR).build());
        }
        session.footer(DocumentHeaderFooter.builder().zone(DocumentHeaderFooterZone.FOOTER).height(20)
                .fontName(family).fontSize(7.28f).leftText("Shifts").rightText(RIGHT_SLOT).build());
        session.pageFlow(page -> page.addParagraph(p -> p.text("Body")));
        return session;
    }

    /** The spacing of the letters of the footer's right slot, in twentieths of a point. */
    private static int rightSlotSpacing(Exported exported) throws Exception {
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(exported.bytes()))) {
            return document.getFooterList().stream()
                    .flatMap(footer -> footer.getParagraphs().stream())
                    .flatMap(paragraph -> paragraph.getRuns().stream())
                    .filter(run -> RIGHT_SLOT.equals(run.text()))
                    .findFirst().orElseThrow().getCharacterSpacing();
        }
    }

    /** Fails unless the backend is among the frames of what was thrown: layout alone writes no chip. */
    private static void thrownByTheBackend(Throwable thrown) {
        List<StackTraceElement> frames = new ArrayList<>();
        for (Throwable cause = thrown; cause != null; cause = cause.getCause()) {
            frames.addAll(Arrays.asList(cause.getStackTrace()));
        }
        assertThat(frames).anySatisfy(frame -> assertThat(frame.getClassName())
                .isEqualTo(DocxSemanticBackend.class.getName()));
    }

    /** One deterministic backend, keeping the report of each export that finishes. */
    private static final class Reporting {
        private final List<DocxExportReport> reports = new ArrayList<>();
        private final DocxSemanticBackend backend = DocxSemanticBackend.builder()
                .deterministic(true).reportSink(reports::add).build();

        Exported export(Supplier<DocumentSession> document) throws Exception {
            reports.clear();
            byte[] bytes;
            try (DocumentSession session = document.get()) {
                bytes = session.export(backend);
            }
            assertThat(reports).hasSize(1);
            return new Exported(bytes, reports.get(0).notes());
        }
    }

    private record Exported(byte[] bytes, List<DocxExportReport.Note> notes) {
    }

    private static byte[] exportBusyDocument(DocxSemanticBackend backend) throws Exception {
        ChartData data = ChartData.builder()
                .categories("Q1", "Q2")
                .series("2025", 12.4, 15.1)
                .build();
        try (DocumentSession session = GraphCompose.document()
                .pageSize(420, 600)
                .margin(DocumentInsets.of(20))
                .create()) {
            session.pageFlow(page -> page
                    .addParagraph(p -> p.text("Chapter").bookmark(new DocumentBookmarkOptions("Chapter", 0)))
                    .addParagraph(p -> p.text("Terms").anchor("terms"))
                    .addList(list -> list.bullet().items("One", "Two"))
                    .addSection("Card", card -> card
                            .fillColor(DocumentColor.rgb(238, 243, 249))
                            .cornerRadius(DocumentCornerRadius.of(8))
                            .addParagraph(p -> p.text("Inside")))
                    .addLine(line -> line.name("Divider").thickness(1))
                    // A rail written along its cells at the end of the export, whose tables a
                    // reused backend would otherwise try to rewrite again in the next document.
                    .addTimeline(timeline -> timeline.markerOnRail()
                            .connector(DocumentColor.rgb(200, 60, 40), 1)
                            .entry(com.demcha.compose.document.dsl.TimelineMarker.dot(6, DocumentColor.BLACK),
                                    entry -> entry.title("Role 1").meta("2020"))
                            .entry(com.demcha.compose.document.dsl.TimelineMarker.dot(6, DocumentColor.BLACK),
                                    entry -> entry.title("Role 2").meta("2021")))
                    .chart(ChartSpec.bar().data(data).build()));
            return session.export(backend);
        }
    }
}
