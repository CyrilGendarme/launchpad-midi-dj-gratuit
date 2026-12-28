package com.cyrilgendarme.launchpadmini;

/** The eight volumes of a row, from the left: silence to +6 dB, with 0 dB on the seventh pad. */
public final class VolumeSteps {
    public static final double[] DB = {Double.NEGATIVE_INFINITY, -36, -24, -18, -12, -6, 0, 6};

    private VolumeSteps() {}

    /** Bitwig's volume parameter (0-1): the gain is the cube of the parameter, times two (+6 dB at 1). */
    public static double value(int index) {
        return index == 0 ? 0 : Math.min(1, Math.cbrt(Math.pow(10, DB[index] / 20) / 2));
    }

    public static int closest(double value) {
        int best = 0;
        for (int i = 1; i < DB.length; i++) {
            if (Math.abs(value(i) - value) < Math.abs(value(best) - value)) best = i;
        }
        return best;
    }

    public static String name(int index) {
        return index == 0 ? "-inf dB" : (DB[index] > 0 ? "+" : "") + (int) DB[index] + " dB";
    }
}
