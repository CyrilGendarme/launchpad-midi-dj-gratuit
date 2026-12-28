package com.cyrilgendarme.launchpadmini;

/** The four right columns as one fader of 32 levels, filled from the bottom, column after column. */
final class Fader {
    static final int FIRST_COLUMN = 4;

    private Fader() {}

    static int level(int row, int col) { return (col - FIRST_COLUMN) * Model.SIZE + Model.SIZE - 1 - row; }

    static void render(Surface surface, int level, Led top, Led below) {
        for (int row = 0; row < Model.SIZE; row++) {
            for (int col = FIRST_COLUMN; col < Model.SIZE; col++) {
                if (level(row, col) <= level) surface.pad(row, col, level(row, col) == level ? top : below);
            }
        }
    }
}
