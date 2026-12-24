package app.hushmessenger.extension;

import android.content.res.Resources;
import android.util.Log;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Discussion 299: Round chat bubbles and Square chat bubbles. Messenger's bubbles take their corners from two radii one
 * holder reads once a run, the big outer corner and the small one where a bubble meets the next from the same person.
 * The patch hands both to {@link #corner} as the holder is built, each with the other beside it. Round gives every corner
 * the big radius, so messages in a row keep full round corners. Square gives them all a few dp at most, like LINE or
 * KakaoTalk. Square wins when both are on. The answer is held for the run, since the holder keeps what it read.
 * Public, since the call comes from Messenger's own class in another package.
 */
public final class BubbleCorners {
    static final String ROUND = "round_bubbles";
    static final String SQUARE = "square_bubbles";
    static final Set<String> KEYS = Set.of(ROUND, SQUARE);
    /** Square's corner: rounded just enough not to look cut. */
    static final float SQUARE_DP = 4f;
    static final int MESSENGER = 0, ROUNDED = 1, SQUARED = 2;
    /** The first answer this run for each switch, for the restart notice. */
    static final ConcurrentHashMap<String, Boolean> held = new ConcurrentHashMap<>();
    private static final String TAG = "HushMessenger";
    private static volatile int shape = -1;

    private BubbleCorners() {}

    /** The radius for a corner that reads [own], beside the holder's [other] one. Never throws. */
    public static int corner(int own, int other) {
        try {
            int now = shape();
            if (now == ROUNDED) return Math.max(own, other);
            if (now == SQUARED) return Math.min(Math.min(own, other), squarePx());
            return own;
        } catch (RuntimeException error) {
            Settings.hookFailed(SQUARE, "Can't change the bubble corners", error);
            return own;
        }
    }

    /** The shape this run, decided the first time Messenger asks. */
    static int shape() {
        int now = shape;
        if (now < 0) {
            synchronized (BubbleCorners.class) {
                if (shape < 0) {
                    boolean round = Settings.wouldUse(ROUND), square = Settings.wouldUse(SQUARE);
                    held.putIfAbsent(ROUND, round);
                    held.putIfAbsent(SQUARE, square);
                    shape = square ? SQUARED : round ? ROUNDED : MESSENGER;
                    if (shape != MESSENGER) {
                        String key = shape == SQUARED ? SQUARE : ROUND;
                        Settings.activeAt.put(key, System.currentTimeMillis());
                        Log.i(TAG, key + ": bubbles drawn " + (shape == SQUARED ? "square" : "round"));
                    }
                }
                now = shape;
            }
        }
        return now;
    }

    static int squarePx() {
        return Math.round(SQUARE_DP * Resources.getSystem().getDisplayMetrics().density);
    }

    /** Forgets the run's shape, for the tests. */
    static void resetForTests() {
        shape = -1;
        held.clear();
    }
}
