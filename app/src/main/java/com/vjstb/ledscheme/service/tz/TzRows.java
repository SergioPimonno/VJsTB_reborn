package com.vjstb.ledscheme.service.tz;

import java.util.ArrayList;
import java.util.List;

/** Shared horizontal row geometry for PDF and editable Word tables. Widths fit the page proportionally. */
public final class TzRows {
    private TzRows() { }
    public record Column(TzDocument.Section section, double leftPercent, double widthPercent) { }
    public static List<List<Column>> arrange(List<TzDocument.Section> sections) {
        List<List<TzDocument.Section>> groups = new ArrayList<>();
        for (var section : sections) {
            boolean pageBreak = section.elements().stream().anyMatch(TzDocument.PageBreak.class::isInstance);
            boolean previousBreak = !groups.isEmpty() && groups.getLast().getLast().elements().stream().anyMatch(TzDocument.PageBreak.class::isInstance);
            if (groups.isEmpty() || !section.layout().isBesidePrevious() || pageBreak || previousBreak) groups.add(new ArrayList<>());
            groups.getLast().add(section);
        }
        List<List<Column>> result = new ArrayList<>();
        for (var group : groups) {
            List<Column> columns = new ArrayList<>();
            if (group.size() == 1) {
                var s = group.getFirst(); double w = s.layout().getWidthPercent();
                double x = s.layout().getLeftPercent();
                if (x < 0) x = s.id().equals("logo") ? (100 - w) / 2 : 0;
                columns.add(new Column(s, Math.min(x, 100 - w), w));
            } else {
                double gap = Math.min(2, 20.0 / group.size()), wanted = 0;
                for (var s : group) wanted += s.layout().getWidthPercent();
                double factor = Math.min(1, (100 - gap * (group.size() - 1)) / wanted);
                double cursor = 0, remaining = wanted * factor + gap * (group.size() - 1);
                for (var s : group) {
                    double w = s.layout().getWidthPercent() * factor;
                    double x = Math.max(cursor, Math.min(Math.max(0, s.layout().getLeftPercent()), 100 - remaining));
                    columns.add(new Column(s, x, w)); cursor = x + w + gap; remaining -= w + gap;
                }
            }
            result.add(List.copyOf(columns));
        }
        return List.copyOf(result);
    }
}
