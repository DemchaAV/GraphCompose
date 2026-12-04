package com.demcha.documentation;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Guards that the GraphCompose version propagates identically to every module
 * and to the README + showcase install snippets.
 *
 * <p>This is the safety net behind the aggregator-reactor version model
 * (the root {@code pom.xml} is the reactor aggregator): the engine
 * {@code core/pom.xml} is the single version source, the aggregator bumps every
 * module in lockstep via {@code versions:set}, and the child modules inherit
 * their version rather than pinning a literal. This test fails the build the
 * moment a bump leaves any
 * module — or a copy-paste install snippet — pointing at a different version,
 * which is the drift class that previously let the benchmarks module run
 * against the previous release.
 *
 * <p>The install-snippet checks require the snippets to advertise a version that
 * a user can actually resolve. During a normal {@code -SNAPSHOT} development cycle
 * that is the latest <em>published</em> release (the topmost dated
 * {@code CHANGELOG.md} entry) — not the in-development {@code -SNAPSHOT} and not a
 * forward-looking {@code Planned} version. In the release commit itself
 * {@code cut-release.ps1} bumps the pom off {@code -SNAPSHOT} and rewrites the
 * snippets to the new release version, so once the pom carries a concrete release
 * version the snippets must equal it. See {@link #acceptableTargets()}.
 */
class VersionConsistencyGuardTest {

    private static final Path PROJECT_ROOT = RepoRoot.get();

    @Test
    void everyModuleResolvesToTheRootProjectVersion() throws Exception {
        String root = effectiveVersion(PROJECT_ROOT.resolve("core/pom.xml"));

        assertThat(effectiveVersion(PROJECT_ROOT.resolve("pom.xml")))
                .describedAs("the root aggregator pom.xml must equal the engine (core/pom.xml) version (%s)", root)
                .isEqualTo(root);
        assertThat(effectiveVersion(PROJECT_ROOT.resolve("examples/pom.xml")))
                .describedAs("examples must inherit the root version (%s)", root)
                .isEqualTo(root);
        assertThat(effectiveVersion(PROJECT_ROOT.resolve("benchmarks/pom.xml")))
                .describedAs("benchmarks must inherit the root version (%s)", root)
                .isEqualTo(root);
        assertThat(effectiveVersion(PROJECT_ROOT.resolve("bundle/pom.xml")))
                .describedAs("bundle (graph-compose-bundle) tracks the engine line and must equal the root version (%s)", root)
                .isEqualTo(root);
        assertThat(effectiveVersion(PROJECT_ROOT.resolve("render-docx/pom.xml")))
                .describedAs("render-docx (graph-compose-render-docx) tracks the engine line and must equal the root version (%s)", root)
                .isEqualTo(root);
        assertThat(effectiveVersion(PROJECT_ROOT.resolve("render-pptx/pom.xml")))
                .describedAs("render-pptx (graph-compose-render-pptx) tracks the engine line and must equal the root version (%s)", root)
                .isEqualTo(root);
        assertThat(effectiveVersion(PROJECT_ROOT.resolve("render-pdf/pom.xml")))
                .describedAs("render-pdf (graph-compose-render-pdf) tracks the engine line and must equal the root version (%s)", root)
                .isEqualTo(root);
        assertThat(effectiveVersion(PROJECT_ROOT.resolve("templates/pom.xml")))
                .describedAs("templates (graph-compose-templates) tracks the engine line and must equal the root version (%s)", root)
                .isEqualTo(root);
        assertThat(effectiveVersion(PROJECT_ROOT.resolve("testing/pom.xml")))
                .describedAs("testing (graph-compose-testing) tracks the engine line and must equal the root version (%s)", root)
                .isEqualTo(root);
        assertThat(effectiveVersion(PROJECT_ROOT.resolve("wrapper/pom.xml")))
                .describedAs("wrapper (the graph-compose compat wrapper) tracks the engine line and must equal the root version (%s)", root)
                .isEqualTo(root);
        // qa + coverage inherit their version from the aggregator, but the inherited
        // <parent><version> is a literal that must track the root — otherwise a clean
        // reactor build (no local m2 cache) cannot resolve graph-compose-build after a
        // release bump. effectiveVersion reads that inherited parent value here.
        assertThat(effectiveVersion(PROJECT_ROOT.resolve("qa/pom.xml")))
                .describedAs("qa (graph-compose-qa) inherits the root version; its <parent> version must equal the root (%s)", root)
                .isEqualTo(root);
        assertThat(effectiveVersion(PROJECT_ROOT.resolve("coverage/pom.xml")))
                .describedAs("coverage (graph-compose-coverage) inherits the root version; its <parent> version must equal the root (%s)", root)
                .isEqualTo(root);

        // NOTE: fonts/pom.xml (graph-compose-fonts) is intentionally NOT checked
        // here. It carries an independent version line (it ships on its own
        // fonts-v* tag and is bumped only when the font set changes), so it must
        // be free to diverge from the engine version.
    }

    @Test
    void bundledFontsVersionAgreesAcrossModules() throws Exception {
        // graph-compose-fonts carries an independent version line, and the
        // ${graphcompose.fonts.version} literal that pins it is repeated in every module
        // that resolves the artifact. Each copy is load-bearing: a family added in a newer
        // fonts release simply is not on the classpath of a module still pinned to the old
        // one, and the failure surfaces lazily at first use. Rather than list the modules —
        // a list that was already two short of reality — every declaring pom is discovered
        // and held to the root's value.
        assertPinAgreesAcrossEveryDeclaringModule("graphcompose.fonts.version");
    }

    @Test
    void bundledEmojiVersionAgreesAcrossModules() throws Exception {
        // graph-compose-emoji, like graph-compose-fonts, carries an independent version
        // line (emoji-v* tag). Guard the same version-literal drift the same way.
        assertPinAgreesAcrossEveryDeclaringModule("graphcompose.emoji.version");
    }

    /**
     * Holds every module pom that declares {@code property} to the root's value.
     *
     * <p>Discovering the declaring poms rather than listing them is the point: a module
     * that starts consuming the artifact gets guarded the day it does, instead of the day
     * someone remembers this test. The count is asserted too, so a discovery that quietly
     * finds nothing fails instead of passing over an empty set.</p>
     */
    private void assertPinAgreesAcrossEveryDeclaringModule(String property) throws Exception {
        String root = pinnedVersionProperty(PROJECT_ROOT.resolve("pom.xml"), property);

        List<Path> declaring;
        try (Stream<Path> modules = Files.list(PROJECT_ROOT)) {
            declaring = modules.filter(Files::isDirectory)
                    .map(module -> module.resolve("pom.xml"))
                    .filter(Files::isRegularFile)
                    .filter(pom -> declaresProperty(pom, property))
                    .sorted()
                    .toList();
        }

        assertThat(declaring)
                .describedAs("%s is declared by the root and by the modules that resolve the "
                        + "artifact; finding none means the discovery broke, not that the "
                        + "drift class went away", property)
                .isNotEmpty();

        for (Path pom : declaring) {
            assertThat(pinnedVersionProperty(pom, property))
                    .describedAs("%s in %s must match the root's (%s)",
                            property, PROJECT_ROOT.relativize(pom), root)
                    .isEqualTo(root);
        }
    }

    private static boolean declaresProperty(Path pom, String property) {
        try {
            return Files.readString(pom).contains("<" + property + ">");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    void childModulesInheritVersionInsteadOfDeclaringTheirOwn() throws Exception {
        assertThat(declaresOwnVersion(PROJECT_ROOT.resolve("examples/pom.xml")))
                .describedAs("examples/pom.xml must inherit <version> from the aggregator parent, not declare its own")
                .isFalse();
        assertThat(declaresOwnVersion(PROJECT_ROOT.resolve("benchmarks/pom.xml")))
                .describedAs("benchmarks/pom.xml must inherit <version> from the aggregator parent, not declare its own")
                .isFalse();
        assertThat(declaresOwnVersion(PROJECT_ROOT.resolve("qa/pom.xml")))
                .describedAs("qa/pom.xml must inherit <version> from the aggregator parent, not declare its own")
                .isFalse();
        assertThat(declaresOwnVersion(PROJECT_ROOT.resolve("coverage/pom.xml")))
                .describedAs("coverage/pom.xml must inherit <version> from the aggregator parent, not declare its own")
                .isFalse();
    }

    @Test
    void jacocoPluginVersionAgreesAcrossModules() throws Exception {
        // The coverage agent (which writes each module's exec) and report-aggregate
        // (which reads them) must run the same JaCoCo version — a mismatch can break
        // the exec-format read. The version is pinned as a literal in each standalone
        // module that measures coverage (engine, render-pdf, render-docx, render-pptx,
        // templates, testing) plus the aggregator that the qa + coverage children
        // inherit, so guard the seven against drift.
        String core = pinnedVersionProperty(PROJECT_ROOT.resolve("core/pom.xml"), "jacoco.plugin.version");

        assertThat(pinnedVersionProperty(PROJECT_ROOT.resolve("pom.xml"), "jacoco.plugin.version"))
                .describedAs("aggregator jacoco.plugin.version must match the engine pom's (%s)", core)
                .isEqualTo(core);
        assertThat(pinnedVersionProperty(PROJECT_ROOT.resolve("render-pdf/pom.xml"), "jacoco.plugin.version"))
                .describedAs("render-pdf jacoco.plugin.version must match the engine pom's (%s)", core)
                .isEqualTo(core);
        assertThat(pinnedVersionProperty(PROJECT_ROOT.resolve("render-docx/pom.xml"), "jacoco.plugin.version"))
                .describedAs("render-docx jacoco.plugin.version must match the engine pom's (%s)", core)
                .isEqualTo(core);
        assertThat(pinnedVersionProperty(PROJECT_ROOT.resolve("templates/pom.xml"), "jacoco.plugin.version"))
                .describedAs("templates jacoco.plugin.version must match the engine pom's (%s)", core)
                .isEqualTo(core);
        assertThat(pinnedVersionProperty(PROJECT_ROOT.resolve("render-pptx/pom.xml"), "jacoco.plugin.version"))
                .describedAs("render-pptx jacoco.plugin.version must match the engine pom's (%s)", core)
                .isEqualTo(core);
        assertThat(pinnedVersionProperty(PROJECT_ROOT.resolve("testing/pom.xml"), "jacoco.plugin.version"))
                .describedAs("testing jacoco.plugin.version must match the engine pom's (%s)", core)
                .isEqualTo(core);
    }

    /** The modules the coverage aggregate reports on: artifact id → module directory. */
    private static final Map<String, String> COVERAGE_MEASURED_MODULES = Map.of(
            "graph-compose-core", "core",
            "graph-compose-render-pdf", "render-pdf",
            "graph-compose-render-docx", "render-docx",
            "graph-compose-render-pptx", "render-pptx",
            "graph-compose-templates", "templates",
            "graph-compose-testing", "testing");

    /**
     * A module reaches the coverage aggregate through three lists in
     * {@code coverage/pom.xml} — its dependency, the classes the check unpacks, and
     * the exec it merges — and writes an exec only if its own pom runs the JaCoCo
     * agent. None of these fails when it is missing: the merge skips an exec that is
     * not there, and a module left out of every list is simply not reported, while
     * the aggregate still clears its floors. So hold each measured module to all
     * four, and the unpacked set to exactly the measured modules. Every list is read
     * from the parsed pom, so a line commented out counts as missing.
     */
    @Test
    void coverageAggregateReadsEveryMeasuredModule() throws Exception {
        Path coveragePom = PROJECT_ROOT.resolve("coverage/pom.xml");
        Element project = parse(coveragePom).getDocumentElement();

        Element unpack = executionOf(project, "maven-dependency-plugin", "unpack-measured-classes");
        Element unpackConfiguration = unpack == null ? null : directChild(unpack, "configuration");
        Element unpackIds = unpackConfiguration == null ? null : directChild(unpackConfiguration, "includeArtifactIds");
        if (unpackIds == null) {
            throw new AssertionError("coverage/pom.xml's unpack-measured-classes execution must name the "
                    + "modules whose classes it unpacks");
        }
        Set<String> unpackedIds = new LinkedHashSet<>();
        for (String id : unpackIds.getTextContent().split(",")) {
            unpackedIds.add(id.trim());
        }
        assertThat(unpackedIds)
                .describedAs("coverage/pom.xml unpacks the classes of exactly the measured modules")
                .containsExactlyInAnyOrderElementsOf(COVERAGE_MEASURED_MODULES.keySet());

        Element merge = executionOf(project, "jacoco-maven-plugin", "merge-exec");
        if (merge == null) {
            throw new AssertionError("coverage/pom.xml must keep the jacoco merge-exec execution");
        }
        Set<String> merged = new LinkedHashSet<>();
        NodeList includes = merge.getElementsByTagName("include");
        for (int i = 0; i < includes.getLength(); i++) {
            merged.add(includes.item(i).getTextContent().trim());
        }
        assertThat(merged)
                .describedAs("coverage/pom.xml's merge-exec execution must merge the qa suites' exec, "
                        + "which carries most of the cross-module coverage")
                .contains("qa/target/jacoco.exec");

        for (Map.Entry<String, String> module : COVERAGE_MEASURED_MODULES.entrySet()) {
            assertThat(declaresDependencyOn(project, module.getKey()))
                    .describedAs("coverage/pom.xml must depend on %s to report on it", module.getKey())
                    .isTrue();
            assertThat(dependencyScope(project, module.getKey()))
                    .describedAs("coverage/pom.xml must depend on %s at compile scope: report-aggregate "
                            + "does not traverse a test-scope dependency, so the published report would "
                            + "drop the module while the check still counted it", module.getKey())
                    .isIn("", "compile");
            assertThat(merged)
                    .describedAs("coverage/pom.xml's merge-exec execution must merge %s's exec", module.getKey())
                    .contains(module.getValue() + "/target/jacoco.exec");
            assertThat(runsJacocoAgent(PROJECT_ROOT.resolve(module.getValue()).resolve("pom.xml")))
                    .describedAs("%s/pom.xml must run JaCoCo's prepare-agent in its build, or its tests "
                            + "write no exec for the aggregate to merge", module.getValue())
                    .isTrue();
        }
    }

    /** The {@code <scope>} of the project's dependency on {@code artifactId}; empty when it declares none. */
    private static String dependencyScope(Element project, String artifactId) {
        Element deps = directChild(project, "dependencies");
        NodeList children = deps == null ? null : deps.getChildNodes();
        for (int i = 0; children != null && i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node.getNodeType() == Node.ELEMENT_NODE && node.getNodeName().equals("dependency")) {
                Element aid = directChild((Element) node, "artifactId");
                if (aid != null && artifactId.equals(aid.getTextContent().trim())) {
                    Element scope = directChild((Element) node, "scope");
                    return scope == null ? "" : scope.getTextContent().trim();
                }
            }
        }
        return "";
    }

    /** The execution {@code id} of the build plugin {@code artifactId}, or null when there is none. */
    private static Element executionOf(Element project, String artifactId, String id) {
        Element build = directChild(project, "build");
        Element plugins = build == null ? null : directChild(build, "plugins");
        if (plugins == null) {
            return null;
        }
        NodeList children = plugins.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node.getNodeType() != Node.ELEMENT_NODE || !node.getNodeName().equals("plugin")) {
                continue;
            }
            Element pluginId = directChild((Element) node, "artifactId");
            if (pluginId == null || !artifactId.equals(pluginId.getTextContent().trim())) {
                continue;
            }
            Element executions = directChild((Element) node, "executions");
            NodeList found = executions == null ? null : executions.getChildNodes();
            for (int e = 0; found != null && e < found.getLength(); e++) {
                Node execution = found.item(e);
                if (execution.getNodeType() == Node.ELEMENT_NODE) {
                    Element executionId = directChild((Element) execution, "id");
                    if (executionId != null && id.equals(executionId.getTextContent().trim())) {
                        return (Element) execution;
                    }
                }
            }
        }
        return null;
    }

    private static boolean runsJacocoAgent(Path pom) throws Exception {
        Element build = directChild(parse(pom).getDocumentElement(), "build");
        Element plugins = build == null ? null : directChild(build, "plugins");
        if (plugins == null) {
            return false;
        }
        NodeList children = plugins.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node.getNodeType() != Node.ELEMENT_NODE || !node.getNodeName().equals("plugin")) {
                continue;
            }
            Element artifactId = directChild((Element) node, "artifactId");
            if (artifactId == null || !"jacoco-maven-plugin".equals(artifactId.getTextContent().trim())) {
                continue;
            }
            NodeList goals = ((Element) node).getElementsByTagName("goal");
            for (int g = 0; g < goals.getLength(); g++) {
                if ("prepare-agent".equals(goals.item(g).getTextContent().trim())) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * The binary-compatibility gate runs the same japicmp plugin in every module
     * that carries a {@code japicmp} profile — a version pinned as a literal in each
     * standalone pom. Two literals of one version drift apart silently, and a
     * plugin skew here means the gated modules are judged by different
     * compatibility rules. Only the plugin version is held in lockstep: the
     * releases each module is diffed against are pinned per module, and
     * {@link #japicmpBaselinesTrackTheWorkingMajorAndTheLatestRelease} holds the
     * previous-release pins to the CHANGELOG. Every gated module is discovered, so one
     * joining the gate is held to the engine's plugin version the day it does.
     */
    @Test
    void japicmpPluginVersionAgreesAcrossGatedModules() throws Exception {
        String core = pinnedVersionProperty(PROJECT_ROOT.resolve("core/pom.xml"), "japicmp.version");

        for (String module : BinaryCompatibilityGateGuardTest.gatedModules()) {
            assertThat(pinnedVersionProperty(PROJECT_ROOT.resolve(module + "/pom.xml"), "japicmp.version"))
                    .describedAs("%s japicmp.version must match the engine pom's (%s)", module, core)
                    .isEqualTo(core);
        }
    }

    /**
     * The poms whose {@code japicmp} profile diffs against the floor of the working major
     * ({@code japicmp.baseline.floor}) and the release before the working version, under
     * the {@code japicmp.break.binary} switch. The engine pom diffs against the same two
     * releases but names its floor {@code japicmp.baseline} and always breaks the build;
     * the render-docx pom diffs against its floor alone ({@code japicmp.baseline}).
     */
    private static final List<String> TWO_BASELINE_JAPICMP_POMS =
            List.of("templates/pom.xml", "render-pdf/pom.xml", "testing/pom.xml");

    /** Every pom with a {@code japicmp.baseline.previous} pin, which must name the latest release. */
    private static final List<String> PREVIOUS_RELEASE_JAPICMP_POMS =
            List.of("core/pom.xml", "templates/pom.xml", "render-pdf/pom.xml", "testing/pom.xml");

    /**
     * The two-baseline japicmp pins name published releases, and never the one being built.
     *
     * <p>Inside a live major the floor ({@code japicmp.baseline.floor}) is that major's
     * first release and the previous pin ({@code japicmp.baseline.previous}) the newest
     * release below the working version; why the gate needs both is set out in
     * {@code docs/api-stability.md} (Binary-compatibility enforcement). The previous pin
     * only protects anything while it names the release actually published, and it is a
     * literal that {@code cut-release.ps1 -PostReleaseOnly} moves after each cut, so it is
     * derived from the CHANGELOG here rather than trusted. That reading is right on both
     * sides of a cut — on the release commit (pom {@code 2.4.0}, CHANGELOG
     * {@code ## v2.4.0 — <date>}) the newest release below 2.4.0 is still 2.3.0, which is
     * what the release must be diffed against; on the next {@code 2.4.1-SNAPSHOT} it is
     * 2.4.0, so a bump commit that forgets the pin fails here, and
     * {@code -PostReleaseOnly} runs this test before it commits.</p>
     *
     * <p>A major with no release of its own — the cycle that opens it, and its own release
     * commit — has nothing in-major to diff against. The pins then name the previous
     * major's floor and its last release, and {@code japicmp.break.binary} is
     * {@code false}: those diffs are reported rather than enforced, because a major is
     * allowed to break. All three flip back on the first post-release bump, once the new
     * major's first release is published and dated in the CHANGELOG.</p>
     *
     * <p>In both states every pin stays <em>strictly older</em> than the working version,
     * which is what stops a build from checking itself. Measured on a simulated 3.0.0 cut
     * with both pins at 3.0.0: japicmp resolved the module's own artifact and reported "No
     * incompatible changes found while checking backward compatibility of version 3.0.0
     * with the previous version 3.0.0" — from the reactor, and from a local repository the
     * release had just been installed into, alike.</p>
     */
    @Test
    void japicmpBaselinesTrackTheWorkingMajorAndTheLatestRelease() throws Exception {
        String changelog = Files.readString(PROJECT_ROOT.resolve("CHANGELOG.md"));

        for (String pom : PREVIOUS_RELEASE_JAPICMP_POMS) {
            Path path = PROJECT_ROOT.resolve(pom);
            String working = effectiveVersion(path);
            String previous = newestFinalReleaseInMajorBefore(changelog, working)
                    .or(() -> newestFinalReleaseOlderThan(changelog, working))
                    .orElseThrow(() -> new AssertionError(
                            "CHANGELOG.md names no dated final release older than " + working + ", so "
                                    + pom + " has no published release to use as a baseline"));
            assertThat(pinnedVersionProperty(path, "japicmp.baseline.previous"))
                    .describedAs("%s japicmp.baseline.previous must be %s: the newest dated CHANGELOG "
                            + "release below the working version %s — cut-release.ps1 -PostReleaseOnly "
                            + "moves it to the version just published; a stale pin leaves everything "
                            + "added in that release unprotected by the japicmp gate", pom, previous, working)
                    .isEqualTo(previous);
        }

        for (String pom : TWO_BASELINE_JAPICMP_POMS) {
            Path path = PROJECT_ROOT.resolve(pom);
            String working = effectiveVersion(path);
            Optional<String> inMajor = newestFinalReleaseInMajorBefore(changelog, working);
            String previous = inMajor.orElseGet(() -> newestFinalReleaseOlderThan(changelog, working)
                    .orElseThrow(() -> new AssertionError(
                            "CHANGELOG.md names no dated final release older than " + working + ", so "
                                    + pom + " has no published release to use as a baseline")));
            String floor = segment(previous, 0) + ".0.0";
            String breakBinary = inMajor.isPresent() ? "true" : "false";

            assertThat(pinnedVersionProperty(path, "japicmp.baseline.floor"))
                    .describedAs("%s japicmp.baseline.floor must be %s: the first release of the major "
                            + "the working version (%s) belongs to, or of the previous major while this "
                            + "one has no release of its own", pom, floor, working)
                    .isEqualTo(floor);
            assertThat(pinnedVersionProperty(path, "japicmp.break.binary"))
                    .describedAs("%s japicmp.break.binary must be %s: the gate breaks the build inside a "
                            + "major, and only reports while the major that opens has no release of its "
                            + "own to diff against", pom, breakBinary)
                    .isEqualTo(breakBinary);
        }
    }

    /** Every japicmp baseline pin, per gated pom. The DOCX pom carries a single one. */
    private static final Map<String, List<String>> JAPICMP_BASELINE_PINS = Map.of(
            "core/pom.xml", List.of("japicmp.baseline", "japicmp.baseline.previous"),
            "render-docx/pom.xml", List.of("japicmp.baseline"),
            "render-pdf/pom.xml", List.of("japicmp.baseline.floor", "japicmp.baseline.previous"),
            "templates/pom.xml", List.of("japicmp.baseline.floor", "japicmp.baseline.previous"),
            "testing/pom.xml", List.of("japicmp.baseline.floor", "japicmp.baseline.previous"));

    /**
     * No japicmp baseline names the version being built.
     *
     * <p>japicmp resolves such a pin to the artifact this build just produced — from the
     * reactor as readily as from the local repository — and reports no differences:
     * measured on a simulated 3.0.0 cut, where it announced "No incompatible changes found
     * while checking backward compatibility of version 3.0.0 with the previous version
     * 3.0.0" and passed, with the same jar as old and new archive. A gate comparing a
     * release with itself protects nothing, and nothing else in the build can tell that
     * apart from a real green, so the rule lives here rather than in a comment: in every
     * gated pom, every pin names a release strictly older than the working version.</p>
     */
    @Test
    void noJapicmpBaselineNamesTheVersionBeingBuilt() throws Exception {
        assertThat(JAPICMP_BASELINE_PINS.keySet())
                .describedAs("every module whose pom declares the japicmp profile must list its "
                        + "baseline pins here: a gated module missing from this map is free to pin "
                        + "the version being built, and japicmp then compares that release with its "
                        + "own artifact and passes")
                .containsAll(BinaryCompatibilityGateGuardTest.gatedModules().stream()
                        .map(module -> module + "/pom.xml")
                        .toList());

        for (Map.Entry<String, List<String>> pom : JAPICMP_BASELINE_PINS.entrySet()) {
            Path path = PROJECT_ROOT.resolve(pom.getKey());
            String working = releaseLineOf(effectiveVersion(path));
            for (String pin : pom.getValue()) {
                String pinned = pinnedVersionProperty(path, pin);
                assertThat(compareReleases(pinned, working))
                        .describedAs("%s %s is %s and the version being built is %s. japicmp resolves a "
                                + "baseline equal to it to this build's own artifact and reports no "
                                + "differences, so the gate would pass having compared the release with "
                                + "itself", pom.getKey(), pin, pinned, working)
                        .isNegative();
            }
        }
    }

    /**
     * The newest dated final release ({@code ## vX.Y.Z — YYYY-MM-DD}) in {@code changelog}
     * that shares {@code version}'s major and is strictly older than its {@code X.Y.Z};
     * empty when the major has none yet. Open ({@code — Planned}) and pre-release
     * ({@code -rc.N}) entries never count: neither is a published Maven Central artifact
     * a gate could resolve. Releases of an earlier major never count either — diffing
     * across a major boundary would fail the build on breaks the major is allowed to make.
     *
     * <p>String-driven so {@code ChangelogVersionParsingTest} can hold the shapes: a
     * snapshot cycle, the release commit (working version equal to the newest release),
     * the opening of a new major, and a log with nothing older.</p>
     */
    static Optional<String> newestFinalReleaseInMajorBefore(String changelog, String version) {
        String working = releaseLineOf(version);
        Matcher released = DATED_FINAL_RELEASE.matcher(changelog);
        String newest = null;
        while (released.find()) {
            String candidate = released.group(1);
            if (segment(candidate, 0).equals(segment(working, 0))
                    && compareReleases(candidate, working) < 0
                    && (newest == null || compareReleases(candidate, newest) > 0)) {
                newest = candidate;
            }
        }
        return Optional.ofNullable(newest);
    }

    /**
     * The newest dated final release in {@code changelog} strictly older than
     * {@code version}, whatever its major; empty when there is none. This is what a major
     * with no release of its own falls back to: the previous major's last release. Never
     * the working version itself, which japicmp would resolve to this build's own artifact.
     */
    static Optional<String> newestFinalReleaseOlderThan(String changelog, String version) {
        String working = releaseLineOf(version);
        Matcher released = DATED_FINAL_RELEASE.matcher(changelog);
        String newest = null;
        while (released.find()) {
            String candidate = released.group(1);
            if (compareReleases(candidate, working) < 0
                    && (newest == null || compareReleases(candidate, newest) > 0)) {
                newest = candidate;
            }
        }
        return Optional.ofNullable(newest);
    }

    /**
     * Orders two {@code X.Y.Z} release lines, comparing each segment as a number.
     *
     * <p>Compared as digit strings rather than parsed: {@code Integer.parseInt} throws
     * {@link NumberFormatException} on a segment wider than an {@code int}, which in a
     * guard would surface as a stack trace instead of the assertion message that says
     * which pin is wrong. Nothing here needs the numeric value — only the order — and
     * a longer digit string is the larger number once leading zeros are gone.</p>
     */
    private static int compareReleases(String left, String right) {
        for (int i = 0; i < 3; i++) {
            String a = segment(left, i);
            String b = segment(right, i);
            int order = a.length() != b.length()
                    ? Integer.compare(a.length(), b.length())
                    : a.compareTo(b);
            if (order != 0) {
                return order;
            }
        }
        return 0;
    }

    /** Segment {@code index} of an {@code X.Y.Z} version, leading zeros stripped. */
    private static String segment(String version, int index) {
        String[] parts = version.split("\\.");
        String part = index < parts.length ? parts[index] : "0";
        int firstSignificant = 0;
        while (firstSignificant < part.length() - 1 && part.charAt(firstSignificant) == '0') {
            firstSignificant++;
        }
        return part.substring(firstSignificant);
    }

    /**
     * The wrapper builds its javadoc jar from the engine's sources, which are
     * Lombok-annotated, so it feeds Lombok to the javadoc plugin as an additional
     * dependency. That pins a second literal of a version the engine already owns —
     * and a javadoc classpath one release behind fails with "package lombok does not
     * exist" only during a release build, which is the worst place to find out.
     */
    @Test
    void wrapperJavadocLombokVersionTracksTheEngine() throws Exception {
        String engine = pinnedVersionProperty(PROJECT_ROOT.resolve("core/pom.xml"), "lombok.version");

        assertThat(pinnedVersionProperty(PROJECT_ROOT.resolve("wrapper/pom.xml"), "lombok.version"))
                .describedAs("wrapper lombok.version feeds the javadoc plugin that documents the "
                        + "engine's sources; it must match the engine pom's (%s)", engine)
                .isEqualTo(engine);
    }

    @Test
    void graphComposeWrapperStaysAJarOverCore() throws Exception {
        Element project = parse(PROJECT_ROOT.resolve("wrapper/pom.xml")).getDocumentElement();

        // Packaging MUST stay jar (the default when <packaging> is absent). A pom
        // would force every existing graph-compose consumer to add <type>pom</type>
        // and break their build — the entire point of the wrapper is a drop-in jar.
        Element packaging = directChild(project, "packaging");
        assertThat(packaging == null ? "jar" : packaging.getTextContent().trim())
                .describedAs("wrapper/pom.xml (the graph-compose coordinate) must stay a jar, never pom — a pom would force consumers to add <type>pom</type>")
                .isEqualTo("jar");

        // And it must aggregate the engine: the dependency on graph-compose-core is
        // what makes a bare `graph-compose` bring the engine transitively.
        assertThat(declaresDependencyOn(project, "graph-compose-core"))
                .describedAs("wrapper/pom.xml must depend on graph-compose-core so `graph-compose` still brings the engine")
                .isTrue();
    }

    @Test
    void benchmarksDependencyDerivesVersionAndIsNotHardcoded() throws IOException {
        String pom = Files.readString(PROJECT_ROOT.resolve("benchmarks/pom.xml"));

        assertThat(pom)
                .describedAs("benchmarks graphcompose.version must derive from ${project.version}")
                .contains("<graphcompose.version>${project.version}</graphcompose.version>");
        assertThat(Pattern.compile("<graphcompose\\.version>\\s*\\d").matcher(pom).find())
                .describedAs("benchmarks must not hardcode a numeric graphcompose.version — that is the original drift source")
                .isFalse();
    }

    /**
     * The README hero banner reads its version pill from the filtered examples
     * {@code banner.properties}; its {@code version} line must be the Maven
     * {@code @project.version@} token so the rendered hero always carries the
     * release version instead of a hand-bumped literal (the drift that left the
     * banner reading v1.8.0 while the repo was on v1.9.0). {@code cut-release.ps1}
     * re-renders the banner on release, and this fails the verify gate the moment
     * the source is hardcoded again.
     */
    @Test
    void readmeBannerVersionDerivesFromProjectVersion() throws Exception {
        String props = Files.readString(
                PROJECT_ROOT.resolve("examples/src/main/resources/banner.properties"));

        assertThat(Pattern.compile("(?m)^\\s*version\\s*=\\s*@project\\.version@\\s*$").matcher(props).find())
                .describedAs("examples/src/main/resources/banner.properties must source the hero version from @project.version@, not a literal")
                .isTrue();
        assertThat(Pattern.compile("(?m)^\\s*version\\s*=\\s*v?\\d").matcher(props).find())
                .describedAs("banner.properties must not hardcode a numeric version — that reintroduces the stale-hero drift")
                .isFalse();
    }

    /**
     * The README release-status block advertises a version that exists.
     *
     * <p>It used to be a hand-edit no test covered, and the release script demanded it
     * already name the version being cut — so between releases {@code develop} carried
     * an unpublished version as "latest stable" behind a tag URL that 404s. The script
     * rewrites the block now; this pins the result, and pins the link to the text so a
     * half-updated block cannot pass.</p>
     */
    @Test
    void readmeReleaseStatusNamesAPublishedVersion() throws Exception {
        Set<String> targets = acceptableTargets();
        String readme = Files.readString(PROJECT_ROOT.resolve("README.md"));

        Matcher stable = Pattern.compile(
                        "\\*\\*Latest stable\\*\\*:\\s*\\[v(\\d+\\.\\d+\\.\\d+)]\\(([^)]+)\\)")
                .matcher(readme);
        assertThat(stable.find())
                .describedAs("README must carry a '**Latest stable**: [vX.Y.Z](…)' release-status "
                        + "line — cut-release.ps1 rewrites it during the cut and aborts without it")
                .isTrue();

        assertThat(stable.group(1))
                .describedAs("README 'Latest stable' must name a published release, not the one "
                        + "in development: its tag page does not exist until the cut (one of %s)", targets)
                .isIn(targets);
        assertThat(stable.group(2))
                .describedAs("the 'Latest stable' link must point at the tag it names, or the badge "
                        + "sends readers to a different release than the text claims")
                .endsWith("/releases/tag/v" + stable.group(1));
    }

    /**
     * The open {@code CHANGELOG.md} entry and the in-development pom version name the
     * same release line.
     *
     * <p>The post-release step opens the next line by incrementing the patch
     * unconditionally, so a GA of {@code X.Y.Z} always leaves the train on
     * {@code X.Y.(Z+1)-SNAPSHOT}. When the next release turns out to be a minor, the
     * poms and the CHANGELOG name different releases for the rest of the cycle, and an
     * {@code @since} tag written meanwhile has two answers to choose between. It is a
     * public API contract, so whichever the author picks outlives the cycle: the last
     * time these two disagreed, tags were written against both — most against the
     * CHANGELOG heading, the rest against the previous release, and the latter had to
     * be retagged when the line was corrected.</p>
     *
     * <p>What this pins is that correction. The real next version is recorded in the
     * CHANGELOG heading first, because that is where the cycle's opening entry goes;
     * from that commit on, the build stays red until the poms name the same line. What
     * it cannot catch is a heading and a pom that are wrong <em>together</em> — both
     * states are internally consistent, and nothing in the tree distinguishes them.</p>
     *
     * <p>Having no open entry at all passes. The post-release bump writes no heading and
     * runs this test as its own gate before committing, so requiring one here would fail
     * the very commit that opens the window. The entry arrives with the cycle's first
     * CHANGELOG addition and is held from then on.</p>
     */
    @Test
    void theOpenChangelogEntryNamesTheVersionUnderDevelopment() throws Exception {
        String changelog = Files.readString(PROJECT_ROOT.resolve("CHANGELOG.md"));
        String pomVersion = effectiveVersion(PROJECT_ROOT.resolve("core/pom.xml"));

        assertThat(versionDriftProblem(changelog, pomVersion))
                .describedAs("the CHANGELOG entry left open and the working pom version must name the "
                        + "same release, or an @since written this cycle has two answers to pick from")
                .isNull();
    }

    /**
     * The root README's install snippets advertise the version a reader can resolve.
     *
     * <p>The {@code graph-compose} Maven and Gradle snippets have to be there, and so does
     * every other GraphCompose coordinate the page tells a reader to add. v2.4.0 shipped a
     * README whose {@code graph-compose-testing} snippet still read 2.3.0 beside
     * {@code graph-compose} 2.4.0: this check and the release script's bump both matched
     * the bare {@code graph-compose} coordinate alone, and the train is only a
     * tested-compatible set when every module carries the same version. A companion
     * coordinate (fonts, emoji) is held to its own pom, as it is under {@code docs/}.</p>
     */
    @Test
    void readmeInstallSnippetsMatchTheProjectVersion() throws Exception {
        Set<String> targets = acceptableTargets();
        String readme = Files.readString(PROJECT_ROOT.resolve("README.md"));

        String mavenSnippetVersion = firstMatchingGroup(readme, INSTALL_SNIPPET_PATTERNS_README_MAVEN);
        String gradleSnippetVersion = firstMatchingGroup(readme, INSTALL_SNIPPET_PATTERNS_README_GRADLE);

        assertThat(mavenSnippetVersion)
                .describedAs("README Maven install snippet must reference the latest published release, or the release version in a release commit (one of %s)", targets)
                .isIn(targets);
        assertThat(gradleSnippetVersion)
                .describedAs("README Gradle install snippet must reference the latest published release, or the release version in a release commit (one of %s)", targets)
                .isIn(targets);
        assertThat(driftIn(coordinatesIn("README.md", readme), targets))
                .describedAs("every GraphCompose install coordinate in README.md must advertise the version a "
                        + "reader can resolve beside graph-compose, not only graph-compose itself")
                .isEmpty();
    }

    /**
     * The GitHub Pages showcase ({@code web/index.html}) states the version in spots that do
     * not inherit from the pom: the {@code release-context} block the page itself reads, the
     * JSON-LD a crawler reads, and the badge and install snippets a visitor reads. Without
     * this guard they drift silently — they once sat at v1.6.1 while the library shipped
     * v1.6.4. {@code cut-release.ps1} moves them together on a release; this fails the verify
     * gate if any lags behind.
     *
     * <p>Every occurrence is checked, not the first. A page carrying two install snippets
     * passes a first-match check with the second one a release behind, which is the shape
     * that shipped in the root README at v2.4.0.</p>
     */
    @Test
    void showcaseSiteVersionMatchesTheProjectVersion() throws Exception {
        Set<String> targets = acceptableTargets();
        String site = Files.readString(PROJECT_ROOT.resolve("web/index.html"));

        everyVersionIn(site, "\"stableVersion\":\\s*\"v?([0-9][^\"]*)\"", targets,
                "the release context's stableVersion");
        everyVersionIn(site, "\"releaseTag\":\\s*\"v?([0-9][^\"]*)\"", targets,
                "the release context's releaseTag");
        everyVersionIn(site, "\"softwareVersion\":\\s*\"v?([0-9][^\"]*)\"", targets,
                "the JSON-LD softwareVersion");
        everyVersionIn(site, "central\\.sonatype\\.com/artifact/io\\.github\\.demchaav/graph-compose/v?([0-9][^\"]*)",
                targets, "the Maven Central downloadUrl");
        // Match up to the delimiter (space before `&middot;`) rather than digits-and-dots
        // only, so a pre-release version like 2.0.0-rc.1 is captured too.
        everyVersionIn(site, "v([0-9][^\\s&]*)\\s*&middot;\\s*MIT", targets, "the hero version badge");
        everyVersionIn(site, "&lt;artifactId&gt;graph-compose&lt;/artifactId&gt;\\s*&lt;version&gt;v?([0-9][^&]*)&lt;/version&gt;",
                targets, "the Maven install snippet");
        everyVersionIn(site, "io\\.github\\.demchaav:graph-compose:v?([0-9][^')]*)", targets,
                "the Gradle install snippet");
    }

    /**
     * Holds every occurrence of one version-bearing shape to the release, and fails when the
     * shape has vanished: a pattern matching nothing is a spot no longer being checked, which
     * from the outside reads exactly like a spot that is correct.
     */
    private static void everyVersionIn(String site, String regex, Set<String> targets, String what) {
        Matcher matcher = Pattern.compile(regex).matcher(site);
        int found = 0;
        while (matcher.find()) {
            found++;
            assertThat(matcher.group(1))
                    .describedAs("%s in web/index.html (occurrence %d) must equal the latest published "
                            + "release, or the release version in a release commit (one of %s)",
                            what, found, targets)
                    .isIn(targets);
        }
        assertThat(found)
                .describedAs("web/index.html no longer carries %s in the shape this guard reads (/%s/), so "
                        + "the version shown there is not being checked at all", what, regex)
                .isGreaterThan(0);
    }

    /**
     * Every train module's README carries a copy-paste install snippet (Maven +
     * Gradle) for its own artifact. {@code cut-release.ps1} bumps them in the
     * release commit; this fails the verify gate if any snippet lags the pom —
     * the drift class where a browsed module README advertises the previous
     * release's coordinate.
     */
    @Test
    void moduleReadmeInstallSnippetsMatchTheProjectVersion() throws Exception {
        Set<String> targets = acceptableTargets();
        Map<String, String> trainReadmes = new LinkedHashMap<>();
        trainReadmes.put("core/README.md", "graph-compose-core");
        trainReadmes.put("render-pdf/README.md", "graph-compose-render-pdf");
        trainReadmes.put("render-docx/README.md", "graph-compose-render-docx");
        trainReadmes.put("render-pptx/README.md", "graph-compose-render-pptx");
        trainReadmes.put("templates/README.md", "graph-compose-templates");
        trainReadmes.put("testing/README.md", "graph-compose-testing");
        trainReadmes.put("wrapper/README.md", "graph-compose");
        trainReadmes.put("bundle/README.md", "graph-compose-bundle");

        for (Map.Entry<String, String> module : trainReadmes.entrySet()) {
            String readme = Files.readString(PROJECT_ROOT.resolve(module.getKey()));
            String artifact = Pattern.quote(module.getValue());
            assertThat(firstGroup(readme, "<artifactId>" + artifact + "</artifactId>\\s*<version>v?([0-9][^<]*)</version>"))
                    .describedAs("%s Maven install snippet must equal the latest published release, or the release version in a release commit (one of %s)", module.getKey(), targets)
                    .isIn(targets);
            assertThat(firstGroup(readme, "io\\.github\\.demchaav:" + artifact + ":v?([0-9][\\w.\\-]*)"))
                    .describedAs("%s Gradle install snippet must equal the latest published release, or the release version in a release commit (one of %s)", module.getKey(), targets)
                    .isIn(targets);
        }
    }

    /**
     * fonts/emoji carry independent version lines, so their README snippets are
     * checked against their own pom versions — never the engine train's.
     */
    @Test
    void companionReadmeInstallSnippetsMatchTheirPomVersions() throws Exception {
        for (String module : new String[] {"fonts", "emoji"}) {
            String own = effectiveVersion(PROJECT_ROOT.resolve(module + "/pom.xml"));
            String readme = Files.readString(PROJECT_ROOT.resolve(module + "/README.md"));
            String artifact = Pattern.quote("graph-compose-" + module);
            assertThat(firstGroup(readme, "<artifactId>" + artifact + "</artifactId>\\s*<version>v?([0-9][^<]*)</version>"))
                    .describedAs("%s/README.md Maven install snippet must equal the module's own pom version (%s)", module, own)
                    .isEqualTo(own);
            assertThat(firstGroup(readme, "io\\.github\\.demchaav:" + artifact + ":v?([0-9][\\w.\\-]*)"))
                    .describedAs("%s/README.md Gradle install snippet must equal the module's own pom version (%s)", module, own)
                    .isEqualTo(own);
        }
    }

    /**
     * Install snippets published under {@code docs/} advertise a version a reader
     * can resolve.
     *
     * <p>The root README, the module READMEs and the showcase site were already
     * pinned; the docs tree was not, and that is where a backend coordinate sat a
     * minor behind everything else — a reader who opened the troubleshooting page
     * because a session would not start was handed a {@code graph-compose-render-pdf}
     * one minor older than the engine they were running.</p>
     *
     * <p>Historical trees are excluded by <em>path prefix</em> rather than by a
     * file allowlist: migration guides, archived pages and shipped roadmaps pin an
     * old version on purpose, and a new one of those is covered the day it is
     * written instead of the day someone remembers to extend a list.</p>
     */
    @Test
    void documentationInstallSnippetsMatchTheProjectVersion() throws Exception {
        Set<String> trainTargets = acceptableTargets();
        List<DocCoordinate> coordinates = documentationCoordinates();
        List<String> drift = driftIn(coordinates, trainTargets);

        assertThat(coordinates)
                .describedAs("no versioned install coordinate found under docs/ — this guard would cover nothing")
                .isNotEmpty();
        assertThat(drift)
                .describedAs("every versioned install snippet under docs/ must advertise the version a reader can resolve today")
                .isEmpty();
    }

    /**
     * Every documentation page carrying a train install snippet is both bumped and
     * staged by {@code cut-release.ps1}.
     *
     * <p>{@link #documentationInstallSnippetsMatchTheProjectVersion()} catches a stale
     * snippet, but only once it is already stale — one release after the page was
     * added. This closes the gap at the source: the script rewrites a hand-maintained
     * list of pages, and a page that carries a snippet without being on that list
     * silently keeps the previous version through every future cut. Both halves are
     * required, because bumping a file the commit never stages leaves the release tag
     * carrying the old text and the working tree carrying the new.</p>
     */
    @Test
    void documentationPagesWithInstallSnippetsAreBumpedByTheReleaseScript() throws Exception {
        Set<String> pagesWithSnippets = new LinkedHashSet<>();
        for (DocCoordinate coordinate : documentationCoordinates()) {
            // A companion snippet rides its own release line, so an engine cut must
            // never touch the page on its account.
            if (!isCompanionArtifact(coordinate.artifact())) {
                pagesWithSnippets.add(coordinate.page());
            }
        }
        String script = Files.readString(PROJECT_ROOT.resolve("scripts/cut-release.ps1"));

        List<Set<String>> lists = docPageLists(script);
        assertThat(lists)
                .describedAs("cut-release.ps1 must declare a `foreach ($docPage in @(...))` list where it "
                        + "bumps the pages and another where it stages them")
                .hasSize(2);

        for (String page : pagesWithSnippets) {
            assertThat(lists.get(0))
                    .describedAs("%s carries a train install snippet, so cut-release.ps1 must bump it", page)
                    .contains(page);
            assertThat(lists.get(1))
                    .describedAs("%s is bumped by cut-release.ps1, so the release commit must stage it", page)
                    .contains(page);
        }
    }

    /** One versioned GraphCompose coordinate found in a documentation page. */
    private record DocCoordinate(String page, int line, String artifact, String version) {
    }

    /**
     * Every versioned GraphCompose coordinate under {@code docs/}, skipping the trees
     * that pin an old version on purpose. Both documentation guards read this.
     */
    private static List<DocCoordinate> documentationCoordinates() throws IOException {
        Path docs = PROJECT_ROOT.resolve("docs");
        List<DocCoordinate> found = new ArrayList<>();
        List<Path> pages;
        try (Stream<Path> tree = Files.walk(docs)) {
            pages = tree.filter(Files::isRegularFile)
                    .filter(page -> page.getFileName().toString().endsWith(".md"))
                    .filter(page -> !pinsAnOldVersionOnPurpose(docs.relativize(page)))
                    .sorted()
                    .toList();
        }
        for (Path page : pages) {
            String text = Files.readString(page);
            String name = PROJECT_ROOT.relativize(page).toString().replace('\\', '/');
            found.addAll(coordinatesIn(name, text));
        }
        return found;
    }

    /** Every versioned GraphCompose coordinate in one page, Maven form first, then Gradle. */
    private static List<DocCoordinate> coordinatesIn(String page, String text) {
        List<DocCoordinate> found = new ArrayList<>();
        for (Pattern pattern : List.of(DOCS_MAVEN_COORDINATE, DOCS_GRADLE_COORDINATE)) {
            Matcher coordinate = pattern.matcher(text);
            while (coordinate.find()) {
                found.add(new DocCoordinate(page, lineOf(text, coordinate.start()),
                        coordinate.group(1), coordinate.group(2).trim()));
            }
        }
        return found;
    }

    /**
     * The coordinates that advertise a version a reader cannot resolve beside the rest of
     * the train: a train artifact off {@code trainTargets}, or a companion off its own pom.
     */
    private List<String> driftIn(List<DocCoordinate> coordinates, Set<String> trainTargets) throws Exception {
        List<String> drift = new ArrayList<>();
        for (DocCoordinate coordinate : coordinates) {
            Set<String> expected = expectedVersionsFor(coordinate.artifact(), trainTargets);
            if (!expected.contains(coordinate.version())) {
                drift.add("%s:%d %s advertises %s, expected one of %s".formatted(
                        coordinate.page(), coordinate.line(), coordinate.artifact(), coordinate.version(), expected));
            }
        }
        return drift;
    }

    /** The {@code $docPage} lists in {@code cut-release.ps1}, in source order: bump first, staging second. */
    private static List<Set<String>> docPageLists(String script) {
        List<Set<String>> lists = new ArrayList<>();
        Matcher loop = Pattern.compile("foreach \\(\\$docPage in @\\(([^)]*)\\)\\)").matcher(script);
        while (loop.find()) {
            Set<String> paths = new LinkedHashSet<>();
            Matcher quoted = Pattern.compile("'([^']+)'").matcher(loop.group(1));
            while (quoted.find()) {
                paths.add(quoted.group(1));
            }
            lists.add(paths);
        }
        return lists;
    }

    /** Historical doc trees, which pin an old version deliberately. Relative to {@code docs/}. */
    private static final String[] DOCS_PINNED_ON_PURPOSE = {
            "archive/", "roadmaps/", "migration/", "private/", "templates/v1-classic/"
    };

    private static final Pattern DOCS_MAVEN_COORDINATE = Pattern.compile(
            "<artifactId>(graph-compose[\\w-]*)</artifactId>\\s*<version>v?([0-9][^<]*)</version>");
    private static final Pattern DOCS_GRADLE_COORDINATE = Pattern.compile(
            "io\\.github\\.demchaav:(graph-compose[\\w-]*):v?([0-9][\\w.\\-]*)");

    private static boolean pinsAnOldVersionOnPurpose(Path relativeToDocs) {
        String path = relativeToDocs.toString().replace('\\', '/');
        for (String prefix : DOCS_PINNED_ON_PURPOSE) {
            if (path.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /**
     * fonts and emoji carry independent version lines (their own {@code fonts-v*} /
     * {@code emoji-v*} tags), so a docs snippet naming one of them is checked
     * against that module's own pom — never the engine train's target set.
     */
    private Set<String> expectedVersionsFor(String artifact, Set<String> trainTargets) throws Exception {
        if (isCompanionArtifact(artifact)) {
            String module = artifact.substring("graph-compose-".length());
            return Set.of(effectiveVersion(PROJECT_ROOT.resolve(module + "/pom.xml")));
        }
        return trainTargets;
    }

    private static boolean isCompanionArtifact(String artifact) {
        return artifact.equals("graph-compose-fonts") || artifact.equals("graph-compose-emoji");
    }

    private static int lineOf(String text, int offset) {
        int line = 1;
        for (int i = 0; i < offset; i++) {
            if (text.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
    }

    // ── Install-snippet patterns ────────────────────────────────────
    // Each install snippet check tries the Maven Central format first
    // (canonical from v1.6.6 onwards) and falls back to the legacy
    // JitPack format (kept resolvable for v1.6.5-and-earlier pinned
    // consumers and possibly still present during the migration
    // window). The first regex with a match wins.

    private static final String[] INSTALL_SNIPPET_PATTERNS_README_MAVEN = {
            "<artifactId>graph-compose</artifactId>\\s*<version>v?([0-9][^<]*)</version>",
            "<artifactId>graphcompose</artifactId>\\s*<version>v?([0-9][^<]*)</version>",
            "<artifactId>GraphCompose</artifactId>\\s*<version>v?([0-9][^<]*)</version>"
    };
    private static final String[] INSTALL_SNIPPET_PATTERNS_README_GRADLE = {
            "io\\.github\\.demchaav:graph-compose:v?([0-9][^\")]*)",
            "io\\.github\\.demchaav:graphcompose:v?([0-9][^\")]*)",
            "GraphCompose:v?([0-9][^\")]*)"
    };

    /**
     * The roadmap's "current stable" section names a release that exists.
     *
     * <p>The README's release-status line is rewritten by {@code cut-release.ps1}, so it
     * cannot drift. The roadmap's went unowned until this guard arrived: it kept calling
     * 2.1.0 the current stable line after 2.1.1 shipped, which is the first thing a
     * reader checks when deciding whether the project is maintained. The section is the
     * one place in the file that makes a claim about *now*; everything below it is
     * per-release history and is left alone.</p>
     *
     * <p>Pinned to a published version rather than to the latest one, because between a
     * GA and the next cut the pom already names the version under development while the
     * roadmap correctly still names the shipped one.</p>
     *
     * <p>The heading is checked against the version for a reason this guard learned the
     * hard way: on its own, the version check passes {@code ## Current stable — 2.1}
     * standing above {@code **2.2.0** is the current release}, which is precisely what a
     * one-token rewrite of this section produces when a cut crosses a release line. The
     * script now refuses that cut ({@code Update-RoadmapCurrentStable}); this half holds
     * the same line against a hand edit.</p>
     */
    @Test
    void roadmapCurrentStableSectionNamesAPublishedVersion() throws Exception {
        Set<String> targets = acceptableTargets();
        String roadmap = Files.readString(PROJECT_ROOT.resolve("ROADMAP.md"));

        int section = roadmap.indexOf("## Current stable");
        assertThat(section)
                .describedAs("ROADMAP.md must carry a '## Current stable' section — it is "
                        + "where a reader looks first to see which release is live")
                .isNotNegative();
        int nextSection = roadmap.indexOf("\n## ", section + 1);
        String body = nextSection < 0 ? roadmap.substring(section) : roadmap.substring(section, nextSection);

        Matcher named = Pattern.compile("\\*\\*(\\d+\\.\\d+\\.\\d+)\\*\\*").matcher(body);
        assertThat(named.find())
                .describedAs("the 'Current stable' section must name the live release in bold, "
                        + "so this guard and a reader are reading the same claim; section was:%n%s",
                        body)
                .isTrue();
        assertThat(named.group(1))
                .describedAs("ROADMAP.md calls %s the current release, but the published "
                        + "releases are %s — the roadmap is the page that says whether this "
                        + "project is alive, and it named a superseded version for a whole "
                        + "release", named.group(1), targets)
                .isIn(targets);

        // The heading carries the release LINE and the body the exact release. Checking
        // only the version leaves the two free to disagree: "## Current stable — 2.1"
        // above "**2.2.0** is the current release" passes a version check, reads as a
        // contradiction, and is exactly what a one-token rewrite of this section
        // produces when the cut crosses a line.
        Matcher heading = Pattern.compile("##\\s+Current stable\\s*[—-]\\s*(\\d+\\.\\d+)").matcher(body);
        assertThat(heading.find())
                .describedAs("the 'Current stable' heading must name the release line, as "
                        + "'## Current stable — X.Y'; section was:%n%s", body)
                .isTrue();
        String version = named.group(1);
        assertThat(heading.group(1))
                .describedAs("the 'Current stable' heading says line %s while the section "
                        + "names %s — one of the two is describing the wrong release, and a "
                        + "reader has no way to tell which", heading.group(1), version)
                .isEqualTo(version.substring(0, version.lastIndexOf('.')));
    }

    /**
     * A prepared {@code ## Upcoming — X.Y} section describes the line under development.
     *
     * <p>This is how the next release line is staged. "Current stable" must keep naming
     * what is published — the guard above holds it there — so the prose for a line that
     * has not shipped waits in its own section, and {@code cut-release.ps1} promotes it
     * during the cut. Without that, preparing a minor was impossible: committing the new
     * version into "Current stable" failed this suite, editing it uncommitted failed the
     * cut's clean-tree check, and preparing nothing failed the cut after every pom had
     * already been rewritten.</p>
     *
     * <p>What can rot is the section itself — left behind after its release ships, or
     * naming a line nobody is working toward, it becomes the same false claim about
     * "next" that the stale roadmap was about "now". So when one exists it must name the
     * line the poms are on, and that line must be ahead of the published one.</p>
     *
     * <p>Absent is the normal state and passes: most of a cycle has nothing staged.</p>
     */
    @Test
    void aPreparedUpcomingSectionNamesTheLineUnderDevelopment() throws Exception {
        String roadmap = Files.readString(PROJECT_ROOT.resolve("ROADMAP.md"));
        Matcher upcoming = Pattern.compile("##\\s+Upcoming\\s*[—-]\\s*(\\d+\\.\\d+)").matcher(roadmap);
        if (!upcoming.find()) {
            return;
        }

        String pom = effectiveVersion(PROJECT_ROOT.resolve("core/pom.xml"));
        String pomLine = pom.replaceAll("^(\\d+\\.\\d+)\\..*$", "$1");
        assertThat(upcoming.group(1))
                .describedAs("ROADMAP.md stages an '## Upcoming — %s' section while the poms "
                        + "are on %s. A staged section names the line being worked toward, "
                        + "so it is either stale — left behind by the release that shipped "
                        + "it — or promising a line nothing is building", upcoming.group(1), pom)
                .isEqualTo(pomLine);

        Matcher current = Pattern.compile("##\\s+Current stable\\s*[—-]\\s*(\\d+\\.\\d+)").matcher(roadmap);
        assertThat(current.find())
                .describedAs("ROADMAP.md must carry a '## Current stable — X.Y' heading")
                .isTrue();
        assertThat(upcoming.group(1))
                .describedAs("the staged line (%s) must differ from the published one (%s) — "
                        + "the same line in both sections means the release already shipped "
                        + "and the staged copy was never promoted",
                        upcoming.group(1), current.group(1))
                .isNotEqualTo(current.group(1));

        // The heading says which line is staged; the body is what the cut promotes into
        // "Current stable". A section with no bolded version promotes to a section that
        // names no release — the version substitution finds nothing to replace and
        // silently does nothing — so the same contract the script checks in Step 0 is
        // held here, where a maintainer staging the section sees it first.
        int start = roadmap.indexOf(upcoming.group());
        int next = roadmap.indexOf("\n## ", start + 1);
        String body = next < 0 ? roadmap.substring(start) : roadmap.substring(start, next);

        Matcher staged = Pattern.compile("\\*\\*(\\d+\\.\\d+\\.\\d+)\\*\\*").matcher(body);
        assertThat(staged.find())
                .describedAs("the staged '## Upcoming — %s' section names no release in bold. "
                        + "The cut promotes this body verbatim, so it would produce a "
                        + "'Current stable' section naming no version at all; section was:%n%s",
                        upcoming.group(1), body)
                .isTrue();
        String stagedVersion = staged.group(1);
        assertThat(stagedVersion.substring(0, stagedVersion.lastIndexOf('.')))
                .describedAs("the staged section is headed %s but names **%s** — the heading "
                        + "and the release it stages must agree, or the promotion writes one "
                        + "of them wrong", upcoming.group(1), stagedVersion)
                .isEqualTo(upcoming.group(1));
    }

    /**
     * Returns the set of versions an install snippet may legitimately advertise.
     *
     * <p>Only a <strong>final</strong> release ({@code X.Y.Z}, no suffix) lands on Maven
     * Central, so only then must the snippets equal the pom version. For any non-final
     * working version — a normal {@code -SNAPSHOT} development cycle, or a pre-release
     * ({@code X.Y.Z-rc.N} / {@code -alpha} / {@code -beta}), which the publish workflow
     * never ships to Central — the snippets must stay on the <strong>latest published
     * release</strong>, the version a user can actually resolve today, never the
     * in-development or unpublished pre-release version. In the release commit itself
     * {@code cut-release.ps1} bumps the pom to the final release version and rewrites the
     * snippets to match, so once the pom is a concrete final version the two must agree.</p>
     */
    private Set<String> acceptableTargets() throws Exception {
        String pomVersion = effectiveVersion(PROJECT_ROOT.resolve("core/pom.xml"));
        if (pomVersion.matches("\\d+\\.\\d+\\.\\d+")) {
            return Set.of(pomVersion);
        }
        return Set.of(latestPublishedRelease());
    }

    /**
     * The latest published release: the topmost dated {@code CHANGELOG.md} entry
     * ({@code ## vX.Y.Z — YYYY-MM-DD}). {@code find()} returns the newest such
     * entry; a {@code — Planned} entry is skipped because it carries no date.
     */
    private String latestPublishedRelease() throws Exception {
        String changelog = Files.readString(PROJECT_ROOT.resolve("CHANGELOG.md"));
        Matcher released = DATED_FINAL_RELEASE.matcher(changelog);
        assertThat(released.find())
                .describedAs("CHANGELOG.md must contain a dated final release entry (## vX.Y.Z — YYYY-MM-DD) to anchor the install snippets")
                .isTrue();
        return released.group(1);
    }

    /**
     * A dated final release entry, {@code ## vX.Y.Z — YYYY-MM-DD}. Only a FINAL semver
     * header counts as published on Maven Central. A dated pre-release header
     * ({@code ## vX.Y.Z-rc.N — …}) must NOT be treated as a published version —
     * pre-releases never ship to Central — so the version group is anchored to
     * {@code X.Y.Z} with no suffix.
     */
    private static final Pattern DATED_FINAL_RELEASE = Pattern.compile(
            "^## v(\\d+\\.\\d+\\.\\d+)\\s*[\\u2014\\-]\\s*\\d{4}-\\d{2}-\\d{2}", Pattern.MULTILINE);

    /**
     * One {@code ## vX.Y.Z — <marker>} entry: the release line it names, and whatever
     * follows the version on that line — a date once shipped, anything else while open.
     */
    record ChangelogEntry(String version, String remainder) {

        /**
         * Shipped. The shape the release script itself accepts as dated, separator
         * included — a version is not read as released on the strength of a stray date
         * further along the line.
         */
        boolean isDated() {
            return remainder.matches("[ \\t]*[\\u2014\\-][ \\t]*\\d{4}-\\d{2}-\\d{2}\\b.*");
        }

        /**
         * Open <em>and</em> in the one form the cut can date: {@code cut-release.ps1}
         * replaces the literal {@code "## vX.Y.Z — Planned"}, em dash and all, so an
         * ASCII hyphen is as invisible to it as another word would be.
         */
        boolean isDatableByTheCut() {
            return remainder.matches("[ \\t]*\\u2014[ \\t]*Planned\\b.*");
        }

        String heading() {
            return "## v" + version + remainder;
        }
    }

    /**
     * Every {@code ## vX.Y.Z} entry in {@code changelog}, in file order.
     *
     * <p>Deliberately drivable from a string rather than reading the file: an entry this
     * stops recognising is one {@link #versionDriftProblem} cannot compare, and a guard
     * that compares nothing is green forever without having failed once.
     * {@code ChangelogVersionParsingTest} holds the shapes it must keep seeing.</p>
     */
    static List<ChangelogEntry> changelogEntriesIn(String changelog) {
        Matcher heading = CHANGELOG_ENTRY.matcher(changelog);
        List<ChangelogEntry> entries = new ArrayList<>();
        while (heading.find()) {
            // stripTrailing, not trim: the leading run carries the separator, which is
            // the part the cut matches on — and it also drops the CR of a CRLF file,
            // which would otherwise defeat every `.*` in the shape checks below.
            entries.add(new ChangelogEntry(heading.group(1), heading.group(2).stripTrailing()));
        }
        return entries;
    }

    /**
     * A released-or-open entry: {@code ## v} then a version, then the rest of the line.
     *
     * <p>The version carries its pre-release qualifier. Stopping at {@code X.Y.Z} would
     * read {@code ## v2.2.0-rc.1 — 2026-09-01} as version {@code 2.2.0} whose line
     * begins {@code rc.1}, which is neither dated nor open in any useful sense — a
     * shipped pre-release would be counted as a second open entry and hold the build
     * red. Twenty-nine {@code ## v1.5.0-beta.N} headings exist in this repository's
     * history.</p>
     */
    private static final Pattern CHANGELOG_ENTRY = Pattern.compile(
            "^## v(\\d+\\.\\d+\\.\\d+(?:-[0-9A-Za-z.]+)?)([^\\n]*)$", Pattern.MULTILINE);

    /** Any {@code ##}-level heading — exactly two hashes, at the start of a line. */
    private static final Pattern SECTION_HEADING =
            Pattern.compile("^##(?!#)[^\\n]*$", Pattern.MULTILINE);

    /**
     * What is wrong between the open {@code CHANGELOG.md} entry and {@code pomVersion},
     * or {@code null} when the two agree — pure, so the red paths can be driven from
     * strings instead of only ever being observed on the repository's own files.
     *
     * <p>An entry counts as open because it carries no <em>date</em>, never because of
     * the word after the version. Recognising one spelling and skipping the others is
     * how this check would go quiet for a whole development line rather than fail: the
     * 2.1.0 line was opened as {@code — in progress} and stayed that way for 31 commits
     * while the poms named a different release, which is precisely the drift this
     * exists to catch. For the same reason a {@code ##} heading it cannot read at all is
     * reported rather than skipped — silence and success must not look alike.</p>
     *
     * <p>The drift is reported before the wording, because the release the two sources
     * disagree about is the finding; the wording is a smaller, separate problem.</p>
     *
     * <p>Two limits are deliberate, and both look like weaknesses worth "fixing" until
     * you know why they are there:</p>
     *
     * <ul>
     *   <li>A heading whose level is mistyped ({@code ### v2.2.0 — Planned}) or which is
     *       indented stays invisible. Neither has occurred here, and matching them means
     *       recognising headings the format does not produce. If one ever does appear the
     *       symptom is a silently green check, so the repair is to widen the
     *       topmost-heading test above — not the entry pattern, which would start reading
     *       subsection headings as releases.</li>
     *   <li>An entry and a pom that were wrong <em>together</em> from the start cannot be
     *       caught. That is the v2.0.1 shape: both internally consistent, nothing in the
     *       tree to tell them apart, and no amount of cross-checking these two sources
     *       recovers a third opinion neither of them holds. What is catchable is one of
     *       them being corrected without the other, which is how the correction arrives.</li>
     * </ul>
     */
    static String versionDriftProblem(String changelog, String pomVersion) {
        Matcher firstSection = SECTION_HEADING.matcher(changelog);
        if (firstSection.find()) {
            String heading = firstSection.group().stripTrailing();
            if (!CHANGELOG_ENTRY.matcher(heading).matches()) {
                return ("the topmost '##' heading in CHANGELOG.md reads '%s', which names no release. "
                        + "Entries are read as '## vX.Y.Z — …'; anything else leaves this check with "
                        + "nothing to compare, which would pass for the wrong reason")
                        .formatted(heading);
            }
        }

        List<ChangelogEntry> entries = changelogEntriesIn(changelog);
        List<ChangelogEntry> open = entries.stream().filter(entry -> !entry.isDated()).toList();

        if (open.isEmpty()) {
            return null;
        }
        if (open.size() > 1) {
            return "CHANGELOG.md leaves %d entries undated (%s) — two open entries leave the next release ambiguous"
                    .formatted(open.size(), open.stream().map(ChangelogEntry::version).toList());
        }

        ChangelogEntry entry = open.get(0);
        if (!entries.get(0).equals(entry)) {
            return "the open CHANGELOG entry (v%s) sits below a shipped release — an undated entry under a dated one is a leftover, not the next line"
                    .formatted(entry.version());
        }
        if (!releaseLineOf(entry.version()).equals(releaseLineOf(pomVersion))) {
            return ("the open CHANGELOG entry (v%s) and the working pom version (%s) name different releases — "
                    + "whichever is right, the other was left behind")
                    .formatted(entry.version(), pomVersion);
        }
        if (!entry.isDatableByTheCut()) {
            return ("the open CHANGELOG entry reads '%s'. The cut dates an entry by replacing the literal "
                    + "'— Planned', em dash included, so this one matches nothing and the cut then stops on "
                    + "the missing date — failing here names the cause, failing there does not")
                    .formatted(entry.heading());
        }
        return null;
    }

    /**
     * The {@code X.Y.Z} release line a working version belongs to. {@code 2.2.0-SNAPSHOT}
     * and {@code 2.2.0-rc.1} both target {@code 2.2.0}, which is the version the open
     * CHANGELOG heading names while either sits in the poms.
     */
    static String releaseLineOf(String version) {
        Matcher line = Pattern.compile("^(\\d+\\.\\d+\\.\\d+)").matcher(version);
        assertThat(line.find())
                .describedAs("the working pom version (%s) must start with an X.Y.Z release line", version)
                .isTrue();
        return line.group(1);
    }

    /**
     * Returns the captured group of the first regex in {@code patterns} that
     * matches. Fails with a descriptive message listing every pattern tried if
     * none matches.
     */
    private static String firstMatchingGroup(String text, String[] patterns) {
        for (String regex : patterns) {
            Matcher matcher = Pattern.compile(regex).matcher(text);
            if (matcher.find()) {
                return matcher.group(1);
            }
        }
        assertThat(false)
                .describedAs("Expected at least one version token matching one of these patterns: %s", String.join(" | ", patterns))
                .isTrue();
        throw new IllegalStateException("unreachable");
    }

    private static String firstGroup(String text, String regex) {
        Matcher matcher = Pattern.compile(regex).matcher(text);
        assertThat(matcher.find())
                .describedAs("Expected a GraphCompose version token matching /%s/ in the scanned file", regex)
                .isTrue();
        return matcher.group(1);
    }

    private static boolean declaresOwnVersion(Path pom) throws Exception {
        return directChild(parse(pom).getDocumentElement(), "version") != null;
    }

    private static String pinnedVersionProperty(Path pom, String property) throws IOException {
        Matcher matcher = Pattern.compile("<" + Pattern.quote(property) + ">([^<]+)</" + Pattern.quote(property) + ">")
                .matcher(Files.readString(pom));
        assertThat(matcher.find())
                .describedAs("expected a <%s> property in %s", property, pom)
                .isTrue();
        return matcher.group(1).trim();
    }

    private static String effectiveVersion(Path pom) throws Exception {
        Element project = parse(pom).getDocumentElement();

        Element ownVersion = directChild(project, "version");
        if (ownVersion != null) {
            return ownVersion.getTextContent().trim();
        }
        Element parent = directChild(project, "parent");
        if (parent != null) {
            Element parentVersion = directChild(parent, "version");
            if (parentVersion != null) {
                return parentVersion.getTextContent().trim();
            }
        }
        throw new IllegalStateException("No <project>/<version> or inherited <parent>/<version> in " + pom);
    }

    private static boolean declaresDependencyOn(Element project, String artifactId) {
        Element deps = directChild(project, "dependencies");
        if (deps == null) {
            return false;
        }
        NodeList children = deps.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node.getNodeType() == Node.ELEMENT_NODE && node.getNodeName().equals("dependency")) {
                Element aid = directChild((Element) node, "artifactId");
                if (aid != null && artifactId.equals(aid.getTextContent().trim())) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Every consumer-smoke default names the release a user can actually resolve.
     *
     * <p>The harness verifies the published artefacts, and each of its entry points writes
     * down which version to verify when the caller names none: the two runner scripts, the
     * workflow input, and the {@code <gc.version>} each consumer pom falls back to. The
     * runners always pass one, so the poms' copy decides nothing on a normal run — which is
     * how it sat two releases behind the rest without a single run going red, until
     * Dependabot opened a pull request to move it.</p>
     *
     * <p>Read out of the files rather than compared against a constant here, and held to
     * {@link #acceptableTargets()} — the same published-release rule the install snippets
     * follow. A default naming a version nobody can download would have the gate verify a
     * release that does not exist; one naming an older release has it report green for the
     * release before, which is the failure a release gate must not have.</p>
     */
    @Test
    void everyConsumerSmokeDefaultNamesThePublishedRelease() throws Exception {
        Set<String> targets = acceptableTargets();
        Map<String, String> defaults = new LinkedHashMap<>();

        defaults.put("scripts/release-smoke/run.sh",
                declaredVersion("scripts/release-smoke/run.sh",
                        "(?m)^GC_VERSION=\"([\\w.\\-]+)\""));
        defaults.put("scripts/release-smoke/run.ps1",
                declaredVersion("scripts/release-smoke/run.ps1",
                        "\\[string]\\$Version = '([\\w.\\-]+)'"));
        defaults.put(".github/workflows/release-smoke.yml",
                declaredVersion(".github/workflows/release-smoke.yml",
                        "(?m)^\\s+default: '([\\w.\\-]+)'"));

        List<Path> consumers = consumerProjects();
        assertThat(consumers)
                .describedAs("no consumer-smoke project under scripts/release-smoke: the harness "
                        + "this guards would be verifying nothing")
                .isNotEmpty();
        for (Path pom : consumers) {
            String relative = PROJECT_ROOT.relativize(pom).toString().replace('\\', '/');
            defaults.put(relative,
                    declaredVersion(relative, "<gc\\.version>([\\w.\\-]+)</gc\\.version>"));
        }

        assertThat(defaults)
                .describedAs("each consumer-smoke default must name the published release %s: a "
                        + "run that accepts the prefilled value would otherwise verify a version "
                        + "nobody can resolve, or the release before this one", targets)
                .allSatisfy((where, version) -> assertThat(version)
                        .describedAs("%s", where)
                        .isIn(targets));
    }

    /** The consumer projects, found rather than listed: one arrives per published coordinate. */
    private static List<Path> consumerProjects() throws IOException {
        Path root = PROJECT_ROOT.resolve("scripts/release-smoke");
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        try (Stream<Path> entries = Files.list(root)) {
            return entries.map(entry -> entry.resolve("pom.xml"))
                    .filter(Files::isRegularFile)
                    .sorted()
                    .toList();
        }
    }

    /** The one version a file declares, or a failure naming the file that stopped declaring it. */
    private static String declaredVersion(String relativePath, String pattern) throws IOException {
        Matcher declared = Pattern.compile(pattern)
                .matcher(Files.readString(PROJECT_ROOT.resolve(relativePath)));
        assertThat(declared.find())
                .describedAs("%s no longer declares a smoke version matching %s — the release step "
                        + "that moves it would silently skip the file", relativePath, pattern)
                .isTrue();
        return declared.group(1);
    }

    private static Element directChild(Element parent, String name) {
        NodeList children = parent.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            Node node = children.item(i);
            if (node.getNodeType() == Node.ELEMENT_NODE && node.getNodeName().equals(name)) {
                return (Element) node;
            }
        }
        return null;
    }

    private static Document parse(Path pom) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(false);
        DocumentBuilder builder = factory.newDocumentBuilder();
        return builder.parse(pom.toFile());
    }
}
