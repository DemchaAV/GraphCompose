package com.demcha.compose.document.backend.semantic.docx;

import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.table.DocumentTableColumn;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFHyperlinkRun;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTLvl;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STNumberFormat;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * What a reader of a Markdown document exported to Word checks of its lists, read off the file:
 * every plain, numbered, formatted and linked item a paragraph of a real Word list
 * ({@code w:numPr}) at its level; the list definitions' format, text and first number; a list
 * starting at 7; two lists one after the other numbered apart; task items in a Word list with the
 * box the page draws, never a content control; and an item's nested blocks — a paragraph, a table, a
 * list — kept in order after it, none of them numbered.
 *
 * <p>Measured in Word 16 on this document: Enter at the end of an item gives the next item its
 * number, a block's paragraph stays unnumbered, and Tab moves an item a level in.</p>
 */
class DocxNativeListAcceptanceTest {

    /** The document: lists as a Markdown converter builds them. */
    static final Consumer<PageFlowBuilder> LISTS = flow -> flow
            .addParagraph("Bullets")
            .addList(list -> list.hangingIndent(true)
                    .addItem("plain item")
                    .addItem(rich -> rich.plain("a ").bold("bold").plain(" item"))
                    .addItem(rich -> rich.plain("a ").link("link", "https://example.com").plain(" item"))
                    .addItem("parent", sub -> sub.addItem("child").addItem("second child")))
            .addParagraph("Numbered from 7")
            .addList(list -> list.hangingIndent(true).numbered().start(7)
                    .addItem("seven")
                    .addItem(rich -> rich.plain("eight, ").bold("bold"))
                    .item(item -> item.text("nine, with blocks").blocks(b -> b
                            .addParagraph("A paragraph inside the item.")
                            .addTable(t -> t.columns(DocumentTableColumn.fixed(90), DocumentTableColumn.fixed(90))
                                    .row("Parameter", "Value").row("speed", "fast"))
                            .addList(inner -> inner.hangingIndent(true).numbered().items("inner one", "inner two"))))
                    .addItem("ten", sub -> sub.addItem("ten, a level in")))
            .addList(list -> list.hangingIndent(true).numbered().items("next list one", "next list two"))
            .addParagraph("Tasks")
            .addList(list -> list.hangingIndent(true)
                    .addTask(false, rich -> rich.plain("open task"))
                    .addTask(true, rich -> rich.plain("done task")));

    @Test
    void everyItemIsAWordListItemAtItsLevel() throws Exception {
        try (XWPFDocument document = export()) {
            List<String> items = List.of("plain item", "a bold item", "a link item", "parent", "child", "second child",
                    "seven", "eight, bold", "nine, with blocks", "ten", "ten, a level in", "next list one",
                    "next list two", "\topen task", "\tdone task");
            List<XWPFParagraph> paragraphs = paragraphs(document, items);

            assertThat(paragraphs).allSatisfy(item -> assertThat(item.getCTP().getPPr().isSetNumPr())
                    .as("w:numPr on %s", item.getText()).isTrue());
            assertThat(paragraphs).extracting(item -> item.getNumIlvl().intValue())
                    .containsExactly(0, 0, 0, 0, 1, 1, 0, 0, 0, 0, 1, 0, 0, 0, 0);
            assertThat(paragraphs.get(1).getRuns()).anySatisfy(run -> {
                assertThat(run.text()).isEqualTo("bold");
                assertThat(run.isBold()).isTrue();
            });
            assertThat(paragraphs.get(2).getRuns()).anySatisfy(run -> assertThat(run).isInstanceOf(XWPFHyperlinkRun.class));
            assertThat(paragraphs.get(7).getRuns()).anySatisfy(run -> assertThat(run.isBold()).isTrue());
        }
    }

    @Test
    void theDefinitionsNumberAsThePageDoes() throws Exception {
        try (XWPFDocument document = export()) {
            XWPFParagraph bullet = paragraphs(document, List.of("plain item")).get(0);
            XWPFParagraph seven = paragraphs(document, List.of("seven")).get(0);
            XWPFParagraph next = paragraphs(document, List.of("next list one")).get(0);

            assertThat(level(document, bullet, 0).getNumFmt().getVal()).isEqualTo(STNumberFormat.BULLET);
            assertThat(level(document, bullet, 1).getNumFmt().getVal()).as("a level in").isEqualTo(STNumberFormat.BULLET);
            CTLvl numbered = level(document, seven, 0);
            assertThat(numbered.getNumFmt().getVal()).isEqualTo(STNumberFormat.DECIMAL);
            assertThat(numbered.getLvlText().getVal()).isEqualTo("%1.");
            assertThat(numbered.getStart().getVal()).as("start at 7").isEqualTo(BigInteger.valueOf(7));
            assertThat(next.getNumID()).as("the adjacent list, numbered apart").isNotEqualTo(seven.getNumID());
            assertThat(level(document, next, 0).getStart().getVal()).isEqualTo(BigInteger.ONE);
            List<XWPFParagraph> sevenToTen = paragraphs(document, List.of("seven", "eight, bold", "nine, with blocks", "ten"));
            assertThat(sevenToTen).extracting(XWPFParagraph::getNumID).containsOnly(seven.getNumID());
        }
    }

    @Test
    void theTasksStandInAWordListWithTheirBoxesDrawn() throws Exception {
        try (XWPFDocument document = export()) {
            List<XWPFParagraph> tasks = paragraphs(document, List.of("\topen task", "\tdone task"));

            assertThat(tasks.get(0).getNumID()).isNotNull().isEqualTo(tasks.get(1).getNumID());
            assertThat(level(document, tasks.get(0), 0).getNumFmt().getVal()).isEqualTo(STNumberFormat.NONE);
            assertThat(tasks).allSatisfy(task -> assertThat(task.getRuns().stream()
                    .filter(run -> !run.getEmbeddedPictures().isEmpty()).count()).as("its box, drawn").isEqualTo(1));
            assertThat(document.getDocument().xmlText()).as("no content control").doesNotContain("<w:sdt");
        }
    }

    @Test
    void anItemsBlocksAreKeptAfterItAndNotNumbered() throws Exception {
        try (XWPFDocument document = export()) {
            List<String> body = texts(document);
            int nine = body.indexOf("nine, with blocks");

            assertThat(body.subList(nine, nine + 6)).containsExactly("nine, with blocks",
                    "A paragraph inside the item.", "[table Parameter|Value|speed|fast]", "inner one", "inner two",
                    "ten");
            assertThat(paragraphs(document, List.of("A paragraph inside the item.")).get(0).getNumID()).isNull();
            XWPFTable table = document.getTables().get(0);
            table.getRows().forEach(row -> row.getTableCells().forEach(cell -> cell.getParagraphs()
                    .forEach(p -> assertThat(p.getNumID()).isNull())));
            XWPFParagraph seven = paragraphs(document, List.of("seven")).get(0);
            List<XWPFParagraph> inner = paragraphs(document, List.of("inner one", "inner two"));
            assertThat(inner).extracting(XWPFParagraph::getNumID).doesNotContainNull()
                    .containsOnly(inner.get(0).getNumID()).doesNotContain(seven.getNumID());
            assertThat(level(document, inner.get(0), 0).getStart().getVal()).as("numbered from its own start")
                    .isEqualTo(BigInteger.ONE);
        }
    }

    // --- helpers ---

    private static XWPFDocument export() throws Exception {
        return DocxExports.withLayout(595, 842, 56, LISTS);
    }

    private static List<String> texts(XWPFDocument document) {
        List<String> texts = new ArrayList<>();
        for (IBodyElement element : document.getBodyElements()) {
            if (element instanceof XWPFParagraph paragraph && !paragraph.getText().isBlank()) {
                texts.add(paragraph.getText());
            } else if (element instanceof XWPFTable table) {
                List<String> cells = new ArrayList<>();
                table.getRows().forEach(row -> row.getTableCells().forEach(cell -> cells.add(cell.getText())));
                texts.add("[table " + String.join("|", cells) + "]");
            }
        }
        return texts;
    }

    private static List<XWPFParagraph> paragraphs(XWPFDocument document, List<String> texts) {
        List<XWPFParagraph> found = new ArrayList<>();
        for (String text : texts) {
            List<XWPFParagraph> matches = document.getParagraphs().stream()
                    .filter(p -> p.getText().equals(text)).toList();
            assertThat(matches).as("one paragraph %s", text).hasSize(1);
            found.add(matches.get(0));
        }
        return found;
    }

    private static CTLvl level(XWPFDocument document, XWPFParagraph item, int ilvl) {
        BigInteger abstractId = document.getNumbering().getNum(item.getNumID()).getCTNum().getAbstractNumId().getVal();
        return document.getNumbering().getAbstractNum(abstractId).getAbstractNum().getLvlList().get(ilvl);
    }
}
