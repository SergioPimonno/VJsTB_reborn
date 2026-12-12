package com.vjstb.ledscheme.model;

/** Optional content of a CUSTOM diagram node. Absent in older projects. */
public final class SchemaNote {
    public String text = "";
    public String fontFamily = "Dialog";
    public int fontSize = 16;
    public boolean bold;
    public String alignment = "LEFT";
    public int textColor = 0xff202020;
    public int backgroundColor = 0xfffff4cc;
    public int borderColor = 0xff8a7845;
    public boolean rounded = true;

    public SchemaNote copy() {
        SchemaNote n = new SchemaNote();
        n.text = text; n.fontFamily = fontFamily; n.fontSize = fontSize; n.bold = bold;
        n.alignment = alignment; n.textColor = textColor; n.backgroundColor = backgroundColor;
        n.borderColor = borderColor; n.rounded = rounded;
        return n;
    }
}
