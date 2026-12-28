package com.demcha.documentation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.demcha.documentation.TestProtectionGuardTest.assertListed;
import static com.demcha.documentation.TestProtectionGuardTest.counted;
import static com.demcha.documentation.TestProtectionGuardTest.files;
import static com.demcha.documentation.TestProtectionGuardTest.mavenConfigs;
import static com.demcha.documentation.TestProtectionGuardTest.mavenSwitches;
import static com.demcha.documentation.TestProtectionGuardTest.pomSettings;
import static com.demcha.documentation.TestProtectionGuardTest.skips;
import static com.demcha.documentation.TestProtectionGuardTest.updateFlags;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Drives the reading of {@link TestProtectionGuardTest} with what this repository does not contain.
 *
 * <p>The repository has next to nothing the guard looks for, so a pattern that stopped matching
 * would leave it green. Here each way to switch a test off is written out, and so is what only
 * looks like one.</p>
 */
class TestProtectionGuardParsingTest {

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
            class Never implements SkipExecutionHook {}                         | SkipExecutionHook
            assumeTrue(ready);                                                  | assumeTrue
            Assumptions.assumeFalse(ready, "why");                              | assumeFalse
            org.junit.jupiter.api.Assumptions.assumingThat(ready, this::check); | assumingThat
            checks.forEach(Assumptions::assumeTrue);                            | assumeTrue
            assumeThat(os).isEqualTo("linux");                                  | assumeThat
            assumeThatCode(call).doesNotThrowAnyException();                    | assumeThatCode
            Assume.that(width > 0);                                             | Assume
            net.jqwik.api.Assume.that(width > 0);                               | Assume
            checks.forEach(Assume::that);                                       | Assume
            Assumptions.abort("why");                                           | abort
            value.orElseGet(Assumptions::abort);                                | abort
            abort();                                                            | abort
            throw new TestAbortedException("why");                              | TestAbortedException
            throw new org.opentest4j.TestAbortedException();                    | TestAbortedException
            class Stop extends org.opentest4j.TestAbortedException {}           | TestAbortedException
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
            maven-compiler-plugin | <testIncludes><testInclude>A</testInclude></testIncludes> | <testIncludes>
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
    @ValueSource(strings = {"skipTests", "skipITs", "test", "it.test", "groups", "excludedGroups", "failIfNoTests",
            "maven.test.skip", "maven.test.skip.exec", "maven.test.failure.ignore", "surefire.excludes",
            "surefire.includesFile", "surefire.unheardOf", "failsafe.excludes"})
    void aPropertyThatSwitchesTestsOffIsFound(String name) throws Exception {
        String properties = "<properties><" + name + ">true</" + name + "></properties>";

        assertThat(pomSettings(pom(properties))).containsExactly("property " + name);
        assertThat(pomSettings(pom("<profiles><profile>" + properties + "</profile></profiles>")))
                .containsExactly("property " + name);
        assertThat(mavenSwitches("-Dother=1\r\n-D" + name + "\r\n")).containsExactly(name);
        assertThat(mavenSwitches("-T 1C -D" + name + "=true")).containsExactly(name);
        assertThat(mavenSwitches("--define\n" + name + "=true")).containsExactly(name);
    }

    @ParameterizedTest
    @ValueSource(strings = {"maven-surefire-plugin", "maven-failsafe-plugin", "maven-compiler-plugin"})
    void anExecutionBoundToNoPhaseOfTheBuildIsFound(String plugin) throws Exception {
        for (String phase : List.of("none", "", " none\n", "nome", "deploy", "${test.phase}")) {
            assertThat(pomSettings(boundTo(plugin, phase)))
                    .describedAs("phase '%s'", phase)
                    .containsExactly(plugin + " <phase>");
        }
        for (String phase : List.of("test-compile", "test", "integration-test", " verify\n")) {
            assertThat(pomSettings(boundTo(plugin, phase))).describedAs("phase '%s'", phase).isEmpty();
        }
        assertThat(pomSettings(boundTo("maven-jar-plugin", "none"))).isEmpty();
    }

    @Test
    void whatElseTakesTestsOutOfTheBuildIsFound() throws Exception {
        assertThat(pomSettings(pom("<build><testSourceDirectory>src/other</testSourceDirectory></build>")))
                .containsExactly("build <testSourceDirectory>");
        assertThat(pomSettings(pom("<build><plugins><plugin><configuration><skip>true</skip></configuration>"
                + "</plugin></plugins></build>"))).containsExactly("a plugin without an artifactId <skip>");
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

    /** Maven drops a line only when the hash is its first character. */
    @Test
    void aCommentInMavensConfigurationIsNoSwitch() {
        assertThat(mavenSwitches("# -DskipTests\r\n#-fn\r\n-B\r\n")).isEmpty();
        assertThat(mavenSwitches("# a note\n-DskipTests\n")).containsExactly("skipTests");
        assertThat(mavenSwitches(" # -DskipTests")).containsExactly("skipTests");
        assertThat(mavenSwitches("-B # -DskipTests")).containsExactly("skipTests");
    }

    @Test
    void aPomThatBringsInOtherFilesIsRefused() {
        assertThatThrownBy(() -> pomSettings("<!DOCTYPE project [<!ENTITY e SYSTEM \"file:///other\">]>"
                + "<project>&e;</project>")).hasMessageContaining("DOCTYPE");
    }

    @Test
    void theConfigurationOfEveryMavenFolderIsRead(@TempDir Path root) throws IOException {
        List<Path> poms = List.of(write(root, "module/pom.xml"), write(root, "pom.xml"));
        List<Path> configs = List.of(write(root, ".mvn/maven.config"), write(root, "between/.mvn/jvm.config"),
                write(root, "module/.mvn/maven.config"));
        for (String elsewhere : List.of(".hidden", "target", "node_modules", "module/target", "module/node_modules")) {
            write(root, elsewhere + "/pom.xml");
            write(root, elsewhere + "/.mvn/maven.config");
        }
        write(root, ".mvn/wrapper/other.config");
        write(root, "module/app.config");

        assertThat(files(root, "pom.xml"::equals)).containsExactlyInAnyOrderElementsOf(poms);
        assertThat(mavenConfigs(root)).containsExactlyInAnyOrderElementsOf(configs);
    }

    @Test
    void anUpdateFlagIsFoundInACommentToo() {
        assertThat(updateFlags("run: ./mvnw verify -Dgraphcompose.docxFidelity=libreoffice")).isEmpty();
        for (String flag : TestProtectionGuardTest.UPDATE_FLAGS.keySet()) {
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

    private static Path write(Path root, String name) throws IOException {
        Path file = root.resolve(name);
        Files.createDirectories(file.getParent());
        return Files.writeString(file, "");
    }

    private static String boundTo(String plugin, String phase) {
        return pom("<build>" + plugins(plugin, "<executions><execution><phase>" + phase
                + "</phase></execution></executions>") + "</build>");
    }

    private static String pom(String content) {
        return "<project>" + content + "</project>";
    }

    private static String plugins(String artifactId, String content) {
        return "<plugins><plugin><artifactId>" + artifactId + "</artifactId>" + content + "</plugin></plugins>";
    }
}
