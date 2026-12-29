package com.cyrilgendarme.launchpadmini;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Arithmetic of the drum offsets, in ticks: the smallest offset, or half a step when steps are too short for it. */
public final class DrumGrid {
    /** One press moves a drum by this fraction of a bar (the tests expect 128). */
    public static final int SMALLEST_OFFSET = 128;
    public static final double TICK_BEATS = 4.0 / SMALLEST_OFFSET;

    /** A note to move. {@code rewrite}: its place is taken until the others moved, so delete it first and write it again last. */
    public record Move(int from, int to, boolean rewrite) {}

    private DrumGrid() {}

    /** Ticks in a step of this length: at least two. */
    public static int ticksPerStep(double stepBeats) { return Math.max(2, (int) Math.round(stepBeats / TICK_BEATS)); }

    /** True if a tick is shorter than the smallest offset. */
    public static boolean isShort(double stepBeats) { return stepBeats < 2 * TICK_BEATS - 1e-9; }

    /** The offset, or the largest one on its side: a drum stays less than one step away from its steps. */
    public static int limit(int offset, int perStep) { return Math.max(1 - perStep, Math.min(perStep - 1, offset)); }

    public static String name(int offset, double stepBeats) {
        if (offset == 0) return "0, on the steps";
        String size = isShort(stepBeats) ? "1/2 step" : Math.abs(offset) + "/" + SMALLEST_OFFSET;
        return (offset < 0 ? "-" : "+") + size;
    }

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
        int known = saved != null ? limit(saved, perStep) : 0, rest = -1;
        for (int t = ticks.nextSetBit(0); t >= 0; t = ticks.nextSetBit(t + 1)) {
            if (rest >= 0 && t % perStep != rest) return known;
            rest = t % perStep;
        }
        if (rest < 0 || saved != null && Math.floorMod(known, perStep) == rest) return known;
        return rest <= perStep / 2 ? rest : rest - perStep;
    }

    /**
     * Where each note goes to be exactly on a step: the closest one, counted from the offset. When two notes
     * want the same step, the second stays where it is, so that none is lost.
     */
    public static Map<Integer, Integer> snap(BitSet ticks, int offset, int length, int perStep) {
        Map<Integer, Integer> places = new TreeMap<>();
        BitSet taken = new BitSet();
        for (int t = ticks.nextSetBit(0); t >= 0; t = ticks.nextSetBit(t + 1)) {
            int place = Math.floorMod(Math.floorDiv(t - offset + perStep / 2, perStep) * perStep, length);
            if (taken.get(place)) place = t;
            while (taken.get(place)) place = (place + 1) % length;
            taken.set(place);
            places.put(t, place);
        }
        return places;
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
