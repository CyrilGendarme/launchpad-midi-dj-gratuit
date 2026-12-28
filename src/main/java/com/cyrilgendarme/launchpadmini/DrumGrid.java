package com.cyrilgendarme.launchpadmini;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/** Arithmetic of the drum offsets, in ticks: the smallest offset, or half a step when steps are too short for it. */
public final class DrumGrid {
    /**
     * The offsets of the pads are this fraction of a bar, and twice as much: 128 gives 1/128 and 1/64. For 1/64
     * and 1/32, write 64 here. Nothing else to change (the tests expect 128).
     */
    public static final int SMALLEST_OFFSET = 128;
    public static final double TICK_BEATS = 4.0 / SMALLEST_OFFSET;
    /** In ticks, from the top offset row to the bottom one. */
    public static final int[] OFFSETS = {-2, -1, 0, 1, 2};
    public static final String[] OFFSET_NAMES = {"-1/" + SMALLEST_OFFSET / 2, "-1/" + SMALLEST_OFFSET, "0",
            "+1/" + SMALLEST_OFFSET, "+1/" + SMALLEST_OFFSET / 2};

    /** A note to move. {@code rewrite}: its place is taken until the others moved, so delete it first and write it again last. */
    public record Move(int from, int to, boolean rewrite) {}

    /** The same offsets when steps are too short for them. */
    public static final String[] SHORT_NAMES = {"-1 step", "-1/2 step", "0", "+1/2 step", "+1 step"};

    private DrumGrid() {}

    /** Ticks in a step of this length: at least two. */
    public static int ticksPerStep(double stepBeats) { return Math.max(2, (int) Math.round(stepBeats / TICK_BEATS)); }

    /** True if a tick is shorter than the smallest offset. */
    public static boolean isShort(double stepBeats) { return stepBeats < 2 * TICK_BEATS - 1e-9; }

    /** Tick at which a step sounds. Steps shifted before the start wrap to the end of the loop. */
    public static int tick(int step, int offset, int length, int perStep) {
        return Math.floorMod(step * perStep + offset, length);
    }

    /** Step shown for a note found at this tick. */
    public static int step(int tick, int offset, int length, int perStep) {
        return Math.floorMod(tick - offset, length) / perStep;
    }

    /**
     * Offset of an item. A saved offset is kept while the notes can have it: they may have been edited in
     * Bitwig since. Otherwise it is read from the notes, when they are all as far from their step.
     */
    public static int offset(Integer saved, BitSet ticks, int perStep) {
        int rest = -1;
        for (int t = ticks.nextSetBit(0); t >= 0; t = ticks.nextSetBit(t + 1)) {
            if (rest >= 0 && t % perStep != rest) return saved != null ? saved : 0;
            rest = t % perStep;
        }
        if (saved != null && (rest < 0 || Math.floorMod(saved, perStep) == rest)) return saved;
        for (int offset : new int[] {0, 1, -1, 2, -2}) if (rest >= 0 && Math.floorMod(offset, perStep) == rest) return offset;
        return 0;
    }

    /** Order in which to move every note by {@code delta} ticks without one ever landing on another. */
    public static List<Move> shift(BitSet ticks, int delta, int length, int perStep) {
        BitSet waiting = (BitSet) ticks.clone();
        List<Move> moves = new ArrayList<>();
        if (delta % length == 0) return moves;
        while (!waiting.isEmpty()) {
            int free = -1;
            for (int t = waiting.nextSetBit(0); t >= 0 && free < 0; t = waiting.nextSetBit(t + 1)) {
                if (isFree(waiting, t, Math.floorMod(t + delta, length), length, perStep)) free = t;
            }
            int from = free >= 0 ? free : waiting.nextSetBit(0);
            moves.add(new Move(from, Math.floorMod(from + delta, length), free < 0));
            waiting.clear(from);
        }
        return moves;
    }

    /** No other waiting note within a step of the target: notes last one step, and would be cut. */
    private static boolean isFree(BitSet waiting, int self, int target, int length, int perStep) {
        for (int d = 1 - perStep; d < perStep; d++) {
            int t = target + d;
            if (t >= 0 && t < length && t != self && waiting.get(t)) return false;
        }
        return true;
    }
}
