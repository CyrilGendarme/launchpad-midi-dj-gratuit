package com.cyrilgendarme.launchpadmini;

/** Lengths of a step of the sample sequencer, on the arrow column from the top. */
public final class StepLengths {
    public static final double[] BEATS = {1 / 32., 1 / 16., 1 / 8., 1 / 4., 1 / 2., 1, 2};
    public static final String[] NAMES = {"1/32", "1/16", "1/8", "1/4", "1/2", "1", "2"};
    public static final int STEPS = 48;
    public static final int DEFAULT = 3;

    private StepLengths() {}

    /** Step length of a clip: the saved one, else the one whose 48 steps fill the loop, else 1/4 beat. */
    public static int of(Integer saved, double loopBeats) {
        if (saved != null && saved >= 0 && saved < BEATS.length) return saved;
        for (int i = 0; i < BEATS.length; i++) if (Math.abs(BEATS[i] * STEPS - loopBeats) < 1e-6) return i;
        return DEFAULT;
    }
}
