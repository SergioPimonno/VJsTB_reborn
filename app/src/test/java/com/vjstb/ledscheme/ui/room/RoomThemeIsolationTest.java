package com.vjstb.ledscheme.ui.room;

import com.vjstb.ledscheme.ui.Palette;
import java.awt.Color;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RoomThemeIsolationTest {
    @Test void printRenderingCannotChangeGlobalPaletteOrOtherThreadsEvenOnFailure() {
        RoomTheme original=RoomTheme.current();Color bg=Palette.BG,text=Palette.TEXT;
        assertThrows(IllegalStateException.class,()->RoomTheme.withPrintTheme(()->{
            assertFalse(RoomTheme.current().dark);assertEquals(Color.WHITE,RoomTheme.current().panel);
            assertSame(bg,Palette.BG);assertSame(text,Palette.TEXT);
            assertSame(original,CompletableFuture.supplyAsync(RoomTheme::current).join());
            throw new IllegalStateException("synthetic render failure");
        }));
        assertSame(original,RoomTheme.current());assertSame(bg,Palette.BG);
    }
}
