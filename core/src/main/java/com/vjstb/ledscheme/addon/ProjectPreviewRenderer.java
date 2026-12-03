package com.vjstb.ledscheme.addon;

import com.vjstb.ledscheme.service.AppModel;
import java.awt.image.BufferedImage;

/** Host-internal core/app SPI, loaded only from the host classloader. The model
 * passed here is an isolated host snapshot; addon consumers receive only PNG. */
public interface ProjectPreviewRenderer {
    BufferedImage network(AppModel snapshot, int maxWidth, int maxHeight);
}
