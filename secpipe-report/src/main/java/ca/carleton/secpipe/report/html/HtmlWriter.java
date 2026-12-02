package ca.carleton.secpipe.report.html;

import ca.carleton.secpipe.contracts.finding.Finding;
import ca.carleton.secpipe.contracts.finding.Finding.Score5;
import ca.carleton.secpipe.contracts.ledger.LedgerUnit;
import ca.carleton.secpipe.contracts.run.RunMetadata;
import ca.carleton.secpipe.report.ReportInputs;
import ca.carleton.secpipe.report.patch.FixedPatches;
import ca.carleton.secpipe.report.patch.PatchSource;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * report.html: one self-contained page (no CDN, no network). Built from the same inputs as report.md.
 * Anything that came from the scanned repo or an agent is escaped before it goes into the page.
 */
public final class HtmlWriter {

    public static final String FILE_NAME = "report.html";

    private static final Score5[] SEVERITY_ORDER = {Score5.CRITICAL, Score5.HIGH, Score5.MEDIUM, Score5.LOW,
        Score5.INFORMATIONAL};
    private static final String TEMPLATE = "/report/report-template.html";

    private HtmlWriter() {
    }

    public static String render(ReportInputs in) {
        return render(in, PatchSource.NONE);
    }

    public static String render(ReportInputs in, PatchSource patches) {
        RunMetadata meta = in.metadata();
        List<Finding> findings = in.findings();
        StringBuilder body = new StringBuilder();

        header(body, meta);
        summary(body, findings);
        body.append("<div class=\"filters\"><input id=\"search\" type=\"search\" placeholder=\"Search findings\">")
                .append("<select id=\"verdict\"><option value=\"\">All verdicts</option>")
                .append("<option value=\"confirmed\">Confirmed</option>")
                .append("<option value=\"needs_validation\">Needs validation</option></select></div>\n");
        confirmed(body, findings, patches);
        needsValidation(body, findings);
        coverage(body, in.ledger());
        tools(body, meta);
        timings(body, meta);
        notes(body, in.state().notes());
        rejected(body, findings);

        String tpl = template().replace("\r", "");
        int t = tpl.indexOf("{{TITLE}}");
        int bd = tpl.indexOf("{{BODY}}");
        String page = tpl.substring(0, t) + esc("SecPipe report: " + meta.target().name())
                + tpl.substring(t + "{{TITLE}}".length(), bd) + body.toString().stripTrailing()
                + tpl.substring(bd + "{{BODY}}".length());
        return page.stripTrailing() + "\n";
    }

    private static void header(StringBuilder b, RunMetadata meta) {
        b.append("<header>\n<h1>SecPipe scan report</h1>\n<dl class=\"meta\">\n");
        item(b, "Target", esc(meta.target().name()));
        item(b, "Run", "<code>" + esc(meta.runId()) + "</code>");
        item(b, "Profile", lower(meta.profile()) + ", scope " + lower(meta.scope().mode()));
        item(b, "AI mode", esc(meta.ai().effectiveMode().cliName()));
        item(b, "Status", lower(meta.terminalState()));
        b.append("</dl>\n</header>\n");
        meta.incompleteReason().ifPresent(r -> b.append("<div class=\"banner\"><strong>Incomplete run.</strong> ")
                .append(esc(r)).append("</div>\n"));
    }

    private static void item(StringBuilder b, String label, String valueHtml) {
        b.append("<dt>").append(label).append("</dt><dd>").append(valueHtml).append("</dd>\n");
    }

    private static void summary(StringBuilder b, List<Finding> findings) {
        long confirmed = count(findings, Finding.Verdict.CONFIRMED);
        long needs = count(findings, Finding.Verdict.NEEDS_VALIDATION);
        long rejected = count(findings, Finding.Verdict.REJECTED);
        b.append("<section id=\"summary\">\n<h2>Summary</h2>\n<div class=\"cards\">")
                .append(card("Confirmed", confirmed, "confirmed"))
                .append(card("Needs validation", needs, "needs"))
                .append(card("Rejected", rejected, "rejected"))
                .append("</div>\n");

        Map<Score5, int[]> bySeverity = new EnumMap<>(Score5.class);
        int[] unrated = new int[3];
        for (Finding f : findings) {
            Optional<Score5> s = severity(f);
            int[] row = s.isPresent() ? bySeverity.computeIfAbsent(s.get(), k -> new int[3]) : unrated;
            row[f.verdict().ordinal()]++;
        }
        b.append("<table>\n<tr><th>Severity</th><th>Confirmed</th><th>Needs validation</th><th>Rejected</th></tr>\n");
        for (Score5 s : SEVERITY_ORDER) {
            sevRow(b, lower(s), bySeverity.getOrDefault(s, new int[3]));
        }
        sevRow(b, "unrated", unrated);
        b.append("</table>\n<p class=\"hint\">Severity is the overall severity for confirmed findings and the")
                .append(" analyzer's hint otherwise.</p>\n</section>\n");
    }

    private static String card(String label, long n, String css) {
        return "<div class=\"card " + css + "\"><span class=\"n\">" + n + "</span><span>" + label + "</span></div>";
    }

    private static void sevRow(StringBuilder b, String label, int[] c) {
        b.append("<tr><td>").append(label).append("</td><td>").append(c[0]).append("</td><td>").append(c[1])
                .append("</td><td>").append(c[2]).append("</td></tr>\n");
    }

    private static void confirmed(StringBuilder b, List<Finding> findings, PatchSource patches) {
        List<Finding.Confirmed> list = findings.stream().filter(Finding.Confirmed.class::isInstance)
                .map(Finding.Confirmed.class::cast).toList();
        b.append("<section id=\"confirmed\">\n<h2>Confirmed findings</h2>\n");
        if (list.isEmpty()) {
            b.append("<p class=\"empty\">No confirmed vulnerabilities.</p>\n");
        }
        for (Finding.Confirmed c : list) {
            open(b, c, "confirmed");
            p(b, "Root cause", c.rootCause());
            trace(b, c);
            p(b, "Evidence", c.execution().observedResult());
            p(b, "Confidence", lower(c.confidence().score()) + ": " + c.confidence().reason());
            String status = c.secpipe().remediationStatus().map(HtmlWriter::lower).orElse("not_attempted");
            boolean verified = FixedPatches.verified(c, patches).isPresent();
            b.append("<p><strong>Fix status:</strong> ").append(esc(status))
                    .append(verified ? " (verified, in " + FixedPatches.FILE_NAME + ")" : "").append("</p>\n");
            p(b, "Remediation", c.remediation().strategy());
            for (Finding.CodeChange change : c.remediation().codeChanges()) {
                b.append("<p>Fixed code for <code>").append(esc(change.fileName())).append("</code>:</p>\n<pre>")
                        .append(esc(change.fixedCode())).append("</pre>\n");
            }
            c.secpipe().recommendedRemediation().ifPresent(r -> p(b, "Recommended remediation", r));
            b.append("</details>\n");
        }
        b.append("</section>\n");
    }

    private static void needsValidation(StringBuilder b, List<Finding> findings) {
        List<Finding.NeedsValidation> list = findings.stream().filter(Finding.NeedsValidation.class::isInstance)
                .map(Finding.NeedsValidation.class::cast).toList();
        b.append("<section id=\"needs-validation\">\n<h2>NEEDS-VALIDATION</h2>\n");
        if (list.isEmpty()) {
            b.append("<p class=\"empty\">Nothing waiting for validation.</p>\n");
        }
        for (Finding.NeedsValidation nv : list) {
            open(b, nv, "needs_validation");
            p(b, "Claimed root cause", nv.claimedRootCause());
            trace(b, nv);
            b.append("<p><strong>Blockers:</strong></p>\n<ul>\n");
            nv.blockers().forEach(x -> b.append("<li>").append(esc(x)).append("</li>\n"));
            b.append("</ul>\n");
            nv.validationPlan().local().ifPresent(x -> p(b, "Validate locally", x));
            nv.validationPlan().deployment().ifPresent(x -> p(b, "Validate in deployment", x));
            nv.secpipe().recommendedRemediation().ifPresent(r -> p(b, "Recommended remediation", r));
            b.append("</details>\n");
        }
        b.append("</section>\n");
    }

    // rejected claims only go in the collapsed appendix, never with the real findings
    private static void rejected(StringBuilder b, List<Finding> findings) {
        List<Finding.Rejected> list = findings.stream().filter(Finding.Rejected.class::isInstance)
                .map(Finding.Rejected.class::cast).toList();
        if (list.isEmpty()) {
            return;
        }
        b.append("<section id=\"audit\">\n<details>\n<summary>Audit appendix: ").append(list.size())
                .append(" rejected candidate").append(list.size() == 1 ? "" : "s").append("</summary>\n<table>\n")
                .append("<tr><th>Title</th><th>Location</th><th>Why rejected</th></tr>\n");
        for (Finding.Rejected r : list) {
            Finding.TraceStep sink = r.trace().getLast();
            b.append("<tr><td>").append(esc(r.title())).append("</td><td><code>")
                    .append(esc(sink.file() + ":" + sink.line())).append("</code></td><td>").append(esc(r.reason()))
                    .append("</td></tr>\n");
        }
        b.append("</table>\n</details>\n</section>\n");
    }

    private static void open(StringBuilder b, Finding f, String verdict) {
        Finding.TraceStep sink = f.trace().getLast();
        String sev = severity(f).map(HtmlWriter::lower).orElse("unrated");
        b.append("<details class=\"finding\" data-verdict=\"").append(verdict).append("\" open>\n<summary>")
                .append("<span class=\"sev ").append(sev).append("\">").append(sev).append("</span> ")
                .append(esc(f.title())).append(" <code>").append(esc(sink.file() + ":" + sink.line()))
                .append("</code></summary>\n<p class=\"small\">").append(esc(f.fingerprint()));
        if (!f.secpipe().cwe().isEmpty()) {
            b.append(" &middot; ").append(esc(String.join(", ", f.secpipe().cwe())));
        }
        b.append(" &middot; ").append(lower(f.secpipe().origin())).append("</p>\n");
        b.append("<p>").append(esc(f.description())).append("</p>\n");
    }

    private static void trace(StringBuilder b, Finding f) {
        b.append("<p><strong>Trace:</strong></p>\n<ol>\n");
        for (Finding.TraceStep s : f.trace()) {
            b.append("<li>").append(lower(s.kind())).append(" <code>").append(esc(s.file() + ":" + s.line()))
                    .append("</code> <code>").append(esc(s.scope())).append("</code>: ")
                    .append(esc(s.description())).append("</li>\n");
        }
        b.append("</ol>\n");
        if (!f.evidence().isEmpty()) {
            b.append("<p><strong>Code evidence:</strong></p>\n<ul>\n");
            for (Finding.Evidence e : f.evidence()) {
                b.append("<li><code>").append(esc(e.file() + ":" + e.line())).append("</code>: ")
                        .append(esc(e.description())).append("</li>\n");
            }
            b.append("</ul>\n");
        }
    }

    private static void p(StringBuilder b, String label, String text) {
        b.append("<p><strong>").append(label).append(":</strong> ").append(esc(text)).append("</p>\n");
    }

    private static void coverage(StringBuilder b, List<LedgerUnit> ledger) {
        Map<LedgerUnit.Status, Integer> byStatus = new EnumMap<>(LedgerUnit.Status.class);
        for (LedgerUnit.Status s : LedgerUnit.Status.values()) {
            byStatus.put(s, 0);
        }
        ledger.forEach(u -> byStatus.merge(u.status(), 1, Integer::sum));
        b.append("<section id=\"coverage\">\n<h2>Coverage</h2>\n<p>Ledger units: ").append(ledger.size())
                .append("</p>\n<table>\n<tr><th>Status</th><th>Units</th></tr>\n");
        byStatus.forEach((s, n) -> b.append("<tr><td>").append(lower(s)).append("</td><td>").append(n)
                .append("</td></tr>\n"));
        b.append("</table>\n</section>\n");
    }

    private static void tools(StringBuilder b, RunMetadata meta) {
        if (meta.tools().isEmpty()) {
            return;
        }
        b.append("<section id=\"tools\">\n<h2>Tools</h2>\n<table>\n")
                .append("<tr><th>Tool</th><th>Status</th><th>Candidates</th><th>Note</th></tr>\n");
        meta.tools().stream().sorted(Comparator.comparing(RunMetadata.ToolRun::id)).forEach(t -> b.append("<tr><td>")
                .append(esc(t.id())).append("</td><td>").append(lower(t.status())).append("</td><td>")
                .append(t.candidates()).append("</td><td>").append(t.reason().map(HtmlWriter::esc).orElse(""))
                .append("</td></tr>\n"));
        b.append("</table>\n</section>\n");
    }

    private static void timings(StringBuilder b, RunMetadata meta) {
        if (meta.stageTimingsMs().isEmpty()) {
            return;
        }
        b.append("<section id=\"timings\">\n<h2>Stage timings</h2>\n<table>\n<tr><th>Stage</th><th>ms</th></tr>\n");
        new TreeMap<>(meta.stageTimingsMs()).forEach((stage, ms) -> b.append("<tr><td>").append(esc(stage))
                .append("</td><td>").append(ms).append("</td></tr>\n"));
        b.append("</table>\n</section>\n");
    }

    private static void notes(StringBuilder b, List<String> notes) {
        if (notes.isEmpty()) {
            return;
        }
        b.append("<section id=\"notes\">\n<h2>Run notes</h2>\n<ul>\n");
        notes.forEach(n -> b.append("<li>").append(esc(n)).append("</li>\n"));
        b.append("</ul>\n</section>\n");
    }

    private static long count(List<Finding> findings, Finding.Verdict v) {
        return findings.stream().filter(f -> f.verdict() == v).count();
    }

    private static Optional<Score5> severity(Finding f) {
        if (f instanceof Finding.Confirmed c) {
            return Optional.of(c.severity().overallSeverity());
        }
        return f.secpipe().toolSeverityHint();
    }

    private static String lower(Enum<?> e) {
        return e.name().toLowerCase(Locale.ROOT);
    }

    static String esc(String s) {
        StringBuilder out = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#39;");
                case '\r' -> { }
                default -> out.append(c);
            }
        }
        return out.toString();
    }

    private static String template() {
        try (InputStream in = HtmlWriter.class.getResourceAsStream(TEMPLATE)) {
            if (in == null) {
                throw new IllegalStateException("missing " + TEMPLATE);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
