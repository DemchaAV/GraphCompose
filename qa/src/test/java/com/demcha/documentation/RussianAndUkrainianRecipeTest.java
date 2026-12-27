package com.demcha.documentation;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentPageSize;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.style.DocumentTextDecoration;
import com.demcha.compose.document.style.DocumentTextStyle;
import com.demcha.compose.font.FontName;
import com.demcha.compose.qa.RepoPaths;
import com.demcha.documentation.DocumentationSnippetCompileTest.Example;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the example of the "Russian and Ukrainian" recipe as it is published, and holds the recipe's table of fonts
 * to the fonts themselves.
 *
 * <p>A letter that a font does not have is drawn as a question mark and nothing fails, so only the finished PDF shows
 * whether the recipe works. The example is taken out of the page, compiled and run, and the two PDFs it writes are
 * read back.</p>
 */
class RussianAndUkrainianRecipeTest {

    private static final Path RECIPE = RepoPaths.resolve("docs/recipes/russian-and-ukrainian.md");
    private static final String EXAMPLE = "russian-and-ukrainian";

    private static final String RUSSIAN = "абвгдеёжзийклмнопрстуфхцчшщъыьэюя";
    private static final String UKRAINIAN = "абвгґдеєжзиіїйклмнопрстуфхцчшщьюя";
    private static final String LETTERS = RUSSIAN + RUSSIAN.toUpperCase(Locale.ROOT)
            + UKRAINIAN + UKRAINIAN.toUpperCase(Locale.ROOT) + "₴";

    /** What a font that has most of the Cyrillic letters may still lack. */
    private static final String[] RARE = {"і", "ї", "є", "ґ", "₴"};

    @Test
    void theCvOfTheRecipePrintsEveryWordInRegularAndInBold(@TempDir Path folder) throws Exception {
        Read cv = read(runTheExample(folder).resolve("cv.pdf"));

        assertThat(cv.missing(cv.regular, "Київ", "Портфоліо", "договоры", "года", "команда", "створює", "рахунків",
                "на", "місяць", "Середній", "₴", "ґанок", "Типография", "Подъём", "движок", "українська", "русский"))
                .describedAs("words of the CV that do not stand whole in the regular or italic face; the page says%n%s", cv)
                .isEmpty();
        assertThat(cv.missing(cv.bold, "Олена", "Ґалаґан", "О", "себе", "Досвід", "роботи", "Керівниця", "проєктів",
                "автоматизації", "Инженер","программист", "₴", "Навыки", "Мови", "Разработка"))
                .describedAs("words of the CV that do not stand whole in the bold face; the page says%n%s", cv)
                .isEmpty();
        assertHoldsTheRareLetters(cv);
    }

    @Test
    void theInvoiceOfTheRecipePrintsEveryWordInRegularAndInBold(@TempDir Path folder) throws Exception {
        Read invoice = read(runTheExample(folder).resolve("invoice.pdf"));

        assertThat(invoice.missing(invoice.regular, "Садова", "ґанок", "Київ", "Україна", "Номер", "рахунку", "Срок",
                "оплаты", "июля", "Лісова", "Вёрстка", "книги", "сторінок", "Разом", "Итого", "Дякуємо", "працюєте",
                "гривнях", "₴", "указаны"))
                .describedAs("words of the invoice that do not stand whole in the regular face; the page says%n%s", invoice)
                .isEmpty();
        assertThat(invoice.missing(invoice.bold, "РАХУНОК", "СЧЁТ", "Студія", "Їжак", "єнот", "ПЛАТЕЛЬЩИК", "Книгарня",
                "Країна", "ґав", "ПЕРІОД", "₴", "Верстання", "Обкладинка", "РЕКВІЗИТИ", "СПЛАТИТИ", "липня"))
                .describedAs("words of the invoice that do not stand whole in the bold face; the page says%n%s", invoice)
                .isEmpty();
        assertHoldsTheRareLetters(invoice);
    }

    /** The two PDFs together: a section or a field that a template leaves out would not be a question mark. */
    @Test
    void everyCyrillicWordOfTheExampleIsOnAPageAndNoneIsAQuestionMark(@TempDir Path folder) throws Exception {
        runTheExample(folder);
        Read cv = read(folder.resolve("cv.pdf"));
        Read invoice = read(folder.resolve("invoice.pdf"));

        assertThat(cv.toString()).describedAs("the CV").isNotBlank().doesNotContain("?");
        assertThat(invoice.toString()).describedAs("the invoice").isNotBlank().doesNotContain("?");

        TreeSet<String> written = new TreeSet<>();
        Matcher literal = Pattern.compile("\"([^\"]*)\"").matcher(theExample().fence());
        while (literal.find()) {
            Matcher word = Pattern.compile("\\p{IsCyrillic}+").matcher(literal.group(1));
            while (word.find()) {
                written.add(word.group());
            }
        }
        assertThat(written).describedAs("Cyrillic words in the example").hasSizeGreaterThan(50);
        String pages = cv + " " + invoice;
        assertThat(written.stream().filter(word -> !stands(word, pages)))
                .describedAs("words the example gives to the templates and no page has; the pages say%n%s", pages)
                .isEmpty();
    }

    @Test
    void theTableAndTheExampleNameTheSameFallbacks() throws Exception {
        Map<FontName, FontName> inTheExample = new LinkedHashMap<>();
        Matcher pair = Pattern.compile("FontName\\.([A-Z_]+), FontName\\.([A-Z_]+)").matcher(theExample().fence());
        while (pair.find()) {
            inTheExample.put(constant(pair.group(1)), constant(pair.group(2)));
        }

        assertThat(theTable()).describedAs("the table's rows, against the map in the example").isEqualTo(inTheExample);
    }

    @Test
    void everyFallbackOfTheTableDrawsBothAlphabetsInAllFourFaces() throws Exception {
        for (FontName fallback : new LinkedHashSet<>(theTable().values())) {
            assertThat(drawn(fallback))
                    .describedAs("what each face of %s draws for the two alphabets and the hryvnia sign", fallback.name())
                    .hasSize(4)
                    .allSatisfy((face, text) -> assertThat(text).describedAs(face).isEqualTo(LETTERS));
        }
    }

    @Test
    void noTemplateFontOfTheTableDrawsAnyOfTheLetters() throws Exception {
        for (FontName font : theTable().keySet()) {
            assertThat(drawn(font))
                    .describedAs("what each face of %s draws; a font that has the letters needs no row", font.name())
                    .hasSize(4)
                    .allSatisfy((face, text) -> assertThat(text).describedAs(face).isEqualTo("?".repeat(LETTERS.length())));
        }
    }

    // The example ------------------------------------------------------------------------------------------------------

    private static Example theExample() throws IOException {
        List<Example> found = DocumentationSnippetCompileTest.collectExamples().stream()
                .filter(example -> example.id().equals(EXAMPLE) && example.file().equals(RECIPE))
                .toList();
        assertThat(found)
                .describedAs("the java fence marked `doc-example: id=%s mode=method` in %s", EXAMPLE, RECIPE)
                .hasSize(1);
        return found.get(0);
    }

    /** Compiles the example and runs it, with its two files written into the folder. */
    private static Path runTheExample(Path folder) throws Exception {
        Example published = theExample();
        String code = published.fence();
        for (String file : List.of("cv.pdf", "invoice.pdf")) {
            String written = "Path.of(\"" + file + "\")";
            assertThat(code.split(Pattern.quote(written), -1))
                    .describedAs("the example has to write %s once, as %s", file, written)
                    .hasSize(2);
            code = code.replace(written, "Path.of(\"" + folder.resolve(file).toString().replace('\\', '/') + "\")");
        }
        Example here = new Example(published.id(), published.mode(), code, published.file(), published.hiddenImports());

        Path classes = Files.createDirectory(folder.resolve("classes"));
        assertThat(DocumentationSnippetCompileTest.compile(List.of(here), classes))
                .describedAs("compiler errors of the example")
                .isEmpty();
        try (URLClassLoader loader = new URLClassLoader(new URL[] {classes.toUri().toURL()},
                RussianAndUkrainianRecipeTest.class.getClassLoader())) {
            Class<?> unit = loader.loadClass(here.unitName());
            Constructor<?> create = unit.getDeclaredConstructor();
            create.setAccessible(true);
            Method example = unit.getDeclaredMethod("__example");
            example.setAccessible(true);
            example.invoke(create.newInstance());
        }
        return folder;
    }

    // The table --------------------------------------------------------------------------------------------------------

    /** The rows under "Font of the template | Fallback". */
    private static Map<FontName, FontName> theTable() throws IOException {
        List<String> lines = Files.readAllLines(RECIPE, StandardCharsets.UTF_8);
        int header = lines.indexOf("| Font of the template | Fallback |");
        assertThat(header).describedAs("the line that opens the table of fonts in %s", RECIPE).isNotNegative();
        Map<FontName, FontName> rows = new LinkedHashMap<>();
        for (String line : lines.subList(header + 2, lines.size())) {
            if (!line.startsWith("|")) {
                break;
            }
            String[] cells = line.split("\\|");
            assertThat(rows.put(FontName.of(cells[1].trim()), FontName.of(cells[2].trim())))
                    .describedAs("a second row for %s", cells[1].trim())
                    .isNull();
        }
        assertThat(rows).describedAs("rows of the table of fonts").isNotEmpty();
        return rows;
    }

    private static FontName constant(String name) throws ReflectiveOperationException {
        return (FontName) FontName.class.getField(name).get(null);
    }

    /** What comes out for {@link #LETTERS} in each face of a family that has no fallback, by the face's own name. */
    private static Map<String, String> drawn(FontName family) throws Exception {
        byte[] pdf;
        try (DocumentSession document = GraphCompose.document().pageSize(DocumentPageSize.A4).create()) {
            document.pageFlow(page -> {
                for (DocumentTextDecoration face : List.of(DocumentTextDecoration.DEFAULT, DocumentTextDecoration.BOLD,
                        DocumentTextDecoration.ITALIC, DocumentTextDecoration.BOLD_ITALIC)) {
                    // Small enough for one line: the letters are one word, with nowhere to break it.
                    page.addParagraph(p -> p.text(LETTERS)
                            .textStyle(DocumentTextStyle.builder().fontName(family).decoration(face).size(4).build()));
                }
            });
            pdf = document.toPdfBytes();
        }
        Map<String, String> byFace = new TreeMap<>();
        try (PDDocument document = Loader.loadPDF(pdf)) {
            new PDFTextStripper() {
                @Override
                protected void processTextPosition(TextPosition at) {
                    byFace.merge(faceOf(at), at.getUnicode().strip(), String::concat);
                }
            }.getText(document);
        }
        return byFace;
    }

    // The pages -------------------------------------------------------------------------------------------------------

    private static String faceOf(TextPosition at) {
        return at.getFont().getName().replaceFirst("^[A-Z]{6}\\+", "");
    }

    private static boolean stands(String word, String text) {
        return Pattern.compile("(?<!\\p{L})" + Pattern.quote(word) + "(?!\\p{L})").matcher(text).find();
    }

    private static void assertHoldsTheRareLetters(Read page) {
        assertThat(page.regular.toString()).describedAs("the text not in bold").contains(RARE).doesNotContain("?");
        assertThat(page.bold.toString()).describedAs("the text in bold").contains(RARE).doesNotContain("?");
    }

    private static Read read(Path pdf) throws IOException {
        assertThat(pdf).describedAs("the file the example writes").isNotEmptyFile();
        Read read = new Read();
        try (PDDocument document = Loader.loadPDF(pdf.toFile())) {
            read.getText(document);
        }
        return read;
    }

    /** The words of a PDF in reading order, those in bold apart from the others. */
    private static final class Read extends PDFTextStripper {

        private final StringBuilder all = new StringBuilder();
        private final StringBuilder regular = new StringBuilder();
        private final StringBuilder bold = new StringBuilder();

        Read() throws IOException {
        }

        @Override
        protected void writeString(String text, List<TextPosition> positions) {
            for (TextPosition at : positions) {
                boolean isBold = faceOf(at).contains("Bold");
                all.append(at.getUnicode());
                (isBold ? bold : regular).append(at.getUnicode());
                (isBold ? regular : bold).append(' ');
            }
        }

        @Override
        protected void writeWordSeparator() {
            space();
        }

        @Override
        protected void writeLineSeparator() {
            space();
        }

        private void space() {
            for (StringBuilder text : List.of(all, regular, bold)) {
                text.append(' ');
            }
        }

        private List<String> missing(CharSequence text, String... words) {
            return List.of(words).stream().filter(word -> !stands(word, text.toString())).toList();
        }

        @Override
        public String toString() {
            return all.toString().replaceAll(" +", " ").strip();
        }
    }
}
