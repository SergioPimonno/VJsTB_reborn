package com.vjstb.ledscheme.service.stageviz;

import com.vjstb.ledscheme.model.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Regression: an empty triangle corner must neither render nor intercept a mouse ray;
 * depth and screen placement must preserve the silhouette for every quarter turn. */
class CabinetMeshTest {
    @Test void triangleHasOnlyThreeCornersAndCannotBePickedThroughItsCutout() {
        var p = new StageVizPlacement("s", 0, 0, 0, 0);
        for (int quarter = 0; quarter < 4; quarter++) {
            var mesh = CabinetMesh.of(CabinetShape.TRIANGLE, quarter * 90, 0, 0, 500, 1000, 73, 250, 0, 0);
            assertEquals(6, mesh.vertices().length);
            var face = java.util.Arrays.copyOf(mesh.world(p, 500, 1000), 3);
            double[][] removed = {{.9,.1}, {.9,.9}, {.1,.9}, {.1,.1}};
            var q = removed[quarter];
            assertTrue(Double.isNaN(StageVizMath.rayHitScreen(new double[]{q[0]*500-250, 1000-q[1]*1000, 100, 0,0,-1}, face)));
            double cx = 0, cy = 0;
            for (var v : face) { cx += v[0]/3; cy += v[1]/3; }
            assertEquals(100, StageVizMath.rayHitScreen(new double[]{cx,cy,100,0,0,-1}, face), 1e-8);
            for (int i = 0; i < 3; i++) assertEquals(73, mesh.vertices()[i][2] - mesh.vertices()[i+3][2], 1e-8);
        }
    }

    @Test void roundCabinetDoesNotOccupyTheRectangleCorners() {
        var mesh = CabinetMesh.of(CabinetShape.ROUND, 0, 0, 0, 1000, 500, 80, 500, 0, 0);
        var face = java.util.Arrays.copyOf(mesh.world(new StageVizPlacement("s",0,0,0,0),1000,500),mesh.uv().length);
        assertTrue(Double.isNaN(StageVizMath.rayHitScreen(new double[]{490,490,100,0,0,-1},face)));
        assertEquals(100,StageVizMath.rayHitScreen(new double[]{0,250,100,0,0,-1},face),1e-8);
    }

    @Test void localCurveAndScreenYawComposeWithoutChangingDepth() {
        var mesh = CabinetMesh.of(null,0,0,0,500,1000,73,700,200,30);
        var world = mesh.world(new StageVizPlacement("s",100,400,600,60),1400,1000);
        for (int i=0;i<4;i++) {
            assertEquals(73,world[i][0]-world[i+4][0],1e-8);
            assertEquals(world[i][2],world[i+4][2],1e-8);
        }
    }
}
