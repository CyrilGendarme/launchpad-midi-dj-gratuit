package com.cyrilgendarme.launchpadmini;

/** What the grid and the arrow column do, and the lights they show. */
interface Mode {
    default void enter() {}
    void pad(int row, int col);
    default void release() {}
    /** Pad pressed while the bottom right button is held. */
    default void shiftPad(int row, int col) { pad(row, col); }
    /** Arrow at the end of a row, 0 at the top. The last one (7) acts when released, as it is also the shift button. */
    void side(int row);
    default void shiftSide(int row) { side(row); }
    void render(Surface surface);
}
