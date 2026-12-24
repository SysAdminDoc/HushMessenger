package app.hushmessenger.extension;

import java.util.Arrays;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {28, 36})
public class BubbleCornersTest {
    /** 591's radii on a 3x screen: the small inner corner and the big outer one, in px. */
    private static final int SMALL = 12, BIG = 54;

    @Before public void reset() {
        Settings.initialize(RuntimeEnvironment.getApplication());
        Settings.preferences.edit().clear().commit();
        Settings.activeAt.clear();
        CrashGuard.resetForTests();
        BubbleCorners.resetForTests();
    }

    @After public void forget() {
        BubbleCorners.resetForTests();
    }

    /** What the holder ends up with: its small field, then its big one, each asked beside the other. */
    private static int[] corners() {
        return new int[] {BubbleCorners.corner(SMALL, BIG), BubbleCorners.corner(BIG, SMALL)};
    }

    @Test public void offKeepsMessengersCornersRoundEvensThemOutAndSquareWinsOverRound() {
        assertArrayEquals(new int[] {SMALL, BIG}, corners());
        assertNull(Settings.heldUntilRestart(BubbleCorners.ROUND));

        BubbleCorners.resetForTests();
        Settings.preferences.edit().putBoolean(BubbleCorners.ROUND, true).commit();
        assertArrayEquals("Round gives every corner the big radius", new int[] {BIG, BIG}, corners());
        assertTrue(Settings.lastActive(BubbleCorners.ROUND) > 0);

        BubbleCorners.resetForTests();
        Settings.preferences.edit().putBoolean(BubbleCorners.SQUARE, true).commit();
        int square = BubbleCorners.squarePx();
        assertTrue(square > 0 && square < SMALL);
        assertArrayEquals("Square wins when both are on", new int[] {square, square}, corners());
    }

    @Test public void theShapeIsHeldForTheRunAndTheSettingsSayARestartIsWaiting() {
        Settings.preferences.edit().putBoolean(BubbleCorners.ROUND, true).commit();
        assertArrayEquals(new int[] {BIG, BIG}, corners());
        Settings.preferences.edit().putBoolean(BubbleCorners.ROUND, false).commit();
        assertArrayEquals("Messenger keeps what it read, so the answer does too", new int[] {BIG, BIG}, corners());
        assertEquals(Boolean.TRUE, Settings.heldUntilRestart(BubbleCorners.ROUND));
        assertNull(Settings.heldUntilRestart(BubbleCorners.SQUARE));
        Settings.preferences.edit().putBoolean("paused", true).commit();
        assertArrayEquals(new int[] {BIG, BIG}, corners());
    }

    @Test public void bothSwitchesSitUnderThemeStartOffAndAreExperimental() {
        for (String key : new String[] {BubbleCorners.ROUND, BubbleCorners.SQUARE}) {
            assertTrue(key, Settings.installed.contains(key));
            String[] row = Arrays.stream(SettingsActivity.CONTROLS).filter(c -> c[0].equals(key)).findFirst().orElseThrow();
            assertEquals("theme", row[3]);
            assertTrue(row[2].contains("Restart Messenger"));
            assertTrue(SettingsActivity.EXPERIMENTAL.contains(key));
            assertFalse(Settings.preferences.contains(key));
        }
    }
}
