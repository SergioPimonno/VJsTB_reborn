package com.vjstb.ledscheme.addon;

import com.vjstb.ledscheme.api.ApiException;
import com.vjstb.ledscheme.api.render.NetworkVisualApiExtension;
import com.vjstb.ledscheme.service.AppModel;
import java.awt.image.BufferedImage;

/** Reuses the existing host network renderer. No panel, ping or device access. */
public final class NetworkProjectPreviewRenderer implements ProjectPreviewRenderer {
    public BufferedImage network(AppModel snapshot, int maxWidth, int maxHeight) {
        try { return NetworkVisualApiExtension.preview(snapshot, maxWidth, maxHeight).image(); }
        catch (ApiException failure) { throw new AddonException(failure.code(), failure.getMessage()); }
    }
}
