package com.vjstb.ledscheme;

/** Launcher identity keeps installed manager and engineer workstations separate. */
public final class ProductIdentity {
    private ProductIdentity() {}
    public static boolean isManager() { return "avm".equals(System.getProperty("ave.product")); }
    public static boolean isInstalledProduct() {
        return isManager() || "ave".equals(System.getProperty("ave.product"));
    }
    public static String name() { return isManager() ? "AVM_Toolbox" : "AVE_ToolBox"; }
    public static String defaultDataDirectory() { return isManager() ? ".avm-toolbox" : ".led-scheme"; }
}
