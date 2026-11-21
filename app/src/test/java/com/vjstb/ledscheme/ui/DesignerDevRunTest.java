package com.vjstb.ledscheme.ui;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** Dev helper, off by default: starts the designer dev server for a manual or browser-driven check. */
class DesignerDevRunTest {
    @Test
    void run() throws Exception {
        String port = System.getProperty("designer.dev.port");
        Assumptions.assumeTrue(port != null);
        DesignerDevServer.main(new String[] {port, System.getProperty("designer.dev.out"), "15"});
    }
}
