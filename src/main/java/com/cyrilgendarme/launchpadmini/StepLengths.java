package com.cyrilgendarme.launchpadmini;

/** Lengths of a step in beats, on the arrow column from the top. */
public final class StepLengths {
    public static final double[] BEATS = {1 / 32., 1 / 16., 1 / 8., 1 / 4., 1 / 2., 1, 2};
    public static final String[] NAMES = {"1/32", "1/16", "1/8", "1/4", "1/2", "1", "2"};
    public static final int DEFAULT = 3;

    private StepLengths() {}

    /** Step length with which this many steps fill the loop, or -1. */
    public static int filling(double loopBeats, int steps, int choices) {
        for (int i = 0; i < choices; i++) if (Math.abs(BEATS[i] * steps - loopBeats) < 1e-6) return i;
        return -1;
    }

    /** Step length of a clip: the one that fills its loop, else the saved one, else 1/4 beat. */
    public static int of(Integer saved, double loopBeats, int steps, int choices) {
        int filling = filling(loopBeats, steps, choices);
        if (filling >= 0) return filling;
        return saved != null && saved >= 0 && saved < choices ? saved : DEFAULT;
    }
}
