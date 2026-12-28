package com.demcha.documentation;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.io.StringReader;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * No test is switched off, and no snapshot is approved by CI, without a line here that says why.
 *
 * <p>A test that is skipped, left out by the build or allowed to fail leaves the build green, and
 * so does a snapshot rewritten by the run that should have compared it. So this guard reads the
 * test sources of every module, every {@code pom.xml}, the Maven configuration and every workflow.
 * What it finds has to be listed here, by name and with a reason, and what is listed has to be
 * found: a second skip in a listed class fails, and so does an entry nothing matches any more. The
 * properties that rewrite snapshots and baselines have no list: they may not occur in a workflow, a
 * pom or Maven's configuration at all.</p>
 *
 * <p>{@link TestProtectionGuardParsingTest} holds the reading itself, on text of its own.</p>
 *
 * <p>Known not to be seen:</p>
 * <ul>
 *   <li>a test class whose name none of Surefire's patterns picks;</li>
 *   <li>a test JUnit does not discover: in an abstract class, private or static, or in an inner class
 *       without {@code @Nested};</li>
 *   <li>a test emptied by hand, without its {@code @Test}, with no rows to run on, or left with a
 *       plain {@code return};</li>
 *   <li>a listed skip whose condition changes, or whose helper method or annotation one more test
 *       uses;</li>
 *   <li>a skip made by a helper outside the test sources, or by an assumption with a plain name:
 *       AssertJ's {@code BDDAssumptions}, jqwik's {@code that} imported statically;</li>
 *   <li>an extension that swallows the failure;</li>
 *   <li>a name written with Unicode escapes;</li>
 *   <li>a switch of JUnit's own, in {@code junit-platform.properties} or handed to the test JVM;</li>
 *   <li>what a workflow's command or {@code MAVEN_ARGS} leaves out or lets fail: {@code -DskipTests},
 *       a narrower {@code -Dtest=} or {@code -pl}, {@code -Dmaven.test.failure.ignore}, {@code -fn};
 *       and anything in a script a workflow runs;</li>
 *   <li>a job or step of a workflow switched off by {@code if:} or allowed to fail by
 *       {@code continue-on-error};</li>
 *   <li>approval switched on by test code through {@code System.setProperty}, as the tests of the
 *       approval itself do;</li>
 *   <li>a module with tests taken out of the build: the guard goes by the folders;</li>
 *   <li>Failsafe without its {@code verify} goal, or a test run moved to where nothing is compiled
 *       yet;</li>
 *   <li>a second folder of test sources added by a plugin, and a pom under another file name.</li>
 * </ul>
 */
class TestProtectionGuardTest {

    private static final Path PROJECT_ROOT = RepoRoot.get();

    /** The modules that have tests. */
    private static final Set<String> MODULES = Set.of("benchmarks", "core", "examples", "qa", "render-docx",
            "render-pdf", "render-pptx", "templates", "testing");

    /** Projects that try out a published release. Their tests are read as well, but they are no modules. */
    private static final String RELEASE_SMOKE = "scripts/release-smoke/";

    /** Module, class and what skips in it, with the number when it is more than one. */
    private static final Map<String, String> LISTED_SKIPS = Map.of(
            "core com.demcha.compose.document.api.FileOutputSafetyTest: assumeTrue",
            "two tests of POSIX file permissions, which Windows does not have",
            "core com.demcha.compose.document.emoji.EmojiSequencesTest: assumeTrue",
            "compares a table with Character.isEmoji, which the JDK has from 21 on",
            "qa com.demcha.compose.document.templates.cv.presets.EngineeringResumeSmokeTest: assumeTrue",
            "needs a font of the operating system with Hebrew, Arabic and Latin letters",
            "qa com.demcha.compose.document.templates.fidelity.DocxFidelityCorpusTest: assumeTrue x2",
            "runs when -Dgraphcompose.docxFidelity asks for it, as the DOCX fidelity job of ci.yml does",
            "render-docx com.demcha.compose.document.backend.semantic.docx.probe.EditableExportFidelityTest: "
                    + "assumeTrue",
            "measures PDFs an editor made of the DOCX, there once convert-with-word.ps1 was run by hand");

    /** Pom, plugin and setting. */
    private static final Map<String, String> LISTED_SETTINGS = Stream.of("bundle", "core", "emoji", "fonts",
                    "render-docx", "render-pdf", "render-pptx", "templates", "testing", "wrapper")
            .collect(Collectors.toMap(module -> module + "/pom.xml: maven-gpg-plugin <skip>",
                    module -> "signing, which only a publish workflow turns on; no test depends on it"));

    /**
     * What makes a test run rewrite its snapshots or baselines, and a source that reads it. A new
     * one has to be added here.
     */
    static final Map<String, String> UPDATE_FLAGS = Map.of(
            "graphcompose.updateSnapshots",
            "testing/src/main/java/com/demcha/compose/testing/layout/LayoutSnapshotAssertions.java",
            "graphcompose.visual.approve",
            "testing/src/main/java/com/demcha/compose/testing/visual/PdfVisualRegression.java",
            "GRAPHCOMPOSE_VISUAL_APPROVE",
            "testing/src/main/java/com/demcha/compose/testing/visual/PdfVisualRegression.java",
            "graphcompose.docxFidelity.update",
            "qa/src/test/java/com/demcha/compose/document/templates/fidelity/DocxFidelityCorpusTest.java");

    /**
     * What skips a test: an annotation of JUnit, a condition written as an extension of JUnit or
     * jqwik, a call or a method reference of the assumptions of JUnit, AssertJ or jqwik, or the
     * exception they throw. A bare {@code abort(} counts whoever declares it: the call alone does
     * not say.
     */
    private static final Pattern SKIP = Pattern.compile(
            "@\\s*(?:\\w+\\s*\\.\\s*)*(?:(?:Disabled|Enabled)\\w*|Ignore\\b)"
            + "|\\b(?:ExecutionCondition|SkipExecutionHook)\\b"
            + "|\\b(?:assumeTrue|assumeFalse|assumingThat|assumeThat\\w*)\\b"
            + "|\\bAssumptions\\s*(?:\\.|::)\\s*abort\\b|(?<![\\w.])abort(?=\\s*\\()"
            + "|\\bAssume(?=\\s*(?:\\.|::)\\s*that\\b)"
            + "|\\b(?:new|extends)\\s+(?:\\w+\\s*\\.\\s*)*TestAbortedException\\b"
            + "|\\bTestAbortedException(?=\\s*::)");

    private static final Pattern IMPORT = Pattern.compile("\\bimport\\s[^;]*;");

    private static final Set<String> TEST_PLUGINS = Set.of("maven-surefire-plugin", "maven-failsafe-plugin");

    private static final String COMPILER = "maven-compiler-plugin";

    /** The settings of the test plugins that by themselves neither leave a test out nor ignore its failure. */
    private static final Set<String> HARMLESS_SETTINGS = Set.of("argLine", "systemPropertyVariables");

    /** Settings outside the test plugins that keep test classes from being compiled. */
    private static final Set<String> SOURCE_SETTINGS = Set.of("testSourceDirectory", "testIncludes", "testExcludes");

    /**
     * The phases {@code verify} goes through. An execution bound to anything else, {@code none} or a
     * name Maven does not know, does not run, and Maven says nothing.
     */
    private static final Set<String> PHASES = Set.of("validate", "initialize", "generate-sources", "process-sources",
            "generate-resources", "process-resources", "compile", "process-classes", "generate-test-sources",
            "process-test-sources", "generate-test-resources", "process-test-resources", "test-compile",
            "process-test-classes", "test", "prepare-package", "package", "pre-integration-test", "integration-test",
            "post-integration-test", "verify");

    /**
     * The properties Surefire, Failsafe and the compiler read for the same. Every
     * {@code surefire.*} and {@code failsafe.*} but a version is reported, a harmless one too: what
     * a new one does is not known here.
     */
    private static final Pattern TEST_PROPERTY = Pattern.compile("skipTests|skipITs|test|it\\.test|groups"
            + "|excludedGroups|failIfNoTests|maven\\.test\\..+|(?:surefire|failsafe)\\.(?!.*version$).+");

    /** Maven options that let a build with failed tests succeed. */
    private static final Set<String> FAIL_NEVER = Set.of("-fn", "--fail-never");

    @Test
    void everyModuleWithTestsIsKnown() throws IOException {
        Set<String> found = new TreeSet<>(testSources().keySet());
        found.removeIf(project -> project.startsWith(RELEASE_SMOKE));

        assertThat(found)
                .describedAs("the modules with sources in src/test/java, against the ones this guard names")
                .containsExactlyInAnyOrderElementsOf(MODULES);
    }

    @Test
    void everySkippedTestIsListedWithItsReason() throws IOException {
        Set<String> found = new TreeSet<>();
        Map<String, List<Path>> sources = testSources();
        for (Map.Entry<String, List<Path>> project : sources.entrySet()) {
            Path root = PROJECT_ROOT.resolve(project.getKey()).resolve("src/test/java");
            for (Path source : project.getValue()) {
                String type = root.relativize(source).toString().replaceAll("\\.java$", "").replaceAll("[/\\\\]", ".");
                found.addAll(counted(project.getKey() + " " + type, skips(Files.readString(source))));
            }
        }

        assertThat(sources.get("core"))
                .describedAs("this guard reads its own source like any other")
                .contains(PROJECT_ROOT.resolve(
                        "core/src/test/java/com/demcha/documentation/TestProtectionGuardTest.java"));
        assertListed(found, LISTED_SKIPS);
    }

    @Test
    void everySettingThatLeavesTestsOutIsListedWithItsReason() throws Exception {
        Set<String> found = new TreeSet<>();
        for (Path pom : poms()) {
            found.addAll(counted(relative(pom), pomSettings(Files.readString(pom))));
        }
        for (Path config : mavenConfigs(PROJECT_ROOT)) {
            found.addAll(counted(relative(config), mavenSwitches(Files.readString(config))));
        }

        assertListed(found, LISTED_SETTINGS);
    }

    @Test
    void nothingCiReadsRewritesSnapshots() throws IOException {
        List<Path> workflows = files(PROJECT_ROOT.resolve(".github"), name -> name.matches(".*\\.ya?ml"));
        assertThat(workflows).contains(PROJECT_ROOT.resolve(".github/workflows/ci.yml"));

        List<String> found = new ArrayList<>();
        for (Path file : Stream.of(workflows, poms(), mavenConfigs(PROJECT_ROOT)).flatMap(List::stream).toList()) {
            for (String flag : updateFlags(Files.readString(file))) {
                found.add(relative(file) + ": " + flag);
            }
        }

        assertThat(found)
                .describedAs("a run that rewrites its snapshots or baselines compares nothing. They are "
                        + "rewritten by hand and reviewed; the name may not stand here even in a comment")
                .isEmpty();
    }

    /** A renamed property would leave the guard looking for a name nothing reads. */
    @Test
    void everyUpdateFlagStandsInQuotesInItsSource() throws IOException {
        for (Map.Entry<String, String> flag : UPDATE_FLAGS.entrySet()) {
            assertThat(Files.readString(PROJECT_ROOT.resolve(flag.getValue())))
                    .describedAs("%s, where %s is read", flag.getValue(), flag.getKey())
                    .contains('"' + flag.getKey() + '"');
        }
    }

    static void assertListed(Set<String> found, Map<String, String> listed) {
        Set<String> unlisted = new TreeSet<>(found);
        unlisted.removeAll(listed.keySet());
        assertThat(unlisted)
                .describedAs("switches a test off, or could, and is not listed in %s. List it with the "
                        + "reason, or take it back", TestProtectionGuardTest.class.getSimpleName())
                .isEmpty();

        Set<String> gone = new TreeSet<>(listed.keySet());
        gone.removeAll(found);
        assertThat(gone)
                .describedAs("listed entries nothing matches any more: take them off the list")
                .isEmpty();
        assertThat(listed.values())
                .describedAs("an entry stands on the list without a reason")
                .noneMatch(String::isBlank);
    }

    /** One line per different finding, with the number when it is more than one. */
    static Set<String> counted(String where, List<String> findings) {
        Map<String, Integer> counts = new TreeMap<>();
        findings.forEach(finding -> counts.merge(finding, 1, Integer::sum));
        return counts.entrySet().stream()
                .map(entry -> where + ": " + entry.getKey() + (entry.getValue() > 1 ? " x" + entry.getValue() : ""))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    /** What skips a test in one source, by its simple name and in the order it stands. */
    static List<String> skips(String source) {
        String code;
        try {
            code = IMPORT.matcher(code(source)).replaceAll(" ");
        } catch (IllegalArgumentException unreadable) {
            return List.of("cannot be read, " + unreadable.getMessage());
        }
        return SKIP.matcher(code).results().map(MatchResult::group)
                .map(found -> (found.startsWith("@") ? "@" : "") + found.replaceFirst("(?s).*\\W", ""))
                .toList();
    }

    /** A source without its comments and without what its string and character literals say. */
    private static String code(String source) {
        StringBuilder code = new StringBuilder(source.length());
        int at = 0;
        while (at < source.length()) {
            char c = source.charAt(at);
            if (source.startsWith("//", at)) {
                while (at < source.length() && source.charAt(at) != '\n' && source.charAt(at) != '\r') {
                    at++;
                }
            } else if (source.startsWith("/*", at)) {
                int end = source.indexOf("*/", at + 2);
                if (end < 0) {
                    throw new IllegalArgumentException("a comment never ends");
                }
                at = end + 2;
                code.append(' ');
            } else if (c == '"' || c == '\'') {
                at = afterLiteral(source, at, source.startsWith("\"\"\"", at) ? "\"\"\"" : String.valueOf(c));
                code.append("\"\"");
            } else {
                code.append(c);
                at++;
            }
        }
        return code.toString();
    }

    /** Where the literal that opens at {@code start} is over. Only a text block may go on to the next line. */
    private static int afterLiteral(String source, int start, String quote) {
        for (int at = start + quote.length(); at < source.length(); at++) {
            if (source.startsWith(quote, at)) {
                return at + quote.length();
            }
            char c = source.charAt(at);
            if (c == '\\') {
                at++;
            } else if (quote.length() == 1 && (c == '\n' || c == '\r')) {
                break;
            }
        }
        throw new IllegalArgumentException("a literal never ends");
    }

    /** The sources in {@code src/test/java} beside each pom, by the folder of the pom. */
    private static Map<String, List<Path>> testSources() throws IOException {
        Map<String, List<Path>> sources = new TreeMap<>();
        for (Path pom : poms()) {
            Path tests = pom.resolveSibling("src/test/java");
            if (Files.isDirectory(tests)) {
                try (Stream<Path> files = Files.walk(tests)) {
                    List<Path> java = files.filter(file -> file.toString().endsWith(".java")).sorted().toList();
                    if (!java.isEmpty()) {
                        sources.put(relative(pom.getParent()), java);
                    }
                }
            }
        }
        return sources;
    }

    private static List<Path> poms() throws IOException {
        List<Path> poms = files(PROJECT_ROOT, "pom.xml"::equals);
        assertThat(poms).contains(PROJECT_ROOT.resolve("pom.xml"), PROJECT_ROOT.resolve("core/pom.xml"));
        return poms;
    }

    /**
     * {@code maven.config} and {@code jvm.config} of every {@code .mvn} folder, not of the root's
     * alone: Maven takes the first one it meets going up from the pom that {@code -f} names.
     */
    static List<Path> mavenConfigs(Path root) throws IOException {
        return files(root, name -> name.endsWith(".config")).stream()
                .filter(file -> file.getParent().endsWith(".mvn"))
                .toList();
    }

    /**
     * The files under a folder by their name, without build output, packages of Node and hidden
     * folders other than {@code .mvn}.
     */
    static List<Path> files(Path folder, Predicate<String> name) throws IOException {
        List<Path> found = new ArrayList<>();
        Files.walkFileTree(folder, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
                String called = directory.getFileName().toString();
                boolean skipped = called.startsWith(".") && !called.equals(".mvn")
                        || called.equals("target") || called.equals("node_modules");
                return skipped && !directory.equals(folder) ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) {
                if (name.test(file.getFileName().toString())) {
                    found.add(file);
                }
                return FileVisitResult.CONTINUE;
            }
        });
        found.sort(null);
        return found;
    }

    /** What in one pom leaves tests out, lets them fail, or skips another plugin. */
    static List<String> pomSettings(String pom) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newDefaultInstance();
        // Without a DOCTYPE there are no entities, so nothing outside the file is read.
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        NodeList elements = factory.newDocumentBuilder().parse(new InputSource(new StringReader(pom)))
                .getElementsByTagName("*");

        List<String> found = new ArrayList<>();
        for (int i = 0; i < elements.getLength(); i++) {
            Node element = elements.item(i);
            String name = element.getNodeName();
            String parent = element.getParentNode().getNodeName();
            String plugin = pluginAround(element);
            boolean testPlugin = TEST_PLUGINS.contains(plugin);
            boolean reported;
            if (plugin.isEmpty() && parent.equals("properties")) {
                if (TEST_PROPERTY.matcher(name).matches()) {
                    found.add("property " + name);
                }
                continue;
            } else if (name.equals("phase") && parent.equals("execution")) {
                reported = (testPlugin || plugin.equals(COMPILER))
                        && !PHASES.contains(element.getTextContent().strip());
            } else if (testPlugin) {
                reported = parent.equals("configuration") && !HARMLESS_SETTINGS.contains(name);
            } else {
                reported = name.equals("skip") || SOURCE_SETTINGS.contains(name);
            }
            if (reported) {
                found.add((plugin.isEmpty() ? parent : plugin) + " <" + name + ">");
            }
        }
        return found;
    }

    /** The artifact id of the plugin an element belongs to, empty outside of plugins. */
    private static String pluginAround(Node element) {
        Node around = element.getParentNode();
        while (around != null && !around.getNodeName().equals("plugin")) {
            around = around.getParentNode();
        }
        if (around == null) {
            return "";
        }
        for (Node child = around.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element && child.getNodeName().equals("artifactId")) {
                return child.getTextContent().strip();
            }
        }
        return "a plugin without an artifactId";
    }

    /**
     * What in Maven's configuration files leaves tests out or lets them fail. Maven drops a line of
     * {@code maven.config} that starts with {@code #}, and only such a one, so it is dropped here
     * too. In {@code jvm.config} the {@code #} is handed to the JVM, which then does not start.
     */
    static List<String> mavenSwitches(String config) {
        List<String> found = new ArrayList<>();
        for (String line : config.lines().filter(read -> !read.startsWith("#")).toList()) {
            for (String option : line.strip().split("\\s+")) {
                String property = option.replaceFirst("^(?:-D|--define=)", "").replaceFirst("=.*", "");
                if (FAIL_NEVER.contains(option) || TEST_PROPERTY.matcher(property).matches()) {
                    found.add(property);
                }
            }
        }
        return found;
    }

    static List<String> updateFlags(String text) {
        return UPDATE_FLAGS.keySet().stream().filter(text::contains).sorted().toList();
    }

    private static String relative(Path path) {
        return PROJECT_ROOT.relativize(path).toString().replace('\\', '/');
    }
}
