package com.vjstb.ledscheme.addon;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/** Image-only project boundary. No mutable scene, renderer or settings object crosses into an addon. */
public final class ProjectImages {
    public enum Kind { SCREEN_MASK, CANVAS_MASK, CANVAS_GAPS, CANVAS_OVERLAY, SCREEN_WIRING, CANVAS_WIRING }
    public record Key(Kind kind, String id) {
        public Key { Objects.requireNonNull(kind); if (id == null || id.isBlank() || id.length() > 1024) throw new IllegalArgumentException("Invalid image source"); }
    }
    public record Source(Key key, String label) {
        public Source { Objects.requireNonNull(key); label = Objects.requireNonNullElse(label, key.id()); }
    }
    public record Catalog(ProjectReadView.Context context, long revision, AddonHost.ProjectContext project, List<Source> sources) {
        public Catalog {
            Objects.requireNonNull(context); Objects.requireNonNull(project); sources = List.copyOf(sources);
            if (revision < 1 || sources.size() > 4096) throw new IllegalArgumentException("Invalid image catalog");
            if (sources.stream().map(Source::key).distinct().count() != sources.size()) throw new IllegalArgumentException("Ambiguous image source");
        }
    }
    public record Preview(ProjectReadView.Context context, long revision, Source source, int sourceWidth, int sourceHeight,
                          boolean alpha, boolean cropped, int width, int height, byte[] png) {
        public Preview {
            Objects.requireNonNull(context); Objects.requireNonNull(source); Objects.requireNonNull(png);
            if (revision < 1 || sourceWidth < 1 || sourceHeight < 1 || width < 1 || height < 1 || width > 2048 || height > 2048 || png.length > 24 * 1024 * 1024)
                throw new IllegalArgumentException("Invalid project image preview");
            png = png.clone();
        }
        @Override public byte[] png() { return png.clone(); }
    }
    /** A completed export belongs to the explicitly captured revision, even if the UI later changes scene. */
    public record Export(ProjectReadView.Context context, long revision, Source source, int width, int height,
                         boolean alpha, boolean cropped, Path file, long bytes) {
        public Export {
            Objects.requireNonNull(context); Objects.requireNonNull(source); Objects.requireNonNull(file);
            if (revision < 1 || width < 1 || height < 1 || bytes < 1) throw new IllegalArgumentException("Invalid project image export");
        }
    }
    private ProjectImages() { }
}
