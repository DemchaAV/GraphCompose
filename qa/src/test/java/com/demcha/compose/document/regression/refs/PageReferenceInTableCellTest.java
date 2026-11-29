package com.demcha.compose.document.regression.refs;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.payloads.ParagraphFragmentPayload;
import com.demcha.compose.document.layout.payloads.ParagraphLine;
import com.demcha.compose.document.node.DocumentNode;
import com.demcha.compose.document.node.PageReferenceNode;
import com.demcha.compose.document.node.TextAlign;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.document.table.DocumentTableCell;
import com.demcha.compose.document.table.DocumentTableColumn;
import com.demcha.compose.document.dsl.TableBuilder;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A page reference inside a table's composed cell prints the page its anchor lands on.
 *
 * <p>The layout compiles a second time only when the document holds a page reference,
 * and a composed cell keeps its node outside the tree's children. A reference that sat
 * only in a cell was therefore never seen: the document compiled once and the cell
 * printed its placeholder — unless some other reference elsewhere happened to switch the
 * second pass on. Each case below puts the anchor on page 2 and the reference on page 1,
 * with {@code "?"} as the placeholder, so a missed reference shows as {@code "?"}.</p>
 */
class PageReferenceInTableCellTest {

    private static final String PLACEHOLDER = "?";
    private static final String CELL_REFERENCE = "CellPageRef";

    @Test
    void aReferenceInAComposedCellPrintsItsAnchorsPage() throws Exception {
        try (DocumentSession session = contents(reference -> new TableBuilder()
                .columns(DocumentTableColumn.fixed(200), DocumentTableColumn.fixed(80))
                .rowCells(DocumentTableCell.text("Chapter 2"), DocumentTableCell.node(reference))
                .build(), false)) {
            assertThat(cellReferenceText(session)).isEqualTo("2");
            assertThat(firstPageText(session.toPdfBytes()))
                    .contains("Chapter 2 2")
                    .doesNotContain(PLACEHOLDER);
        }
    }

    @Test
    void aReferenceInACellPrintsTheSamePageWithOrWithoutAnotherReference() throws Exception {
        try (DocumentSession alone = contents(this::oneRowTable, false);
             DocumentSession withAnother = contents(this::oneRowTable, true)) {
            assertThat(cellReferenceText(alone))
                    .isEqualTo(cellReferenceText(withAnother))
                    .isEqualTo("2");
            assertThat(flowReferenceText(withAnother, "OtherPageRef")).isEqualTo("2");
            assertThat(firstPageText(withAnother.toPdfBytes()))
                    .contains("Chapter 2 2")
                    .doesNotContain(PLACEHOLDER);
        }
    }

    @Test
    void aReferenceInACellOfATableThatSitsInACellPrintsItsAnchorsPage() throws Exception {
        try (DocumentSession session = contents(reference -> new TableBuilder()
                .columns(DocumentTableColumn.fixed(120), DocumentTableColumn.fixed(200))
                .rowCells(DocumentTableCell.text("Part I"), DocumentTableCell.node(new TableBuilder()
                        .columns(DocumentTableColumn.fixed(120), DocumentTableColumn.fixed(60))
                        .rowCells(DocumentTableCell.text("Chapter 2"), DocumentTableCell.node(reference))
                        .build()))
                .build(), false)) {
            assertThat(cellReferenceText(session)).isEqualTo("2");
            assertThat(firstPageText(session.toPdfBytes()))
                    .contains("Chapter 2 2")
                    .doesNotContain(PLACEHOLDER);
        }
    }

    @Test
    void thePowerPointExportDrawsTheResolvedPageAndTheWordExportStillWritesAField() throws Exception {
        try (DocumentSession session = contents(this::oneRowTable, false)) {
            // PPTX draws the laid-out fragments, so it shows what the PDF shows.
            assertThat(xmlText(session.toPptxBytes(), "ppt/slides/slide1.xml"))
                    .contains("<a:t>2</a:t>")
                    .doesNotContain("<a:t>" + PLACEHOLDER + "</a:t>");
            // DOCX writes the reference as a PAGEREF field, which Word fills in itself. The
            // field's cached text for a reference in a cell does not come from the layout,
            // so only the field is asserted here.
            assertThat(xmlText(session.toDocxBytes(), "word/document.xml")).contains("PAGEREF");
        }
    }

    private DocumentNode oneRowTable(PageReferenceNode reference) {
        return new TableBuilder()
                .columns(DocumentTableColumn.fixed(200), DocumentTableColumn.fixed(80))
                .rowCells(DocumentTableCell.text("Chapter 2"), DocumentTableCell.node(reference))
                .build();
    }

    /**
     * A contents page whose cell refers to an anchor on page 2.
     *
     * @param table        builds the contents table around the cell's reference
     * @param withAnother  whether a second, unrelated reference also sits in the flow
     */
    private static DocumentSession contents(Function<PageReferenceNode, DocumentNode> table, boolean withAnother) {
        DocumentSession session = GraphCompose.document()
                .pageSize(400, 300)
                .margin(DocumentInsets.of(20))
                .create();
        session.pageFlow(flow -> {
            flow.add(table.apply(reference(CELL_REFERENCE, TextAlign.RIGHT)));
            if (withAnother) {
                flow.add(reference("OtherPageRef", TextAlign.LEFT));
            }
            flow.addPageBreak(pb -> { })
                    .addParagraph(p -> p.text("Chapter 2 Body").anchor("chapter2"));
        });
        return session;
    }

    private static PageReferenceNode reference(String name, TextAlign align) {
        return new PageReferenceNode(name, "chapter2", DocumentTextStyle.DEFAULT, align, PLACEHOLDER,
                DocumentInsets.zero(), DocumentInsets.zero());
    }

    /**
     * The text the layout gave the cell's reference. A composed cell's content has no placed
     * node of its own: its fragments are placed under the table's path, not under the
     * reference's name. The text cells are drawn as table-row payloads, so the reference is
     * the only paragraph fragment under a table.
     */
    private static String cellReferenceText(DocumentSession session) {
        return textOf(session, fragment -> fragment.path().contains("TableNode["), "the cell's reference");
    }

    /** The text the layout gave a reference placed in the flow, found by its name. */
    private static String flowReferenceText(DocumentSession session, String name) {
        return textOf(session, fragment -> fragment.path().contains("/" + name + "["), name);
    }

    private static String textOf(DocumentSession session, Predicate<PlacedFragment> where, String what) {
        List<PlacedFragment> fragments = session.layoutGraph().fragments().stream()
                .filter(fragment -> fragment.payload() instanceof ParagraphFragmentPayload)
                .filter(where)
                .toList();
        assertThat(fragments).as("paragraph fragments of %s", what).hasSize(1);
        assertThat(fragments.get(0).pageIndex()).as("%s sits on page 1", what).isZero();
        return ((ParagraphFragmentPayload) fragments.get(0).payload()).lines().stream()
                .map(ParagraphLine::text)
                .collect(Collectors.joining());
    }

    private static String firstPageText(byte[] pdf) throws Exception {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(document.getNumberOfPages()).isEqualTo(2);
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setLineSeparator("\n");
            stripper.setStartPage(1);
            stripper.setEndPage(1);
            return stripper.getText(document);
        }
    }

    private static String xmlText(byte[] archive, String entryName) throws Exception {
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (entry.getName().equals(entryName)) {
                    return new String(zip.readAllBytes(), StandardCharsets.UTF_8);
                }
            }
        }
        throw new AssertionError(entryName + " is not in the archive");
    }
}
