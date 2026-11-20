package com.vjstb.ledscheme.theme;

import com.vjstb.ledscheme.theme.VisualTheme.Label;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/**
 * One value a panel or module offers to the theme designer. The id is the only thing a theme stores; labels,
 * ranges and commands live here, so a translation or a re-laid-out panel never breaks a reference.
 *
 * @param module   optional module that owns the value; {@code null} for the base set
 * @param path     where the value lives, e.g. "Screen -> Prerig"; shown before the name in search results
 * @param integer  the value is whole (the command takes an int), the writer receives it rounded
 * @param gauge    a bounded scale ({@code min}..{@code max}) makes sense for an indicator
 * @param empty    message key shown when the object exists but has nothing to measure
 * @param read     current value: Double, Boolean or a {@link Choice} id; {@code null} when it has none
 * @param write    the application's own command for the value, {@code null} for calculated values
 */
public record ThemeParameter(String id, String module, Scope scope, Type type, String unit, Label name, Label path,
                             Double min, Double max, Double step, boolean integer, boolean gauge, List<Choice> choices,
                             String empty, Function<ParameterContext, Object> read, Writer write) {

    public enum Scope { PROJECT, SCENE, SCREEN, PROFILE }
    public enum Type { NUMBER, BOOLEAN, ENUM }
    public record Choice(String id, Label label) {}

    /** Runs the same model/settings command the source panel's field runs. */
    @FunctionalInterface public interface Writer { void apply(ParameterContext context, Object value); }

    public ThemeParameter {
        choices = choices == null ? List.of() : List.copyOf(choices);
        Objects.requireNonNull(id); Objects.requireNonNull(scope); Objects.requireNonNull(type);
        Objects.requireNonNull(name); Objects.requireNonNull(read);
    }

    public boolean writable() { return write != null; }

    /** Views that fit: calculated values can only be shown, the rest depends on type and known range. */
    public List<String> views() {
        if (!writable()) return List.of("indicator");
        return switch (type) {
            case NUMBER -> min != null && max != null && min < max
                    ? List.of("indicator", "number", "slider") : List.of("indicator", "number");
            case BOOLEAN -> List.of("indicator", "toggle");
            case ENUM -> List.of("indicator", "list");
        };
    }

    public String label(boolean english) { return english ? name.en() : name.ru(); }

    /** "Screen → Prerig → X, mm". */
    public String display(boolean english) {
        String where = path == null ? "" : (english ? path.en() : path.ru());
        String own = label(english) + (unit == null || unit.isBlank() ? "" : ", " + unit);
        return where == null || where.isBlank() ? own : where + " → " + own;
    }

    public Choice choice(String choiceId) {
        for (var c : choices) if (c.id().equals(choiceId)) return c;
        return null;
    }

    /** Why the object cannot supply the value right now, as a themeStudio message key, or {@code null}. */
    public String unavailable(ParameterContext c) {
        if (module != null && !com.vjstb.ledscheme.service.Modules.isEnabled(module)) return "value.moduleOff";
        if (c.missing()) return "value.needTarget";
        if (scope == Scope.SCREEN && c.screen() == null) return "value.needScreen";
        if (scope == Scope.SCENE && c.scene() == null) return "value.needScene";
        return null;
    }

    /** @return false when the value was already current (no empty undo step) or could not be written. */
    public boolean set(ParameterContext c, Object value) {
        if (write == null || unavailable(c) != null || value == null) return false;
        Object next = value;
        if (type == Type.NUMBER) {
            if (!(value instanceof Number n) || !Double.isFinite(n.doubleValue())) return false;
            next = integer ? (double) Math.round(n.doubleValue()) : n.doubleValue();
        } else if (type == Type.ENUM) {
            if (!(value instanceof String s) || choice(s) == null) return false;
        } else if (!(value instanceof Boolean)) return false;
        Object now = read.apply(c);
        boolean same = now instanceof Double a && next instanceof Double b ? Double.compare(a, b) == 0 : next.equals(now);
        if (same) return false;
        write.apply(c, next);
        return true;
    }
}
