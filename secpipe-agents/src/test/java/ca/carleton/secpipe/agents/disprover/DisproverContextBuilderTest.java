package ca.carleton.secpipe.agents.disprover;

import static ca.carleton.secpipe.agents.disprover.DisproverFixtures.FILE;
import static ca.carleton.secpipe.agents.disprover.DisproverFixtures.SCOPE;
import static ca.carleton.secpipe.agents.disprover.DisproverFixtures.SOURCES;
import static ca.carleton.secpipe.agents.disprover.DisproverFixtures.fp;
import static ca.carleton.secpipe.agents.disprover.DisproverFixtures.toolCandidate;
import static org.assertj.core.api.Assertions.assertThat;

import ca.carleton.secpipe.contracts.finding.Candidate;
import ca.carleton.secpipe.contracts.finding.Finding;
import ca.carleton.secpipe.contracts.recon.Location;
import ca.carleton.secpipe.contracts.recon.ReconFacts;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

class DisproverContextBuilderTest {

    @Test
    void slicesCoverTheEnclosingMethodAndCitedLinesAndHideToolDetails() {
        DisproverInput in = new DisproverContextBuilder(SOURCES, Optional.empty()).build(toolCandidate(1, "X"));

        assertThat(in.fingerprint()).isEqualTo(fp(1));
        assertThat(in.slices()).singleElement().satisfies(s -> {
            assertThat(s.path()).isEqualTo(FILE);
            assertThat(s.fromLine()).isEqualTo(1);
            assertThat(s.toLine()).isEqualTo(21);
            assertThat(s.content()).contains("tag = \"featured\";");
        });
        assertThat(in.truncated()).isFalse();
        assertThat(in.controlCatalogue()).contains("PreparedStatement");
        assertThat(in.firstStepIsEntry()).isEmpty();
        assertThat(in.lastStepIsSink()).isEmpty();
        assertThat(in.toString()).doesNotContain("semgrep").doesNotContain("java.sqli");
    }

    @Test
    void enclosingMethodIsShownEvenBeyondTheLineRadius() {
        List<String> lines = new ArrayList<>();
        lines.add("class Big {");
        lines.add("    void run(String p) {");                 // line 2: method start
        for (int i = 0; i < 40; i++) {
            lines.add("        int x" + i + " = " + i + ";");
        }
        lines.add("        sink(p);");                          // line 43
        lines.add("    }");                                     // line 44
        for (int i = 0; i < DisproverContextBuilder.WHOLE_FILE_LINES; i++) {
            lines.add("    void other" + i + "() { }");         // too long to be shown whole
        }
        lines.add("}");
        MemorySourceIndex idx = new MemorySourceIndex(Map.of("src/Big.java", lines));
        Candidate c = withTrace(toolCandidate(9, "X"), List.of(
                new Finding.TraceStep(Finding.TraceKind.SINK, "src/Big.java", 43, "Big#run(String)", "sink")));

        DisproverInput in = new DisproverContextBuilder(idx, Optional.empty()).build(c);

        assertThat(in.slices()).singleElement().satisfies(s -> {
            assertThat(s.fromLine()).isEqualTo(2);
            assertThat(s.toLine()).isEqualTo(58);                // sink line 43 + radius 15
        });
    }

    @Test
    void smallTracedFileIsShownWholeWithTheHelperMethodsItCalls() {
        // WO-G.20: the verdict turns on doSomething (same file, never on the trace) and on Helper.clean (other file)
        String test = "src/main/java/app/Servlet.java";
        String helper = "src/main/java/app/util/Helper.java";
        List<String> servlet = List.of("package app;", "class Servlet {", "    void doPost(String p) {",
                "        String bar = new Inner().doSomething(p);", "        sink(app.util.Helper.clean(bar));",
                "    }", "    class Inner {", "        String doSomething(String p) { return \"constant\"; }",
                "    }", "}");
        List<String> helperLines = new ArrayList<>(List.of("package app.util;", "public class Helper {",
                "    public static String clean(String s) {", "        return s.replace(\"'\", \"\");", "    }",
                "    public static String unrelated(String s) {", "        return s;", "    }"));
        for (int i = 0; i < 130; i++) {
            helperLines.add("    // filler " + i);                // a long class: only the called method is shown
        }
        helperLines.add("}");
        MemorySourceIndex idx = new MemorySourceIndex(Map.of(test, servlet, helper, helperLines));
        Candidate c = withTrace(toolCandidate(9, "X"), List.of(
                new Finding.TraceStep(Finding.TraceKind.SINK, test, 5, "Servlet#doPost(String)", "sink")));

        DisproverInput in = new DisproverContextBuilder(idx, Optional.empty()).build(c);

        assertThat(in.slices()).extracting(SourceSlice::path).containsExactly(test, helper);
        assertThat(in.slices().get(0).content()).contains("return \"constant\";");
        assertThat(in.slices().get(0).fromLine()).isEqualTo(1);
        assertThat(in.slices().get(0).toLine()).isEqualTo(10);
        assertThat(in.slices().get(1).content()).contains("public static String clean").doesNotContain("unrelated");
        assertThat(in.truncated()).isFalse();
    }

    @Test
    void reconFactsMarkEntrySurfaceAndKnownSink() {
        ReconFacts facts = new ReconFacts(List.of(Location.of(FILE, 14, SCOPE)),
                Map.of("CWE-89", List.of(Location.of(FILE, 19))));
        DisproverInput in = new DisproverContextBuilder(SOURCES, Optional.of(facts)).build(toolCandidate(1, "X"));

        assertThat(in.firstStepIsEntry()).contains(true);
        assertThat(in.lastStepIsSink()).contains(true);

        DisproverInput none = new DisproverContextBuilder(SOURCES, Optional.of(ReconFacts.empty()))
                .build(toolCandidate(1, "X"));
        assertThat(none.firstStepIsEntry()).contains(false);
        assertThat(none.lastStepIsSink()).contains(false);
    }

    @Test
    void contextIsCappedInSizeAndSinkComesFirst() {
        List<String> lines = new ArrayList<>();
        String wide = "x".repeat(2_000);
        for (int i = 0; i < 400; i++) {
            lines.add("// " + wide);
        }
        MemorySourceIndex idx = new MemorySourceIndex(Map.of("src/Wide.txt", lines));
        Candidate c = withTrace(toolCandidate(9, "X"), List.of(
                new Finding.TraceStep(Finding.TraceKind.ENTRYPOINT, "src/Wide.txt", 20, "W#a()", "entry"),
                new Finding.TraceStep(Finding.TraceKind.SINK, "src/Wide.txt", 300, "W#b()", "sink")));

        DisproverInput in = new DisproverContextBuilder(idx, Optional.empty()).build(c);

        int chars = in.slices().stream().mapToInt(s -> s.content().length()).sum();
        assertThat(chars).isLessThanOrEqualTo(DisproverContextBuilder.MAX_CONTEXT_CHARS);
        assertThat(in.truncated()).isTrue();
        assertThat(in.slices().get(0).fromLine()).isEqualTo(285);
    }

    @Test
    void unknownFamilyGetsTheGenericCatalogueAndBadIdsAreIgnored() {
        assertThat(DisproverContextBuilder.controlCatalogue(List.of("../x", "CWE-99999")))
                .contains("No family-specific catalogue");
        assertThat(DisproverContextBuilder.controlCatalogue(List.of("CWE-22"))).contains("startsWith(baseDir)");
    }

    private static Candidate withTrace(Candidate c, List<Finding.TraceStep> trace) {
        return new Candidate(c.fingerprint(), c.category(), c.origin(), c.toolSources(), c.cwe(), c.cve(), c.title(),
                c.message(), c.claimedRootCause(), trace, List.of(), c.sinkStatement(), c.sinkScope(), c.dependency(),
                c.toolSeverityHint(), c.confidenceHint(), c.strongestControl(), c.smallestFix(), c.regressionCase(),
                c.ledgerUnits());
    }
}
