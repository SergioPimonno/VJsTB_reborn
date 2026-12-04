package com.vjstb.ledscheme.addon;

import com.vjstb.ledscheme.service.AppModel;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.List;
import java.util.function.BooleanSupplier;

/** Host-internal core/app SPI. Only the detached scene snapshot is supplied; addon consumers receive DTOs/PNG. */
public interface ProjectImageRenderer {
    List<ProjectImages.Source> catalog(AppModel snapshot);
    Prepared prepare(AppModel snapshot, ProjectImages.Key key);
    default List<ProjectDiagrams.Source> diagrams(AppModel snapshot) {
        throw new AddonException("project_diagrams_unavailable","Project diagrams unavailable");
    }
    default ProjectDiagrams.Rendered diagram(AppModel snapshot,ProjectDiagrams.Key key,int width,int height) {
        throw new AddonException("project_diagrams_unavailable","Project diagrams unavailable");
    }
    interface Prepared {
        ProjectImages.Source source();
        int width();
        int height();
        boolean alpha();
        boolean cropped();
        BufferedImage thumbnail(int maxWidth, int maxHeight);
        /** The host owns this temporary destination; never the user's final target. */
        void writePng(Path temporary, BooleanSupplier cancelled) throws Exception;
    }
}
