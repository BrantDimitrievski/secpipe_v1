package ca.carleton.secpipe.adapter.builtin;

import ca.carleton.secpipe.contracts.finding.Finding.Level3;
import ca.carleton.secpipe.contracts.finding.Finding.Score5;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.NameExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;

import java.util.List;

/** CWE-78: OS commands built from non-constant input. */
public class CommandInjectionRule implements JavaRule {

    @Override
    public String id() {
        return "SP-JAVA-CMDI";
    }

    @Override
    public String cwe() {
        return "CWE-78";
    }

    @Override
    public void check(RuleContext ctx) {
        for (MethodCallExpr mc : ctx.cu().findAll(MethodCallExpr.class)) {
            if (!mc.getNameAsString().equals("exec")) continue;
            String scope = mc.getScope().map(Object::toString).orElse("");
            boolean runtimeVar = ctx.cu().findAll(com.github.javaparser.ast.body.VariableDeclarator.class).stream()
                    .anyMatch(vd -> vd.getNameAsString().equals(scope) && vd.getTypeAsString().equals("Runtime"));
            if (scope.contains("getRuntime()") || runtimeVar) {
                evaluate(ctx, mc, mc.getArguments(), "Runtime.exec()");
            }
        }
        for (MethodCallExpr mc : ctx.cu().findAll(MethodCallExpr.class)) {
            if (mc.getNameAsString().equals("command") && !mc.getArguments().isEmpty() && onProcessBuilder(ctx, mc)) {
                evaluate(ctx, mc, mc.getArguments(), "ProcessBuilder.command()");
            }
        }
        for (ObjectCreationExpr oc : ctx.cu().findAll(ObjectCreationExpr.class)) {
            if (oc.getType().getNameAsString().equals("ProcessBuilder")) {
                evaluate(ctx, oc, oc.getArguments(), "new ProcessBuilder()");
            }
        }
    }

    /** {@code pb.command(...)} on a variable declared as a ProcessBuilder, or on {@code new ProcessBuilder()}. */
    private static boolean onProcessBuilder(RuleContext ctx, MethodCallExpr mc) {
        Expression scope = mc.getScope().orElse(null);
        if (scope instanceof ObjectCreationExpr oc) return oc.getType().getNameAsString().equals("ProcessBuilder");
        if (!(scope instanceof NameExpr n)) return false;
        return ctx.cu().findAll(VariableDeclarator.class).stream().anyMatch(vd -> vd.getNameAsString()
                .equals(n.getNameAsString()) && vd.getType().asString().endsWith("ProcessBuilder"));
    }

    private void evaluate(RuleContext ctx, Node node, List<Expression> args, String api) {
        if (args.isEmpty() || args.stream().allMatch(TaintTracker::isConstant)) return;
        TaintTracker taint = ctx.taintFor(node);
        TaintLevel level = TaintLevel.NONE;
        for (Expression a : args) level = TaintLevel.max(level, taint.level(a));
        boolean shell = args.stream().anyMatch(a -> a.toString().matches("(?s).*\"(/bin/)?(ba)?sh\".*|.*\"cmd(\\.exe)?\".*"));

        Score5 severity = switch (level) {
            case REQUEST -> Score5.CRITICAL;
            case PARAMETER -> Score5.HIGH;
            case NONE -> Score5.MEDIUM;
        };
        Level3 confidence = level == TaintLevel.NONE ? Level3.LOW : level.confidence();
        ctx.report(node, id(), cwe(), severity, confidence, "OS command injection",
                api + " runs a command built from " + switch (level) {
                    case REQUEST -> "HTTP request input";
                    case PARAMETER -> "a method parameter";
                    case NONE -> "a non-constant value";
                } + (shell ? " through a shell" : "")
                        + ". Validate the input against an allow-list and pass arguments as a fixed array, never via a shell.", args);
    }
}
