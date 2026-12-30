package com.demcha.compose.document.templates.data;

import com.demcha.compose.document.templates.data.FieldSurvey.Task;
import com.demcha.compose.document.templates.data.RecordFields.Field;
import com.demcha.compose.document.templates.data.RecordFields.ListField;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

import static com.demcha.compose.document.templates.data.RecordFields.field;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The walk over a document's records, and the marks the survey gives their fields. */
class RecordFieldsTest {

    private enum Tone { PLAIN, LOUD }

    private record Row(String label, BigDecimal amount, Tone tone, List<String> notes) {
    }

    private record Party(String name, String email, String icon) {
    }

    private record Paper(String title, Party party, List<Row> rows, int count, boolean draft) {
    }

    private record Dated(String title, List<Entry> entries) {
        private record Entry(LocalDate day) {
        }
    }

    private sealed interface Block {
        record Words(String text) implements Block {
        }

        record Scores(String name, OptionalDouble level, Optional<String> note) implements Block {
        }
    }

    private record Placed(Block block, int place) {
    }

    private record Sheet(Optional<Party> party, List<Placed> blocks) {
    }

    /** A page keeps its blocks below a list, an optional value and a record of its own. */
    private record Book(List<Page> pages) {
        private record Page(String head, List<Optional<Placed>> blocks) {
        }
    }

    private record Folder(String name, List<Folder> inside) {
    }

    private record LabelledFolder(List<LabelledFolder> inside, Block label) {
    }

    private enum Size {
        SMALL,
        LARGE {
            @Override
            int points() {
                return 12;
            }
        };

        int points() {
            return 8;
        }
    }

    private record Sized(List<Size> sizes, Size size) {
    }

    private static final Sheet SHEET = new Sheet(Optional.empty(), List.of(new Placed(new Block.Words("a"), 1),
            new Placed(new Block.Scores("b", OptionalDouble.of(0.5), Optional.of("n")), 2),
            new Placed(new Block.Words("c"), 3)));

    private static final Paper PAPER = new Paper("Title", new Party("", "", ""),
            List.of(new Row("a", BigDecimal.ONE, Tone.PLAIN, List.of()),
                    new Row("b", new BigDecimal("2"), Tone.LOUD, List.of("n", "m")),
                    new Row("c", BigDecimal.TEN, Tone.PLAIN, List.of("only"))), 3, true);

    @Test
    void theWalkFindsEveryValueOfNestedRecordsAndOfAListsFirstAndLastElement() {
        assertThat(RecordFields.of(PAPER).stream().map(field -> field.path() + " " + field.kind()))
                .containsExactly("title TEXT", "party.name TEXT", "party.email TEXT", "party.icon TEXT",
                        "rows[0].label TEXT", "rows[0].amount NUMBER", "rows[0].tone CHOICE", "rows[0].notes[0] TEXT",
                        "rows[-1].label TEXT", "rows[-1].amount NUMBER", "rows[-1].tone CHOICE", "rows[-1].notes[0] TEXT",
                        "count COUNT", "draft FLAG");
        assertThat(RecordFields.listsOf(PAPER).stream().map(ListField::rows).distinct())
                .containsExactly("rows[]", "rows[].notes[]");
    }

    @Test
    void theWalkGoesIntoAListThatIsEmpty() {
        Paper blank = new Paper("", null, List.of(), 0, false);

        assertThat(RecordFields.of(blank).stream().map(Field::name))
                .containsExactly("title", "party.name", "party.email", "party.icon", "rows[].label", "rows[].amount",
                        "rows[].tone", "rows[].notes[]", "count", "draft");
    }

    @Test
    void theWalkGoesIntoAnOptionalValueAndIntoEveryElementOfAListOfSeveralShapes() {
        assertThat(RecordFields.of(SHEET).stream().map(field -> field.path() + " " + field.kind()))
                .containsExactly("party.name TEXT", "party.email TEXT", "party.icon TEXT",
                        "blocks[0].block.text TEXT", "blocks[0].place COUNT",
                        "blocks[1].block.name TEXT", "blocks[1].block.level LEVEL", "blocks[1].block.note TEXT",
                        "blocks[1].place COUNT", "blocks[2].block.text TEXT", "blocks[2].place COUNT");
        assertThat(RecordFields.of(SHEET).stream().map(Field::name).distinct())
                .contains("blocks[].block.text", "blocks[].block.note");
    }

    @Test
    void everyElementIsWalkedWhereSeveralShapesAreFurtherDown() {
        Book book = new Book(List.of(page("a", new Block.Words("w")),
                page("b", new Block.Scores("s", OptionalDouble.empty(), Optional.empty())), page("c", new Block.Words("w"))));

        assertThat(RecordFields.of(book).stream().map(Field::path))
                .contains("pages[1].head", "pages[1].blocks[0].block.level", "pages[2].blocks[0].block.text");
        assertThat(RecordFields.get(book, field(book, "pages[1].blocks[0].block.name"))).isEqualTo("s");
    }

    private static Book.Page page(String head, Block block) {
        return new Book.Page(head, List.of(Optional.of(new Placed(block, 1))));
    }

    @Test
    void aTypeThatHoldsItselfIsLookedThroughOnceAndStopsTheWalkWithItsPath() {
        assertThat(RecordFields.comesInShapes(Folder.class)).isFalse();
        assertThat(RecordFields.comesInShapes(LabelledFolder.class)).isTrue();
        assertThatThrownBy(() -> RecordFields.of(new Folder("a", List.of())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("inside[0].inside[0]").hasMessageContaining("holds itself");
    }

    @Test
    void anEnumWithAConstantOfItsOwnBodyIsAChoice() {
        assertThat(Size.class.isSealed()).describedAs("Java seals such an enum").isTrue();
        assertThat(RecordFields.of(new Sized(List.of(Size.LARGE, Size.SMALL, Size.LARGE), Size.LARGE)).stream()
                .map(field -> field.path() + " " + field.kind()))
                .containsExactly("sizes[0] CHOICE", "sizes[-1] CHOICE", "size CHOICE");
    }

    @Test
    void aFieldOfOneShapeAndOneOfAnOptionalValueAreSet() {
        Sheet copy = RecordFields.with(SHEET, field(SHEET, "blocks[1].block.note"), "marked");
        Sheet filled = RecordFields.with(SHEET, field(SHEET, "party.name"), "marked");

        assertThat(copy.blocks().get(1).block())
                .isEqualTo(new Block.Scores("b", OptionalDouble.of(0.5), Optional.of("marked")));
        assertThat(copy.blocks().get(2)).isEqualTo(SHEET.blocks().get(2));
        assertThat(filled.party()).map(Party::name).contains("marked");
        assertThat(RecordFields.get(SHEET, field(SHEET, "party.name"))).isNull();
    }

    @Test
    void aValueOfSeveralShapesThatIsNotThereStopsTheWalkWithItsPath() {
        assertThatThrownBy(() -> RecordFields.of(new Sheet(Optional.empty(), List.of())))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("blocks[0].block");
    }

    @Test
    void aTypeTheWalkDoesNotKnowStopsItWithTheFieldsPath() {
        assertThatThrownBy(() -> RecordFields.of(new Dated("t", List.of())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("entries[0].day").hasMessageContaining("java.time.LocalDate");
    }

    @Test
    void aCopyDiffersInTheOneFieldAndTheDataStaysAsItWas() {
        Paper copy = RecordFields.with(PAPER, field(PAPER, "rows[-1].label"), "marked");

        assertThat(copy.rows()).extracting(Row::label).containsExactly("a", "b", "marked");
        assertThat(RecordFields.with(copy, field(PAPER, "rows[-1].label"), "c")).isEqualTo(PAPER);
        assertThat(PAPER.rows()).extracting(Row::label).containsExactly("a", "b", "c");
    }

    @Test
    void aFieldOfAnEmptyListIsSetInAnElementMadeForIt() {
        Paper blank = new Paper("", null, List.of(), 0, false);

        Paper copy = RecordFields.with(blank, field(blank, "rows[0].label"), "marked");

        assertThat(copy.rows()).singleElement().extracting(Row::label).isEqualTo("marked");
    }

    @Test
    void neighboursAreFilledWhereTheyAreBlankAndAnIconIsLeft() {
        Paper copy = RecordFields.withNeighbours(PAPER, field(PAPER, "party.name"), "marked");

        assertThat(copy.party().name()).isEqualTo("marked");
        assertThat(copy.party().email()).isNotBlank();
        assertThat(copy.party().icon()).isEmpty();
        assertThat(copy.title()).isEqualTo("Title");
        assertThat(copy.rows()).isEqualTo(PAPER.rows());
    }

    @Test
    void noMarkIsFoundInAnotherNorWhereTwoOfThemMeet() {
        List<String> marks = new ArrayList<>();
        for (int i = 0; i < 1000; i++) {
            marks.add(FieldSurvey.textMark(i));
        }
        assertThat(marks).doesNotHaveDuplicates()
                .allSatisfy(mark -> assertThat(mark).matches(FieldSurvey.TEXT_MARK + "[VKXHNBERTP]{3}"));

        List<String> numbers = new ArrayList<>();
        for (int i = 0; i < 200; i++) {
            numbers.add(FieldSurvey.numberMark(i).toPlainString());
        }
        assertThat(numbers).doesNotHaveDuplicates().allSatisfy(number -> assertThat(number).matches("[0-9]{4}\\.97"));
    }

    @Test
    void tasksGiveTheirResultsInTheirOwnOrder() {
        List<Task<Integer>> tasks = new ArrayList<>();
        for (int i = 0; i < 50; i++) {
            int number = i;
            tasks.add(new Task<>("number " + number, () -> {
                Thread.sleep((50 - number) % 7);
                return number;
            }));
        }

        assertThat(FieldSurvey.onThreads(4, tasks)).isSorted().hasSize(50);
    }

    @Test
    void aFailedTaskSaysWhatItWasAbout() {
        List<Task<String>> tasks = List.of(new Task<>("the first", () -> "done"), new Task<>("the second", () -> {
            throw new IllegalArgumentException("broken");
        }));

        assertThatThrownBy(() -> FieldSurvey.onThreads(2, tasks))
                .hasMessageContaining("the second").hasMessageContaining("broken");
    }
}
