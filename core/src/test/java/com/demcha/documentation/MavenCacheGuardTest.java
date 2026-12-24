package com.demcha.documentation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards what the Maven cache of {@code ci.yml} and {@code codeql.yml} may hold.
 *
 * <p>A cached copy of one of our own artifacts can stand in for the module under test, or for
 * the published release japicmp compares with, and the job stays green over the wrong bytes. So
 * every job drops {@code io/github/demchaav} right after the restore, before Maven can read it,
 * and again before the save.</p>
 *
 * <p>The caches have one family per kind of job. {@code setup-java}'s own {@code cache: maven}
 * keeps one key for all of them: the job that ends first fills it with the little it needs, and
 * every other job downloads the rest from Maven Central on every run, until Central answers 429.
 * A key without the run and its attempt has the same end: the first cache saved under it is final,
 * and what it lacks is downloaded for ever. And a key of the run's own is found again only through
 * {@code restore-keys}, by a job that asks for the same paths.</p>
 *
 * <p>A job that calls Maven and restores no cache this guard can read is reported too, so a
 * workflow that changes its shape turns the guard red instead of leaving it nothing to check. The
 * guard reads the steps as text: it does not see Maven called from a script the step runs, nor a
 * cache action whose path comes from a variable. It does not judge which jobs share a family, nor
 * what else a save waits for.</p>
 */
class MavenCacheGuardTest {

    /** A step of a job: an item of the list under {@code steps:}. */
    private static final Pattern STEP = Pattern.compile("(?m)^      - ");

    /** A step that names itself for reuse ({@code - &name}) or repeats a named one ({@code - *name}). */
    private static final Pattern ANCHOR_OR_ALIAS = Pattern.compile("\\A([&*])([\\w-]+)[ \\t]*(?:#.*)?$", Pattern.MULTILINE);

    private static final Pattern COMMENT_LINE = Pattern.compile("(?m)^\\s*#.*$");

    /** A Maven command. The path filter's {@code 'mvnw'} names the file and runs nothing. */
    private static final Pattern MAVEN_CALL = Pattern.compile("(?<![\\w'])mvnw?\\s|[\"']\\./mvnw[\"']\\s");

    /** {@code actions/cache}, {@code actions/cache/restore} or {@code actions/cache/save}. */
    private static final Pattern CACHE_ACTION = Pattern.compile("uses:\\s*[\"']?actions/cache(/restore|/save)?@");

    /** The {@code cache} input of setup-java, whichever way the mapping is written. */
    private static final Pattern SETUP_JAVA_CACHE = Pattern.compile("(?<![\\w-])cache[\"']?\\s*:");

    /** A command line of its own that deletes all our artifacts, not one of them. */
    private static final Pattern DROPS_OUR_ARTIFACTS =
            Pattern.compile("(?m)^\\s*(?:run: )?rm -rf ~/\\.m2/repository/io/github/demchaav\\s*$");

    private static final Pattern MAY_NOT_RUN = Pattern.compile("(?m)^\\s*[\"']?(?:if|continue-on-error)[\"']?\\s*:");

    private static final Pattern STEP_ID = Pattern.compile("(?m)^\\s*id: ([\\w-]+)\\s*$");

    private static final Pattern CONDITION = Pattern.compile("(?m)^\\s*if: (.*)$");

    private static final Pattern KEY = Pattern.compile("(?m)^\\s*key: (.*)$");

    /** The env entry that names a job's family of caches. */
    private static final Pattern FAMILY = Pattern.compile("(?m)^\\s*MAVEN_CACHE: [\"']?[\\w-]+[\"']?\\s*(?:#.*)?$");

    /** One path of the Maven repository, in the {@code path} of a cache action. */
    private static final Pattern CACHED_PATH = Pattern.compile("~/\\.m2\\S*");

    /** The smallest workflow that keeps every rule; the tests below break one rule at a time. */
    private static final String SOUND = """
            name: CI
            jobs:
              first:
                runs-on: ubuntu-latest
                env:
                  MAVEN_CACHE: one
                steps:
                  - uses: actions/setup-java@v6
                    with:
                      java-version: '17'
                  - &restore
                    name: Restore
                    id: cache
                    uses: actions/cache/restore@v6
                    with:
                      path: ~/.m2/repository
                      key: maven-${{ env.MAVEN_CACHE }}-${{ github.run_id }}-${{ github.run_attempt }}
                      restore-keys: |
                        maven-${{ env.MAVEN_CACHE }}-
                  - &drop
                    name: Drop
                    run: |
                      rm -rf ~/.m2/repository/io/github/demchaav
                  - name: Build
                    run: ./mvnw verify
                  - &count
                    name: Count
                    id: count
                    run: |
                      rm -rf ~/.m2/repository/io/github/demchaav
                      echo "files=1" >> "$GITHUB_OUTPUT"
                  - &save
                    name: Save
                    if: steps.count.outputs.files > 0
                    uses: actions/cache/save@v6
                    with:
                      path: ~/.m2/repository
                      key: ${{ steps.cache.outputs.cache-primary-key }}
              second:
                runs-on: ubuntu-latest
                env:
                  MAVEN_CACHE: two
                steps:
                  - *restore
                  - *drop
                  - name: Test
                    run: ./mvnw test
                  - *count
                  - *save
              third:
                runs-on: ubuntu-latest
                steps:
                  - run: echo no Maven here
            """;

    @ParameterizedTest
    @ValueSource(strings = {".github/workflows/ci.yml", ".github/workflows/codeql.yml"})
    void everyMavenCacheIsRestoredAndSavedWithoutOurOwnArtifacts(String workflow) throws IOException {
        assertThat(violations(Files.readString(RepoRoot.get().resolve(workflow))))
                .describedAs("the Maven cache of %s", workflow)
                .isEmpty();
    }

    @Test
    void aWorkflowThatKeepsTheRulesPasses() {
        assertThat(violations(SOUND)).isEmpty();
        assertThat(violations(SOUND.replace("\n", "\r\n"))).isEmpty();
        assertThat(violations(SOUND.replace("*drop\n", "*drop # a note\n").replace("CACHE: two", "CACHE: 'two' # a note")))
                .isEmpty();
    }

    /** Each row takes one line out of the first job, or puts another in its place. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
            java-version: '17'                                | cache: maven                                      | first: setup-java
            java-version: '17'                                | "cache": 'maven'                                  | first: setup-java
            uses: actions/cache/restore@v6                    | uses: actions/cache@v6                            | first: saves the cache by itself
            uses: actions/cache/restore@v6                    | uses: somebody/cache@v1                           | first: calls Maven without
            rm -rf ~/.m2/repository/io/github/demchaav        | # rm -rf ~/.m2/repository/io/github/demchaav      | first: does not drop our artifacts between the restore
            rm -rf ~/.m2/repository/io/github/demchaav        | rm -rf ~/.m2/repository/io/github/demchaav/core   | first: does not drop our artifacts between the restore
            name: Drop                                        | if: failure()                                     | first: does not drop our artifacts between the restore
            name: Drop                                        | continue-on-error: true                           | first: does not drop our artifacts between the restore
            id: count                                         | id: other                                         | first: does not drop our artifacts before the save
            if: steps.count.outputs.files > 0                 | if: always()                                      | first: does not drop our artifacts before the save
            if: steps.count.outputs.files > 0                 | `if: steps.count.outputs.files > 0 || always()`   | first: does not drop our artifacts before the save
            if: steps.count.outputs.files > 0                 | `if: (steps.count.outputs.files > 0 || always())` | first: does not drop our artifacts before the save
            if: steps.count.outputs.files > 0                 | if: steps.count.outputs.files != '0'              | first: does not drop our artifacts before the save
            name: Drop                                        | "if": failure()                                   | first: does not drop our artifacts between the restore
            - &drop                                           | - run: "./mvnw" validate\\n      - &drop          | first: does not drop our artifacts between the restore
            -${{ github.run_id }}-${{ github.run_attempt }}   | -${{ hashFiles('**/pom.xml') }}                   | first: restores under a key that is not this run's own
            -${{ github.run_attempt }}                        | -end                                              | first: restores under a key that is not this run's own
            uses: actions/cache/save@v6                       | run: echo no save                                 | first: restores a cache and saves none
            restore-keys:                                     | other:                                          | first: never finds an earlier cache
            key: maven-${{ env.MAVEN_CACHE }}-                | key: maven-                                       | first: never finds an earlier cache
            key: ${{ steps.cache.outputs.cache-primary-key }} | key: maven-one                                    | first: saves a cache its own restore cannot find
            id: cache                                         | id: other                                         | first: saves a cache its own restore cannot find
            path: ~/.m2/repository                            | path: ~/.m2                                       | first: saves a cache its own restore cannot find
            MAVEN_CACHE: one                                  | OTHER: one                                        | first: names no family
            """)
    void aBrokenRuleIsReported(String line, String replacement, String violation) {
        assertThat(SOUND).contains(line);
        String broken = SOUND.replaceFirst(Pattern.quote(line), Matcher.quoteReplacement(replacement.replace("\\n", "\n")));

        assertThat(violations(broken)).anySatisfy(found -> assertThat(found).startsWith(violation));
    }

    @Test
    void theDropBeforeTheSaveIsItsOwnRule() {
        int second = SOUND.lastIndexOf("rm -rf ~/.m2/repository/io/github/demchaav");
        String broken = SOUND.substring(0, second) + "true" + SOUND.substring(SOUND.indexOf('\n', second));

        // The step is written once and used by both jobs, so both are reported.
        assertThat(violations(broken)).satisfiesExactly(
                found -> assertThat(found).startsWith("first: does not drop our artifacts before the save"),
                found -> assertThat(found).startsWith("second: does not drop our artifacts before the save"));
    }

    @Test
    void aStepInTheWrongPlaceIsReported() {
        String mavenBeforeTheDrop = SOUND.replace(
                "      - *restore\n      - *drop\n", "      - *restore\n      - run: ./mvnw validate\n      - *drop\n");
        String mavenAfterTheCount = SOUND.replace(
                "      - *count\n      - *save\n", "      - *count\n      - run: ./mvnw install\n      - *save\n");

        assertThat(violations(mavenBeforeTheDrop)).singleElement().asString()
                .startsWith("second: does not drop our artifacts between the restore");
        assertThat(violations(mavenAfterTheCount)).singleElement().asString()
                .startsWith("second: does not drop our artifacts before the save");
    }

    @Test
    void whatTheGuardCannotReadIsReported() {
        assertThat(violations(SOUND.replace("      - *drop\n", "      - *gone\n")))
                .anySatisfy(found -> assertThat(found).startsWith("second: repeats a step the file does not define"));
        assertThat(violations(SOUND.replace("    steps:\n      - run: echo", "    uses: ./other.yml\n    # echo")))
                .singleElement().asString().startsWith("third: has no steps");
        assertThat(violations("name: CI\njobs:\n  only:\n    steps:\n      - run: echo nothing\n"))
                .singleElement().asString().startsWith("no job restores a Maven cache");
    }

    /**
     * What breaks the rules in one workflow, each entry starting with the job's id.
     *
     * @param workflow the workflow source
     * @return the violations, empty when the workflow keeps the rules
     */
    private static List<String> violations(String workflow) {
        List<String> violations = new ArrayList<>();
        Map<String, String> anchors = new HashMap<>();
        int cachedJobs = 0;

        for (Map.Entry<String, String> job : CiGateCoverageGuardTest.jobBlocks(workflow).entrySet()) {
            List<String> steps = steps(job.getKey(), job.getValue(), anchors, violations);
            int restore = -1;
            int save = -1;
            int firstMaven = -1;
            int lastMaven = -1;
            for (int i = 0; i < steps.size(); i++) {
                String step = steps.get(i);
                if (step.contains("actions/setup-java@") && SETUP_JAVA_CACHE.matcher(step).find()) {
                    violations.add(job.getKey() + ": setup-java caches Maven under one key for all jobs");
                }
                if (MAVEN_CALL.matcher(step).find()) {
                    firstMaven = firstMaven < 0 ? i : firstMaven;
                    lastMaven = i;
                }
                String action = mavenCacheAction(step);
                if (action.equals("/restore")) {
                    restore = i;
                    checkRestoreKey(job.getKey(), job.getValue(), step, violations);
                } else if (action.equals("/save")) {
                    save = i;
                    if (restore >= 0 && !savesWhereTheRestoreLooks(steps.get(restore), step)) {
                        violations.add(job.getKey() + ": saves a cache its own restore cannot find; save under the "
                                + "restore's cache-primary-key and with the same paths");
                    }
                    if (!savesOnlyAfterADrop(steps, lastMaven, i)) {
                        violations.add(job.getKey() + ": does not drop our artifacts before the save, in a step "
                                + "after the last Maven call whose output the save waits for");
                    }
                } else if (action.equals("/restore and save")) {
                    violations.add(job.getKey() + ": saves the cache by itself when the job ends, with our "
                            + "artifacts in it; use actions/cache/restore and actions/cache/save");
                }
            }
            if (restore >= 0) {
                cachedJobs++;
                if (save < restore) {
                    violations.add(job.getKey() + ": restores a cache and saves none, so what it downloads is "
                            + "downloaded again on every run");
                }
                int until = firstMaven < 0 ? steps.size() : firstMaven;
                if (steps.subList(Math.min(restore + 1, until), until).stream().noneMatch(
                        step -> DROPS_OUR_ARTIFACTS.matcher(step).find() && !MAY_NOT_RUN.matcher(step).find())) {
                    violations.add(job.getKey() + ": does not drop our artifacts between the restore and the "
                            + "first Maven call, in a step that always runs");
                }
            } else if (firstMaven >= 0) {
                violations.add(job.getKey() + ": calls Maven without a Maven cache this guard can read");
            }
        }
        if (cachedJobs == 0) {
            violations.add("no job restores a Maven cache: the workflow has changed its shape, and this guard "
                    + "checks nothing");
        }
        return violations;
    }

    /** The steps of one job without comment lines, each repeated step replaced by the one it repeats. */
    private static List<String> steps(String job, String block, Map<String, String> anchors, List<String> violations) {
        String body = COMMENT_LINE.matcher(block).replaceAll("");
        int stepsAt = body.indexOf("\n    steps:\n");
        String[] items = stepsAt < 0 ? new String[0] : STEP.split(body.substring(stepsAt));
        if (items.length < 2) {
            violations.add(job + ": has no steps this guard can read");
            return List.of();
        }
        List<String> steps = new ArrayList<>();
        for (int i = 1; i < items.length; i++) {
            Matcher name = ANCHOR_OR_ALIAS.matcher(items[i]);
            if (!name.find()) {
                steps.add(items[i]);
            } else if (name.group(1).equals("&")) {
                anchors.put(name.group(2), items[i]);
                steps.add(items[i]);
            } else if (anchors.containsKey(name.group(2))) {
                steps.add(anchors.get(name.group(2)));
            } else {
                violations.add(job + ": repeats a step the file does not define above it: *" + name.group(2));
            }
        }
        return steps;
    }

    /** Which cache action a step runs on the Maven repository; empty for any other step. */
    private static String mavenCacheAction(String step) {
        Matcher action = CACHE_ACTION.matcher(step);
        // A path written as an alias cannot be read here, so it counts as Maven's.
        if (!action.find() || !(step.contains(".m2") || step.contains("path: *"))) {
            return "";
        }
        return action.group(1) == null ? "/restore and save" : action.group(1);
    }

    /** The restore's key has to be the run's own, and its restore-keys have to find what earlier runs saved. */
    private static void checkRestoreKey(String job, String block, String restore, List<String> violations) {
        String key = firstGroup(KEY, restore);
        if (!key.contains("github.run_id") || !key.contains("github.run_attempt")) {
            violations.add(job + ": restores under a key that is not this run's own, so a cache that lacks "
                    + "something is never completed");
            return;
        }
        if (key.contains("env.MAVEN_CACHE") && !FAMILY.matcher(block).find()) {
            violations.add(job + ": names no family of caches in MAVEN_CACHE");
        }
        String sharedByAllRuns = key.split("\\$\\{\\{\\s*github\\.run_id", 2)[0];
        int restoreKeys = restore.indexOf("restore-keys:");
        if (restoreKeys < 0 || restore.substring(restoreKeys).lines()
                .map(line -> line.replace("restore-keys:", "").strip()).noneMatch(sharedByAllRuns::equals)) {
            violations.add(job + ": never finds an earlier cache; restore-keys need the key as it stands before "
                    + "the run: " + sharedByAllRuns);
        }
    }

    /** GitHub finds a cache by its key and by the exact list of paths it was saved with. */
    private static boolean savesWhereTheRestoreLooks(String restore, String save) {
        String key = "${{ steps." + firstGroup(STEP_ID, restore) + ".outputs.cache-primary-key }}";
        return firstGroup(KEY, save).strip().equals(key) && cachedPaths(save).equals(cachedPaths(restore));
    }

    private static List<String> cachedPaths(String step) {
        return CACHED_PATH.matcher(step).results().map(MatchResult::group).toList();
    }

    /** The first group of the pattern's first match in a step, or nothing. */
    private static String firstGroup(Pattern pattern, String step) {
        Matcher matcher = pattern.matcher(step);
        return matcher.find() ? matcher.group(1) : "";
    }

    /**
     * Whether a step after the last Maven call drops our artifacts and the save's condition needs that
     * step's output to be above zero: a drop that failed or did not run leaves it empty, and nothing is
     * saved. An alternative ({@code ||}) could let the save run all the same; one inside parentheses
     * cannot, as long as the output stands outside them.
     */
    private static boolean savesOnlyAfterADrop(List<String> steps, int lastMaven, int save) {
        String condition = firstGroup(CONDITION, steps.get(save)).replaceAll("\\([^()]*\\)", "");
        return !condition.contains("||") && steps.subList(lastMaven + 1, save).stream().anyMatch(step -> {
            Matcher id = STEP_ID.matcher(step);
            return DROPS_OUR_ARTIFACTS.matcher(step).find() && id.find()
                    && Pattern.compile("(?<!!)\\bsteps\\." + Pattern.quote(id.group(1)) + "\\.outputs\\.[\\w-]+ > 0(?!\\S)")
                            .matcher(condition).find();
        });
    }
}
