package com.vjstb.ledscheme.net;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deliberately tiny expression language for bindings: {@code path}, {@code 'text'}, numbers, {@code true}/{@code false},
 * {@code !x}, {@code a == b}, {@code a != b}. No calls, no code. Paths ({@code ui.stage}, {@code item.id}) are looked up
 * by the host.
 */
public final class NetExpr {
    private static final Pattern PATH = Pattern.compile("[a-z][A-Za-z0-9_]*([.][A-Za-z0-9_]+)*");
    private static final Pattern PLACEHOLDER = Pattern.compile("[{]([a-z][A-Za-z0-9_]*(?:[.][A-Za-z0-9_]+)*)[}]");

    private final boolean negate;
    private final Object left, right;
    private final String op;

    private NetExpr(boolean negate, Object left, String op, Object right) {
        this.negate = negate; this.left = left; this.op = op; this.right = right;
    }

    /** Operand: either a {@link Path} or a literal. */
    private record Path(String name) {}

    public static NetExpr parse(String source) {
        if (source == null || source.length() > 200) throw new IllegalArgumentException("expression");
        String s = source.trim();
        boolean negate = false;
        if (s.startsWith("!") && !s.startsWith("!=")) {
            negate = true;
            s = s.substring(1).trim();
        }
        for (String op : List.of("==", "!=", ">=", "<=", ">", "<")) {
            int at = indexOutsideQuotes(s, op);
            if (at > 0) {
                return new NetExpr(negate, operand(s.substring(0, at).trim()), op, operand(s.substring(at + op.length()).trim()));
            }
        }
        return new NetExpr(negate, operand(s), null, null);
    }

    private static int indexOutsideQuotes(String s, String op) {
        boolean quoted = false;
        for (int i = 0; i + op.length() <= s.length(); i++) {
            if (s.charAt(i) == '\'') quoted = !quoted;
            if (!quoted && s.startsWith(op, i)) return i;
        }
        return -1;
    }

    private static Object operand(String t) {
        if (t.length() >= 2 && t.startsWith("'") && t.endsWith("'") && t.indexOf('\'', 1) == t.length() - 1
                && t.indexOf('<') < 0) return t.substring(1, t.length() - 1);
        if (t.equals("true")) return Boolean.TRUE;
        if (t.equals("false")) return Boolean.FALSE;
        if (t.matches("-?[0-9]{1,9}([.][0-9]{1,6})?")) return Double.valueOf(t);
        if (PATH.matcher(t).matches()) return new Path(t);
        throw new IllegalArgumentException("expression");
    }

    /** All paths this expression reads: the host uses them to subscribe to changes. */
    public List<String> paths() {
        var out = new ArrayList<String>();
        if (left instanceof Path p) out.add(p.name());
        if (right instanceof Path p) out.add(p.name());
        return out;
    }

    public Object eval(Function<String, Object> values) {
        Object l = value(left, values);
        Object result = op == null ? l : compare(op, l, value(right, values));
        if (negate) return !truthy(result);
        return result;
    }

    public boolean test(Function<String, Object> values) {
        return truthy(eval(values));
    }

    private static Object value(Object operand, Function<String, Object> values) {
        return operand instanceof Path p ? values.apply(p.name()) : operand;
    }

    private static boolean compare(String op, Object a, Object b) {
        if (op.equals("==") || op.equals("!=")) return equal(a, b) == op.equals("==");
        if (!(a instanceof Number x) || !(b instanceof Number y)) return false; // ordering only exists for numbers
        double d = x.doubleValue() - y.doubleValue();
        return switch (op) {
            case ">" -> d > 0;
            case "<" -> d < 0;
            case ">=" -> d >= 0;
            default -> d <= 0;
        };
    }

    private static boolean equal(Object a, Object b) {
        if (a instanceof Number x && b instanceof Number y) return x.doubleValue() == y.doubleValue();
        return Objects.equals(a, b);
    }

    public static boolean truthy(Object v) {
        if (v == null) return false;
        if (v instanceof Boolean b) return b;
        if (v instanceof Number n) return n.doubleValue() != 0;
        if (v instanceof CharSequence c) return !c.isEmpty();
        return true;
    }

    /** Replaces {@code {path}} placeholders in a text; unknown values become empty. */
    public static String interpolate(String text, Function<String, Object> values) {
        Matcher m = PLACEHOLDER.matcher(text);
        var out = new StringBuilder();
        while (m.find()) {
            Object v = values.apply(m.group(1));
            m.appendReplacement(out, Matcher.quoteReplacement(v == null ? "" : String.valueOf(v)));
        }
        m.appendTail(out);
        return out.toString();
    }

    /** Paths used by {@code {…}} placeholders of a text. */
    public static List<String> placeholders(String text) {
        Matcher m = PLACEHOLDER.matcher(text);
        var out = new ArrayList<String>();
        while (m.find()) out.add(m.group(1));
        return out;
    }
}
