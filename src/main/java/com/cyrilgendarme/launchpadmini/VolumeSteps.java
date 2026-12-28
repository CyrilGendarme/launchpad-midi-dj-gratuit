package com.cyrilgendarme.launchpadmini;

/** The eight volumes of a row, from the left: barely audible to 0 dB, finer towards the top. */
public final class VolumeSteps {
    public static final double[] DB = {-30, -24, -18, -14, -10, -6, -3, 0};

    private VolumeSteps() {}

    /** Bitwig's volume parameter (0-1): the gain is the cube of the parameter, times two (+6 dB at 1). */
    public static double value(int index) {
        return Math.cbrt(Math.pow(10, DB[index] / 20) / 2);
    }

    public static int closest(double value) {
        int best = 0;
        for (int i = 1; i < DB.length; i++) {
            if (Math.abs(value(i) - value) < Math.abs(value(best) - value)) best = i;
        }
        return best;
    }

    public static String name(int index) {
        return (int) DB[index] + " dB";
    }
}
