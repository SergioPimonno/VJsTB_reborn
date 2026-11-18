package com.vjstb.ledscheme.api;

/** A bounded preview. HTTP returns PNG base64; MCP also emits a native image content block. */
public record ApiImage(String mimeType, int width, int height, int sourceWidth, int sourceHeight, String data) { }
