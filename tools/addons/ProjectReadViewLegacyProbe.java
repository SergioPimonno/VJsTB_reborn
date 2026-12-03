package com.vjstb.ledscheme.addon;

import java.util.List;

/** Compile against the earlier immutable context-only host JAR, then run unchanged
 * against the new host to verify the four-argument Snapshot constructor ABI. */
public final class ProjectReadViewLegacyProbe {
    public static void main(String[] args) {
        var context = new ProjectReadView.Context("legacy-fixture", 1);
        var project = new AddonHost.ProjectContext("p", "Project", "s", "Scene");
        var snapshot = new ProjectReadView.Snapshot(context, 1, project, List.of());
        if (!snapshot.context().equals(context) || !snapshot.project().equals(project) || !snapshot.sheets().isEmpty())
            throw new AssertionError("Legacy Snapshot ABI changed");
        System.out.println("Legacy context-only Snapshot binary passed");
    }
}
