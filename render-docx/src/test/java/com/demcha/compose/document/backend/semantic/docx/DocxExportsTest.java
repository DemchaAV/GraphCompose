package com.demcha.compose.document.backend.semantic.docx;

import com.demcha.compose.document.dsl.PageFlowBuilder;
import com.demcha.compose.document.table.DocumentTableColumn;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;

import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A test that asks for an export with its layout fails where the document has none, and says why.
 *
 * <p>The export writes a document that cannot be laid out all the same, by another path. A test of
 * the laid-out path whose document the page refuses would read that other output and could pass.</p>
 */
class DocxExportsTest {

    /** A table of 1000pt in the 360pt between the margins of a 400pt page. */
    private static final Consumer<PageFlowBuilder> TOO_WIDE = page -> page.addTable(table -> table
            .columns(DocumentTableColumn.fixed(900), DocumentTableColumn.fixed(100))
            .row("Hours", "12"));
    private static final String REASON = "width 1000.0 exceeds available width 360.0";

    @Test
    void anExportAskedForWithItsLayoutFailsWhereThereIsNone() {
        assertThatThrownBy(() -> DocxExports.withLayout(400, 600, 20, TOO_WIDE))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining(REASON);
    }

    @Test
    void aReportAskedForWithTheLayoutFailsWhereThereIsNone() {
        assertThatThrownBy(() -> DocxExports.report(400, 600, 20, TOO_WIDE))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining(REASON);
    }

    @Test
    void aDocumentThatPlacesNothingHasNoLayoutEither() {
        // Laid out, and with nothing of it on the page: the export reports it as it does the other.
        Consumer<PageFlowBuilder> spacerAlone = page -> page.spacer(0, 20);

        assertThatThrownBy(() -> DocxExports.withLayout(400, 600, 20, spacerAlone))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("no layout behind it");
        assertThatThrownBy(() -> DocxExports.report(400, 600, 20, spacerAlone))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("no layout behind it");
    }

    @Test
    void theSameDocumentIsExportedWhereNoLayoutIsAskedFor() throws Exception {
        try (XWPFDocument document = DocxExports.withoutLayout(400, 600, 20, TOO_WIDE)) {
            assertThat(document.getTables().get(0).getText()).contains("Hours", "12");
        }
        assertThat(DocxExports.reportWithoutLayout(400, 600, 20, TOO_WIDE).bySubject())
                .containsKey("measured geometry");
    }
}
