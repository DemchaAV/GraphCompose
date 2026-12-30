/**
 * node scripts/protected-tests.test.mjs — exit 0 when every case holds.
 *
 * Real commits in a small repository of its own, and a GitHub that answers from lists.
 */
import { execFile, execFileSync } from "node:child_process";
import fs from "node:fs";
import http from "node:http";
import os from "node:os";
import path from "node:path";
import { fileURLToPath } from "node:url";
import { suite } from "../knowledge/tools/lib/fixtures.mjs";
import { check, describe, findings, GUARDS, LABEL } from "./protected-tests.mjs";

const { check: is, done } = suite("protected-tests.test");

// ----------------------------------------------------------------------------- the repository

const scratch = fs.mkdtempSync(path.join(os.tmpdir(), "protected-tests-"));
const repo = path.join(scratch, "repo");
fs.mkdirSync(repo);
process.on("exit", () => fs.rmSync(scratch, { recursive: true, force: true }));

function git(...args) {
  return execFileSync("git", ["-C", repo, ...args], { stdio: ["ignore", "pipe", "pipe"] }).toString().trim();
}

/** Writes the files, null for one to delete, on top of a commit, and returns the new commit. */
function commit(files, on, date = "2026-01-01T00:00:00Z") {
  if (on) git("checkout", "-q", "--detach", on);
  for (const [name, content] of Object.entries(files)) {
    const file = path.join(repo, name);
    if (content === null) {
      fs.rmSync(file);
    } else {
      fs.mkdirSync(path.dirname(file), { recursive: true });
      fs.writeFileSync(file, content);
    }
  }
  git("add", "-A");
  execFileSync("git", ["-C", repo, "commit", "-q", "--allow-empty", "-m", "change"], {
    env: { ...process.env, GIT_AUTHOR_DATE: date, GIT_COMMITTER_DATE: date },
  });
  return git("rev-parse", "HEAD");
}

git("init", "-q");
for (const [key, value] of [["user.name", "t"], ["user.email", "t@example.org"], ["core.autocrlf", "false"],
  ["commit.gpgsign", "false"], ["core.hooksPath", "none"]]) {
  git("config", key, value);
}

const A = "core/src/test/java/com/x/ATest.java";
const B = "core/src/test/java/com/x/BTest.java";
const SNAPSHOT = "qa/src/test/resources/layout-snapshots/cv/a.json";
const BASELINES = [
  SNAPSHOT,
  "qa/src/test/resources/visual-baselines/b.png",
  "qa/src/test/resources/docx-fidelity/c.tsv",
  "render-pptx/src/test/resources/pptx-parity/d.json",
];

const SOURCE = String.raw`package com.x;

import static org.assertj.core.api.Assertions.assertThat;

/** Not a test: @Test void inAComment() { assertThat(1); } */
class ATest {
    // assertThat(commentedOut).isTrue();
    private static final String TEXT = "assertThat(inAString).isTrue();";
    private static final char QUOTE = '"';
    private static final char APOSTROPHE = '\'';
    private static final String ESCAPED = "a \" assertThat(x); \\";

    @Test
    void first() {
        assertThat(sum(1, 2)).isEqualTo(3);
    }

    @Test
    @DisplayName("second (with an open bracket")
    <T extends Comparable<T>> void second() throws Exception {
        softly.assertThat(names())
                .describedAs("the names; all of them")
                .containsExactly("a", "b");
        items.forEach(item -> assertThat(item).isNotNull());
    }

    @org.junit.jupiter.api.ParameterizedTest(name = "{0}")
    @ValueSource(ints = {1, 2})
    void third(int n) {
        assertThat(n).satisfies(v -> {
            assertThat(v).isPositive();
            assertThat(v).isLessThan(3);
        });
        assertText("""
            {"a": "say \"""hi\""" (",
              "b": 1}
            """);
        if (n > 2) fail("too big");
    }

    @RepeatedTest(2) void fourth() { assertSame(QUOTE, '"'); assertSame(QUOTE, '"'); }

    @TestFactory Stream<DynamicTest> fifth() { return Stream.of(); }

    @TestTemplate void sixth() { }

    @Property void seventh(@ForAll int n) { }

    @Example void eighth() { }

    @BeforeEach void setUp() { }

    private static void assertText(String text) { assertThat(text).isNotBlank(); }
}
`;

/** SOURCE with one place changed. */
function edited(from, to, source = SOURCE) {
  if (source.split(from).length !== 2) throw new Error(`the fixture has not exactly one: ${from}`);
  return source.replace(from, () => to);
}

const base = commit({
  [A]: SOURCE,
  [B]: "class BTest { @Test void only() { assertTrue(ok()); } }\n",
  "core/src/main/java/com/x/Main.java": "class Main { void inMain() { assertThat(1).isOne(); } }\n",
  "docs/layout-snapshots.md": "about them\n",
  "docs/about-layout-snapshots/a.md": "more about them\n",
  "README.md": "read me\n",
  ...Object.fromEntries([...BASELINES, ...GUARDS].map((name) => [name, "recorded\n"])),
});

const short = (list) => list.map((f) => `${f.kind} ${f.what}${f.times > 1 ? ` x${f.times}` : ""}`);
const refusal = (action) => {
  try {
    return `no error: ${JSON.stringify(action())}`;
  } catch (error) {
    return error.message;
  }
};
/** The findings of a change on top of a commit, or the error. */
const asked = (files, on = base) => {
  const head = commit(files, on);
  try {
    return short(findings(repo, on, head));
  } catch (error) {
    return `error: ${error.message}`;
  }
};
const askedBy = (from, to) => asked({ [A]: edited(from, to) });

// ---------------------------------------------------------------------------- what is asked for

for (const name of BASELINES) {
  is(`a changed baseline: ${name}`, asked({ [name]: "other\n" }), ["baseline changed"]);
}
is("a deleted baseline", asked({ [SNAPSHOT]: null }), ["baseline gone"]);
is("a renamed baseline is one that is gone",
  asked({ [SNAPSHOT]: null, [SNAPSHOT.replace("a.json", "z.json")]: "recorded\n" }), ["baseline gone"]);
is("a deleted test source", asked({ [B]: null }), ["source gone"]);
is("a renamed test source",
  asked({ [B]: null, [B.replace("BTest", "CTest")]: "class BTest { @Test void only() { assertTrue(ok()); } }\n" }),
  ["source gone"]);
for (const guard of GUARDS) {
  is(`a changed guard: ${guard}`, asked({ [guard]: "other\n" }), ["guard changed"]);
  is(`a deleted guard: ${guard}`, asked({ [guard]: null }), ["guard gone"]);
}

is("a deleted test method", askedBy("@Example void eighth() { }", ""), ["test eighth"]);
is("a renamed test method", askedBy("void sixth()", "void other()"), ["test sixth"]);
for (const [annotation, method] of [["@Test\n    void", "first"], ["@Test\n    @DisplayName", "second"],
  ["@org.junit.jupiter.api.ParameterizedTest", "third"], ["@RepeatedTest", "fourth"], ["@TestFactory", "fifth"],
  ["@TestTemplate", "sixth"], ["@Property", "seventh"], ["@Example", "eighth"]]) {
  is(`the annotation taken off ${method}`, askedBy(annotation, annotation.replace(/@[\w.]+/, "@Tag")), [`test ${method}`]);
}
const twice = commit({ [B]: "class BTest { @Test void a() { } @Nested class C { @Test void a() { } } }\n" }, base);
is("one of two test methods with one name",
  asked({ [B]: "class BTest { @Test void a() { } @Nested class C { } }\n" }, twice), ["test a"]);

const FIRST = "assertThat(sum(1, 2)).isEqualTo(3)";
is("a changed expected value", askedBy("isEqualTo(3)", "isEqualTo(4)"), [`assertion ${FIRST}`]);
is("a deleted assertion", askedBy(`${FIRST};`, ""), [`assertion ${FIRST}`]);
is("an assertion turned into a comment", askedBy(FIRST, `// ${FIRST}`), [`assertion ${FIRST}`]);
is("an assertion turned into a string", askedBy(`${FIRST};`, `String s = "${FIRST};";`), [`assertion ${FIRST}`]);
is("a check dropped from a chain", askedBy('\n                .containsExactly("a", "b")', ""),
  ['assertion assertThat(names()).describedAs("the names; all of them").containsExactly("a", "b")']);
is("a literal with one more space", askedBy('"too big"', '"too  big"'), ['assertion fail("too big")']);
is("the assertion that is a lambda's body", askedBy(" -> assertThat(item).isNotNull()", " -> { }"),
  ["assertion assertThat(item).isNotNull()"]);
is("an assertion inside another", askedBy("assertThat(v).isLessThan(3);", ""),
  ["assertion assertThat(n).satisfies(v->{assertThat(v).isPositive();assertThat(v).isLessThan(3);})"]);
is("one of two equal assertions", askedBy(`assertSame(QUOTE, '"'); }`, "}"), [`assertion assertSame(QUOTE, '"')`]);
is("two equal assertions", askedBy(`assertSame(QUOTE, '"'); assertSame(QUOTE, '"');`, ""),
  [`assertion assertSame(QUOTE, '"') x2`]);
is("a changed text block", askedBy('"b": 1}', '"b": 2}').length, 1);
is("the assertion in a helper", askedBy("assertThat(text).isNotBlank();", ""),
  ["assertion assertThat(text).isNotBlank()"]);
const NAMED_LIKE_A_MEMBER = "class BTest { void b() { assertInstanceOf(A.class, x).toString().concat(y()); } }\n";
is("a changed end of a chain with toString() in it", asked(
  { [B]: NAMED_LIKE_A_MEMBER.replace("y()", "z()") }, commit({ [B]: NAMED_LIKE_A_MEMBER }, base)),
["assertion assertInstanceOf(A.class, x).toString().concat(y())"]);

// ------------------------------------------------------------------------- the lists of defects

const LISTS = "qa/src/test/java/com/x/PageDecisions.java";
const DEFECTS = `import java.util.List;
import static com.x.Y.loss;

final class PageDecisions {
    static final List<String> ALL = List.of("A", "B", "C");
    private static final String CUT = "it is cut";
    private static final String GONE = "it is gone";
    /** What is lost. */
    static final List<Loss> LOSSES = and(List.of(
            loss("name [after row 2]", CUT, List.of("A", "B")),
            loss("phone" + " [in A]", GONE, but(ALL, "C"))),
            Stream.of(lose("B", "date", "icon")).flatMap(List::stream).toList());
    static final List<Wrong> WRONG = List.of(wrong("0.125", "0.12", invoicesBut("A")));
    static final List<Refused> REFUSED = List.of();
    static List<String> invoicesBut(String... names) { return List.of(); }
}
`;
const listed = commit({ [LISTS]: DEFECTS }, base);
const askedOf = (...pairs) => asked({
  [LISTS]: pairs.reduce((source, [from, to]) => edited(from, to, source), DEFECTS),
}, listed);
const ROW = `loss("name [after row 2]", CUT, List.of("A", "B"))`;

is("a new file with known defects", asked({ [LISTS]: DEFECTS }), ["defect the whole file is new"]);
is("a deleted one", asked({ [LISTS]: null }, listed), ["source gone"]);
for (const [what, from, to, expected] of [
  ["a new entry", "REFUSED = List.of()", `REFUSED = List.of(refused("a"))`, `REFUSED: refused("a")`],
  ["one more template in an entry", `List.of("A", "B")),`, `List.of("A", "B", "C")),`,
    `LOSSES: loss("name [after row 2]", CUT, List.of("A", "B", "C"))`],
  ["another template in an entry", `List.of("A", "B")),`, `List.of("A", "C")),`,
    `LOSSES: loss("name [after row 2]", CUT, List.of("A", "C"))`],
  ["other words in an entry", "after row 2", "after row 1", `LOSSES: loss("name [after row 1]", CUT, List.of("A", "B"))`],
  ["an entry's text cut short", `"name [after row 2]", CUT`, `"name", CUT`, `LOSSES: loss("name", CUT, List.of("A", "B"))`],
  ["one exception fewer", `invoicesBut("A"))`, "invoicesBut())", `WRONG: wrong("0.125", "0.12", invoicesBut())`],
  ["one exception fewer from a named list", `but(ALL, "C")`, "but(ALL)",
    `LOSSES: loss("phone"+" [in A]", GONE, but(ALL))`],
  ["a part of an entry's text taken off", `"phone" + " [in A]"`, `"phone"`, `LOSSES: loss("phone", GONE, but(ALL, "C"))`],
  ["one more field in a stream", `"date", "icon"`, `"date", "icon", "link"`, `LOSSES: lose("B", "date", "icon", "link")`],
  ["a call without its arguments", `lose("B", "date", "icon")`, "lose()", "LOSSES: lose()"],
  ["another cause", `"it is cut"`, `"it is short"`, `private static final String CUT="it is short"`],
  ["another list beside those of defects", `List.of("A", "B", "C")`, `List.of("A", "B")`,
    `outside of the lists of defects: static final List<String>ALL=List.of("A", "B");`],
  ["a longer list that exceptions are named from", `but(ALL, "C")`, `but(List.of("A", "C", "D"), "C")`,
    `LOSSES: loss("phone"+" [in A]", GONE, but(List.of("A", "C", "D"), "C"))`],
  ["a method that reads otherwise", "{ return List.of(); }", "{ return names(); }",
    "outside of the lists of defects: return names();"],
  ["an entry twice", ROW, `${ROW}, ${ROW}`,
    "LOSSES: the same entries in another order, twice, or put together in another way"],
  ["a list that is gone", "static final List<Refused> REFUSED = List.of();", "", "REFUSED: the list is gone"],
]) {
  is(`${what} in a list of defects`, askedOf([from, to]), [`defect ${expected}`]);
}
is("a new list of defects", askedOf(["static List<String> invoicesBut",
  `static final List<Defect> MORE = List.of(defect("x"));\n    static List<String> invoicesBut`]), [`defect MORE: defect("x")`]);
is("a template moved from one entry to another", asked({ [LISTS]: DEFECTS.replace(`List.of("A", "B")),`, `List.of("A")),`)
  .replace(`lose("B", "date"`, `lose("B", "B", "date"`) }, listed), [`defect LOSSES: lose("B", "B", "date", "icon")`]);

const OF_A_LIST = DEFECTS.replace("but(ALL,", `but(List.of("A", "C"),`);
is("one more in the list that exceptions are named from", asked({
  [LISTS]: OF_A_LIST.replace(`List.of("A", "C"), "C"`, `List.of("A", "C", "D"), "C"`),
}, commit({ [LISTS]: OF_A_LIST }, base)), [`defect LOSSES: loss("phone"+" [in A]", GONE, but(List.of("A", "C", "D"), "C"))`]);
for (const type of ["Loss", "Refusal", "Refused", "Wrong", "NotVisible", "NotPrinted", "Defect", "InPlace", "Caption"]) {
  const list = (entries) => `class ADecisions { static final List<${type}> X = List.of(${entries}); void a() { List<${type}> X = b(1); } }\n`;
  const from = commit({ [LISTS]: list(`a("1"), new B("2")`) }, base);
  is(`an entry taken off a List<${type}>`, asked({ [LISTS]: list(`new B("2")`) }, from), []);
  is(`an entry put into a List<${type}>`, asked({ [LISTS]: list(`a("1"), new B("2"), new B("3")`) }, from), [`defect X: B("3")`]);
}
is("the same statements in another order", asked({ [LISTS]: "class ADecisions { int b; int a; }\n" },
  commit({ [LISTS]: "class ADecisions { int a; int b; }\n" }, base)),
["defect outside of the lists of defects: the same statements in another order, or other brackets"]);
const LONG = (more) => `class ADecisions { List<Own> WORDS = List.of(${Array.from({ length: 60 }, (_, i) => `own("word ${i}")`)}${more}); }\n`;
is("a change at the end of a long list outside of the lists", asked({ [LISTS]: LONG(`, own("PAID")`) },
  commit({ [LISTS]: LONG("") }, base)).map((what) => [what.length < 300, what.includes("List<Own>WORDS"), what.endsWith(`own("PAID"));`)]),
[[true, true, true]]);
is("a method taken off is told without its bracket", asked({ [LISTS]: "class ADecisions { }\n" },
  commit({ [LISTS]: "class ADecisions { void a() { b(); } }\n" }, base)),
["defect outside of the lists of defects: void a(){", "defect outside of the lists of defects: b();"]);
is("statements taken off outside of the lists", asked({ [LISTS]: "class ADecisions { int a; }\n" },
  commit({ [LISTS]: "class ADecisions { int a; int b; }\n" }, base)), ["defect outside of the lists of defects: int b;"]);

for (const [what, ...pairs] of [
  ["a mended entry taken off", [`${ROW},\n`, ""]],
  ["the last entry taken off", [`wrong("0.125", "0.12", invoicesBut("A"))`, ""]],
  ["one template fewer in an entry", [`List.of("A", "B")),`, `List.of("B")),`]],
  ["one more exception", [`invoicesBut("A"))`, `invoicesBut("A", "B"))`]],
  ["one more exception from a named list", [`but(ALL, "C")`, `but(ALL, "B", "C")`]],
  ["one field fewer in a stream", [`"date", "icon"`, `"icon"`]],
  ["an entry taken off with its cause and its import", [`${ROW},\n`, ""],
    [`private static final String CUT = "it is cut";`, ""], ["import static com.x.Y.loss;", ""]],
  ["a comment and the line breaks", ["What is lost.", "What the page loses."], [`"0.125", "0.12"`, `"0.125",\n  "0.12"`]],
]) {
  is(`not asked for in a list of defects: ${what}`, askedOf(...pairs), []);
}

const ONLY = "class BTest { @Test void only() { assertTrue(ok()); } }\n";
const [MOVED, COPIED] = ["qa/src/test/java/com/y/BTest.java", "qa/src/test/java/com/z/BTest.java"];
/** Where the files are that are new under the name of one that is gone. */
const places = (files, on = base) => findings(repo, on, commit(files, on)).map((f) => f.added.map((added) => added.path));
is("a moved test source is told with its new place", places({ [B]: null, [MOVED]: ONLY }), [[MOVED]]);
is("two new files with the name of one that is gone", places({ [B]: null, [MOVED]: ONLY, [COPIED]: "class BTest { }\n" }),
  [[MOVED, COPIED]]);
is("a renamed test source has no new place", places({ [B]: null, [MOVED.replace("BTest", "CTest")]: ONLY }), [[]]);
is("nor has one whose name only ends another", places({ [B]: null, [MOVED.replace("BTest", "ABTest")]: ONLY }), [[]]);
is("a file with that name that was there before is no new place",
  places({ [B]: null, [MOVED]: ONLY }, commit({ [MOVED]: "class BTest { }\n" }, base)), [[]]);

// ------------------------------------------------------------------------------------ what is not

is("a new baseline", asked({ [`${path.posix.dirname(SNAPSHOT)}/new.json`]: "new\n" }), []);
is("a new test source", asked({ [B.replace("BTest", "CTest")]: "class CTest { @Test void c() { } }\n" }), []);
is("a new test and a new assertion", askedBy("@BeforeEach",
  "@Test void ninth() { assertThat(9).isEqualTo(9); assertThat(sum(1, 2)).isEqualTo(3); }\n    @BeforeEach"), []);
is("an assertion moved to another method",
  asked({ [A]: edited("void eighth() { }", `void eighth() { ${FIRST}; }`, edited(`${FIRST};`, "")) }), []);
is("a reformatted assertion", askedBy(FIRST, "assertThat( sum(1,\n  2) ) // why\n   /* ; */ .isEqualTo(3)"), []);
is("the same source with CRLF", asked({ [A]: SOURCE.replaceAll("\n", "\r\n") }), []);
is("a text block moved to the side", askedBy(SOURCE.slice(SOURCE.indexOf("            {"), SOURCE.indexOf('""");')),
  '    {"a": "say \\"""hi\\""" (",\n      "b": 1}\n    '), []);
is("a changed comment and a string that reads like an assertion",
  asked({ [A]: edited("// assertThat(commentedOut)", "// assertThat(other)", edited("inAString", "changed")) }), []);
is("a changed method that is no test", askedBy("void setUp() { }", "void prepare() { }"), []);
is("an assertion outside of the tests", asked({ "core/src/main/java/com/x/Main.java": "class Main { }\n" }), []);
is("files that only sound like baselines",
  asked({ "docs/layout-snapshots.md": null, "docs/about-layout-snapshots/a.md": null }), []);
is("what the base branch changed since the pull request left it",
  short(findings(repo, commit({ [SNAPSHOT]: "other\n" }, base), commit({ "README.md": "mine\n" }, base))), []);
is("a helper that throws, with other parameters", asked(
  { [B]: "class BTest { void assertB(int n) throws Exception { run(n); } }\n" },
  commit({ [B]: "class BTest { void assertB() throws Exception { run(1); } }\n" }, base)), []);

// ------------------------------------------------------------------------- what cannot be judged

is("no changed file is an error", refusal(() => findings(repo, base, commit({}, base))).startsWith("git finds no changed file"),
  true);
is("an unknown commit is an error", refusal(() => findings(repo, base, "0123456789012345678901234567890123456789")),
  "git does not know the commit 0123456789012345678901234567890123456789");
git("checkout", "-q", "--orphan", "stranger");
const stranger = commit({ "README.md": "another history\n" });
is("no common commit is an error", refusal(() => findings(repo, base, stranger)).includes("have no common commit"), true);
for (const [what, from, to] of [
  ["a comment without an end", "/** Not a test", "/* /** Not a test"],
  ["a string without an end", '"too big"', '"too big'],
  ["a character without an end", "'\\''", "'\\'"],
  ["a text block without an end", '            """);', "            );"],
  ["a bracket that is never closed", "void setUp() { }", "void setUp() { "],
  ["a bracket that closes nothing", "void setUp() { }", "void setUp() { } }"],
  ["a name written with an escape", `${FIRST};`, `\\u0061${FIRST.slice(1)};`],
]) {
  const source = what === "a comment without an end" ? `${SOURCE}/* no end` : edited(from, to);
  is(`${what} is an error that names the file`, `${asked({ [A]: source })}`.startsWith(`error: ${A} cannot be read`), true);
}
is("a source that is not UTF-8 is an error",
  `${asked({ [A]: Buffer.from([0x63, 0xff, 0xfe]) })}`.startsWith(`error: ${A} cannot be read`), true);

// ------------------------------------------------------------------------------------- the label

const pull = {
  repository: "Owner/project", number: 7, baseBranch: "develop", headBranch: "fix/a b", headRepository: "Fork/project",
  runId: 103,
};
const at = (minute) => `2026-03-01T10:${String(minute).padStart(2, "0")}:00Z`;
let ids = 1000;
const event = (name, minute, login = "Owner", label = LABEL) =>
  ({ id: ids++, event: name, created_at: at(minute), actor: { login }, label: { name: label } });
const run = (id, minute, head, repository = pull.headRepository) =>
  ({ id, run_number: id, created_at: at(minute), head_sha: head, head_repository: { full_name: repository } });

/** Answers from the lists, `size` entries a page; asking for `broken` fails. */
function gitHub({ labels = [LABEL], events = [], runs = [], size = 100, broken, total = runs.length, baseNow = "develop",
  opened = at(0) }) {
  return async (address, page) => {
    if (broken && address.includes(broken)) throw new Error("GitHub answered 502");
    if (address.endsWith("/pulls/7")) return { body: { base: { ref: baseNow }, created_at: opened }, more: false };
    const list = address.endsWith("/labels") ? labels.map((name, id) => ({ id, name }))
      : address.endsWith("/events") ? events : runs;
    const body = list.slice((page - 1) * size, page * size);
    return { body: list === runs ? { total_count: total, workflow_runs: body } : body, more: page * size < list.length };
  };
}

/** "passes", or the reason why not, or the error. */
async function verdict(head, answers) {
  try {
    const { passed, text } = await check(repo, base, head, pull, gitHub(answers));
    return passed ? "passes" : text.match(/\*\*(.+)\*\*/)[1];
  } catch (error) {
    return `error: ${error.message}`;
  }
}

const NOT_SET = `The label \`${LABEL}\` is not set.`;
const first = commit({ [SNAPSHOT]: "one\n" }, base);
const second = commit({ [SNAPSHOT]: "two\n" }, first);
const unrelated = commit({ "README.md": "more\n" }, first);
const back = commit({ [SNAPSHOT]: "one\n" }, second);
const runs = [run(103, 30, first)];
const older = (minute, seen) => `The label is there, but it is older than the list: it was set at ${at(minute)}, and CI `
  + `first saw these changes at ${at(seen)}. Take it off and set it again after looking at the list.`;

is("nothing found passes and asks GitHub nothing",
  await verdict(commit({ "README.md": "x\n" }, base), { broken: "/" }), "passes");
is("no label", await verdict(first, { labels: ["other"], runs }), NOT_SET);
is("the label", await verdict(first, { events: [event("labeled", 31)], runs }), "passes");
is("the label on the second page", await verdict(first, {
  labels: ["other", LABEL], events: [event("labeled", 31)], runs, size: 1,
}), "passes");
is("the label taken off again", await verdict(first, {
  labels: [], events: [event("labeled", 31), event("unlabeled", 32)], runs,
}), NOT_SET);
is("the label there, but the last event took it off", (await verdict(first, {
  events: [event("labeled", 31), event("unlabeled", 32)], runs,
})).startsWith("The label is there, but GitHub has no record of who set it."), true);
is("the label set by someone else", await verdict(first, { events: [event("labeled", 31, "Helper")], runs }),
  "The label is there, but Helper set it. It counts only when Owner does.");
is("set by the owner, taken off, and set by someone else", (await verdict(first, {
  events: [event("labeled", 31), event("unlabeled", 32), event("labeled", 33, "Helper")], runs,
})).startsWith("The label is there, but Helper set it."), true);
is("the last event stands on the second page", (await verdict(first, {
  events: [event("labeled", 31), event("unlabeled", 32), event("labeled", 33, "Helper")], runs, size: 2,
})).startsWith("The label is there, but Helper set it."), true);
is("another label by someone else does not matter", await verdict(first, {
  events: [event("labeled", 31), event("labeled", 33, "Helper", "other")], runs,
}), "passes");
is("the label older than the change", await verdict(first, { events: [event("labeled", 29)], runs }), older(29, 30));
is("the label in the same second as the run", await verdict(first, { events: [event("labeled", 30)], runs }), older(30, 30));

is("an unrelated push after the label", await verdict(unrelated, {
  events: [event("labeled", 11)], runs: [run(103, 30, unrelated), run(101, 10, first)],
}), "passes");
is("the same row with one run a page", await verdict(unrelated, {
  events: [event("labeled", 11)], runs: [run(103, 30, unrelated), run(102, 20, unrelated), run(101, 10, first)], size: 1,
}), "passes");
is("a push that changes the list after the label", await verdict(second, {
  events: [event("labeled", 11)], runs: [run(103, 30, second), run(101, 10, first)],
}), older(11, 30));
const backdated = commit({ [SNAPSHOT]: "two\n" }, first, "2020-01-01T00:00:00Z");
is("the same with a commit dated before the label", await verdict(backdated, {
  events: [event("labeled", 11)], runs: [run(103, 30, backdated), run(101, 10, first)],
}), older(11, 30));
is("changed and changed back after the label", await verdict(back, {
  events: [event("labeled", 11)], runs: [run(103, 30, back), run(102, 20, second), run(101, 10, first)],
}), older(11, 30));
is("the same, with the change in between on the second page", await verdict(back, {
  events: [event("labeled", 11)], runs: [run(103, 30, back), run(102, 20, second), run(101, 10, first)], size: 1,
}), older(11, 30));
is("the order of GitHub's lists does not matter", await verdict(back, {
  events: [event("unlabeled", 9), event("labeled", 11), event("labeled", 8, "Helper")],
  runs: [run(101, 10, first), run(102, 20, second), run(103, 30, back)],
}), older(11, 30));
is("nor for a row that is not broken", await verdict(unrelated, {
  events: [event("labeled", 11)], runs: [run(101, 10, first), run(103, 30, unrelated)],
}), "passes");
is("a commit git no longer has ends the row", await verdict(unrelated, {
  events: [event("labeled", 11)],
  runs: [run(103, 30, unrelated), run(102, 20, "0123456789012345678901234567890123456789"), run(101, 10, first)],
}), older(11, 30));
is("a run of a branch with the same name elsewhere is not counted", await verdict(unrelated, {
  events: [event("labeled", 11)],
  runs: [run(103, 30, unrelated), run(102, 20, second, "Other/project"), run(101, 10, first)],
}), "passes");
is("a newer run of the pull request does not matter to a repeated older one", await verdict(first, {
  events: [event("labeled", 31)], runs: [run(104, 40, second), run(103, 30, first)],
}), "passes");
const defects = commit({ [LISTS]: DEFECTS }, base);
for (const [what, source, expected] of [["with one defect more", DEFECTS.replace("REFUSED = List.of()", `REFUSED = List.of(refused("a"))`),
  older(11, 30)], ["as it was", DEFECTS, "passes"]]) {
  const head = commit({ [LISTS]: source, "README.md": `${what}\n` }, defects);
  is(`a new file with defects, after the label ${what}`, await verdict(head, {
    events: [event("labeled", 11)], runs: [run(103, 30, head), run(101, 10, defects)],
  }), expected);
}
const parts = commit({ [A]: edited(FIRST, "assertThat(3).isEqualTo(3)") }, base);
const sameParts = commit({ [A]: edited(FIRST, "assertThat(true).isTrue()") }, base);
is("the same assertion gone, but other content in its file", await verdict(sameParts, {
  events: [event("labeled", 11)], runs: [run(103, 30, sameParts), run(101, 10, parts)],
}), older(11, 30));
for (const [what, from, to, content] of [
  ["test source", B, MOVED, ONLY],
  ["baseline", SNAPSHOT, SNAPSHOT.replace("/cv/", "/letter/"), "recorded\n"],
  ["guard", GUARDS[0], `elsewhere/${path.posix.basename(GUARDS[0])}`, "recorded\n"],
]) {
  const moved = commit({ [from]: null, [to]: content }, base);
  const approved = [event("labeled", 11)];
  const later = async (files) => {
    const head = commit(files, moved);
    return verdict(head, { events: approved, runs: [run(103, 30, head), run(101, 10, moved)] });
  };
  is(`a moved ${what}, changed after the label`, await later({ [to]: "class BTest { }\n" }), older(11, 30));
  is(`a moved ${what}, deleted after the label`, await later({ [to]: null }), older(11, 30));
  is(`a moved ${what}, and an unrelated push after the label`, await later({ "README.md": "more\n" }), "passes");
}
is("the row ends where the pull request was opened: an earlier one had the same branch", await verdict(unrelated, {
  events: [event("labeled", 21)], runs: [run(103, 30, unrelated), run(101, 10, first)], opened: at(20),
}), older(21, 30));
is("a run in the second the pull request was opened belongs to it", await verdict(unrelated, {
  events: [event("labeled", 21)], runs: [run(103, 30, unrelated), run(101, 20, first)], opened: at(20),
}), "passes");
is("a pull request without a time is an error", await verdict(unrelated, {
  events: [event("labeled", 21)], runs: [run(103, 30, unrelated), run(101, 10, first)], opened: null,
}), 'error: GitHub gave "null" where a time belongs');
for (const name of ["base_ref_changed", "base_ref_force_pushed", "automatic_base_change_succeeded"]) {
  is(`another base after the label: ${name}`, (await verdict(first, {
    events: [event("labeled", 31), event(name, 32)], runs,
  })).includes("before the base of the pull request changed"), true);
  is(`another base before the label: ${name}`, await verdict(first, {
    events: [event(name, 31), event("labeled", 32)], runs,
  }), "passes");
}
is("the label set after another base, but before a run compared with it", await verdict(unrelated, {
  events: [event("base_ref_changed", 20), event("labeled", 21)],
  runs: [run(103, 30, unrelated), run(101, 10, first)],
}), older(21, 30));
is("a repeated run that still has the old base branch is an error", (await verdict(first, {
  events: [event("labeled", 31)], runs, baseNow: "main",
})).startsWith("error: this run compares with develop, but the base branch of the pull request is main now"), true);
is("the owner's name in small letters", await verdict(first, { events: [event("labeled", 31, "owner")], runs }), "passes");
is("a time that cannot be read is an error", await verdict(first, {
  events: [event("labeled", 31)], runs: [{ ...run(103, 30, first), created_at: null }],
}), 'error: GitHub gave "null" where a time belongs');

is("this run missing from the list is an error", await verdict(first, {
  events: [event("labeled", 31)], runs: [run(101, 10, first)],
}), "error: run 103 is not among the runs of ci.yml for fix/a b");
is("a list with holes is an error", (await verdict(first, {
  events: [event("labeled", 31)], runs, total: 2,
})).startsWith("error: GitHub listed 1 of 2 entries"), true);
for (const broken of ["/labels", "/events", "/runs"]) {
  is(`a failed request is an error: ${broken}`, await verdict(first, {
    events: [event("labeled", 31)], runs, broken,
  }), "error: GitHub answered 502");
}

// -------------------------------------------------------------------------------------- the text

const everything = findings(repo, base, commit({
  [SNAPSHOT]: "other\n", [B]: null, [GUARDS[0]]: "other\n", [LISTS]: DEFECTS,
  [A]: edited("@Example void eighth() { }", "", edited(`assertSame(QUOTE, '"'); assertSame(QUOTE, '"');`, "")),
}, base));
is("every kind of finding is told, by group", describe(everything).split("\n").filter(Boolean), [
  "The checks that protect the tests: 1",
  `- \`${GUARDS[0]}\`: changed`,
  "Snapshots and baselines: 1",
  `- \`${SNAPSHOT}\`: changed`,
  "Test files that are gone (deleted, moved or renamed): 1",
  `- \`${B}\`: gone`,
  "Tests that are gone from a class (deleted, renamed, or no longer marked as a test): 1",
  `- \`${A}\``,
  "  - `eighth`",
  "Assertions that are gone or read differently now: 1",
  `- \`${A}\``,
  `  - \`assertSame(QUOTE, '"')\` (2 times)`,
  "Known defects that are new or read differently now: 1",
  `- \`${LISTS}\``,
  "  - `the whole file is new`",
]);
is("a file that is gone is told with the new files of its name",
  describe(findings(repo, base, commit({ [B]: null, [MOVED]: ONLY, [COPIED]: "class BTest { }\n" }, base))).split("\n").slice(2, 5), [
    `- \`${B}\`: gone`,
    `  - new file with that name, the same content: \`${MOVED}\``,
    `  - new file with that name, other content: \`${COPIED}\``,
  ]);
const stopped = (await check(repo, base, first, pull, gitHub({ labels: [] }))).text;
is("the text names the file, the label, who does which step, and the guide", [
  SNAPSHOT, LABEL, "1. Look at every entry", "2. If so, Owner, the owner, sets the label",
  '3. When this run has ended, Owner opens it and presses "Re-run failed jobs"', "docs/operations/layout-snapshot-testing.md",
].filter((part) => !stopped.includes(part)), []);

// ------------------------------------------------------------------------------ the command line

const answers = { labels: [], events: [event("labeled", 31)], runs };
const requests = [];
const server = http.createServer(async (request, response) => {
  const url = new URL(request.url, "http://localhost");
  requests.push([url.searchParams.get("branch"), request.headers.authorization]);
  if (answers.status) {
    response.writeHead(answers.status).end("{}");
    return;
  }
  const { body, more } = await gitHub({ ...answers, size: 1 })(url.pathname, Number(url.searchParams.get("page")));
  response.writeHead(200, more ? { link: '<https://example.org/>; rel="next"' } : {}).end(JSON.stringify(body));
});
await new Promise((ready) => server.listen(0, "127.0.0.1", ready));

/** Starts the script as ci.yml does, from a copy outside of the repository. */
const judge = path.join(scratch, "judge", "protected-tests.mjs");
fs.mkdirSync(path.dirname(judge));
fs.copyFileSync(fileURLToPath(new URL("./protected-tests.mjs", import.meta.url)), judge);
const summary = path.join(scratch, "summary.md");
const environment = {
  PATH: process.env.PATH,
  SystemRoot: process.env.SystemRoot ?? "",
  BASE: base, HEAD: first, GITHUB_BASE_REF: pull.baseBranch, PULL_NUMBER: "7", HEAD_BRANCH: pull.headBranch, HEAD_REPOSITORY: pull.headRepository,
  GITHUB_REPOSITORY: pull.repository, GITHUB_RUN_ID: "103", GITHUB_TOKEN: "secret", GITHUB_STEP_SUMMARY: summary,
  GITHUB_API_URL: `http://127.0.0.1:${server.address().port}`,
};
const start = (args = [], env = {}, file = judge) => new Promise((ended) => {
  execFile(process.execPath, [file, ...args], { cwd: repo, env: { ...environment, ...env } },
    (failure, out, err) => ended({ code: failure ? failure.code : 0, out, err }));
});

let result = await start();
is("without the label the script ends with 1", result.code, 1);
is("and writes the same text into the summary of the run",
  fs.existsSync(summary) ? fs.readFileSync(summary, "utf8") : "no summary", result.out);
answers.labels = ["other", LABEL];
result = await start();
is("with the label on a later page it ends with 0", [result.code, result.err], [0, ""]);
is("it asks for the runs of the branch, and as the job", requests.at(-1), [pull.headBranch, "Bearer secret"]);
answers.status = 403;
result = await start();
is("a refused request ends with 2", [result.code, result.err],
  [2, "The check could not be made: GitHub answered 403 to /repos/Owner/project/pulls/7\n"]);
server.close();

result = await start([], { GITHUB_TOKEN: "" });
is("a missing variable ends with 2", [result.code, result.err],
  [2, "The check could not be made: the environment variable GITHUB_TOKEN is not set\n"]);
result = await start(["--list", base, first], { GITHUB_API_URL: "" });
is("--list needs no GitHub and ends with 0", [result.code, result.out.includes(SNAPSHOT)], [0, true]);
result = await start(["--list", base, unrelated.replace(/./g, "0")]);
is("--list with an unknown commit ends with 2", result.code, 2);
result = await start(["--lst", base, first]);
is("an unknown argument ends with 2", result.code, 2);
fs.symlinkSync(path.dirname(judge), path.join(scratch, "link"), "junction");
result = await start([], { GITHUB_TOKEN: "" }, path.join(scratch, "link", "protected-tests.mjs"));
is("started through a link it still runs", result.code, 2);

done();
