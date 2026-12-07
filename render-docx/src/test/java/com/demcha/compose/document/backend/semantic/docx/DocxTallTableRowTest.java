package com.demcha.compose.document.backend.semantic.docx;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.PageMarginRule;
import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.dsl.ParagraphBuilder;
import com.demcha.compose.document.dsl.SpacerBuilder;
import com.demcha.compose.document.layout.payloads.TableRowFragmentPayload;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.table.DocumentTableCell;
import com.demcha.compose.document.table.DocumentTableColumn;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * A table row taller than its page is left free to break in Word, while the rest of the
 * document keeps the pagination its layout gives it.
 *
 * <p>The layout places such a row whole on its page, past the bottom margin, so the document is
 * exported with its layout behind it: the heading stays kept with the next block and the other
 * rows stay kept whole at their heights. The tall row itself is one no page holds whole; kept
 * whole at the height the layout gave it, Word would clip it at the page's foot.</p>
 *
 * @author Artem Demchyshyn
 */
class DocxTallTableRowTest {

    /** Words in the tall row: about 6,500pt of text in a 240pt column, nearly eight A4 pages. */
    private static final int TALL = 3000;
    /** Words in the control's row, which fits a page. */
    private static final int SHORT = 50;

    @Test
    void theExportOfATallRowKeepsItsLayout() throws Exception {
        DocxExportReport report = DocxExports.report(595, 842, 36, document(TALL));

        assertThat(report.bySubject()).as("exported with its layout").doesNotContainKey("measured geometry");
    }

    @Test
    void theTallRowIsLeftFreeAndEveryOtherRowIsKeptWhole() throws Exception {
        try (XWPFDocument document = DocxExports.withLayout(595, 842, 36, document(TALL))) {
            XWPFTable shortTable = document.getTables().get(0);
            XWPFTable tallTable = document.getTables().get(1);

            assertThat(tallTable.getRow(1).getTableCells().get(0).getText())
                    .as("the row is written whole").startsWith("TALL").endsWith("END");
            assertFree(tallTable.getRow(1));
            assertHeldWhole(tallTable.getRow(0));
            assertHeldWhole(tallTable.getRow(2));
            for (XWPFTableRow row : shortTable.getRows()) {
                assertHeldWhole(row);
            }
            assertThat(keepNextCount(document))
                    .as("the heading is kept with the next block, as with a short row")
                    .isPositive()
                    .isEqualTo(keepNextCount(SHORT));
        }
    }

    @Test
    void aRowThatFitsItsPageIsKeptWholeAtItsHeight() throws Exception {
        try (XWPFDocument document = DocxExports.withLayout(595, 842, 36, document(SHORT))) {
            XWPFTable tallTable = document.getTables().get(1);

            for (XWPFTableRow row : tallTable.getRows()) {
                assertHeldWhole(row);
            }
        }
    }

    @Test
    void aRowIsMeasuredAgainstThePageItIsPlacedOn() throws Exception {
        // 12 lines: about 160pt, which the first page's 260pt holds and the later pages' 100pt
        // do not. The spacer leaves the first page too little room, so the table opens page 2.
        String[] lines = new String[12];
        java.util.Arrays.fill(lines, "Line");
        byte[] docx;
        try (DocumentSession session = GraphCompose.document().pageSize(300, 300)
                .margin(DocumentInsets.of(20)).create()) {
            session.pageMargins(List.of(PageMarginRule.from(2, new DocumentInsets(100, 20, 100, 20))));
            session.pageFlow(page -> page
                    .addSpacer(s -> s.width(5).height(220))
                    .addTable(t -> t.columns(DocumentTableColumn.fixed(120), DocumentTableColumn.fixed(120))
                            .rowCells(DocumentTableCell.text("Notes"), DocumentTableCell.lines(lines))
                            .row("Short", "Short")));
            assertThat(session.layoutGraph().fragments().stream()
                    .filter(fragment -> fragment.payload() instanceof TableRowFragmentPayload)
                    .map(fragment -> fragment.pageIndex()))
                    .as("the premise: both rows are on the later pages")
                    .doesNotContain(0);
            docx = session.export(new DocxSemanticBackend());
        }
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(docx))) {
            XWPFTable table = document.getTables().get(0);

            assertFree(table.getRow(0));
            assertHeldWhole(table.getRow(1));
        }
    }

    @Test
    void aRowWithinHalfAPointOfItsPageIsKeptWhole() throws Exception {
        // 260.3pt: a cell's 8pt of padding round its spacer, against the page's 260pt, overrun by
        // less than the half point the layout lets a block that cannot split stand past a page.
        byte[] docx;
        try (DocumentSession session = GraphCompose.document().pageSize(300, 300)
                .margin(DocumentInsets.of(20)).create()) {
            session.pageFlow(page -> page.addTable(t -> t.columns(DocumentTableColumn.fixed(120))
                    .rowCells(DocumentTableCell.node(new SpacerBuilder().width(10).height(252.3).build()))));
            assertThat(session.layoutGraph().fragments().stream()
                    .filter(fragment -> fragment.payload() instanceof TableRowFragmentPayload)
                    .map(fragment -> fragment.height()))
                    .as("the premise: the row is a little taller than the page")
                    .singleElement()
                    .satisfies(height -> assertThat(height).isCloseTo(260.3, within(0.01)));
            docx = session.export(new DocxSemanticBackend());
        }
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(docx))) {
            assertHeldWhole(document.getTables().get(0).getRow(0));
        }
    }

    private static void assertFree(XWPFTableRow row) {
        assertThat(row.isCantSplitRow()).as("the tall row is free to break").isFalse();
        assertThat(heightRules(row)).as("the tall row is not held at the layout's height").isZero();
    }

    private static void assertHeldWhole(XWPFTableRow row) {
        assertThat(row.isCantSplitRow()).as("a row its page holds is kept whole").isTrue();
        assertThat(heightRules(row)).as("a row its page holds is held at the layout's height").isOne();
    }

    private static int heightRules(XWPFTableRow row) {
        return row.getCtRow().getTrPr() == null ? 0 : row.getCtRow().getTrPr().sizeOfTrHeightArray();
    }

    private static int keepNextCount(int words) throws Exception {
        try (XWPFDocument document = DocxExports.withLayout(595, 842, 36, document(words))) {
            return keepNextCount(document);
        }
    }

    private static int keepNextCount(XWPFDocument document) {
        String xml = document.getDocument().xmlText();
        int count = 0;
        for (int at = xml.indexOf("<w:keepNext"); at >= 0; at = xml.indexOf("<w:keepNext", at + 1)) {
            count++;
        }
        return count;
    }

    /**
     * A heading kept with the next block, a short table, then a table whose middle row holds
     * {@code words} words between two short rows.
     */
    private static Consumer<PageFlowBuilder> document(int words) {
        String text = "TALL " + "word ".repeat(words).strip() + " END";
        return page -> page.addSection("Body", body -> {
            body.addSection(heading -> heading.keepWithNext().addParagraph(p -> p.text("Heading kept with next")));
            body.addTable(t -> t.columns(DocumentTableColumn.fixed(240), DocumentTableColumn.fixed(240))
                    .rowCells(cell("short"), cell("row"))
                    .rowCells(cell("another"), cell("row")));
            body.addTable(t -> t.columns(DocumentTableColumn.fixed(240), DocumentTableColumn.fixed(240))
                    .rowCells(cell("first"), cell("row"))
                    .rowCells(cell(text), cell("v"))
                    .rowCells(cell("last"), cell("row")));
        });
    }

    private static DocumentTableCell cell(String text) {
        return DocumentTableCell.node(new ParagraphBuilder().text(text).build());
    }
}
