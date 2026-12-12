package com.vjstb.ledscheme.model;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Version 1 visual assembly contract. Millimetres; right-handed X right, Y up, Z towards the viewer.
 * No materials, load limits or inferred weights. Records own their data, including mutable SDK PhysicalPart values. */
public final class FreeStructure {
    private FreeStructure() { }
    public static String newId() { return UUID.randomUUID().toString(); }
    public static String text(String value) {
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Required value is empty");
        return value;
    }
    public static double finite(double value) {
        if (!Double.isFinite(value)) throw new IllegalArgumentException("Non-finite coordinate or dimension");
        return value == 0 ? 0 : value;
    }

    /** Unit quaternion, vector first, scalar last. Identity and sign canonicalization survive JSON round trips. */
    public record Pose(double x, double y, double z, double qx, double qy, double qz, double qw) {
        public static final Pose IDENTITY = new Pose(0, 0, 0, 0, 0, 0, 1);
        public Pose {
            x = finite(x); y = finite(y); z = finite(z);
            finite(qx); finite(qy); finite(qz); finite(qw);
            double n = Math.hypot(Math.hypot(qx, qy), Math.hypot(qz, qw));
            if (!Double.isFinite(n) || n < 1e-12) throw new IllegalArgumentException("Invalid orientation");
            if (Math.abs(n - 1) > 1e-14) { qx /= n; qy /= n; qz /= n; qw /= n; }
            if (qw < 0 || (qw == 0 && (qx < 0 || (qx == 0 && (qy < 0 || (qy == 0 && qz < 0)))))) {
                qx = -qx; qy = -qy; qz = -qz; qw = -qw;
            }
            qx = finite(qx); qy = finite(qy); qz = finite(qz); qw = finite(qw);
        }
        /** Same Ry(yaw) * Rx(pitch) * Rz(roll) convention as StructureOrient. */
        public static Pose of(double x, double y, double z, double yaw, double pitch, double roll) {
            double a = Math.toRadians(finite(yaw)) / 2, b = Math.toRadians(finite(pitch)) / 2,
                    c = Math.toRadians(finite(roll)) / 2;
            return new Pose(x, y, z, 0, Math.sin(a), 0, Math.cos(a))
                    .compose(new Pose(0, 0, 0, Math.sin(b), 0, 0, Math.cos(b)))
                    .compose(new Pose(0, 0, 0, 0, 0, Math.sin(c), Math.cos(c)));
        }
        public Vec point(double lx, double ly, double lz) {
            double tx = 2 * (qy * lz - qz * ly), ty = 2 * (qz * lx - qx * lz), tz = 2 * (qx * ly - qy * lx);
            return new Vec(x + lx + qw * tx + qy * tz - qz * ty,
                    y + ly + qw * ty + qz * tx - qx * tz, z + lz + qw * tz + qx * ty - qy * tx);
        }
        public Pose compose(Pose b) {
            Vec p = point(b.x, b.y, b.z);
            return new Pose(p.x, p.y, p.z,
                    qw*b.qx + qx*b.qw + qy*b.qz - qz*b.qy,
                    qw*b.qy - qx*b.qz + qy*b.qw + qz*b.qx,
                    qw*b.qz + qx*b.qy - qy*b.qx + qz*b.qw,
                    qw*b.qw - qx*b.qx - qy*b.qy - qz*b.qz);
        }
        public Pose inverse() {
            Pose r = new Pose(0, 0, 0, -qx, -qy, -qz, qw);
            Vec p = r.point(-x, -y, -z);
            return new Pose(p.x, p.y, p.z, r.qx, r.qy, r.qz, r.qw);
        }
    }
    public record Vec(double x, double y, double z) {
        public Vec { finite(x); finite(y); finite(z); }
    }
    /** Compatible frames have the SAME explicit group and all three axes coincide at the joint.
     * The author sets both local orientations; no implicit normal reversal or mechanical compatibility inference. */
    public record Connector(String connectorId, String name, String group, Pose localPose) {
        public Connector { text(connectorId); text(name); text(group); Objects.requireNonNull(localPose); }
    }
    /** Optional authored roles; no new coordinates and no inferred mechanical properties. */
    public record RowPair(String leftConnectorId, String rightConnectorId) {
        public RowPair { text(leftConnectorId); text(rightConnectorId); }
    }
    public record Endpoint(String instanceId, String connectorId) { }
    public record Template(String templateId, int revision, String name, List<PhysicalPart> parts,
                           List<Connector> connectors, List<Pose> partPoses, List<Integer> hiddenParts, RowPair rowPair) {
        public Template(String id, int revision, String name, List<PhysicalPart> parts, List<Connector> connectors,
                        List<Pose> partPoses, List<Integer> hiddenParts) {
            this(id, revision, name, parts, connectors, partPoses, hiddenParts, null);
        }
        public Template(String id, int revision, String name, List<PhysicalPart> parts, List<Connector> connectors) {
            this(id, revision, name, parts, connectors, List.of(), List.of());
        }
        public Template {
            text(templateId); text(name);
            if (revision < 1) throw new IllegalArgumentException("Invalid template revision");
            if (parts == null || parts.isEmpty()) throw new IllegalArgumentException("Template has no geometry");
            for (PhysicalPart p : parts) {
                Objects.requireNonNull(p);
                if (finite(p.getWidthMm()) <= 0 || finite(p.getDepthMm()) <= 0 || finite(p.getHeightMm()) <= 0)
                    throw new IllegalArgumentException("Dimensions must be positive");
                finite(p.getXMm()); finite(p.getYMm()); finite(p.getZMm());
                if (p.getWeightKg() != null && finite(p.getWeightKg()) < 0) throw new IllegalArgumentException("Negative weight");
            }
            parts = List.copyOf(PhysicalPart.copyOf(parts));
            connectors = List.copyOf(Objects.requireNonNull(connectors));
            partPoses = partPoses == null ? List.of() : List.copyOf(partPoses);
            hiddenParts = hiddenParts == null ? List.of() : List.copyOf(hiddenParts);
            if (!partPoses.isEmpty() && partPoses.size() != parts.size()) throw new IllegalArgumentException("Invalid block poses");
            for (int index : hiddenParts) if (index < 0 || index >= parts.size()) throw new IllegalArgumentException("Invalid hidden block");
            var ids = new HashSet<String>();
            for (Connector c : connectors) if (!ids.add(c.connectorId())) throw new IllegalArgumentException("Duplicate connector ID");
        }
        @Override public List<PhysicalPart> parts() { return List.copyOf(PhysicalPart.copyOf(parts)); }
        /** Additional transform of the authored block, before the instance transform. Empty means legacy identity. */
        public Pose partPose(int index) { return partPoses.isEmpty() ? Pose.IDENTITY : partPoses.get(index); }
        public Connector connector(String id) {
            return connectors.stream().filter(c -> c.connectorId().equals(id)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Missing connector: " + id));
        }
        /** Canonical binary fingerprint, independent of JSON property order, locale and library state. */
        public String sha256() {
            try {
                var bytes = new ByteArrayOutputStream(); var out = new DataOutputStream(bytes);
                out.writeInt(1); write(out, templateId); out.writeInt(revision); write(out, name);
                out.writeInt(parts.size());
                for (PhysicalPart p : parts) {
                    write(out, p.getName());
                    for (double d : new double[]{p.getWidthMm(),p.getDepthMm(),p.getHeightMm(),p.getXMm(),p.getYMm(),p.getZMm()}) out.writeDouble(d);
                    out.writeBoolean(p.getWeightKg() != null); if (p.getWeightKg() != null) out.writeDouble(p.getWeightKg());
                }
                out.writeInt(connectors.size());
                for (Connector c : connectors) {
                    write(out,c.connectorId()); write(out,c.name()); write(out,c.group()); Pose p=c.localPose();
                    for (double d : new double[]{p.x,p.y,p.z,p.qx,p.qy,p.qz,p.qw}) out.writeDouble(d);
                }
                // Keep the original fingerprint byte-for-byte for historical templates.
                if (!partPoses.isEmpty() || !hiddenParts.isEmpty()) {
                    out.writeInt(2); out.writeInt(partPoses.size());
                    for (Pose p : partPoses) for (double d : new double[]{p.x,p.y,p.z,p.qx,p.qy,p.qz,p.qw}) out.writeDouble(d);
                    out.writeInt(hiddenParts.size()); for (int index : hiddenParts) out.writeInt(index);
                }
                if (rowPair != null) {
                    out.writeInt(3); write(out,rowPair.leftConnectorId()); write(out,rowPair.rightConnectorId());
                }
                return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()));
            } catch (java.io.IOException | java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
        }
        private static void write(DataOutputStream out, String s) throws java.io.IOException {
            if (s == null) { out.writeInt(-1); return; }
            byte[] b=s.getBytes(StandardCharsets.UTF_8); out.writeInt(b.length); out.write(b);
        }
    }
    public record Instance(String id, Template templateSnapshot, String snapshotSha256, Pose pose) {
        public Instance {
            text(id); Objects.requireNonNull(templateSnapshot); Objects.requireNonNull(pose);
            if (!templateSnapshot.sha256().equals(snapshotSha256)) throw new IllegalArgumentException("Template snapshot checksum mismatch");
        }
        public static Instance of(Template template, Pose pose) { return new Instance(newId(), template, template.sha256(), pose); }
        public Instance withPose(Pose p) { return new Instance(id, templateSnapshot, snapshotSha256, p); }
    }
    public record Joint(String id, String aInstanceId, String aConnectorId, String bInstanceId, String bConnectorId) {
        public Joint { text(id); text(aInstanceId); text(aConnectorId); text(bInstanceId); text(bConnectorId); }
    }
    public record Group(String id, String name, List<String> members) {
        public Group { text(id); text(name); members=List.copyOf(members); if(members.size()<2) throw new IllegalArgumentException("Group needs two elements"); }
    }
    /** Null screenId keeps legacy scene coordinates. Otherwise every pose is relative to that screen's origin. */
    public record Assembly(int formatVersion, String id, String name, List<Instance> instances, List<Joint> joints, List<Group> groups, String screenId) {
        public Assembly(int version, String id, String name, List<Instance> instances, List<Joint> joints, List<Group> groups) {
            this(version,id,name,instances,joints,groups,null);
        }
        public Assembly(int version, String id, String name, List<Instance> instances, List<Joint> joints) {
            this(version,id,name,instances,joints,List.of());
        }
        public Assembly {
            if (formatVersion != 1) throw new IllegalArgumentException("Unsupported free structure format: " + formatVersion);
            text(id); text(name); instances = List.copyOf(instances); joints = List.copyOf(joints);
            groups = groups == null ? List.of() : List.copyOf(groups);
        }
        public static Assembly empty(String name) { return new Assembly(1, newId(), name, List.of(), List.of()); }
        public static Assembly forScreen(String name, String screenId) {
            return new Assembly(1,newId(),name,List.of(),List.of(),List.of(),text(screenId));
        }
        public Instance instance(String id) { return instances.stream().filter(i -> i.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Missing instance: " + id)); }
    }
}
