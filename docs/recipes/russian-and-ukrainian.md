# Russian and Ukrainian: a CV and an invoice

Many of the built-in templates set some or all of their text in a font that has no
Cyrillic letters. A Russian or Ukrainian name then comes out as `?????` in the PDF.
The render does not fail: at most a warning in the log says so.

You mend it before you render: for each such font, name a second one that has the
letters. The template keeps its own font for everything that font can draw, and
only the missing letters come from the second one. That second font is a
*fallback*; [Font fallback](font-fallback.md) explains how it works. This page
gives the fonts to use and a whole example.

**For a CV, choose the template first.** 18 of the 26 CV templates look for sections by
English words in their titles, such as `Experience`, and leave out a section titled in
Russian or Ukrainian, without an error. These eight print every section you add as in the
example below, whatever its title: `BlueBanner`, `BoxedSections`, `CenteredHeadline`,
`EditorialBlue`, `Executive`, `MinimalUnderlined`, `ModernProfessional` and
`TimelineMinimal`.

You need GraphCompose 2.6.0 or later, with `graph-compose-templates`,
`graph-compose-render-pdf` and `graph-compose-fonts` on the classpath.
`graph-compose-bundle` brings all three.

> **Experimental (`@Beta`).** `withFallbacks(...)` may still change its shape. See
> [API stability](../api-stability.md).

## Copy this

It writes two files: `cv.pdf`, with the `ModernProfessional` template, which is set
in Helvetica, and `invoice.pdf`, with `PlatformInvoice`, which is set in Barlow.
Each has both languages in it. Put the code below the imports into a method that
`throws Exception`.

<!-- doc-example: id=russian-and-ukrainian mode=method -->
```java
import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentPageSize;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.templates.cv.data.*;
import com.demcha.compose.document.templates.cv.presets.ModernProfessional;
import com.demcha.compose.document.templates.data.invoice.*;
import com.demcha.compose.document.templates.invoice.presets.PlatformInvoice;
import com.demcha.compose.font.DefaultFonts;
import com.demcha.compose.font.FontFamilyDefinition;
import com.demcha.compose.font.FontName;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

// The font of a template, and the font that draws the letters it does not have.
Map<FontName, FontName> fallbacks = Map.of(
        FontName.HELVETICA, FontName.FIRA_SANS,
        FontName.POPPINS, FontName.FIRA_SANS,
        FontName.BARLOW, FontName.FIRA_SANS,
        FontName.BARLOW_CONDENSED, FontName.FIRA_SANS_CONDENSED,
        FontName.ASAP_CONDENSED, FontName.FIRA_SANS_CONDENSED,
        FontName.CRIMSON_TEXT, FontName.PT_SERIF,
        FontName.VOLKHOV, FontName.PT_SERIF);

List<FontFamilyDefinition> fonts = DefaultFonts.bundledFamilies().stream()
        .filter(family -> fallbacks.containsKey(family.name()))
        .map(family -> family.withFallbacks(List.of(fallbacks.get(family.name()))))
        .toList();

CvDocument cv = CvDocument.builder()
        .identity(CvIdentity.builder()
                .name("Олена", "Ґалаґан")
                .contact("+380 44 000 00 00", "olena@example.com", "Київ, Україна")
                .link("Портфоліо", "https://example.com")
                .build())
        .section(new ParagraphSection("О себе",
                "Разрабатываю системы, которые выпускают счета и договоры. Пишу на Java с 2016 года."))
        .section(EntriesSection.builder("Досвід роботи")
                .entry("Керівниця проєктів автоматизації", "Видавництво «Світлий ґанок»", "2021 – дотепер",
                        "Її команда створює 40 000 рахунків на місяць. Середній рахунок: 12 000 ₴, "
                                + "найбільший: **2 000 000 ₴**.")
                .entry("Инженер-программист", "Типография «Подъём»", "2016 – 2021",
                        "Перевела выпуск договоров на новый движок.")
                .build())
        .section(SkillsSection.builder("Навыки")
                .group("Мови", "українська", "русский", "English")
                .group("Разработка", "Java", "PostgreSQL")
                .build())
        .build();

try (DocumentSession document = GraphCompose.document(Path.of("cv.pdf"))
        .pageSize(DocumentPageSize.A4)
        .margin(18, 18, 18, 18)
        .create()) {
    fonts.forEach(document::registerFontFamily);
    ModernProfessional.create().compose(document, cv);
    document.buildPdf();
}

StructuredInvoiceData invoice = StructuredInvoiceData.builder()
        .brand(new InvoiceBrand(null, "Їжак і єнот", "", ""))
        .supplier(new InvoiceContactBlock("Студія «Їжак і єнот»",
                List.of("вул. Садова, 7", "Київ, Україна"),
                "+380 44 000 00 00", "info@example.com", "example.com", "", ""))
        .masthead(new InvoiceMasthead("РАХУНОК / СЧЁТ", List.of(
                new InvoiceMasthead.Entry("Номер рахунку:", "2026-07", true),
                new InvoiceMasthead.Entry("Дата виставлення:", "1 липня 2026", false),
                new InvoiceMasthead.Entry("Срок оплаты:", "31 июля 2026", false))))
        .billTo(new InvoiceRecipient("ПЛАТНИК / ПЛАТЕЛЬЩИК", "Книгарня «Країна ґав»", "",
                List.of("вул. Лісова, 12", "Львів, Україна"), "", ""))
        .shipTo(new InvoiceRecipient("АДРЕСА ДОСТАВКИ", "Склад «Синій ліс»", "",
                List.of("вул. Польова, 3", "Полтава"), "", ""))
        .serviceLines(new InvoiceServiceLines(
                new InvoiceServiceLines.Columns("", "ПОСЛУГА / УСЛУГА", "ПЕРІОД", "ОБСЯГ",
                        "ЦІНА", "СУМА", "", "МІСТО"),
                List.of(new InvoiceServiceLines.Line(1, "Верстання книжки", "Вёрстка книги «Старий ґанок»",
                                "липень 2026", new BigDecimal("120"), "сторінок",
                                new BigDecimal("150.00"), new BigDecimal("18000.00"), "", "", "Київ"),
                        new InvoiceServiceLines.Line(2, "Обкладинка", "Обложка",
                                "липень 2026", new BigDecimal("1"), "",
                                new BigDecimal("6500.00"), new BigDecimal("6500.00"), "", "", "Київ"))))
        .totals(new InvoiceTotalsBlock(List.of(
                new InvoiceTotalsBlock.Row("Разом / Итого", new BigDecimal("24500.00")),
                new InvoiceTotalsBlock.Row("ПДВ / НДС (0%)", BigDecimal.ZERO)),
                "ДО СПЛАТИ", new BigDecimal("24500.00")))
        .payment(new InvoicePaymentBlock("РЕКВІЗИТИ", List.of(
                new InvoicePaymentBlock.Field("Отримувач:", "Студія «Їжак і єнот»"),
                new InvoicePaymentBlock.Field("Призначення:", "рахунок № 2026-07")),
                "У призначенні вкажіть номер рахунку.", "СПЛАТИТИ ДО", "31 липня 2026"))
        .notes(new InvoiceNotesBlock("Дякуємо, що працюєте з нами!",
                List.of("Усі суми вказано в гривнях (₴). Все суммы указаны в гривнах (₴)."), "", ""))
        .currencyCode("₴")
        .build();

try (DocumentSession document = GraphCompose.document(Path.of("invoice.pdf")).create()) {
    fonts.forEach(document::registerFontFamily);
    PlatformInvoice.create().compose(document, invoice);
    document.buildPdf();
}
```

For another CV template, change its import, the `create()` line and the margin; most CV
templates name the margin they are made for as `RECOMMENDED_MARGIN`. Another invoice
template may take its data in another form. The list of fonts stays as it is for all of
them: a font that a template does not use changes nothing.

## Which fallback for which font

| Font of the template | Fallback |
| --- | --- |
| Helvetica | Fira Sans |
| Poppins | Fira Sans |
| Barlow | Fira Sans |
| Barlow Condensed | Fira Sans Condensed |
| Asap Condensed | Fira Sans Condensed |
| Crimson Text | PT Serif |
| Volkhov | PT Serif |

Each fallback has the Russian and the Ukrainian alphabet and the hryvnia sign `₴`,
in regular, bold, italic and bold italic. The fonts on the left have none of them.

You need not find out which fonts your template uses: register all seven. If a `?`
is still there and your application logs warnings, the log names the font it is in, once
for each letter and font while the application runs:

```text
glyph.missing font=Poppins-Bold codePoint=U+041E replaced='?'
```

## What this does not mend

**PowerPoint.** A PPTX file does not use fallbacks. A letter the template's own font
does not have stays a `?` there. A PDF and a Word file (DOCX) do use them; a DOCX needs
`graph-compose-render-docx` on the classpath too. For PowerPoint, take a template whose
own fonts have the letters:

- for a CV with section titles in Russian or Ukrainian: `BlueBanner`, `BoxedSections` or
  `MinimalUnderlined`;
- for an invoice: `LumaStudioInvoice`, `MerchantInvoice`, `MeteredInvoice`,
  `ObsidianInvoice`, `PaymentsInvoice`, `SubscriptionInvoice` or `WorkspaceInvoice`.

**The running footer of four templates.** A PDF draws the footer at the foot of
each page in one font, without a fallback. These texts come out as `?` when they are
in Russian or Ukrainian:

| Template | What stands in its footer |
| --- | --- |
| `CobaltRota` | `footer.note`, `venue.footerName`, `week.rangeLabel` |
| `ConsultingInvoice` | `supplier.legalName`, `registrationLabel` and `registrationNumber` |
| `EditorialProposal`, `NorthlineProposal` | `brand.footerName`, `brand.website` |

Write these in Latin letters, or take another template.

**`OrangeOps`.** You bring the font files for its name and headings yourself. If they have
no Cyrillic letters, name the fallback on that font. With Oswald files among your own
resources:

<!-- doc-example: id=russian-and-ukrainian-own-font mode=method -->
```java
import com.demcha.compose.document.templates.cv.presets.OrangeOps;
import com.demcha.compose.font.FontFamilyDefinition;
import com.demcha.compose.font.FontName;

FontFamilyDefinition display = FontFamilyDefinition
        .classpath(OrangeOps.DISPLAY_FONT, "/fonts/oswald/Oswald-Regular.ttf")
        .wordFamily("Oswald")
        .boldResource("/fonts/oswald/Oswald-SemiBold.ttf")
        .fallback(FontName.FIRA_SANS_CONDENSED)
        .build();
```

Then call `document.registerFontFamily(display)` next to the line that registers the
other fonts.

**The other 18 CV templates.** Fonts do not bring back a section they leave out. To use
one of them, keep the section titles in English; the text under a title can be in Russian
or Ukrainian. Each of them knows only some English titles, so compare the first PDF with
your data.

**Words and numbers a template writes itself.** Some templates print English words that are
not in your data. Some examples: `EditorialBlue` ends every CV with
`References available upon request.` `ClassicInvoice`, `ModernInvoice`, `ModernProposal`
and `ModernReceipt` have headings of their own, such as `FROM` or `Notes`.
`ObsidianInvoice` writes `From`, `MeteredInvoice` writes `Phone`, `Email` and `Website`,
and `SubscriptionInvoice` puts `E` and `W` before the e-mail and web addresses. Most
invoices write `Page 1 of 1`, and amounts as `24,500.00`. Your template may write others:
look at a first PDF of it before you send one.

## See also

- [Font fallback](font-fallback.md): how a letter finds its font, line heights, and
  what each output draws.
- [Font coverage and glyph fallback](../font-coverage.md): why a `?` appears.
- [Using templates](../templates/v2-layered/using-templates.md): page sizes and
  margins, and how to fill a template with your data.
- [Which script needs which family](../../fonts/README.md#which-script-needs-which-family):
  the bundled fonts for other scripts.
