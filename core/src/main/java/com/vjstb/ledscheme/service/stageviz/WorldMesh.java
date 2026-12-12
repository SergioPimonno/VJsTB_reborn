package com.vjstb.ledscheme.service.stageviz;

import java.util.List;

/** Immutable world-space visual geometry, in mm, Y up. Shared by live views and future document sources. */
public record WorldMesh(String ownerId, int partIndex, List<Point> vertices, List<List<Integer>> faces) {
    public record Point(double x, double y, double z) {
        public double[] array() { return new double[]{x,y,z}; }
    }
    public WorldMesh {
        vertices=List.copyOf(vertices);
        faces=faces.stream().map(List::copyOf).toList();
    }
    public double[][] points() { return vertices.stream().map(Point::array).toArray(double[][]::new); }
    public double hit(double[] ray) {
        Surface surface=hitSurface(ray);return surface==null?Double.POSITIVE_INFINITY:surface.distance();
    }
    public record Surface(double distance, Point point, Point normal, Point tangent) { }
    /** Real face hit, outward winding normal and a stable face-edge tangent; no AABB approximation. */
    public Surface hitSurface(double[] ray) {
        double nearest=Double.POSITIVE_INFINITY;
        Surface result=null;
        for(var face:faces) {
            double t=StageVizMath.rayHitScreen(ray,face.stream().map(i->vertices.get(i).array()).toArray(double[][]::new));
            if(Double.isFinite(t) && t>=0 && t<nearest){
                double[] a=vertices.get(face.get(0)).array(),b=vertices.get(face.get(1)).array(),c=vertices.get(face.get(2)).array();
                double[] u={b[0]-a[0],b[1]-a[1],b[2]-a[2]},v={c[0]-a[0],c[1]-a[1],c[2]-a[2]};
                double[] n={u[1]*v[2]-u[2]*v[1],u[2]*v[0]-u[0]*v[2],u[0]*v[1]-u[1]*v[0]};
                double un=Math.sqrt(u[0]*u[0]+u[1]*u[1]+u[2]*u[2]),nn=Math.sqrt(n[0]*n[0]+n[1]*n[1]+n[2]*n[2]);
                if(un<1e-10||nn<1e-10)continue;
                nearest=t;result=new Surface(t,new Point(ray[0]+t*ray[3],ray[1]+t*ray[4],ray[2]+t*ray[5]),
                        new Point(n[0]/nn,n[1]/nn,n[2]/nn),new Point(u[0]/un,u[1]/un,u[2]/un));
            }
        }
        return result;
    }
}
