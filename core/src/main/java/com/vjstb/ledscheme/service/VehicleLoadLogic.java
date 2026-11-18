package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.model.*;
import java.util.*;

/** Shared shelf packing from the transport canvas. No Swing, storage or selection side effects.
 * The heuristic preserves the existing UI order, clearance and per-type vertical fallback.
 * Area estimates in VehicleCalc do not prove that these physical placements fit. */
public final class VehicleLoadLogic {
    private VehicleLoadLogic() { }
    public record Packed(List<VehicleLoadPlacement> placements, Map<CaseType,Integer> leftover) { }
    public record Footprint(double widthMm,double depthMm) { }
    public static Footprint footprint(CaseType type,boolean vertical,boolean rotated) {
        double w=vertical?type.getWidthMm():type.getLengthMm(), h=vertical?type.getHeightMm():type.getWidthMm();
        return rotated?new Footprint(h,w):new Footprint(w,h);
    }
    public static Packed pack(VehicleType vehicle, Map<CaseType, Integer> needed, boolean preferVertical) {
        List<VehicleLoadPlacement> placements = new ArrayList<>();
        Map<CaseType, Integer> leftover = new LinkedHashMap<>();
        if (vehicle == null) {
            leftover.putAll(needed);
            return new Packed(placements, leftover);
        }

        record Slot(CaseType type, int units, double footprintWMm, double footprintHMm, boolean vertical) {
        }
        List<Slot> slots = new ArrayList<>();
        for (Map.Entry<CaseType, Integer> entry : needed.entrySet()) {
            CaseType type = entry.getKey();
            int count = entry.getValue();
            if (count <= 0) {
                continue;
            }
            if (preferVertical && type.getLengthMm() <= vehicle.getCargoHeightMm()) {
                // "На попа" — без штабелирования, одна штука на клетку.
                for (int i = 0; i < count; i++) {
                    slots.add(new Slot(type, 1, type.getWidthMm(), type.getHeightMm(), true));
                }
                continue;
            }
            int heightCap = (int) Math.floor(vehicle.getCargoHeightMm() / type.getHeightMm());
            if (heightCap < 1) {
                leftover.merge(type, count, Integer::sum);
                continue;
            }
            int effectiveStack = Math.max(1, Math.min(type.getMaxStackCount(), heightCap));
            int remaining = count;
            while (remaining > 0) {
                int units = Math.min(effectiveStack, remaining);
                slots.add(new Slot(type, units, type.getLengthMm(), type.getWidthMm(), false));
                remaining -= units;
            }
        }
        slots.sort((a, b) -> Double.compare(b.footprintWMm() * b.footprintHMm(), a.footprintWMm() * a.footprintHMm()));

        // Centre each physical case in its clearance envelope. Previously the next case started
        // after only the previous case's clearance, violating (a.clearance+b.clearance)/2 when
        // the next type had the larger value. Subtract the shared minimum half-clearance so
        // uniform-clearance layouts keep their exact old positions (first case at the wall).
        double minClearance = slots.stream().mapToDouble(s -> s.type().getClearanceMm()).min().orElse(0);

        double cargoL = vehicle.getCargoLengthMm();
        double cargoW = vehicle.getCargoWidthMm();
        double curX = 0;
        double curY = 0;
        double rowH = 0;
        for (Slot slot : slots) {
            double clearance = slot.type().getClearanceMm();
            double w = slot.footprintWMm() + clearance;
            double h = slot.footprintHMm() + clearance;
            boolean rotated = false;
            if (w > cargoL) {
                double rw = slot.footprintHMm() + clearance;
                double rh = slot.footprintWMm() + clearance;
                if (rw <= cargoL) {
                    w = rw;
                    h = rh;
                    rotated = true;
                }
            }
            if (w > cargoL) {
                leftover.merge(slot.type(), slot.units(), Integer::sum);
                continue;
            }
            if (curX + w > cargoL) {
                curX = 0;
                curY += rowH;
                rowH = 0;
            }
            if (curY + h > cargoW) {
                leftover.merge(slot.type(), slot.units(), Integer::sum);
                continue;
            }
            VehicleLoadPlacement p = new VehicleLoadPlacement();
            p.setCaseTypeId(slot.type().getId());
            p.setRotated(rotated);
            p.setVertical(slot.vertical());
            p.setXMm(curX + (clearance - minClearance) / 2);
            p.setYMm(curY + (clearance - minClearance) / 2);
            p.setStackCount(slot.units());
            placements.add(p);
            curX += w;
            rowH = Math.max(rowH, h);
        }
        return new Packed(placements, leftover);
    }

}
