package com.vjstb.ledscheme.addon;

import java.awt.image.BufferedImage;
import java.util.*;

/** Detached images and explicit hit regions of existing project drawings. No live status or model writes. */
public final class ProjectDiagrams {
    private ProjectDiagrams(){}
    public enum Kind { SIGNAL, NETWORK }
    public record Key(Kind kind,String id){public Key{Objects.requireNonNull(kind);text(id);}}
    public record Source(Key key,String label){public Source{Objects.requireNonNull(key);Objects.requireNonNull(label);}}
    public record Screen(String id,String label){public Screen{text(id);Objects.requireNonNull(label);}}
    public record Catalog(ProjectReadView.Context context,long revision,AddonHost.ProjectContext project,
                          List<Source> sources,List<Screen> screens){
        public Catalog{Objects.requireNonNull(context);Objects.requireNonNull(project);sources=List.copyOf(sources);screens=List.copyOf(screens);
            if(revision<1||sources.size()>1001||screens.size()>4096||
                    sources.stream().map(Source::key).distinct().count()!=sources.size()||
                    screens.stream().map(Screen::id).distinct().count()!=screens.size())throw new IllegalArgumentException("Invalid diagram catalog");}
    }
    public record Anchor(String sourceKind,String sourceId,double x,double y,double width,double height){
        public Anchor{
            if(!Set.of("schemaNode","networkPlacement").contains(sourceKind))throw new IllegalArgumentException("Invalid reference kind");
            text(sourceId);
            if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(width)||!Double.isFinite(height)||width<0||height<0)
                throw new IllegalArgumentException("Invalid anchor");
        }
    }
    public record Preview(ProjectReadView.Context context,long revision,Key key,int width,int height,byte[] png,List<Anchor> anchors){
        public Preview{Objects.requireNonNull(context);Objects.requireNonNull(key);Objects.requireNonNull(png);anchors=List.copyOf(anchors);
            if(revision<1||width<1||height<1||width>2048||height>2048||png.length>8*1024*1024||anchors.size()>10000)
                throw new IllegalArgumentException("Invalid diagram preview");
            png=png.clone();
        }
        @Override public byte[] png(){return png.clone();}
    }
    /** Host-internal renderer result. Never returned across the addon API. */
    public record Rendered(BufferedImage image,List<Anchor> anchors){
        public Rendered{Objects.requireNonNull(image);anchors=List.copyOf(anchors);}
    }
    private static void text(String value){if(value==null||value.isBlank()||value.length()>256)throw new IllegalArgumentException("Invalid ID");}
}
