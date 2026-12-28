package com.cyrilgendarme.launchpadmini;

import java.util.Locale;

/** The 32 volumes of the volume view, evenly spaced from barely audible to 0 dB: about 1 dB apart. */
public final class VolumeSteps {
    public static final int COUNT = 32;
    private static final double LOWEST_DB = -30;

    private VolumeSteps() {}

    static double db(int index) { return LOWEST_DB * (COUNT - 1 - index) / (COUNT - 1); }

    /** Bitwig's volume parameter (0-1): the gain is the cube of the parameter, times two (+6 dB at 1). */
    public static double value(int index) { return Math.cbrt(Math.pow(10, db(index) / 20) / 2); }

    public static int closest(double value) {
        int best = 0;
        for (int i = 1; i < COUNT; i++) {
            if (Math.abs(value(i) - value) < Math.abs(value(best) - value)) best = i;
        }
        return best;
    }

    public static String name(int index) { return String.format(Locale.ROOT, "%.1f dB", db(index) + 0.0); }
}
