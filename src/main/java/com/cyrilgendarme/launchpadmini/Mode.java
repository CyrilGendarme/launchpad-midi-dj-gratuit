package com.cyrilgendarme.launchpadmini;

/** What the grid and the arrow column do, and the lights they show. */
interface Mode {
    default void enter() {}
    /** Mode button pressed again. */
    default void again() { enter(); }
    /** Mode button pressed while the bottom right button is held. */
    default void shiftEnter() { enter(); }
    void pad(int row, int col);
    default void release(int row, int col) {}
    /** Pad pressed while the bottom right button is held. */
    default void shiftPad(int row, int col) { pad(row, col); }
    /** Arrow at the end of a row, 0 at the top. The last one (7) acts when released, as it is also the shift button. */
    void side(int row);
    default void shiftSide(int row) { side(row); }
    /** One of the four arrows at the top. False: the arrow moves the selection as it points on screen. */
    default boolean arrow(int cc, boolean shift) { return false; }
    void render(Surface surface);
    /** Light of the mode button: a mode with two views has a colour for each. */
    Led color();
}
