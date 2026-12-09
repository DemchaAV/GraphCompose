package com.demcha.compose.document.backend.semantic.docx;

import com.demcha.compose.document.table.DocumentTableColumn;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A list whose items hold blocks exports as the list it was before the layout placed
 * the blocks: the layout lays such a list out as rows and blocks pieces, and the export,
 * which reads the list itself, writes its items in order and does not stop at the
 * pieces. The blocks are not written yet.
 */
class DocxListItemBlocksTest {

    @Test
    void aListWithBlocksExportsItsItemsInOrder() throws Exception {
        try (XWPFDocument document = DocxExports.withLayout(300, 400, 20, page -> page.addList(list -> list
                .name("Steps").hangingIndent(true).numbered()
                .item(item -> item.text("Install").blocks(b -> b
                        .addParagraph("Run the installer.")
                        .addTable(t -> t.columns(DocumentTableColumn.fixed(80)).row("cell"))
                        .addList(inner -> inner.items("inner"))))
                .item(item -> item.text("Restart").subItems(sub -> sub.addItem("Wait")))
                .addItem("Done")))) {
            List<String> texts = document.getParagraphs().stream()
                    .map(XWPFParagraph::getText).filter(t -> !t.isBlank()).toList();

            // Every item once, in the list's order.
            List<String> items = List.of("Install", "Restart", "Wait", "Done");
            List<Integer> at = items.stream()
                    .map(item -> texts.stream().filter(t -> t.contains(item)).toList())
                    .peek(found -> assertThat(found).hasSize(1))
                    .map(found -> texts.indexOf(found.get(0)))
                    .toList();
            assertThat(at).isSorted();
        }
    }

    @Test
    void aListWithBlocksExportsWithoutLayoutToo() throws Exception {
        try (XWPFDocument document = DocxExports.withoutLayout(300, 400, 20, page -> page.addList(list -> list
                .item(item -> item.text("Install").blocks(b -> b.addParagraph("Run the installer.")))
                .addItem("Done")))) {
            assertThat(document.getParagraphs().stream().map(XWPFParagraph::getText).toList())
                    .anySatisfy(t -> assertThat(t).contains("Install"))
                    .anySatisfy(t -> assertThat(t).contains("Done"));
        }
    }
}
