package com.cyrilgendarme.launchpadmini;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/**
 * Arithmetic of the drum sequencer. The clip is read on a grid of 1/32 notes ("ticks"): a step (1/16
 * note) is two ticks, so every offset falls on the grid.
 */
public final class DrumGrid {
    public static final double TICK_BEATS = 0.125;
    public static final int TICKS_PER_STEP = 2;
    public static final int TICKS_PER_BAR = 32;
    public static final int MAX_BARS = 4;
    /** From the top offset row to the bottom one: -1/16, -1/32, 0, +1/32, +1/16. */
    public static final int[] OFFSETS = {-2, -1, 0, 1, 2};
    public static final String[] OFFSET_NAMES = {"-1/16", "-1/32", "0", "+1/32", "+1/16"};

    /** A note to move. {@code rewrite}: its place is taken until the others moved, so delete it first and write it again last. */
    public record Move(int from, int to, boolean rewrite) {}

    private DrumGrid() {}

    /** Tick at which a step sounds. Steps shifted before the start wrap to the end of the loop. */
    public static int tick(int step, int offset, int length) {
        return Math.floorMod(step * TICKS_PER_STEP + offset, length);
    }

    /** Step shown for a note found at this tick. */
    public static int step(int tick, int offset, int length) {
        return Math.floorMod(tick - offset, length) / TICKS_PER_STEP;
    }

    /**
     * Offset of an item. A saved offset is kept while the notes can have it: the notes may have been
     * edited in Bitwig since. Without one, notes all between two steps are read as +1/32.
     */
    public static int offset(Integer saved, BitSet ticks) {
        boolean odd = !ticks.isEmpty(), even = !ticks.isEmpty();
        for (int t = ticks.nextSetBit(0); t >= 0; t = ticks.nextSetBit(t + 1)) {
            if (t % 2 == 0) odd = false; else even = false;
        }
        if (saved != null && !(odd && saved % 2 == 0) && !(even && saved % 2 != 0)) return saved;
        return odd ? 1 : 0;
    }

    /** Order in which to move every note by {@code delta} ticks without one ever landing on another. */
    public static List<Move> shift(BitSet ticks, int delta, int length) {
        BitSet waiting = (BitSet) ticks.clone();
        List<Move> moves = new ArrayList<>();
        if (delta % length == 0) return moves;
        while (!waiting.isEmpty()) {
            int free = -1;
            for (int t = waiting.nextSetBit(0); t >= 0 && free < 0; t = waiting.nextSetBit(t + 1)) {
                if (isFree(waiting, t, Math.floorMod(t + delta, length), length)) free = t;
            }
            int from = free >= 0 ? free : waiting.nextSetBit(0);
            moves.add(new Move(from, Math.floorMod(from + delta, length), free < 0));
            waiting.clear(from);
        }
        return moves;
    }

    /** No other waiting note within a step of the target: notes last one step, and would be cut. */
    private static boolean isFree(BitSet waiting, int self, int target, int length) {
        for (int d = 1 - TICKS_PER_STEP; d < TICKS_PER_STEP; d++) {
            int t = target + d;
            if (t >= 0 && t < length && t != self && waiting.get(t)) return false;
        }
        return true;
    }
}
