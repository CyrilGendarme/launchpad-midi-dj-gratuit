package com.cyrilgendarme.launchpadmini;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/**
 * Arithmetic of the drum offsets, in ticks: 1/32 of a note, or half a step when steps are shorter than 1/16
 * of a note.
 */
public final class DrumGrid {
    /** From the top offset row to the bottom one: -1/16, -1/32, 0, +1/32, +1/16. */
    public static final int[] OFFSETS = {-2, -1, 0, 1, 2};
    public static final String[] OFFSET_NAMES = {"-1/16", "-1/32", "0", "+1/32", "+1/16"};

    /** A note to move. {@code rewrite}: its place is taken until the others moved, so delete it first and write it again last. */
    public record Move(int from, int to, boolean rewrite) {}

    /** The same offsets when steps are shorter than 1/16 of a note. */
    public static final String[] SHORT_NAMES = {"-1 step", "-1/2 step", "0", "+1/2 step", "+1 step"};

    private DrumGrid() {}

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
