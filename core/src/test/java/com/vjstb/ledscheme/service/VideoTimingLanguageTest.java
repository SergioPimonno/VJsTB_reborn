package com.vjstb.ledscheme.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.vjstb.ledscheme.i18n.UiText;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;

/** Link captions can change with the interface language. Their bandwidth and DSC checks must agree. */
@Isolated
class VideoTimingLanguageTest {
    @Test
    void translatedLinksRetainBandwidthAndCompatibility() {
        String previous = UiText.locale().getLanguage();
        try {
            UiText.initialize("ru");
            var russian = VideoTimingCalc.localizedLinkStandards();
            assertEquals(VideoTimingCalc.LINK_STANDARDS, russian);
            UiText.initialize("en");
            var english = VideoTimingCalc.localizedLinkStandards();
            assertEquals(russian.size(), english.size());
            assertTrue(english.stream().anyMatch(link -> link.group().endsWith("(2 lanes)")));
            assertTrue(english.stream().anyMatch(link -> link.name().equals("DVI-DL (dual-link, 165 MHz)")));
            assertTrue(english.stream().anyMatch(link -> link.name().equals("HDMI 2.1 FRL2 (6 GHz/3 lanes)")));

            var input = new VideoTimingCalc.Input(3840, 2160, 60, false, false, false, 80, 6);
            for (var standard : VideoTimingCalc.Standard.values()) {
                var timing = VideoTimingCalc.compute(standard, input);
                for (int i = 0; i < russian.size(); i++) {
                    var ru = russian.get(i);
                    var en = english.get(i);
                    assertEquals(ru.maxBps(), en.maxBps());
                    assertEquals(ru.dscCapable(), en.dscCapable());
                    for (var color : VideoTimingCalc.ColorFormat.values()) {
                        for (int bits : new int[]{8, 10}) {
                            assertEquals(VideoTimingCalc.checkLink(ru, timing, bits, color),
                                    VideoTimingCalc.checkLink(en, timing, bits, color), en.name());
                        }
                    }
                }
            }
        } finally {
            UiText.initialize(previous);
        }
    }
}
