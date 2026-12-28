package com.demcha.documentation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
 * <p>Not seen:</p>
 * <ul>
 *   <li>a test class whose name none of Surefire's patterns picks;</li>
 *   <li>what a workflow's command leaves out or lets fail: {@code -DskipTests}, a narrower
 *       {@code -Dtest=} or {@code -pl}, {@code -Dmaven.test.failure.ignore}, {@code -fn},
 *       {@code continue-on-error}; and anything in a script a workflow runs;</li>
 *   <li>a module with tests taken out of the build: the guard goes by the folders;</li>
 *   <li>a switch of JUnit's own, in {@code junit-platform.properties} or handed to the test JVM;</li>
 *   <li>a test emptied by hand, without its {@code @Test}, with no rows to run on, or left with a
 *       plain {@code return};</li>
 *   <li>a listed skip whose condition changes, or whose helper method or annotation one more test
 *       uses;</li>
 *   <li>a skip made by a helper outside the test sources, or by AssertJ's {@code BDDAssumptions};</li>
 *   <li>a name written with Unicode escapes.</li>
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
    private static final Map<String, String> UPDATE_FLAGS = Map.of(
            "graphcompose.updateSnapshots",
            "testing/src/main/java/com/demcha/compose/testing/layout/LayoutSnapshotAssertions.java",
            "graphcompose.visual.approve",
            "testing/src/main/java/com/demcha/compose/testing/visual/PdfVisualRegression.java",
            "GRAPHCOMPOSE_VISUAL_APPROVE",
            "testing/src/main/java/com/demcha/compose/testing/visual/PdfVisualRegression.java",
            "graphcompose.docxFidelity.update",
            "qa/src/test/java/com/demcha/compose/document/templates/fidelity/DocxFidelityCorpusTest.java");

    /**
     * What skips a test: an annotation of JUnit, a condition written as an extension, a call or a
     * method reference of JUnit's or AssertJ's assumptions, or the exception they throw. A bare
     * {@code abort(} counts whoever declares it: the call alone does not say.
     */
    private static final Pattern SKIP = Pattern.compile(
            "@\\s*(?:\\w+\\s*\\.\\s*)*(?:(?:Disabled|Enabled)\\w*|Ignore\\b)"
            + "|\\bExecutionCondition\\b"
            + "|\\b(?:assumeTrue|assumeFalse|assumingThat|assumeThat\\w*)\\b"
            + "|\\bAssumptions\\s*(?:\\.|::)\\s*abort\\b|(?<![\\w.])abort(?=\\s*\\()"
            + "|\\b(?:new|extends)\\s+(?:\\w+\\s*\\.\\s*)*TestAbortedException\\b"
            + "|\\bTestAbortedException(?=\\s*::)");

    private static final Pattern IMPORT = Pattern.compile("\\bimport\\s[^;]*;");

    private static final Set<String> TEST_PLUGINS = Set.of("maven-surefire-plugin", "maven-failsafe-plugin");

    /** The settings of the test plugins that by themselves neither leave a test out nor ignore its failure. */
    private static final Set<String> HARMLESS_SETTINGS = Set.of("argLine", "systemPropertyVariables");

    /** Settings outside the test plugins that keep test classes from being compiled. */
    private static final Set<String> SOURCE_SETTINGS = Set.of("testSourceDirectory", "testIncludes", "testExcludes");

    /** The properties Surefire, Failsafe and the compiler read for the same. A version is no setting. */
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
        for (Path config : mavenConfigs()) {
            found.addAll(counted(relative(config), mavenSwitches(Files.readString(config))));
        }

        assertListed(found, LISTED_SETTINGS);
    }

    @Test
    void nothingCiReadsRewritesSnapshots() throws IOException {
        List<Path> workflows = files(PROJECT_ROOT.resolve(".github"), name -> name.matches(".*\\.ya?ml"));
        assertThat(workflows).contains(PROJECT_ROOT.resolve(".github/workflows/ci.yml"));

        List<String> found = new ArrayList<>();
        for (Path file : Stream.of(workflows, poms(), mavenConfigs()).flatMap(List::stream).toList()) {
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
    void everyUpdateFlagIsStillRead() throws IOException {
        for (Map.Entry<String, String> flag : UPDATE_FLAGS.entrySet()) {
            assertThat(Files.readString(PROJECT_ROOT.resolve(flag.getValue())))
                    .describedAs("%s reads %s", flag.getValue(), flag.getKey())
                    .contains('"' + flag.getKey() + '"');
        }
    }

    // The tests below hold the reading itself, on text of their own.

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', textBlock = """
            @Disabled class T {}                                                | @Disabled
            @Disabled("later") @Test void t() {}                                | @Disabled
            @org.junit.jupiter.api.Disabled class T {}                          | @Disabled
            @ org . junit.jupiter.api /* why */ . Disabled class T {}           | @Disabled
            @DisabledOnOs(OS.WINDOWS) void t() {}                               | @DisabledOnOs
            @EnabledIfSystemProperty(named = "a", matches = "b") void t() {}    | @EnabledIfSystemProperty
            @Ignore void t() {}                                                 | @Ignore
            class Never implements ExecutionCondition {}                        | ExecutionCondition
            assumeTrue(ready);                                                  | assumeTrue
            Assumptions.assumeFalse(ready, "why");                              | assumeFalse
            org.junit.jupiter.api.Assumptions.assumingThat(ready, this::check); | assumingThat
            checks.forEach(Assumptions::assumeTrue);                            | assumeTrue
            assumeThat(os).isEqualTo("linux");                                  | assumeThat
            assumeThatCode(call).doesNotThrowAnyException();                    | assumeThatCode
            Assumptions.abort("why");                                           | abort
            abort();                                                            | abort
            throw new TestAbortedException("why");                              | TestAbortedException
            throw new org.opentest4j.TestAbortedException();                    | TestAbortedException
            value.orElseThrow(TestAbortedException::new);                       | TestAbortedException
            """)
    void aSkipIsFoundHoweverItIsWritten(String code, String expected) {
        assertThat(skips(code)).containsExactly(expected);
        assertThat(skips("import static a.B.assumeTrue;\nimport org.junit.jupiter.api.Disabled;\n" + code))
                .containsExactly(expected);
        assertThat(skips(code + "\n" + code)).containsExactly(expected, expected);
    }

    /** The skip after each text has to be found, so a text that swallows what follows it fails. */
    @ParameterizedTest
    @ValueSource(strings = {
            "// @Disabled",
            "/* @Disabled */",
            "/** {@code @Disabled}\n * assumeTrue(ready) \\*/",
            "String url = \"https://example.org/*\"; // \"",
            "String s = \"@Disabled \\\" @Disabled \\\\\";",
            "char quote = '\"'; char other = '\\''; char slash = '\\\\'; // '",
            "String block = \"\"\"\n  @Disabled \"quoted\" \\\"\"\" // /*\n  assumeTrue(ready)\n  \"\"\";",
            "String empty = \"\" + \"\";",
            "@Test void enabledAndDisabled() { connection.abort(); this.assumed = Disabled.class; }",
            "@interface DisabledHere {}",
            "assertThatThrownBy(call).isInstanceOf(TestAbortedException.class);"})
    void whatIsNoSkipIsNotCounted(String text) {
        String followed = text + "\n@Disabled class T {}\n";

        assertThat(skips(followed)).containsExactly("@Disabled");
        assertThat(skips(followed.replace("\n", "\r\n"))).containsExactly("@Disabled");
    }

    @ParameterizedTest
    @ValueSource(strings = {"String s = \"open;\n@Disabled class T {}", "/* open @Disabled", "\"\"\" open @Disabled"})
    void aSourceThatCannotBeReadIsReported(String source) {
        assertThat(skips(source)).singleElement().asString().startsWith("cannot be read");
    }

    /** Each row is a plugin with its configuration, tried at every place a pom can hold it. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            maven-surefire-plugin | <excludes><exclude>**/A*</exclude></excludes>             | <excludes>
            maven-surefire-plugin | <includes><include>**/A*</include></includes>             | <includes>
            maven-surefire-plugin | <excludedGroups>slow</excludedGroups>                     | <excludedGroups>
            maven-surefire-plugin | <skipTests>true</skipTests>                               | <skipTests>
            maven-surefire-plugin | <skip>${quick}</skip>                                     | <skip>
            maven-surefire-plugin | <testFailureIgnore>true</testFailureIgnore>               | <testFailureIgnore>
            maven-surefire-plugin | <unheardOf>true</unheardOf>                               | <unheardOf>
            maven-failsafe-plugin | <skipITs>true</skipITs>                                   | <skipITs>
            maven-compiler-plugin | <testExcludes><testExclude>A</testExclude></testExcludes> | <testExcludes>
            maven-compiler-plugin | <skip>true</skip>                                         | <skip>
            """)
    void aSettingIsFoundWhereverThePomHoldsIt(String plugin, String setting, String name) throws Exception {
        String expected = plugin + " " + name;
        String configuration = "<configuration>" + setting + "</configuration>";
        String inPlugin = plugins(plugin, configuration);
        String inExecution = plugins(plugin, "<executions><execution>" + configuration + "</execution></executions>");

        for (String build : List.of(inPlugin, inExecution, "<pluginManagement>" + inPlugin + "</pluginManagement>")) {
            assertThat(pomSettings(pom("<build>" + build + "</build>"))).containsExactly(expected);
            assertThat(pomSettings(pom("<profiles><profile><build>" + build + "</build></profile></profiles>")))
                    .containsExactly(expected);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"skipTests", "skipITs", "test", "groups", "maven.test.skip", "maven.test.skip.exec",
            "maven.test.failure.ignore", "surefire.excludes", "surefire.includesFile", "failsafe.excludes"})
    void aPropertyThatSwitchesTestsOffIsFound(String name) throws Exception {
        String properties = "<properties><" + name + ">true</" + name + "></properties>";

        assertThat(pomSettings(pom(properties))).containsExactly("property " + name);
        assertThat(pomSettings(pom("<profiles><profile>" + properties + "</profile></profiles>")))
                .containsExactly("property " + name);
        assertThat(mavenSwitches("-Dother=1\r\n-D" + name + "\r\n")).containsExactly(name);
        assertThat(mavenSwitches("-T 1C -D" + name + "=true")).containsExactly(name);
        assertThat(mavenSwitches("--define\n" + name + "=true")).containsExactly(name);
    }

    @Test
    void aTestRunTakenOutOfTheBuildIsFound() throws Exception {
        String unbound = "<executions><execution><phase>none</phase></execution></executions>";
        for (String plugin : List.of("maven-surefire-plugin", "maven-failsafe-plugin", "maven-compiler-plugin")) {
            assertThat(pomSettings(pom("<build>" + plugins(plugin, unbound) + "</build>")))
                    .containsExactly(plugin + " <phase>");
        }
        assertThat(pomSettings(pom("<build>" + plugins("maven-jar-plugin", unbound) + "</build>"))).isEmpty();
        assertThat(pomSettings(pom("<build><testSourceDirectory>src/other</testSourceDirectory></build>")))
                .containsExactly("build <testSourceDirectory>");
        assertThat(mavenSwitches("-B\n-fn\n")).containsExactly("-fn");
        assertThat(mavenSwitches("--fail-never")).containsExactly("--fail-never");
    }

    @Test
    void settingsThatAreNotAboutTestsAreNotCounted() throws Exception {
        String shade = plugins("maven-shade-plugin", "<configuration><filters><filter><excludes><exclude>META-INF/*.SF"
                + "</exclude></excludes></filter></filters><skipPomModules>true</skipPomModules></configuration>");
        String surefire = plugins("maven-surefire-plugin", "<configuration><!-- <skip>true</skip> --><argLine>-Xmx1g"
                + "</argLine><systemPropertyVariables><test>1</test></systemPropertyVariables></configuration>");

        assertThat(pomSettings(pom("<properties><!-- <skipTests>true</skipTests> --><gpg.skip>true</gpg.skip>"
                + "<surefire.version>3</surefire.version><failsafe.plugin.version>3</failsafe.plugin.version>"
                + "<maven.surefire.plugin.version>3</maven.surefire.plugin.version></properties>"
                + "<build>" + shade + "</build><build>" + surefire + "</build>"))).isEmpty();
        assertThat(mavenSwitches("-Daether.installer.hardLink=false\n-Dsurefire.version=3\n")).isEmpty();
    }

    @Test
    void aPomThatBringsInOtherFilesIsRefused() {
        assertThatThrownBy(() -> pomSettings("<!DOCTYPE project [<!ENTITY e SYSTEM \"file:///other\">]>"
                + "<project>&e;</project>")).hasMessageContaining("DOCTYPE");
    }

    @Test
    void anUpdateFlagIsFoundInACommentToo() {
        assertThat(updateFlags("run: ./mvnw verify -Dgraphcompose.docxFidelity=libreoffice")).isEmpty();
        for (String flag : UPDATE_FLAGS.keySet()) {
            assertThat(updateFlags("run: ./mvnw verify -D" + flag + "=true")).containsExactly(flag);
            assertThat(updateFlags("# " + flag)).containsExactly(flag);
        }
    }

    @Test
    void theListSaysExactlyWhatIsThere() {
        Map<String, String> listed = Map.of("core A: assumeTrue", "why");

        assertListed(counted("core A", List.of("assumeTrue")), listed);
        assertThatThrownBy(() -> assertListed(counted("core A", List.of("assumeTrue", "assumeTrue")), listed))
                .isInstanceOf(AssertionError.class).hasMessageContaining("core A: assumeTrue x2");
        assertThatThrownBy(() -> assertListed(counted("core A", List.of("@Disabled")), listed))
                .isInstanceOf(AssertionError.class).hasMessageContaining("core A: @Disabled");
        assertThatThrownBy(() -> assertListed(Set.of(), listed))
                .isInstanceOf(AssertionError.class).hasMessageContaining("nothing matches any more");
        assertThatThrownBy(() -> assertListed(Set.of("core A: assumeTrue"), Map.of("core A: assumeTrue", " ")))
                .isInstanceOf(AssertionError.class).hasMessageContaining("without a reason");
    }

    private static void assertListed(Set<String> found, Map<String, String> listed) {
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
    private static Set<String> counted(String where, List<String> findings) {
        Map<String, Integer> counts = new TreeMap<>();
        findings.forEach(finding -> counts.merge(finding, 1, Integer::sum));
        return counts.entrySet().stream()
                .map(entry -> where + ": " + entry.getKey() + (entry.getValue() > 1 ? " x" + entry.getValue() : ""))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    /** What skips a test in one source, by its simple name and in the order it stands. */
    private static List<String> skips(String source) {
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

    /** {@code maven.config}, and {@code jvm.config} should there be one: Maven reads its properties too. */
    private static List<Path> mavenConfigs() throws IOException {
        return files(PROJECT_ROOT.resolve(".mvn"), name -> name.endsWith(".config"));
    }

    /** The files under a folder by their name, without build output, packages of Node and hidden folders. */
    private static List<Path> files(Path folder, Predicate<String> name) throws IOException {
        List<Path> found = new ArrayList<>();
        Files.walkFileTree(folder, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
                String called = directory.getFileName().toString();
                boolean skipped = called.startsWith(".") || called.equals("target") || called.equals("node_modules");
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
    private static List<String> pomSettings(String pom) throws Exception {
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
            if (plugin.isEmpty() && parent.equals("properties")) {
                if (TEST_PROPERTY.matcher(name).matches()) {
                    found.add("property " + name);
                }
            } else if (TEST_PLUGINS.contains(plugin)) {
                if (name.equals("phase") || parent.equals("configuration") && !HARMLESS_SETTINGS.contains(name)) {
                    found.add(plugin + " <" + name + ">");
                }
            } else if (name.equals("skip") || SOURCE_SETTINGS.contains(name)
                    || name.equals("phase") && plugin.equals("maven-compiler-plugin")) {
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

    /** What in Maven's configuration files leaves tests out or lets them fail. */
    private static List<String> mavenSwitches(String config) {
        List<String> found = new ArrayList<>();
        for (String option : config.strip().split("\\s+")) {
            String property = option.replaceFirst("^(?:-D|--define=)", "").replaceFirst("=.*", "");
            if (FAIL_NEVER.contains(option) || TEST_PROPERTY.matcher(property).matches()) {
                found.add(property);
            }
        }
        return found;
    }

    private static List<String> updateFlags(String text) {
        return UPDATE_FLAGS.keySet().stream().filter(text::contains).sorted().toList();
    }

    private static String pom(String content) {
        return "<project>" + content + "</project>";
    }

    private static String plugins(String artifactId, String content) {
        return "<plugins><plugin><artifactId>" + artifactId + "</artifactId>" + content + "</plugin></plugins>";
    }

    private static String relative(Path path) {
        return PROJECT_ROOT.relativize(path).toString().replace('\\', '/');
    }
}
