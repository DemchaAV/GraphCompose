package com.demcha.compose.document.templates.invoice.presets;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.templates.data.invoice.InvoiceServiceLines;
import com.demcha.compose.document.templates.data.invoice.InvoiceTotalsBlock;
import com.demcha.compose.document.templates.data.invoice.StructuredInvoiceData;
import com.demcha.compose.document.templates.data.invoice.StructuredInvoiceDocumentSpec;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * One line whose quantity, price and amount are all large, in a currency of three decimal places and no sign of its own,
 * and a total as large: each is printed whole on one line, and the total stands clear of its label.
 */
class LargeAmountsTest {

    private static final String QUANTITY = "12345.67";
    private static final String MONEY = "999,999,999.990";
    private static final String TOTAL_LABEL = "Total due";

    enum Preset {
        CONSULTING {
            @Override
            void compose(DocumentSession session, StructuredInvoiceData data) {
                ConsultingInvoice.create().compose(session, StructuredInvoiceDocumentSpec.from(data));
            }
        },
        LUMA_STUDIO {
            @Override
            void compose(DocumentSession session, StructuredInvoiceData data) {
                LumaStudioInvoice.create().compose(session, StructuredInvoiceDocumentSpec.from(data));
            }
        },
        MERCHANT {
            @Override
            void compose(DocumentSession session, StructuredInvoiceData data) {
                MerchantInvoice.create().compose(session, data);
            }
        },
        METERED {
            @Override
            void compose(DocumentSession session, StructuredInvoiceData data) {
                MeteredInvoice.create().compose(session, data);
            }
        },
        OBSIDIAN {
            @Override
            void compose(DocumentSession session, StructuredInvoiceData data) {
                ObsidianInvoice.create().compose(session, data);
            }
        },
        PAYMENTS {
            @Override
            void compose(DocumentSession session, StructuredInvoiceData data) {
                PaymentsInvoice.create().compose(session, data);
            }
        },
        PLATFORM {
            @Override
            void compose(DocumentSession session, StructuredInvoiceData data) {
                PlatformInvoice.create().compose(session, data);
            }
        },
        SUBSCRIPTION {
            @Override
            void compose(DocumentSession session, StructuredInvoiceData data) {
                SubscriptionInvoice.create().compose(session, data);
            }
        },
        WORKSPACE {
            @Override
            void compose(DocumentSession session, StructuredInvoiceData data) {
                WorkspaceInvoice.create().compose(session, data);
            }
        };

        abstract void compose(DocumentSession session, StructuredInvoiceData data);
    }

    @ParameterizedTest
    @EnumSource(Preset.class)
    void largeFiguresAreWholeAndTheTotalIsClearOfItsLabel(Preset preset) throws Exception {
        List<Line> lines = linesOf(preset, "KWD");

        assertThat(lines).as("the quantity").anyMatch(line -> line.text().contains(QUANTITY));
        assertThat(lines.stream().mapToInt(line -> line.text().split(MONEY, -1).length - 1).sum())
                .as("the price, the amount, the subtotal and the total, whole").isEqualTo(4);

        assertClear(lines, TOTAL_LABEL, "KWD", MONEY);
    }

    /** A dollar sign belongs to several currencies, so an invoice that prints it names the code beside the total. */
    @ParameterizedTest
    @EnumSource(value = Preset.class, names = {"LUMA_STUDIO", "OBSIDIAN", "SUBSCRIPTION"})
    void theCodeOfASharedSignStandsByTheLabelClearOfALargeTotal(Preset preset) throws Exception {
        assertClear(linesOf(preset, "USD"), TOTAL_LABEL + " (USD)", "$", "999,999,999.99");
    }

    /** A centred total stands beside its label without being on the same line. */
    private static void assertClear(List<Line> lines, String label, String currency, String figure) {
        Line total = last(lines, figure);
        float figureStarts = total.start(total.text().contains(currency + figure) ? currency + figure : figure);
        assertThat(figureStarts).as("where the total starts, after its label")
                .isGreaterThan(last(lines, label).end(label));
    }

    private static Line last(List<Line> lines, String words) {
        return lines.stream().filter(line -> line.text().contains(words)).reduce((first, second) -> second)
                .orElseThrow(() -> new AssertionError("nowhere on the page: " + words));
    }

    private static List<Line> linesOf(Preset preset, String code) throws Exception {
        BigDecimal large = new BigDecimal("999999999.99");
        StructuredInvoiceData sample = ObsidianInvoiceFixtures.invoice();
        StructuredInvoiceData data = StructuredInvoiceData.builder()
                .brand(sample.brand()).supplier(sample.supplier()).masthead(sample.masthead()).billTo(sample.billTo())
                .serviceLines(new InvoiceServiceLines(
                        new InvoiceServiceLines.Columns("#", "Description", "", "Qty", "Unit price", "Amount", "VAT"),
                        List.of(new InvoiceServiceLines.Line(1, "International payment support", "", "",
                                new BigDecimal(QUANTITY), "", large, large, ""))))
                .totals(new InvoiceTotalsBlock(List.of(new InvoiceTotalsBlock.Row("Subtotal", large)), TOTAL_LABEL, large))
                .payment(sample.payment()).notes(sample.notes()).currencyCode(code).build();
        try (DocumentSession session = GraphCompose.document().create()) {
            preset.compose(session, data);
            try (PDDocument document = Loader.loadPDF(session.toPdfBytes())) {
                List<Line> lines = new ArrayList<>();
                PDFTextStripper stripper = new PDFTextStripper() {
                    @Override
                    protected void writeString(String text, List<TextPosition> positions) throws IOException {
                        words.addAll(positions);
                        super.writeString(text, positions);
                    }

                    @Override
                    protected void writeLineSeparator() throws IOException {
                        flush();
                        super.writeLineSeparator();
                    }

                    @Override
                    protected void endPage(PDPage page) throws IOException {
                        flush();
                        super.endPage(page);
                    }

                    private final List<TextPosition> words = new ArrayList<>();

                    private void flush() {
                        if (!words.isEmpty()) {
                            lines.add(new Line(List.copyOf(words)));
                            words.clear();
                        }
                    }
                };
                stripper.setSortByPosition(true);
                stripper.getText(document);
                return lines;
            }
        }
    }

    /** One printed line by its characters, from left to right. */
    private record Line(List<TextPosition> characters) {

        String text() {
            StringBuilder text = new StringBuilder();
            characters.forEach(character -> text.append(character.getUnicode()));
            return text.toString();
        }

        float start(String words) {
            return characters.get(text().lastIndexOf(words)).getXDirAdj();
        }

        float end(String words) {
            TextPosition last = characters.get(text().lastIndexOf(words) + words.length() - 1);
            return last.getXDirAdj() + last.getWidthDirAdj();
        }
    }
}
