/**
 * A pull request that changes a snapshot or a baseline, takes a test or an assertion away, or adds
 * to the lists of known defects waits until the owner of the repository has looked at it and set a
 * label.
 *
 *   node scripts/protected-tests.mjs --list <base> <head>   what would ask for the label; git only
 *   node scripts/protected-tests.mjs                        the check of ci.yml, which sets the environment
 *
 * Exit code 0: nothing to look at, or the label counts. 1: the label is needed. 2: the check could
 * not be made. --list ends with 0 whatever it finds, and with 2 when it could not look.
 *
 * Compared are the merge base of the two commits and the head. Asked for:
 *   - a snapshot or baseline that was there and is changed or gone;
 *   - a file under src/test/java that is gone;
 *   - in one that stays, a test method that is gone or no longer marked as a test;
 *   - in one that stays, an assertion that is gone or reads differently. An assertion is the
 *     statement from `assert…(` or `fail(` to its semicolon. Comments, line breaks and spaces
 *     outside of literals do not matter, nor where in the file it stands;
 *   - in a file named *Decisions.java, where the tests of the templates record what is known to be
 *     wrong: an entry that is new in a list of defects or says more than before, any other change
 *     outside of those lists, and a new file with such a name. An entry that is taken off, or from
 *     which templates or fields are taken off, is a defect that was mended, and is not asked for. A
 *     mend that is written in another way is: the script does not know what a number or the name of
 *     a list stands for;
 *   - this script, its tests and the list of skipped tests, when they change.
 * Other new files, and new tests and assertions, are never asked for. For a file that is gone, the new files with
 * its name belong to the finding: that is where it may have been moved to.
 *
 * docs/operations/layout-snapshot-testing.md lists what is not seen.
 */
import { execFileSync } from "node:child_process";
import fs from "node:fs";
import { fileURLToPath } from "node:url";

export const LABEL = "test-changes-approved";

/** What decides whether a weaker test is noticed. */
export const GUARDS = [
  "core/src/test/java/com/demcha/documentation/TestProtectionGuardTest.java",
  "scripts/protected-tests.mjs",
  "scripts/protected-tests.test.mjs",
];

/** No Java package can have such a name, so these folders hold recorded data only. */
const BASELINE = /(^|\/)(layout-snapshots|visual-baselines|docx-fidelity|pptx-parity)\//;
const TEST_SOURCE = /(^|\/)src\/test\/java\/.+\.java$/;
const DECISIONS = /(^|\/)src\/test\/java\/.+Decisions\.java$/;
/** What a list of known defects is a list of. Every other list in those files says how the tests read. */
const DEFECTS = new Set(["Loss", "Refusal", "Refused", "Wrong", "NotVisible", "NotPrinted", "Defect", "InPlace", "Caption"]);
const TEST_ANNOTATIONS = new Set([
  "Test", "ParameterizedTest", "RepeatedTest", "TestFactory", "TestTemplate", // JUnit
  "Property", "Example", // jqwik
]);

// ---------------------------------------------------------------------------------------- git

function git(repo, ...args) {
  return execFileSync("git", ["-C", repo, ...args], { maxBuffer: 1 << 28, stdio: ["ignore", "pipe", "pipe"] });
}

/** The full id of a commit, or null when the repository does not have it. */
function commit(repo, name) {
  try {
    return git(repo, "rev-parse", "--verify", "--quiet", "--end-of-options", `${name}^{commit}`).toString().trim();
  } catch {
    return null;
  }
}

function mergeBase(repo, base, head) {
  try {
    return git(repo, "merge-base", base, head).toString().trim();
  } catch {
    return null;
  }
}

/** Every file that differs between two commits; a rename is a deletion and an addition. */
function changedFiles(repo, from, to) {
  const fields = git(repo, "diff", "--raw", "--no-abbrev", "--no-renames", "-z", from, to).toString().split("\0");
  const files = [];
  for (let i = 0; i + 1 < fields.length; i += 2) {
    const [, , before, after, status] = fields[i].split(" ");
    if (!/^[AMDT]$/.test(status)) throw new Error(`git reports ${fields[i + 1]} with the status "${status}"`);
    files.push({ status, before, after, path: fields[i + 1] });
  }
  return files;
}

// --------------------------------------------------------------------------------------- Java

const SPACE = /\s+|\/\/[^\n]*|\/\*[\s\S]*?\*\//y;
const TEXT_BLOCK = /"""[ \t\f]*\n((?:[^\\"]|\\[\s\S]|"(?!""))*)"""/y;
const STRING = /"(?:[^"\\\n]|\\.)*"/y;
const CHARACTER = /'(?:[^'\\\n]|\\.)+'/y;
const WORD = /[\p{L}\p{N}\p{M}\p{Pc}\p{Sc}]+/uy;
const CLOSES = { ")": "(", "]": "[", "}": "{" };

/**
 * The words, literals and signs of a Java source, without comments and spaces. An opening bracket
 * knows the index of the one that closes it. Throws when the source cannot be read to its end.
 */
function readJava(source) {
  const text = source.replace(/\r\n?/g, "\n");
  const tokens = [];
  const open = [];
  let at = 0;
  const take = (pattern) => {
    pattern.lastIndex = at;
    const match = pattern.exec(text);
    if (match) at = pattern.lastIndex;
    return match;
  };
  const refuse = (what) => {
    throw new Error(`${what} in line ${text.slice(0, at).split("\n").length}`);
  };

  while (at < text.length) {
    if (take(SPACE)) continue;
    let match;
    if (text.startsWith("/*", at)) refuse("a comment without an end");
    if (text.startsWith('"""', at)) {
      match = take(TEXT_BLOCK) ?? refuse("a text block without an end");
      tokens.push({ text: `"""${withoutIndent(match[1])}"""`, literal: true });
    } else if (text[at] === '"') {
      match = take(STRING) ?? refuse("a string without an end");
      tokens.push({ text: match[0], literal: true });
    } else if (text[at] === "'") {
      match = take(CHARACTER) ?? refuse("a character without an end");
      tokens.push({ text: match[0], literal: true });
    } else if ((match = take(WORD))) {
      tokens.push({ text: match[0], word: true });
    } else {
      const sign = text[at];
      if (sign === "\\") refuse("a backslash outside of a literal");
      if ("([{".includes(sign)) open.push(tokens.length);
      if (Object.hasOwn(CLOSES, sign)) {
        const start = open.pop();
        if (start === undefined || tokens[start].text !== CLOSES[sign]) refuse(`a "${sign}" that closes nothing`);
        tokens[start].end = tokens.length;
      }
      tokens.push({ text: sign });
      at += 1;
    }
  }
  if (open.length > 0) refuse(`a "${tokens[open.at(-1)].text}" that is never closed`);
  return tokens;
}

/** A text block's content as the compiler takes it: moving the block to the side changes nothing. */
function withoutIndent(content) {
  const lines = content.split("\n");
  const counted = lines.filter((line, i) => line.trim() !== "" || i === lines.length - 1);
  const indent = Math.min(...counted.map((line) => line.length - line.trimStart().length));
  return lines.map((line) => line.slice(indent).trimEnd()).join("\n");
}

/** The names of the methods marked as a test, one entry for each method. */
function testMethods(tokens) {
  const names = [];
  for (let i = 0; i < tokens.length; i++) {
    if (tokens[i].text !== "@") continue;
    let isTest = false;
    // Over the annotations, modifiers and types, up to the name in front of the parameters.
    while (i < tokens.length && !"{};=".includes(tokens[i].text)) {
      if (tokens[i].text === "@") {
        i += 1;
        while (tokens[i + 1]?.text === ".") i += 2;
        isTest ||= TEST_ANNOTATIONS.has(tokens[i]?.text);
        if (tokens[i + 1]?.text === "(") i = tokens[i + 1].end;
      } else if (tokens[i].word && tokens[i + 1]?.text === "(") {
        if (isTest) names.push(tokens[i].text);
        break;
      }
      i += 1;
    }
  }
  return names;
}

/** Every outermost assertion as one line of text. One inside another is a part of that one. */
function assertions(tokens) {
  const found = [];
  for (let i = 0; i + 1 < tokens.length; i++) {
    if (!tokens[i].word || !/^(assert.*|fail)$/.test(tokens[i].text) || tokens[i + 1].text !== "(") continue;
    const after = tokens[tokens[i + 1].end + 1]?.text;
    if (after === "{" || after === "throws") continue; // a helper's declaration; its body is read next
    let end = i;
    // To the semicolon, or to the bracket around the call when it is the body of a lambda.
    while (end < tokens.length && tokens[end].text !== ";" && !Object.hasOwn(CLOSES, tokens[end].text)) {
      end = (tokens[end].end ?? end) + 1;
    }
    found.push(inOneLine(tokens.slice(i, end)));
    i = end;
  }
  return found;
}

function inOneLine(tokens) {
  let line = "";
  tokens.forEach((token, i) => {
    const before = tokens[i - 1];
    const apart = before && (before.text === "," || ((before.word || before.literal) && (token.word || token.literal)));
    line += (apart ? " " : "") + token.text;
  });
  return line;
}

/** The parts between the commas of a range of tokens, each as [from, to). */
function parts(tokens, from, to) {
  const found = [];
  let start = from;
  for (let i = from; i < to; i++) {
    if (tokens[i].text === ",") {
      found.push([start, i]);
      start = i + 1;
    }
    i = tokens[i].end ?? i;
  }
  if (start < to) found.push([start, to]);
  return found;
}

/**
 * Whether a range of tokens reads as another one does, or as that one with whole parts between commas
 * taken off. In `invoicesBut(…)`, and in `but(…)` after the list it starts from, those that are left out are
 * named, and parts may come instead. A pair of brackets does not become empty, unless it is that of a `List.of()`.
 */
function saysNoMore(now, [from, to], old, [oldFrom, oldTo]) {
  let i = from;
  let k = oldFrom;
  for (; i < to && k < oldTo; i++, k++) {
    if (now[i].text !== old[k].text) return false;
    if (now[i].end === undefined) continue;
    const inside = [now, parts(now, i + 1, now[i].end)];
    const oldInside = [old, parts(old, k + 1, old[k].end)];
    const call = now[i - 1]?.text;
    if (call === "but") {
      const [list, oldList] = [inside[1].shift(), oldInside[1].shift()];
      if (!list || !oldList || !saysNoMore(now, list, old, oldList)) return false;
    }
    const [[few, fewer], [many, more]] = /[bB]ut$/.test(call) ? [oldInside, inside] : [inside, oldInside];
    if (fewer.length === 0 && more.length > 0 && call !== "of" && call !== "but") return false;
    let next = 0;
    for (const part of fewer) {
      while (next < more.length && !saysNoMore(few, part, many, more[next])) next += 1;
      if (next === more.length) return false;
      next += 1;
    }
    i = now[i].end;
    k = old[k].end;
  }
  return i === to && k === oldTo;
}

/**
 * A source with known defects, taken apart: its lists of defects by name, each as [from, to), its imports and
 * String constants, which can go with the last entry that needs them, and the statements of the rest.
 */
function decisions(tokens) {
  const lists = new Map();
  const constants = [];
  let rest = [];
  const statements = [];
  const is = (at, ...texts) => texts.every((text, i) => tokens[at + i]?.text === text);
  const endOf = (at) => {
    let end = at;
    while (end < tokens.length && tokens[end].text !== ";") end = (tokens[end].end ?? end) + 1;
    return end;
  };
  for (let i = 0; i < tokens.length; i++) {
    if (is(i, "List", "<") && DEFECTS.has(tokens[i + 2]?.text) && is(i + 3, ">") && is(i + 5, "=")) {
      let name = tokens[i + 4].text;
      const end = endOf(i + 6);
      while (lists.has(name)) name += " (another)";
      lists.set(name, [i + 6, end]);
      while (/^(private|static|final)$/.test(rest.at(-1)?.text)) rest.pop();
      i = end;
    } else if (is(i, "import") || is(i, "private", "static", "final", "String") && is(i + 5, "=")) {
      const end = endOf(i);
      constants.push(inOneLine(tokens.slice(i, end)));
      i = end;
    } else {
      rest.push(tokens[i]);
      if (!";{}".includes(tokens[i].text)) continue;
      statements.push(inOneLine(rest));
      rest = [];
    }
  }
  return { lists, constants, rest: statements };
}

/** The entries of a list of defects: the outermost calls in it, but for the one that joins two lists. */
function entries(tokens, [from, to]) {
  const found = [];
  for (let i = from; i + 1 < to; i++) {
    if (!tokens[i].word || tokens[i + 1].text !== "(" || tokens[i - 1].text === "." || tokens[i].text === "and") continue;
    found.push([i, tokens[i + 1].end + 1]);
    i = tokens[i + 1].end;
  }
  return found;
}

/** A long statement from shortly before the place where it leaves the one of the others that it is most like. */
function fromTheChange(statement, others) {
  const same = Math.max(0, ...others.map((other) => {
    let i = 0;
    while (i < statement.length && statement[i] === other[i]) i += 1;
    return i;
  }));
  return same > 200 ? `${statement.slice(0, 80)} … ${statement.slice(same - 80)}` : statement;
}

/** What a source with known defects says now and did not say before. */
function newDefects(oldTokens, nowTokens) {
  const [old, now] = [oldTokens, nowTokens].map(decisions);
  const found = [];
  for (const [name, range] of now.lists) {
    const before = old.lists.get(name) ?? [0, 0];
    if (saysNoMore(nowTokens, range, oldTokens, before)) continue;
    const known = entries(oldTokens, before);
    const more = entries(nowTokens, range).filter((entry) => !known.some((one) => saysNoMore(nowTokens, entry, oldTokens, one)));
    found.push(...(more.length > 0 ? more.map(([from, to]) => `${name}: ${inOneLine(nowTokens.slice(from, to))}`)
      : [`${name}: the same entries in another order, twice, or put together in another way`]));
  }
  for (const name of old.lists.keys()) if (!now.lists.has(name)) found.push(`${name}: the list is gone`);
  found.push(...missing(now.constants, old.constants).map(({ what }) => what));
  if (now.rest.join(" ") !== old.rest.join(" ")) {
    const [more, less] = [missing(now.rest, old.rest), missing(old.rest, now.rest)];
    const [changed, others] = more.length > 0 ? [more, old.rest] : [less, now.rest];
    const told = changed.filter(({ what }) => what !== "}");
    found.push(...(told.length > 0 ? told.map(({ what }) => `outside of the lists of defects: ${fromTheChange(what, others)}`)
      : ["outside of the lists of defects: the same statements in another order, or other brackets"]));
  }
  return missing(found, []);
}

/** What the first list has more often than the second, with the number. */
function missing(before, after) {
  const count = new Map();
  for (const item of before) count.set(item, (count.get(item) ?? 0) + 1);
  for (const item of after) if (count.has(item)) count.set(item, count.get(item) - 1);
  return [...count].filter(([, times]) => times > 0).map(([what, times]) => ({ what, times }));
}

// ----------------------------------------------------------------------------------- findings

/** By path and the two blob ids, which name the content: the runs of one pull request repeat it. */
const compared = new Map();

function compareSources(repo, { path, before, after }) {
  const key = `${before} ${after} ${path}`;
  if (!compared.has(key)) {
    const [old, now] = [before, after].map((blob) => {
      try {
        return readJava(new TextDecoder("utf-8", { fatal: true }).decode(git(repo, "cat-file", "blob", blob)));
      } catch (error) {
        throw new Error(`${path} cannot be read (blob ${blob.slice(0, 9)}): ${error.message}`);
      }
    });
    compared.set(key, [
      ...missing(testMethods(old), testMethods(now)).map((found) => ({ kind: "test", ...found })),
      ...missing(assertions(old), assertions(now)).map((found) => ({ kind: "assertion", ...found })),
      ...(DECISIONS.test(path) ? newDefects(old, now) : []).map((found) => ({ kind: "defect", ...found })),
    ]);
  }
  return compared.get(key);
}

/**
 * What between the merge base of two commits and the second one asks for the label.
 *
 * @returns {{kind: string, path: string, what: string, times?: number, before: string, after: string,
 *   added?: {path: string, blob: string}[]}[]}
 */
export function findings(repo, baseName, headName) {
  const [base, head] = [baseName, headName].map((name) => {
    const id = commit(repo, name);
    if (!id) throw new Error(`git does not know the commit ${name}`);
    return id;
  });
  const from = mergeBase(repo, base, head);
  if (!from) throw new Error(`${baseName} and ${headName} have no common commit, or the history is not complete`);
  const files = changedFiles(repo, from, head);
  if (files.length === 0) throw new Error(`git finds no changed file between ${from} and ${head}`);

  const nameOf = (path) => path.slice(path.lastIndexOf("/") + 1);
  const added = files.filter((file) => file.status === "A");
  return files.filter((file) => file.status !== "A" || DECISIONS.test(file.path)).flatMap((file) => {
    const { path, before, after } = file;
    if (file.status === "A") return [{ kind: "defect", path, what: "the whole file is new", times: 1, before, after }];
    const whole = file.status !== "D" ? { path, what: "changed", before, after } : {
      path, what: "gone", before, after,
      // With their content: after the label, a change of the moved file is a change of the list.
      added: added.filter((other) => nameOf(other.path) === nameOf(path)).map((other) => ({ path: other.path, blob: other.after })),
    };
    if (GUARDS.includes(path)) return [{ kind: "guard", ...whole }];
    if (BASELINE.test(path)) return [{ kind: "baseline", ...whole }];
    if (!TEST_SOURCE.test(path)) return [];
    if (whole.added) return [{ kind: "source", ...whole }];
    return compareSources(repo, file).map((found) => ({ ...found, path, before, after }));
  });
}

const GROUPS = [
  ["guard", "The checks that protect the tests"],
  ["baseline", "Snapshots and baselines"],
  ["source", "Test files that are gone (deleted, moved or renamed)"],
  ["test", "Tests that are gone from a class (deleted, renamed, or no longer marked as a test)"],
  ["assertion", "Assertions that are gone or read differently now"],
  ["defect", "Known defects that are new or read differently now"],
];

/** The findings as Markdown that reads well as plain text too. */
export function describe(found) {
  const lines = [];
  for (const [kind, title] of GROUPS) {
    const group = found.filter((finding) => finding.kind === kind);
    if (group.length === 0) continue;
    lines.push(`${title}: ${group.length}`, "");
    let path;
    for (const finding of group) {
      const inside = ["test", "assertion", "defect"].includes(kind);
      if (!inside) {
        lines.push(`- ${quoted(finding.path)}: ${finding.what}`);
        for (const { path: place, blob } of finding.added ?? []) {
          lines.push(`  - new file with that name, ${blob === finding.before ? "the same" : "other"} content: ${quoted(place)}`);
        }
        continue;
      }
      if (finding.path !== path) lines.push(`- ${quoted((path = finding.path))}`);
      lines.push(`  - ${quoted(finding.what, kind === "defect" ? 600 : 200)}${finding.times > 1 ? ` (${finding.times} times)` : ""}`);
    }
    lines.push("");
  }
  return lines.join("\n");
}

function quoted(text, most = 200) {
  const line = text.replace(/\s+/g, " ");
  const short = line.length > most ? `${line.slice(0, most - 1)}…` : line;
  return short.includes("`") ? `\`\` ${short} \`\`` : `\`${short}\``;
}

// ------------------------------------------------------------------------------------- GitHub

/** Asks GitHub for one page of a list: `(path, page) => {body, more}`. Any failure throws. */
export function githubApi(url, token) {
  return async (path, page) => {
    const address = `${url}${path}${path.includes("?") ? "&" : "?"}per_page=100&page=${page}`;
    const response = await fetch(address, {
      headers: {
        accept: "application/vnd.github+json",
        authorization: `Bearer ${token}`,
        "x-github-api-version": "2022-11-28",
      },
      signal: AbortSignal.timeout(30_000),
    });
    if (!response.ok) throw new Error(`GitHub answered ${response.status} to ${path}`);
    return { body: await response.json(), more: /rel="next"/.test(response.headers.get("link") ?? "") };
  };
}

async function everyPage(github, path, listOf = (body) => body) {
  const items = new Map(); // by id: a list that grows while it is read shows an entry twice
  let total;
  for (let page = 1, more = true; more; page++) {
    const answer = await github(path, page);
    const list = listOf(answer.body);
    if (!Array.isArray(list)) throw new Error(`GitHub answered ${path} with something that is no list`);
    for (const item of list) items.set(item.id, item);
    total ??= answer.body.total_count ?? 0;
    more = answer.more;
  }
  if (items.size < total) throw new Error(`GitHub listed ${items.size} of ${total} entries of ${path}`);
  return [...items.values()];
}

function time(text) {
  const value = Date.parse(text);
  if (Number.isNaN(value)) throw new Error(`GitHub gave "${text}" where a time belongs`);
  return value;
}

/**
 * When CI first saw the findings as they are now: the oldest run in the unbroken row, back from
 * this one, whose commit has the same findings in files with the same content. The date of a
 * commit would not do: one made before the label can be pushed after it. A run from before the
 * base changed (`moved`) compared with another base, so it saw another list. A run from before the
 * pull request was opened belongs to an earlier one from the same branch.
 */
async function firstSeen(repo, base, found, opened, moved, pull, github) {
  const list = `/repos/${pull.repository}/actions/workflows/ci.yml/runs`
    + `?event=pull_request&branch=${encodeURIComponent(pull.headBranch)}`;
  const runs = (await everyPage(github, list, (body) => body.workflow_runs))
    .filter((run) => run.head_repository?.full_name === pull.headRepository)
    .sort((a, b) => b.run_number - a.run_number);
  const current = runs.findIndex((run) => run.id === pull.runId);
  if (current < 0) throw new Error(`run ${pull.runId} is not among the runs of ci.yml for ${pull.headBranch}`);

  const now = JSON.stringify(found);
  let seen = runs[current].created_at;
  for (const run of runs.slice(current + 1)) {
    if (time(run.created_at) < time(opened)) break;
    if (moved && time(run.created_at) <= time(moved.created_at)) break;
    if (findingsOfAnEarlierRun(repo, base, run.head_sha) !== now) break;
    seen = run.created_at;
  }
  return seen;
}

/** Null, which equals no findings, for a commit that is gone or that this script could not judge. */
function findingsOfAnEarlierRun(repo, base, head) {
  try {
    return JSON.stringify(findings(repo, base, head));
  } catch {
    return null;
  }
}

/** Why the label does not count, or null when it does. */
async function objection(repo, base, found, opened, pull, github) {
  const issue = `/repos/${pull.repository}/issues/${pull.number}`;
  const owner = pull.repository.split("/")[0];
  const labels = await everyPage(github, `${issue}/labels`);
  if (!labels.some((label) => label.name === LABEL)) return `The label \`${LABEL}\` is not set.`;

  const events = (await everyPage(github, `${issue}/events`))
    .sort((a, b) => time(a.created_at) - time(b.created_at) || a.id - b.id);
  const set = events.filter((event) => /^(un)?labeled$/.test(event.event) && event.label?.name === LABEL).at(-1);
  const again = "Take it off and set it again after looking at the list.";
  if (set?.event !== "labeled") return `The label is there, but GitHub has no record of who set it. ${again}`;
  if (set.actor?.login?.toLowerCase() !== owner.toLowerCase()) {
    return `The label is there, but ${set.actor?.login ?? "an unknown user"} set it. It counts only when ${owner} does.`;
  }
  const moved = events
    .filter((event) => /^(base_ref_changed|base_ref_force_pushed|automatic_base_change_succeeded)$/.test(event.event)).at(-1);
  const seen = await firstSeen(repo, base, found, opened, moved, pull, github);
  if (time(set.created_at) <= time(seen)) {
    return `The label is there, but it is older than the list: it was set at ${set.created_at}, and CI first saw `
      + `these changes at ${seen}. ${again}`;
  }
  // A repeated run keeps its time, also when the base changed after it.
  if (moved && time(set.created_at) <= time(moved.created_at)) {
    return `The label is there, but it was set at ${set.created_at}, before the base of the pull request changed `
      + `at ${moved.created_at}. ${again}`;
  }
  return null;
}

/**
 * When the pull request was opened. Throws when it has another base branch than this run: one that
 * is repeated keeps the branch it was started with.
 */
async function openedWithSameBase(pull, github) {
  const { body } = await github(`/repos/${pull.repository}/pulls/${pull.number}`, 1);
  if (body.base?.ref !== pull.baseBranch) {
    throw new Error(`this run compares with ${pull.baseBranch}, but the base branch of the pull request is `
      + `${body.base?.ref} now. Push a commit, or close and reopen the pull request: that starts a new run`);
  }
  return body.created_at;
}

/**
 * The check of one pull request.
 *
 * @param {{repository: string, number: number, baseBranch: string, headBranch: string, headRepository: string,
 *   runId: number}} pull
 * @param {(path: string, page: number) => Promise<{body: any, more: boolean}>} github
 * @returns {Promise<{passed: boolean, text: string}>}
 */
export async function check(repo, base, head, pull, github) {
  const found = findings(repo, base, head);
  if (found.length === 0) {
    return { passed: true, text: "No snapshot, baseline, test or assertion was changed or taken away, and no known defect "
      + "was added: no label is needed." };
  }
  const opened = await openedWithSameBase(pull, github);
  const reason = await objection(repo, base, found, opened, pull, github);
  if (!reason) {
    return { passed: true, text: `${describe(found)}\nThe owner has looked at this list: the label \`${LABEL}\` counts.` };
  }
  const owner = pull.repository.split("/")[0];
  return {
    passed: false,
    text: [
      "## This pull request changes what the tests hold",
      "",
      "Snapshots, baselines, tests and assertions say what must not change, and the lists of known defects what is "
        + "wrong today. This pull request changes some of them, takes them away, or adds a defect. That can be right, but nobody should find out later. So CI Gate stays red until the owner "
        + "of the repository has looked at the list below.",
      "",
      describe(found),
      `**${reason}**`,
      "",
      "What to do:",
      "",
      "1. Look at every entry of the list, in the tab \"Files changed\" of the pull request. Is each change meant?",
      `2. If so, ${owner}, the owner, sets the label \`${LABEL}\` on the pull request.`,
      `3. When this run has ended, ${owner} opens it and presses "Re-run failed jobs".`,
      "",
      "A push that changes the list later, or a rebase, needs the label taken off and set again. "
        + "`docs/operations/layout-snapshot-testing.md` says more.",
    ].join("\n"),
  };
}

// --------------------------------------------------------------------------------- command line

async function main(args, env) {
  if (args[0] === "--list" && args.length === 3) {
    console.log(describe(findings(process.cwd(), args[1], args[2])) || "Nothing here asks for the label.");
    return 0;
  }
  if (args.length > 0) throw new Error("usage: node scripts/protected-tests.mjs [--list <base> <head>]");

  const given = (name) => env[name] || (() => { throw new Error(`the environment variable ${name} is not set`); })();
  const pull = {
    repository: given("GITHUB_REPOSITORY"),
    number: Number(given("PULL_NUMBER")),
    baseBranch: given("GITHUB_BASE_REF"),
    headBranch: given("HEAD_BRANCH"),
    headRepository: given("HEAD_REPOSITORY"),
    runId: Number(given("GITHUB_RUN_ID")),
  };
  const github = githubApi(given("GITHUB_API_URL"), given("GITHUB_TOKEN"));
  const { passed, text } = await check(process.cwd(), given("BASE"), given("HEAD"), pull, github);
  console.log(text);
  if (passed) return 0;
  if (env.GITHUB_STEP_SUMMARY) fs.appendFileSync(env.GITHUB_STEP_SUMMARY, `${text}\n`);
  return 1;
}

// The real path: started through a link, the script would otherwise do nothing and pass.
if (process.argv[1] && fs.realpathSync(process.argv[1]) === fs.realpathSync(fileURLToPath(import.meta.url))) {
  try {
    process.exitCode = await main(process.argv.slice(2), process.env);
  } catch (error) {
    console.error(`The check could not be made: ${error.message}${error.cause ? ` (${error.cause.message})` : ""}`);
    process.exitCode = 2;
  }
}
