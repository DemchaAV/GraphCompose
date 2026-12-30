package com.demcha.compose.document.templates.cv.presets;

import com.demcha.compose.GraphCompose;
import com.demcha.compose.document.api.DocumentSession;
import com.demcha.compose.document.api.PageMarginRule;
import com.demcha.compose.document.layout.PlacedNode;
import com.demcha.compose.document.style.DocumentInsets;
import com.demcha.compose.document.templates.api.DocumentTemplate;
import com.demcha.compose.document.templates.core.identity.Link;
import com.demcha.compose.document.templates.cv.data.CvDocument;
import com.demcha.compose.document.templates.cv.data.CvEntry;
import com.demcha.compose.document.templates.cv.data.CvIdentity;
import com.demcha.compose.document.templates.cv.data.CvName;
import com.demcha.compose.document.templates.cv.data.CvRow;
import com.demcha.compose.document.templates.cv.data.CvSection;
import com.demcha.compose.document.templates.cv.data.CvSkill;
import com.demcha.compose.document.templates.cv.data.EntriesSection;
import com.demcha.compose.document.templates.cv.data.ParagraphSection;
import com.demcha.compose.document.templates.cv.data.RowsSection;
import com.demcha.compose.document.templates.cv.data.SkillGroup;
import com.demcha.compose.document.templates.cv.data.SkillsSection;
import com.demcha.compose.document.templates.data.CvLetterReceiptRotaDrawnTexts;
import com.demcha.compose.document.templates.data.CvLetterReceiptRotaDrawnTexts.Drawn;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A CV with a little more in it than its sample is still a whole CV: another last name, a longer description of a job, one
 * job more. Each CV of {@link #CVS} is drawn with each of those changes to its own sample, one at a time, and the PDF is
 * read.
 *
 * <p>Of every document it is asked:</p>
 * <ul>
 *   <li>does it say every word of the data once, and nothing else;</li>
 *   <li>is a page filled before the next one is begun: under the masthead there is text in every column, and what opens a
 *       column on the next page did not fit in what the column had left on this one. In {@link Panel} that is a card with
 *       all its entries, so a page with room for the first of them passes here: {@code PanelPagesTest} holds that;</li>
 *   <li>is every letter on its page, whole, uncovered and to be seen, as {@code VisibleText} reads it;</li>
 *   <li>does every job's text come after its own title and before the next one, across the pages too;</li>
 *   <li>does a title, of a section or of a job, have the first line of its text under it on its page;</li>
 *   <li>does a page after the first keep its top margin, and does it open with a text and not with a rule or a gap.</li>
 * </ul>
 *
 * <p>What this does not see: the icons, the rules and the discs, but for one at the top of a page; how far the colour of a
 * text is from its ground's; the DOCX and the PPTX.</p>
 */
class LongerCvPagesTest {

    /**
     * A CV and what this test has to know of it.
     *
     * @param name       the preset
     * @param sample     its sample
     * @param template   the preset's template
     * @param session    opens a session as the preset asks its caller to
     * @param columns    the names of the layout's nodes that hold a page's columns
     * @param jobs       the title of the section with the jobs
     * @param notDrawn   what of the sample the design has no place for
     * @param itsOwn     what the design says beside the data: a heading of its own, the author's initials
     * @param betweenTwo the most the design leaves between two blocks of a column, a rule and its gaps, in points
     * @param top        the least a page after the first keeps clear of ink at its top, in points
     */
    private record Cv(String name, Supplier<CvDocument> sample, DocumentTemplate<CvDocument> template,
                      Supplier<DocumentSession> session, List<String> columns, String jobs, List<String> notDrawn,
                      Function<CvName, List<String>> itsOwn, double betweenTwo, double top) {
    }

    /** One row for each CV. */
    private static final List<Cv> CVS = List.of(
            new Cv("OrangeOps", OrangeOpsFixtures::canonicalCv, OrangeOps.create(),
                    () -> with(GraphCompose.document().create(), OrangeOpsTestFont::register),
                    List.of("Aside", "Main"), "WORK EXPERIENCE",
                    // The skills are one list, and the name of their group is not in it.
                    List.of("SKILLS"), name -> List.of(), 26, 22),
            new Cv("ProfessionalSidebar", ProfessionalSidebarFixtures::canonicalCv, ProfessionalSidebar.create(),
                    () -> GraphCompose.document().create(), List.of("SidebarBody", "Main"), "EXPERIENCE",
                    // Nor are the names of the groups of these skills and languages.
                    List.of("Core", "Spoken"), name -> List.of("CONTACT", initials(name)), 43, 22),
            new Cv("Panel", PanelFixtures::canonicalCv, Panel.create(), PanelFixtures::session,
                    // The profile's card is above the columns, and its text belongs with its title too.
                    List.of("CvV2PanelProfileCard", "CvV2PanelStackedLeft", "CvV2PanelStackedRight"), "Experience",
                    List.of(), name -> List.of(), 18, 22),
            new Cv("NavySidebar", NavySidebarFixtures::canonicalCv, NavySidebar.create(), () -> GraphCompose.document().create(),
                    List.of("Sidebar", "Main"), "Experience",
                    // The summary has no heading here, and the name of the skills' group is not drawn.
                    // 32 points between two blocks, and 36.5 that the columns keep at the foot of a page without margins.
                    List.of("SUMMARY", "Core"), name -> List.of("CONTACT"), 68.5, 30),
            new Cv("CharcoalGold", CharcoalGoldFixtures::canonicalCv, CharcoalGold.create(),
                    () -> GraphCompose.document().margin(DocumentInsets.zero()).create(),
                    List.of("Sidebar", "MainColumn"), "EXPERIENCE",
                    // The summary has no heading here either, nor has the skills' group.
                    // 46.5 points between two blocks, 25.7 at the foot of a page, and 2 from a text's ink to its line's foot.
                    List.of("Summary", "Core"), name -> List.of("CONTACT"), 74.5, 25),
            new Cv("SlateOrange", SlateOrangeFixtures::canonicalCv, SlateOrange.create(), () -> GraphCompose.document().create(),
                    List.of("Sidebar", "MainColumn"), "PROFESSIONAL EXPERIENCE",
                    // The specialisms have no heading, and the languages' group has the name of its section.
                    // 23.9 points between two blocks, 22 at the foot of a page, and 2 from a text's ink to its line's foot.
                    List.of("SPECIALISMS", "LANGUAGES"),
                    // The word for each language's level is in the data too, and this test does not collect it.
                    name -> List.of(initials(name), "Native", "Professional Working", "Basic"), 48, 19),
            new Cv("MidnightNavy", MidnightNavyFixtures::canonicalCv, MidnightNavy.create(), () -> GraphCompose.document().create(),
                    List.of("Aside", "Main"), "EXPERIENCE",
                    // The groups of the skills and of the languages have the names of their sections, and are not drawn.
                    // 35.6 points between two blocks, 30.5 at the foot of a page, and 2 from a text's ink to its line's foot.
                    List.of("SKILLS", "LANGUAGES"), name -> List.of("CONTACT", initial(name.first()), initial(name.last())), 68.5, 30));

    /** What a job's last sentence goes on with: whole words of it, as many as are needed. */
    private static final String MORE = "and trained four new colleagues, kept the records of the harbour office in order, "
            + "answered letters and calls from three towns, and reported the results to the head of the department every "
            + "month, in writing and in person, with a short list of what had to change before the next season";

    private static final CvEntry ONE_MORE = CvEntry.builder("Office Assistant")
            .subtitle("Harbour Office, Leeds, UK")
            .date("2012 \u2013 2014")
            .body(String.join("\n",
                    "Kept the calendar of the office and wrote the minutes of every meeting for two years, by hand and in two "
                            + "languages.",
                    "Answered letters and calls from customers in three towns, most of them on the day they came in and all "
                            + "within a week.",
                    "Checked bills and delivery notes against the orders, and found out with the store and the bank what was "
                            + "missing.",
                    "Helped to plan two street fairs and one long concert for the new roof of the old school, down to the "
                            + "last bill."))
            .build();

    @TestFactory
    Stream<DynamicTest> aCvWithALittleMoreInItIsStillWhole() {
        return CVS.stream().flatMap(cv -> changes(cv).entrySet().stream().map(change ->
                DynamicTest.dynamicTest(cv.name() + " with " + change.getKey(), () -> isWhole(cv, change.getValue()))));
    }

    @TestFactory
    Stream<DynamicTest> theChangesTakeACvOverItsPage() {
        // Without this the test above could pass with every change still fitting the page.
        return CVS.stream().map(cv -> DynamicTest.dynamicTest(cv.name(), () -> {
            assertThat(drawn(cv, cv.sample().get()).layout().totalPages()).describedAs("the pages of the sample").isEqualTo(1);
            List<Integer> pages = new ArrayList<>();
            for (CvDocument changed : changes(cv).values()) {
                pages.add(drawn(cv, changed).layout().totalPages());
            }
            assertThat(pages).describedAs("the pages of the sample with each of the changes").contains(2);
        }));
    }

    @Test
    void contactLinesTooTallForTheFirstPageOfProfessionalSidebarOpenTheSecond() throws Exception {
        // The plate with the initials takes the top of the first page's sidebar, and a page without it holds the block.
        Cv cv = CVS.stream().filter(each -> each.name().equals("ProfessionalSidebar")).findFirst().orElseThrow();
        CvDocument sample = cv.sample().get();
        CvIdentity who = sample.identity();
        CvDocument data = new CvDocument(new CvIdentity(who.name(), who.jobTitle(), who.contact(),
                IntStream.rangeClosed(1, 18).mapToObj(part -> new Link("Portfolio of the harbour office, part " + part,
                        "https://example.com/" + part)).toList(), who.portrait()), sample.placements());

        CvLetterReceiptRotaDrawnTexts drawn = drawn(cv, data);

        assertThat(drawn.layout().totalPages()).isEqualTo(3);
        assertThat(saying(drawn.texts(), "CONTACT").page()).isEqualTo(1);
        assertThat(saying(drawn.texts(), "PROFILE").page()).isZero();
        SoftAssertions.assertSoftly(softly -> {
            saysEveryWordOnce(softly, cv, data, drawn);
            softly.assertThat(drawn.findings()).describedAs("the letters a reader does not see right").isEmpty();
        });
    }

    @Test
    void sideMarginsOnLaterPagesOnlyDoNotStopACvWhosePartsAreMeasuredFirst() {
        // Both are planned before anything is composed, and a part must not be measured by the margins of a page it only
        // happens to be measured on.
        List<PageMarginRule> narrowLater = List.of(PageMarginRule.from(2, new DocumentInsets(0, 20, 0, 20)));
        CvDocument sidebar = ProfessionalSidebarFixtures.canonicalCv();
        CvDocument rail = TerracottaRailFixtures.canonicalCv();

        assertThat(places(ProfessionalSidebar.create(), sidebar, narrowLater))
                .isEqualTo(places(ProfessionalSidebar.create(), sidebar, List.of())).isNotEmpty();
        assertThat(places(TerracottaRail.create(), rail, narrowLater))
                .isEqualTo(places(TerracottaRail.create(), rail, List.of())).isNotEmpty();

        Cv cv = CVS.stream().filter(each -> each.name().equals("ProfessionalSidebar")).findFirst().orElseThrow();
        List<String> longer = places(ProfessionalSidebar.create(), changes(cv).get("one job more"), narrowLater);
        assertThat(longer).describedAs("the pages of the CV with one job more").anyMatch(place -> place.startsWith("1 "))
                .noneMatch(place -> place.startsWith("2 "));
    }

    /** The page and the place of everything that is drawn. */
    private static List<String> places(DocumentTemplate<CvDocument> template, CvDocument data, List<PageMarginRule> rules) {
        try (DocumentSession session = GraphCompose.document().create()) {
            session.pageMargins(rules);
            template.compose(session, data);
            return session.layoutGraph().fragments().stream()
                    .map(each -> String.format(Locale.ROOT, "%d %.2f %.2f %.2f %.2f", each.pageIndex(), each.x(), each.y(),
                            each.width(), each.height())).toList();
        }
    }

    private static void isWhole(Cv cv, CvDocument data) throws Exception {
        CvLetterReceiptRotaDrawnTexts drawn = drawn(cv, data);
        SoftAssertions.assertSoftly(softly -> {
            saysEveryWordOnce(softly, cv, data, drawn);
            softly.assertThat(drawn.findings()).describedAs("the letters a reader does not see right").isEmpty();
            fillsEveryPage(softly, cv, drawn);
            keepsTheTopOfALaterPage(softly, cv, drawn);
            keepsAJobTogether(softly, cv, data, drawn);
            keepsATitleWithItsText(softly, cv, data, drawn);
        });
    }

    private static void saysEveryWordOnce(SoftAssertions softly, Cv cv, CvDocument data,
                                          CvLetterReceiptRotaDrawnTexts drawn) {
        List<String> left = new ArrayList<>(drawn.texts().stream().map(text -> letters(text.says())).toList());
        List<String> missing = new ArrayList<>();
        List<String> words = words(data);
        cv.notDrawn().forEach(words::remove);
        words.addAll(cv.itsOwn().apply(data.identity().name()));
        words.sort(Comparator.comparingInt((String text) -> letters(text).length()).reversed());
        for (String each : words) {
            String text = letters(each);
            // The text that says this and no more, or else one that says it among other words, a label's value for one.
            int at = left.contains(text) ? left.indexOf(text)
                    : left.indexOf(left.stream().filter(says -> says.contains(text)).findFirst().orElse(null));
            if (at < 0) {
                missing.add(each);
            } else {
                left.set(at, left.get(at).replaceFirst(Pattern.quote(text), " "));
            }
        }
        softly.assertThat(missing).describedAs("what the data says and the CV does not").isEmpty();
        softly.assertThat(left.stream().filter(says -> says.chars().anyMatch(Character::isLetterOrDigit)))
                .describedAs("what the CV says beside the data, or once more").isEmpty();
    }

    private static void fillsEveryPage(SoftAssertions softly, Cv cv, CvLetterReceiptRotaDrawnTexts drawn) {
        double foot = drawn.layout().canvas().margin().bottom();
        for (int page = 0; page < drawn.layout().totalPages(); page++) {
            int here = page;
            softly.assertThat(drawn.texts()).describedAs("the texts of page %d", page + 1)
                    .anyMatch(text -> text.page() == here);
            for (String column : cv.columns()) {
                List<Drawn> texts = drawn.texts().stream().filter(text -> text.page() == here && isIn(text, column)).toList();
                PlacedNode next = opens(drawn, column, page + 1);
                if (page == 0) {
                    softly.assertThat(texts).describedAs("the texts of %s on page 1", column).isNotEmpty();
                }
                if (next != null && !texts.isEmpty()) {
                    double room = texts.stream().mapToDouble(text -> text.ink().getMinY()).min().orElseThrow() - foot;
                    softly.assertThat(next.placementHeight() + cv.betweenTwo())
                            .describedAs("the height of %s, which opens %s on page %d, and of what stands between two blocks, "
                                    + "against the room page %d has left there", next.semanticName(), column, page + 2, page + 1)
                            .isGreaterThan(room);
                }
            }
        }
    }

    private static void keepsTheTopOfALaterPage(SoftAssertions softly, Cv cv, CvLetterReceiptRotaDrawnTexts drawn) {
        for (int page = 1; page < drawn.layout().totalPages(); page++) {
            int here = page;
            double highest = drawn.texts().stream().filter(text -> text.page() == here)
                    .mapToDouble(text -> text.ink().getMaxY()).max().orElse(Double.NaN);
            softly.assertThat(drawn.layout().canvas().height() - highest)
                    .describedAs("the ink's distance from the top edge of page %d", page + 1).isBetween(cv.top(), 2 * cv.top());
            for (String column : cv.columns()) {
                PlacedNode first = opens(drawn, column, page);
                if (first != null) {
                    softly.assertThat(drawn.texts()).describedAs("the texts of %s, which opens %s on page %d",
                                    first.semanticName(), column, page + 1)
                            .anyMatch(text -> text.path().startsWith(first.path()));
                }
            }
        }
    }

    private static void keepsAJobTogether(SoftAssertions softly, Cv cv, CvDocument data,
                                          CvLetterReceiptRotaDrawnTexts drawn) {
        List<String> order = new ArrayList<>();
        for (CvEntry job : jobs(cv, data).entries()) {
            order.add(job.title());
            order.addAll(job.body().lines().toList());
        }
        String column = cv.columns().stream().filter(each -> drawn.texts().stream()
                        .anyMatch(text -> isIn(text, each) && letters(text.says()).equals(letters(cv.jobs()))))
                .findFirst().orElseThrow(() -> new AssertionError("no column of " + cv.name() + " says " + cv.jobs()));
        StringBuilder says = new StringBuilder();
        drawn.texts().stream().filter(text -> isIn(text, column)).forEach(text -> says.append(letters(text.says())).append(' '));
        int at = says.indexOf(letters(cv.jobs()));
        for (String each : order) {
            int next = says.indexOf(letters(each), at);
            softly.assertThat(next).describedAs("where %s says \"%s\", after the job's title and the lines before", column, each)
                    .isNotNegative();
            at = Math.max(at, next);
        }
    }

    private static void keepsATitleWithItsText(SoftAssertions softly, Cv cv, CvDocument data,
                                               CvLetterReceiptRotaDrawnTexts drawn) {
        Map<String, String> firstLines = new LinkedHashMap<>();
        for (CvSection section : data.sections()) {
            if (cv.notDrawn().contains(section.title()) && Collections.frequency(words(data), section.title()) == 1) {
                // The design has no place for this title, and nothing else says it.
                continue;
            }
            firstLines.put(section.title(), words(section).stream()
                    .filter(text -> !text.equals(section.title()) && !cv.notDrawn().contains(text)).findFirst().orElseThrow());
        }
        for (CvEntry job : jobs(cv, data).entries()) {
            firstLines.put(job.title(), job.body().lines().findFirst().orElse(job.subtitle()));
        }
        // Not in the masthead: the author's title there may be a job's title too.
        List<Drawn> texts = drawn.texts().stream()
                .filter(text -> cv.columns().stream().anyMatch(column -> isIn(text, column))).toList();
        firstLines.forEach((title, line) -> {
            Drawn head = saying(texts, title);
            Drawn text = saying(texts.subList(texts.indexOf(head) + 1, texts.size()), line);
            softly.assertThat(text.page()).describedAs("the page of \"%s\", the first line under \"%s\"", line, title)
                    .isEqualTo(head.page());
            softly.assertThat(text.ink().getMinY()).describedAs("\"%s\" is under \"%s\"", line, title)
                    .isLessThan(head.ink().getMinY());
        });
    }

    /** What stands first in a column on a page, or null where the column has nothing there. */
    private static PlacedNode opens(CvLetterReceiptRotaDrawnTexts drawn, String column, int page) {
        return drawn.layout().nodes().stream()
                .filter(node -> node.startPage() == page && node.parentPath() != null
                        && lastOf(node.parentPath()).startsWith(column + "["))
                .min(Comparator.comparingInt(PlacedNode::childIndex)).orElse(null);
    }

    private static String lastOf(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private static boolean isIn(Drawn text, String column) {
        return text.path().contains("/" + column + "[");
    }

    /**
     * The first text that says this and no more, or else the first that begins with it, a title with its date for one, or
     * else the first that says it among other words.
     */
    private static Drawn saying(List<Drawn> texts, String words) {
        String wanted = letters(words);
        return Stream.<Predicate<String>>of(wanted::equals, says -> says.startsWith(wanted), says -> says.contains(wanted))
                .flatMap(is -> texts.stream().filter(text -> is.test(letters(text.says()))))
                .findFirst().orElseThrow(() -> new AssertionError("no text says \"" + words + "\""));
    }

    /** A text as the PDF is read: in capitals, as some designs set it, and without spaces. */
    private static String letters(String text) {
        return text.replaceAll("[\\s\\u00A0]+", "").toUpperCase(Locale.ROOT);
    }

    /** Every text of the data that is there to be read; not the address behind a link, nor an icon's name. */
    private static List<String> words(CvDocument data) {
        CvIdentity who = data.identity();
        List<String> words = new ArrayList<>(List.of(who.name().first(), who.name().middle(), who.name().last(), who.jobTitle(),
                who.contact().phone(), who.contact().email(), who.contact().address()));
        who.links().stream().map(Link::label).forEach(words::add);
        data.sections().forEach(section -> words.addAll(words(section)));
        words.removeIf(String::isBlank);
        return words;
    }

    private static List<String> words(CvSection section) {
        List<String> words = new ArrayList<>(List.of(section.title()));
        if (section instanceof ParagraphSection paragraph) {
            words.addAll(paragraph.body().lines().toList());
        } else if (section instanceof EntriesSection entries) {
            for (CvEntry entry : entries.entries()) {
                words.addAll(List.of(entry.title(), entry.subtitle(), entry.date(), entry.place()));
                words.addAll(entry.body().lines().toList());
            }
        } else if (section instanceof SkillsSection skills) {
            for (SkillGroup group : skills.groups()) {
                words.add(group.category());
                group.entries().stream().map(CvSkill::name).forEach(words::add);
            }
        } else if (section instanceof RowsSection rows) {
            for (CvRow row : rows.rows()) {
                words.add(row.label());
                words.addAll(row.body().lines().toList());
            }
        }
        return words;
    }

    private static Map<String, CvDocument> changes(Cv cv) {
        CvDocument sample = cv.sample().get();
        Map<String, CvDocument> changes = new LinkedHashMap<>();
        for (String last : List.of("Henderson", "Kovalchuk", "Wojciechowski")) {
            CvIdentity who = sample.identity();
            boolean capitals = who.name().last().equals(who.name().last().toUpperCase(Locale.ROOT));
            changes.put("the last name " + last, new CvDocument(new CvIdentity(
                    new CvName(who.name().first(), who.name().middle(), capitals ? last.toUpperCase(Locale.ROOT) : last),
                    who.jobTitle(), who.contact(), who.links(), who.portrait()), sample.placements()));
        }
        List<CvEntry> jobs = jobs(cv, sample).entries();
        CvEntry longest = jobs.stream().max(Comparator.comparingInt(job -> job.body().length())).orElseThrow();
        for (int percent : List.of(10, 25)) {
            List<CvEntry> longer = new ArrayList<>(jobs);
            longer.set(jobs.indexOf(longest), new CvEntry(longest.title(), longest.subtitle(), longest.date(),
                    longer(longest.body(), percent), longest.place(), longest.icon(), longest.link()));
            changes.put("the longest description of a job longer by " + percent + " %", withJobs(cv, sample, longer));
        }
        List<CvEntry> oneMore = new ArrayList<>(jobs);
        oneMore.add(ONE_MORE);
        changes.put("one job more", withJobs(cv, sample, oneMore));
        return changes;
    }

    private static String longer(String text, int percent) {
        int more = text.length() * percent / 100;
        return text.replaceAll("\\.\\s*$", "") + ", " + MORE.substring(0, MORE.indexOf(' ', more)).replaceAll(",$", "") + ".";
    }

    private static EntriesSection jobs(Cv cv, CvDocument data) {
        return data.sections().stream().filter(section -> section.title().equals(cv.jobs())).map(EntriesSection.class::cast)
                .findFirst().orElseThrow();
    }

    private static CvDocument withJobs(Cv cv, CvDocument data, List<CvEntry> jobs) {
        return new CvDocument(data.identity(), data.placements().stream()
                .map(placement -> placement.section().title().equals(cv.jobs())
                        ? new CvDocument.Placement(placement.slot(), new EntriesSection(cv.jobs(), jobs)) : placement).toList());
    }

    private static CvLetterReceiptRotaDrawnTexts drawn(Cv cv, CvDocument data) throws Exception {
        try (DocumentSession session = cv.session().get()) {
            cv.template().compose(session, data);
            return CvLetterReceiptRotaDrawnTexts.of(session);
        }
    }

    private static String initials(CvName name) {
        return initial(name.first()) + initial(name.last());
    }

    private static String initial(String name) {
        return name.substring(0, 1);
    }

    private static DocumentSession with(DocumentSession session, Consumer<DocumentSession> fonts) {
        fonts.accept(session);
        return session;
    }
}
