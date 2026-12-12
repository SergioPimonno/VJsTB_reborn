package com.vjstb.ledscheme.service;

import com.vjstb.ledscheme.i18n.UiText;
import com.vjstb.ledscheme.model.*;
import com.vjstb.ledscheme.model.FreeStructure.*;
import java.util.ArrayList;
import java.util.List;

/** Straight visual row, covering the screen's connector interval. No collision/load inference.
 * First instance retains authored orientation; its left connector is translated to (0,0,0).
 * Stop at the first right connector at/past screen width; max 500, no partial result on failure. */
public final class StructureTemplateRow {
    private StructureTemplateRow() { }
    public record Proposal(Assembly assembly, double width, double end) { }
    private static IllegalArgumentException error(String key) { return new IllegalArgumentException(UiText.get("freeStructure",key)); }
    public static void validatePair(Template t) {
        RowPair pair=t.rowPair();
        if(pair==null)throw error("rowNoPair");
        if(pair.leftConnectorId().equals(pair.rightConnectorId()))throw error("rowSame");
        Connector left,right;
        try { left=t.connector(pair.leftConnectorId());right=t.connector(pair.rightConnectorId()); }
        catch(IllegalArgumentException ex){throw error("rowMissing");}
        if(!left.group().equals(right.group()))throw error("rowIncompatible");
    }
    public static Proposal preview(Screen screen, CabinetType type, Template template) {
        if(screen==null||type==null||screen.getCols()<=0||!Double.isFinite(type.getWidthMm())||type.getWidthMm()<=0)throw error("rowWidth");
        if(screen.getScreenPath()!=null||screen.getStructureCurveType()!=ScreenCurveType.FLAT)throw error("rowStraightOnly");
        validatePair(template);
        Connector left=template.connector(template.rowPair().leftConnectorId()),right=template.connector(template.rowPair().rightConnectorId());
        if(FreeStructureGeometry.evaluate(FreeStructureOps.add(Assembly.empty("check"),template,Pose.IDENTITY)).boxes().isEmpty())throw error("rowEmpty");
        double width=screen.getCols()*type.getWidthMm();
        if(!Double.isFinite(width)||width<=0)throw error("rowWidth");
        Pose lp=left.localPose();Pose pose=Pose.of(-lp.x(),-lp.y(),-lp.z(),0,0,0);
        var instances=new ArrayList<Instance>();var joints=new ArrayList<Joint>();
        double end=0;
        for(int n=0;n<500;n++){
            Instance current=Instance.of(template,pose);
            Pose l=FreeStructureOps.worldConnector(current,left.connectorId()),r=FreeStructureOps.worldConnector(current,right.connectorId());
            if(Math.abs(l.y())>1e-6||Math.abs(l.z())>1e-6||Math.abs(r.y())>1e-6||Math.abs(r.z())>1e-6)throw error("rowOffAxis");
            if(r.x()-l.x()<1e-3)throw error("rowNoProgress");
            if(!instances.isEmpty())joints.add(new Joint(FreeStructure.newId(),instances.getLast().id(),right.connectorId(),current.id(),left.connectorId()));
            instances.add(current);end=r.x();
            if(end>=width-1e-6){
                Assembly a=new Assembly(1,FreeStructure.newId(),template.name(),instances,joints,List.of(),screen.getId());
                FreeStructureOps.validate(a);return new Proposal(a,width,end);
            }
            pose=FreeStructureOps.alignConnector(r,left);
        }
        throw error("rowLimit");
    }
}
