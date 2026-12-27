package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.layout.PlacedFragment;
import com.demcha.compose.document.layout.payloads.ParagraphFragmentPayload;
import com.demcha.compose.document.templates.data.FieldSurvey.Task;
import com.demcha.compose.document.templates.data.PresetDocument.Refused;
import com.demcha.compose.document.templates.data.RecordFields.ListField;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * The job title of a CV: the author's own, or nothing.
 *
 * <p>Every CV that {@link CvLetterReceiptRotaDecisions#CVS} names is drawn from its sample with a mark for the job title,
 * with an empty one, and with one that is blank and that the data keeps. Without a title no word may be on the page that is
 * not there with one, and with one the CVs that read the field print it. The CVs that never read it are the losses of
 * {@link CvLetterReceiptRotaDecisions#LOSSES}.</p>
 *
 * <p>Three CVs keep the empty line, and nothing on their page moves. {@code CenteredHeadline} leaves the line out, and what
 * is below it moves up by its height. That is read on the sample cut to one page: on two, what fits on the first changes
 * with the height.</p>
 *
 * <p>Words are read from the PDF's text, which has the author's letters also where the font lacks them and the page shows
 * question marks: that is not seen here. Nor are words of the preset's own that are on the page with a title and without
 * one: {@link OwnContentTest} holds those to a list.</p>
 */
class CvLetterReceiptRotaJobTitleTest {

    private static final String JOB_TITLE = "identity.jobTitle";
    private static final String MARK = FieldSurvey.textMark(0);
    private static final String EMPTY = "";
    /** An em space: the data cuts ordinary spaces off a title, and not this one. */
    private static final String BLANK = "\u2003";

    private static Map<String, PresetDocument> presets;
    /** Each CV drawn with each of the three titles. */
    private static final Map<String, Map<String, DrawnDocument>> DRAWN = new TreeMap<>();

    @BeforeAll
    static void drawEveryCv() {
        presets = CvLetterReceiptRotaFieldsTest.documents();
        List<Task<Map<String, DrawnDocument>>> tasks = CvLetterReceiptRotaDecisions.CVS.stream()
                .map(cv -> new Task<>(cv, () -> withEachTitle(presets.get(cv), presets.get(cv).data()))).toList();
        List<Map<String, DrawnDocument>> drawn = FieldSurvey.onThreads(Runtime.getRuntime().availableProcessors(), tasks);
        for (int i = 0; i < drawn.size(); i++) {
            DRAWN.put(tasks.get(i).about(), drawn.get(i));
        }
    }

    @Test
    void theDataKeepsTheBlankTitle() {
        assertThat(CvLetterReceiptRotaDecisions.CVS).allSatisfy(cv -> {
            Object data = titled(presets.get(cv).data(), BLANK);
            assertThat(RecordFields.get(data, RecordFields.field(data, JOB_TITLE))).describedAs(cv).isEqualTo(BLANK);
        });
    }

    @ParameterizedTest(name = "[{index}]")
    @ValueSource(strings = {EMPTY, BLANK})
    void withoutATitleNoWordIsOnThePageThatIsNotThereWithOne(String none) {
        Map<String, List<String>> added = new TreeMap<>();
        DRAWN.forEach((cv, drawn) -> added.put(cv, OwnContent.less(words(drawn.get(none)), words(drawn.get(MARK)))));
        added.values().removeIf(List::isEmpty);

        assertThat(added).describedAs("the author gave no job title, and these words came on the page").isEmpty();
    }

    @Test
    void theTitleIsPrintedByTheCvsThatReadIt() throws Refused {
        Set<String> neverRead = CvLetterReceiptRotaDecisions.LOSSES.stream().filter(loss -> loss.field().equals(JOB_TITLE))
                .flatMap(loss -> loss.presets().stream()).collect(Collectors.toSet());
        Map<String, String> printed = new TreeMap<>();
        Map<String, String> expected = new TreeMap<>();
        DRAWN.forEach((cv, drawn) -> {
            printed.put(cv, PresetDocument.asRead(String.join("", OwnContent.less(words(drawn.get(MARK)), words(drawn.get(EMPTY))))));
            expected.put(cv, neverRead.contains(cv) ? "" : MARK);
        });

        assertThat(printed).describedAs("what the page has with a job title and has not without one: the title once, and "
                + "nothing in the CVs that CvLetterReceiptRotaDecisions.LOSSES lists for it").isEqualTo(expected);
        // The mark is all capitals: given in small letters, it is found only where CenteredHeadline sets it in capitals.
        titleOf(presets.get("CenteredHeadline").drawn(titled(presets.get("CenteredHeadline").data(), MARK.toLowerCase(Locale.ROOT))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"EngineeringResume", "MonogramSidebar", "SidebarPortrait"})
    void withoutATitleNothingMovesWhereTheLineStays(String cv) {
        assertNothingMovesWithoutATitle(cv, DRAWN.get(cv));
    }

    /** The sample's contacts stand higher than its name and title, and would hide it if the title's line went. */
    @Test
    void withoutATitleNothingMovesInEngineeringResumeWithoutLinks() throws Refused {
        PresetDocument cv = presets.get("EngineeringResume");
        Object data = RecordFields.withList(cv.data(), RecordFields.list(cv.data(), "identity.links[]"), List.of());

        assertNothingMovesWithoutATitle("EngineeringResume without links", withEachTitle(cv, data));
    }

    @ParameterizedTest(name = "[{index}]")
    @ValueSource(strings = {EMPTY, BLANK})
    void withoutATitleCenteredHeadlineMovesUpByTheLine(String none) throws Refused {
        PresetDocument cv = presets.get("CenteredHeadline");
        Map<String, DrawnDocument> drawn = withEachTitle(cv, onOnePage(cv));
        DrawnDocument with = drawn.get(MARK);
        PlacedFragment title = titleOf(with);
        int above = with.layout().fragments().indexOf(title);
        PlacedFragment name = with.layout().fragments().get(above - 1);
        // From the foot of the name to the foot of the title: the line, and the gap over it.
        double line = name.y() - title.y();

        List<PlacedFragment> before = beside(title.path(), with).toList();
        List<PlacedFragment> after = drawn.get(none).layout().fragments();
        assertThat(line).describedAs("the height of the title's line").isGreaterThan(title.height());
        assertThat(before).describedAs("what stands below the title").hasSizeGreaterThan(above);
        assertThat(after.stream().map(CvLetterReceiptRotaJobTitleTest::place))
                .describedAs("everything but the title, and where it stands across the page")
                .containsExactlyElementsOf(before.stream().map(CvLetterReceiptRotaJobTitleTest::place).toList());
        for (int i = 0; i < before.size(); i++) {
            assertThat(after.get(i).y() - before.get(i).y()).describedAs("how far up %s moved", before.get(i).path())
                    .isCloseTo(i < above ? 0 : line, within(0.01));
        }
    }

    private static void assertNothingMovesWithoutATitle(String about, Map<String, DrawnDocument> drawn) {
        DrawnDocument with = drawn.get(MARK);
        String title = titleOf(with).path();
        List<String> places = beside(title, with).map(fragment -> place(fragment) + " at " + fragment.y()).toList();

        for (String none : List.of(EMPTY, BLANK)) {
            assertThat(beside(title, drawn.get(none)).map(fragment -> place(fragment) + " at " + fragment.y()).toList())
                    .describedAs("%s without a job title: where everything but the title stands", about).isEqualTo(places);
        }
    }

    private static Map<String, DrawnDocument> withEachTitle(PresetDocument cv, Object data) throws Refused {
        Map<String, DrawnDocument> drawn = new HashMap<>();
        for (String title : List.of(MARK, EMPTY, BLANK)) {
            drawn.put(title, cv.drawn(titled(data, title)));
        }
        return drawn;
    }

    private static Object titled(Object data, String title) {
        return RecordFields.with(data, RecordFields.field(data, JOB_TITLE), title);
    }

    /** The CV's sample without its last sections, as many of them as leave one page with a job title. */
    private static Object onOnePage(PresetDocument cv) throws Refused {
        Object data = cv.data();
        ListField sections = RecordFields.list(data, "placements[]");
        List<Object> left = new ArrayList<>(RecordFields.elementsOrSample(data, sections));
        while (cv.drawn(titled(data, MARK)).layout().totalPages() > 1) {
            left.remove(left.size() - 1);
            data = RecordFields.withList(data, sections, left);
        }
        return data;
    }

    /** The one paragraph the title stands in. */
    private static PlacedFragment titleOf(DrawnDocument drawn) {
        List<PlacedFragment> titles = drawn.layout().fragments().stream()
                .filter(fragment -> fragment.payload() instanceof ParagraphFragmentPayload paragraph
                        && paragraph.lines().stream().anyMatch(line -> line.text().contains(MARK))).toList();
        assertThat(titles).describedAs("the paragraphs with the job title").hasSize(1);
        return titles.get(0);
    }

    /** Everything drawn but the title. */
    private static Stream<PlacedFragment> beside(String title, DrawnDocument drawn) {
        return drawn.layout().fragments().stream().filter(fragment -> !fragment.path().equals(title));
    }

    /** What a fragment is, how large it is, and where it stands across its page. */
    private static String place(PlacedFragment fragment) {
        return "%s #%d on page %d, %s from the left, %s x %s".formatted(fragment.path(), fragment.fragmentIndex(),
                fragment.pageIndex(), fragment.x(), fragment.width(), fragment.height());
    }

    private static List<String> words(DrawnDocument drawn) {
        try (PDDocument document = Loader.loadPDF(drawn.pdf())) {
            return Stream.of(new PDFTextStripper().getText(document).split("[\\s\\p{Z}]+")).filter(word -> !word.isEmpty())
                    .toList();
        } catch (IOException broken) {
            throw new IllegalStateException(broken);
        }
    }
}
