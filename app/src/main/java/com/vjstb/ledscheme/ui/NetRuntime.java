package com.vjstb.ledscheme.ui;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Observable values of the running window that a network reads ({@code ui.stage}, {@code p.screen.power@…}, …).
 * Subscriptions are per path, so a change touches only the elements that read that value: the theme is built once and
 * never recomputes the window (docs/themes/BUILDER_PLAN.md, section "baking a theme").
 *
 * <p>Two kinds of values: pushed ones ({@link #set}) and pulled ones ({@link #pull}), whose supplier reads the model.
 * After the model or the settings change the host calls {@link #refresh()}: every pulled value is read once and only
 * those that really changed notify their readers. Used on the Swing event thread only.</p>
 */
final class NetRuntime {
    private final Map<String, Object> values = new HashMap<>();
    private final Map<String, List<Runnable>> subscribers = new HashMap<>();
    private final Map<String, Supplier<Object>> pulled = new LinkedHashMap<>();
    private final Map<String, Integer> pullUsers = new HashMap<>();
    private int notifications;
    private int refreshReads;

    Object get(String path) {
        return values.get(path);
    }

    void set(String path, Object value) {
        if (Objects.equals(values.put(path, value), value)) return;
        var list = subscribers.get(path);
        if (list == null) return;
        for (Runnable r : new ArrayList<>(list)) {
            notifications++;
            r.run();
        }
    }

    /** Subscribes to paths; the returned handle removes the subscription (a rebuilt repeat drops its old readers). */
    Runnable subscribe(Collection<String> paths, Runnable onChange) {
        var mine = new ArrayList<>(paths);
        for (String p : mine) subscribers.computeIfAbsent(p, k -> new ArrayList<>()).add(onChange);
        return () -> {
            for (String p : mine) {
                var list = subscribers.get(p);
                if (list != null) list.remove(onChange);
            }
        };
    }

    /**
     * Declares that {@code path} is read from the model by {@code reader}. Several elements can declare the same path;
     * it is read once per refresh. The returned handle releases this declaration.
     */
    Runnable pull(String path, Supplier<Object> reader) {
        pulled.putIfAbsent(path, reader);
        pullUsers.merge(path, 1, Integer::sum);
        values.put(path, safe(reader));
        return () -> {
            if (pullUsers.merge(path, -1, Integer::sum) <= 0) {
                pullUsers.remove(path);
                pulled.remove(path);
                values.remove(path);
            }
        };
    }

    /** Reads every pulled value once; readers of changed values are notified. */
    void refresh() {
        for (var entry : new ArrayList<>(pulled.entrySet())) {
            refreshReads++;
            set(entry.getKey(), safe(entry.getValue()));
        }
    }

    private static Object safe(Supplier<Object> reader) {
        try {
            return reader.get();
        } catch (RuntimeException e) {
            return null; // an object that vanished while the model changed reads as "no value"
        }
    }

    /** Number of subscriber calls so far: tests use it to show that one change reaches only its readers. */
    int notifications() {
        return notifications;
    }

    /** Number of pulled reads done by {@link #refresh()} so far. */
    int refreshReads() {
        return refreshReads;
    }

    /** Total subscriptions now (one per reader and path). */
    int subscriptions() {
        int n = 0;
        for (var list : subscribers.values()) n += list.size();
        return n;
    }

    int pulledCount() {
        return pulled.size();
    }
}
