package com.vjstb.ledscheme.devicetessera;

import java.util.*;

/** Fixed read-only subset of Tessera IP Control 3.5.2 r2, pp. 64-70.
 * GET alone is NOT read-only in this protocol: ?set= performs a write.
 * This library has no transport. A future transport must use these exact targets,
 * reject redirects and re-check identity before using a configured profile. */
public final class TesseraContract {
    public static final String DOCUMENT = "https://dl.bromptontech.com/tessera/docs/TesseraIPControlAPI3_5_2_r2.pdf";
    public static final String DOCUMENT_SHA256 = "38b5cae325063c297e0fd0217d67b73ce94010fe49e144679af20fb3a6ec7079";
    public static final String SOFTWARE_VERSION = "3.5.2";
    public enum Model { M2, S4, S8, T1, T8, SX40 }
    public enum Type { TEXT, MODEL, VERSION, BOOLEAN, RPM, TEMPERATURE }

    public enum Field {
        PROCESSOR_TYPE("system/processor-type", Type.MODEL),
        SERIAL_NUMBER("system/serial-number", Type.TEXT),
        SOFTWARE("system/software-version", Type.VERSION),
        PROCESSOR_NAME("system/processor-name", Type.TEXT),
        PROJECT_NAME("project/name", Type.TEXT),
        CURRENT_DATE_TIME("system/current-date-time", Type.TEXT),
        UPTIME("system/uptime", Type.TEXT),
        CASE_ONE_RPM("system/fan/case/one/speed", Type.RPM),
        CASE_ONE_ACTIVE("system/fan/case/one/status", Type.BOOLEAN),
        CASE_TWO_RPM("system/fan/case/two/speed", Type.RPM),
        CASE_TWO_ACTIVE("system/fan/case/two/status", Type.BOOLEAN),
        FPGA_RPM("system/fan/fpga/speed", Type.RPM, Model.SX40, Model.S8),
        FPGA_ACTIVE("system/fan/fpga/status", Type.BOOLEAN, Model.SX40, Model.S8),
        AMBIENT_C("system/temperature/ambient", Type.TEMPERATURE, Model.SX40, Model.S8),
        CPU_C("system/temperature/cpu", Type.TEMPERATURE, Model.SX40, Model.S8),
        DSP_C("system/temperature/dsp", Type.TEMPERATURE, Model.M2, Model.T1, Model.S4),
        COPPER_A_C("system/temperature/ethernet/copper/a", Type.TEMPERATURE, Model.SX40, Model.S8),
        COPPER_B_C("system/temperature/ethernet/copper/b", Type.TEMPERATURE, Model.SX40, Model.S8),
        SFP_A_C("system/temperature/ethernet/sfp/a", Type.TEMPERATURE, Model.SX40, Model.S8),
        SFP_B_C("system/temperature/ethernet/sfp/b", Type.TEMPERATURE, Model.SX40, Model.S8),
        SFP_C_C("system/temperature/ethernet/sfp/c", Type.TEMPERATURE, Model.SX40, Model.S8),
        SFP_D_C("system/temperature/ethernet/sfp/d", Type.TEMPERATURE, Model.SX40, Model.S8),
        FPGA_C("system/temperature/fpga", Type.TEMPERATURE, Model.SX40, Model.S8, Model.M2),
        FRONT_C("system/temperature/front", Type.TEMPERATURE, Model.M2),
        GPU_C("system/temperature/gpu", Type.TEMPERATURE, Model.SX40, Model.S8),
        MAIN_C("system/temperature/main", Type.TEMPERATURE, Model.SX40, Model.S8),
        PSU_C("system/temperature/psu", Type.TEMPERATURE, Model.SX40, Model.S8),
        REAR_C("system/temperature/rear", Type.TEMPERATURE, Model.M2);

        private final String target;
        private final Type type;
        private final Set<Model> models;
        Field(String path, Type type, Model... models) {
            this.target = "/api/" + path; this.type = type;
            this.models = models.length == 0 ? Set.copyOf(EnumSet.allOf(Model.class)) : Set.of(models);
        }
        public String target() { return target; }
        public String leaf() { return target.substring(target.lastIndexOf('/') + 1); }
        public Type type() { return type; }
        public Set<Model> models() { return models; }
        public String unit() { return type == Type.RPM ? "RPM" : type == Type.TEMPERATURE ? "Celsius" : ""; }
    }

    private static final Set<Field> IDENTITY = Set.of(Field.PROCESSOR_TYPE, Field.SERIAL_NUMBER, Field.SOFTWARE);
    private final Model model;
    private final Set<Field> fields;
    private TesseraContract(Model model, Set<Field> fields) { this.model = model; this.fields = Set.copyOf(fields); }

    /** Unqualified bootstrap may only ask for identity; no assumed model/sensors. */
    public static TesseraContract identity() { return new TesseraContract(null, IDENTITY); }

    /** Documentary scope, not a claim that hardware has passed qualification.
     * Exact wire spelling is intentional: unknown firmware must be reviewed. */
    public static TesseraContract forProfile(String processorType, String softwareVersion) {
        if (!SOFTWARE_VERSION.equals(softwareVersion)) throw new IllegalArgumentException("firmware_not_qualified");
        Model model = parseModel(processorType);
        if (model == null) throw new IllegalArgumentException("model_not_qualified");
        var fields = EnumSet.noneOf(Field.class);
        for (var field : Field.values()) if (field.models.contains(model)) fields.add(field);
        return new TesseraContract(model, fields);
    }

    static Model parseModel(String value) {
        if (value == null) return null;
        for (var model : Model.values()) if (model.name().toLowerCase(Locale.ROOT).equals(value)) return model;
        return null;
    }
    public Model model() { return model; }
    public Set<Field> fields() { return fields; }

    /** Match the raw request target, with no decoding, normalization or redirects.
     * No query (including an empty query), fragment, body, branch listing or help.
     * The caller must send the returned Field.target(), not a separate raw URL. */
    public Field requireRead(String method, String rawTarget, int bodyBytes) {
        if (!"GET".equals(method) || bodyBytes != 0) throw new IllegalArgumentException("read_not_allowed");
        for (var field : fields) if (field.target.equals(rawTarget)) return field;
        throw new IllegalArgumentException("read_not_allowed");
    }
}
