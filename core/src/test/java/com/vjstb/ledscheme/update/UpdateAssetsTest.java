package com.vjstb.ledscheme.update;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** Multiple Mac products/CPUs must not turn GitHub asset order into the update selection. */
class UpdateAssetsTest {
    @Test void nativePackageMatchesProductAndCpu() {
        assertEquals("led-scheme-v3.0.jar",UpdateManager.assetNameFor("v3.0","Windows 11","amd64",true));
        assertEquals("AVM_Toolbox-v3.0-mac-arm64.dmg",UpdateManager.assetNameFor("v3.0","Mac OS X","aarch64",true));
        assertEquals("AVE_ToolBox-v3.0-mac-x64.dmg",UpdateManager.assetNameFor("v3.0","Mac OS X","x86_64",false));
        assertEquals("AVM_Toolbox-v3.0-linux.deb",UpdateManager.assetNameFor("v3.0","Linux","amd64",true));
    }
    @Test void githubOrderCannotSwitchProductOrArchitecture() throws Exception {
        var assets=new ObjectMapper().readTree("""
            [{"name":"AVM_Toolbox-v3.0-mac-x64.dmg","browser_download_url":"wrong-profile"},
             {"name":"AVE_ToolBox-v3.0-mac-x64.dmg","browser_download_url":"wrong-cpu"},
             {"name":"AVE_ToolBox-v3.0-mac-arm64.dmg","browser_download_url":"correct"}]
            """);
        assertEquals("correct",UpdateManager.selectAssetUrl(assets,"AVE_ToolBox-v3.0-mac-arm64.dmg"));
        assertNull(UpdateManager.selectAssetUrl(assets,"AVM_Toolbox-v3.0-mac-arm64.dmg"));
    }
    @Test void oldEngineerReleasesStillResolveWithoutGivingThemToManagers() throws Exception {
        var assets=new ObjectMapper().readTree("""
            [{"name":"AVE_ToolBox-v2.7-mac.dmg","browser_download_url":"legacy"}]
            """);
        assertEquals("legacy",UpdateManager.selectAssetUrl(assets,"AVE_ToolBox-v2.7-mac-x64.dmg"));
        assertNull(UpdateManager.selectAssetUrl(assets,"AVM_Toolbox-v2.7-mac-x64.dmg"));
    }
}
