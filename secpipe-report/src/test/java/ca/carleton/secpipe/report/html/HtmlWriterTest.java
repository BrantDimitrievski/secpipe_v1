package ca.carleton.secpipe.report.html;

import static org.assertj.core.api.Assertions.assertThat;

import ca.carleton.secpipe.contracts.agent.AgentRole;
import ca.carleton.secpipe.contracts.config.ProviderMode;
import ca.carleton.secpipe.contracts.config.RunProfile;
import ca.carleton.secpipe.contracts.config.SecPipeConfig;
import ca.carleton.secpipe.contracts.config.SecPipeConfig.OutputFormat;
import ca.carleton.secpipe.contracts.finding.Finding;
import ca.carleton.secpipe.contracts.json.ContractJson;
import ca.carleton.secpipe.contracts.json.LedgerCodec;
import ca.carleton.secpipe.contracts.json.RunMetadataCodec;
import ca.carleton.secpipe.contracts.pipeline.PipelineState;
import ca.carleton.secpipe.contracts.run.RunMetadata;
import ca.carleton.secpipe.report.DefaultReportRenderer;
import ca.carleton.secpipe.report.ReportBundle;
import ca.carleton.secpipe.report.ReportInputs;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class HtmlWriterTest {

    private static final String BASE = "/ca/carleton/secpipe/report/inputs/";

    private static String resource(String name) {
        try (InputStream in = HtmlWriterTest.class.getResourceAsStream(BASE + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static SecPipeConfig config(Set<OutputFormat> formats) {
        return new SecPipeConfig(Path.of("/work/vulnlab"), Path.of("/work/out"), RunProfile.STANDARD,
                SecPipeConfig.ScopeMode.FULL, Optional.empty(), Optional.empty(), ProviderMode.NONE, Optional.empty(),
                Map.<AgentRole, String>of(), Map.of(), Optional.empty(), Set.of(), Set.of(), 40, 3, 10,
                SecPipeConfig.FixMode.FALSE, false, true, Optional.empty(), false, false, formats, Optional.empty(),
                false, List.of(), 80, 6, Set.of(), false, false, false, SecPipeConfig.GraphEngine.PLAIN,
                Duration.ofMinutes(5), SecPipeConfig.Verbosity.NORMAL);
    }

    private static PipelineState state(List<Finding> findings, List<String> notes) {
        Map<String, Finding> records = new LinkedHashMap<>();
        findings.forEach(f -> records.put(f.fingerprint(), f));
        return new PipelineState("run-20261117T143005Z-a1b2c3", config(Set.of(OutputFormat.HTML)), Optional.empty(),
                Optional.empty(), List.of(), LedgerCodec.read(resource("ledger.json")), List.of(), records, Map.of(),
                List.of(), Map.of(), 0, 0, false, Map.of(), Optional.empty(), notes, Optional.empty());
    }

    private static ReportInputs inputs(String findingsJson, String metadataJson) {
        return new ReportInputs(state(ContractJson.readFindings(findingsJson), List.of("fixture run")),
                RunMetadataCodec.read(metadataJson));
    }

    private static ReportInputs inputs() {
        return inputs(resource("findings.json"), resource("run-metadata.json"));
    }

    @Test
    void rendersEverySection() {
        String html = HtmlWriter.render(inputs());
        assertThat(html).startsWith("<!DOCTYPE html>")
                .contains("<h1>SecPipe scan report</h1>")
                .contains("id=\"summary\"", "id=\"confirmed\"", "id=\"needs-validation\"", "id=\"coverage\"",
                        "id=\"timings\"", "id=\"notes\"", "id=\"audit\"")
                .contains("SQL injection in LoginServlet.doPost")
                .contains("Possible command injection in PingServlet")
                .contains("<dt>AI mode</dt><dd>fake</dd>")
                .contains("fixture run");
    }

    @Test
    void rejectedClaimsOnlyShowInTheCollapsedAppendix() {
        String html = HtmlWriter.render(inputs());
        int appendix = html.indexOf("id=\"audit\"");
        assertThat(html.indexOf("SQL injection claim in TagFilter.search")).isGreaterThan(appendix);
        assertThat(html).doesNotContain("data-verdict=\"rejected\"")
                .contains("<details>\n<summary>Audit appendix: 1 rejected candidate</summary>");
    }

    @Test
    void repoTextIsEscaped() {
        String evil = "<img src=x onerror=alert(1)></script><!--";
        String findings = resource("findings.json").replace("SQL injection in LoginServlet.doPost", evil);
        String html = HtmlWriter.render(inputs(findings, resource("run-metadata.json")));
        assertThat(html).doesNotContain("<img src=x")
                .doesNotContain("</script><!--")
                .contains("&lt;img src=x onerror=alert(1)&gt;&lt;/script&gt;&lt;!--");
    }

    @Test
    void cleanRunSaysSoAndStillShowsCoverage() {
        ReportInputs in = new ReportInputs(state(List.of(), List.of()),
                RunMetadataCodec.read(resource("run-metadata.json")));
        String html = HtmlWriter.render(in);
        assertThat(html).contains("No confirmed vulnerabilities.")
                .contains("id=\"coverage\"")
                .doesNotContain("id=\"audit\"");
    }

    @Test
    void incompleteRunShowsBanner() {
        String meta = resource("run-metadata.json").replace("\"terminal_state\": \"complete\",",
                "\"terminal_state\": \"incomplete\", \"incomplete_reason\": \"agent budget exhausted\",");
        RunMetadata parsed = RunMetadataCodec.read(meta);
        assertThat(parsed.terminalState()).isEqualTo(RunMetadata.TerminalState.INCOMPLETE);
        String html = HtmlWriter.render(new ReportInputs(state(List.of(), List.of()), parsed));
        assertThat(html).contains("<div class=\"banner\"><strong>Incomplete run.</strong> agent budget exhausted");
    }

    @Test
    void noExternalResourcesAndStableOutput() {
        String html = HtmlWriter.render(inputs());
        assertThat(html).doesNotContain("https://").doesNotContain("http://").doesNotContain("\r")
                .endsWith("</html>\n");
        assertThat(HtmlWriter.render(inputs())).isEqualTo(html);
    }

    @Test
    void bundleWritesReportHtmlOnlyWhenAsked() {
        ReportBundle with = ReportBundle.render(inputs(), new DefaultReportRenderer(), Set.of(OutputFormat.HTML));
        assertThat(with.ok()).isTrue();
        assertThat(with.files()).containsKey("report.html");

        ReportBundle without = ReportBundle.render(inputs(), new DefaultReportRenderer(),
                Set.of(OutputFormat.MARKDOWN));
        assertThat(without.files()).doesNotContainKey("report.html");
    }
}
