package com.cyrilgendarme.launchpadmini;

/** Light of one button: an RGB colour (0-127 per channel), or a palette colour that flashes or pulses. */
public record Led(int type, int a, int b, int c) {
    private static final int FLASH = 1, PULSE = 2, RGB = 3;

    public static final Led OFF = rgb(0, 0, 0);
    public static final Led WHITE = rgb(127, 127, 127);
    public static final Led GREY = rgb(12, 12, 12);
    public static final Led GREEN = rgb(0, 110, 10);
    public static final Led DIM_GREEN = rgb(0, 14, 1);
    public static final Led FADER_GREEN = rgb(0, 40, 4);
    public static final Led FADER_YELLOW = rgb(40, 28, 0);
    public static final Led RED = rgb(127, 0, 0);
    public static final Led DIM_RED = rgb(16, 0, 0);
    public static final Led ORANGE = rgb(127, 45, 0);
    public static final Led DIM_ORANGE = rgb(16, 5, 0);
    public static final Led BLUE = rgb(0, 30, 127);
    public static final Led DIM_BLUE = rgb(0, 4, 18);
    public static final Led PURPLE = rgb(90, 0, 127);
    public static final Led DIM_PURPLE = rgb(12, 0, 18);
    public static final Led PINK = rgb(127, 0, 50);
    public static final Led YELLOW = rgb(127, 100, 0);

    /** Numbers of the Launchpad's own palette. */
    public static final int P_RED = 5, P_GREEN = 21, P_BLUE = 45, P_WHITE = 3;

    public static Led rgb(int r, int g, int b) { return new Led(RGB, r, g, b); }
    /** Alternates between black and the palette colour. */
    public static Led flash(int palette) { return new Led(FLASH, 0, palette, 0); }
    public static Led pulse(int palette) { return new Led(PULSE, palette, 0, 0); }

    /** Bitwig colour (0-1 per channel) at the given brightness. */
    public static Led of(double r, double g, double b, double brightness) {
        // Bitwig colours are pastel: squaring them gives the LEDs a clearer hue
        double max = Math.max(0.01, Math.max(r, Math.max(g, b)));
        return rgb(channel(r / max, brightness), channel(g / max, brightness), channel(b / max, brightness));
    }

    private static int channel(double value, double brightness) {
        return (int) Math.round(Math.max(0, Math.min(1, value * value * brightness)) * 127);
    }

    String sysex(int index) {
        return switch (type) {
            case FLASH -> String.format("%02X %02X %02X %02X ", type, index, a, b);
            case PULSE -> String.format("%02X %02X %02X ", type, index, a);
            default -> String.format("%02X %02X %02X %02X %02X ", type, index, a, b, c);
        };
    }
}
