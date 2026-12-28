package com.cyrilgendarme.launchpadmini;

import com.bitwig.extension.controller.api.NoteStep;
import com.bitwig.extension.controller.api.PinnableCursorClip;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntUnaryOperator;

/**
 * The selected clip as a fixed number of steps that always fill its loop: the loop lasts the number of
 * steps times the length of a step. The clip is read in "ticks", at least two per step.
 */
class Pattern {
    private final Model model;
    final PinnableCursorClip clip;
    final int steps, choices;
    /** True for the ticks of {@link DrumGrid}, so that the drum offsets keep their length; false for two per step. */
    private final boolean fineTicks;
    /** Number of steps that patterns had before, or 0. */
    private final int oldSteps;
    private double stepSize = -1;
    /** Length just asked for, until Bitwig reports the new loop. */
    private String askedKey;
    private int asked;
    private boolean busy;

    Pattern(Model model, PinnableCursorClip clip, int steps, int choices, boolean fineTicks, int oldSteps) {
        this.model = model;
        this.clip = clip;
        this.steps = steps;
        this.choices = choices;
        this.fineTicks = fineTicks;
        this.oldSteps = oldSteps;
    }

    boolean exists() { return model.hasClip(clip); }

    /** Index in {@link StepLengths} of the length of a step. */
    int length() {
        if (!exists()) return StepLengths.DEFAULT;
        if (model.clipKey().equals(askedKey)) return asked;
        double loop = clip.getLoopLength().get();
        Integer saved = model.memory.get(memoryKey());
        // An older pattern keeps the length of its steps, so its notes show on the same steps
        int old = oldSteps > 0 ? StepLengths.filling(loop, oldSteps, choices) : -1;
        return StepLengths.of(old >= 0 ? Integer.valueOf(old) : saved, loop, steps, choices);
    }

    private String memoryKey() { return model.clipKey() + "|len" + steps; }

    double stepBeats() { return StepLengths.BEATS[length()]; }

    int ticksPerStep() { return ticksPerStep(length()); }

    private int ticksPerStep(int length) {
        return fineTicks ? DrumGrid.ticksPerStep(StepLengths.BEATS[length]) : 2;
    }

    /** Ticks in the loop. */
    int ticks() { return steps * ticksPerStep(); }

    /** Step being played, or -1. */
    int playingStep() {
        int tick = exists() ? clip.playingStep().get() : -1;
        return tick < 0 ? -1 : tick / ticksPerStep();
    }

    /** Reads the clip at the resolution of its steps. Changes nothing in the clip. */
    void look() {
        if (exists()) look(length());
    }

    private void look(int length) {
        double wanted = StepLengths.BEATS[length] / ticksPerStep(length);
        if (wanted == stepSize) return;
        stepSize = wanted;
        clip.setStepSize(wanted);
    }

    /** Runs the action on the clip, created if needed, once its loop has the length of all the steps. */
    void edit(Runnable action) {
        model.withClip(clip, (int) Math.round(steps * StepLengths.BEATS[StepLengths.DEFAULT]), () -> {
            int length = length();
            look(length);
            setLoop(length);
            action.run();
        });
    }

    /** The clip was replaced: read its length again. */
    void forget() { askedKey = null; }

    private void setLoop(int length) {
        double beats = steps * StepLengths.BEATS[length];
        if (Math.abs(clip.getLoopLength().get() - beats) < 1e-6) return;
        String key = model.clipKey();
        askedKey = key;
        asked = length;
        model.memory.put(memoryKey(), length);
        clip.getLoopLength().set(beats);
        model.host.scheduleTask(() -> { if (key.equals(askedKey) && asked == length) askedKey = null; }, 1000);
    }

    /**
     * Changes the length of a step, and shows the clip in the editor. The notes stay on their steps, so the
     * pattern plays faster or slower.
     * When some notes are not on a step, or lie after the loop, every note stays at its time instead: moving
     * them could put two notes on the same place, and lose one.
     *
     * @param offsetOf offset of the notes of a key, in ticks
     */
    void setLength(int to, IntUnaryOperator offsetOf) {
        if (to >= choices || busy) return;
        edit(() -> {
            model.showEditor(clip);
            int from = length();
            if (from != to) {
                // Bitwig reports the new state a moment later: until then, another change would read the old one
                busy = true;
                model.host.scheduleTask(() -> busy = false, 200);
                List<Note> notes = notesOnSteps(offsetOf);
                if (notes == null) {
                    look(to);
                    setLoop(to);
                    model.say("Step: " + name(to) + " (notes kept at their time: some are between the steps)");
                    return;
                }
                rewrite(notes, from, to);
            }
            model.say("Step: " + name(to));
        });
    }

    private static String name(int length) { return StepLengths.NAMES[length] + (length < 6 ? " beat" : " beats"); }

    private record Note(int tick, int key, int step, int offset, double velocity, double duration, boolean muted) {}

    /** Notes of the clip, or null if one is not on a step or is after the loop. */
    private List<Note> notesOnSteps(IntUnaryOperator offsetOf) {
        if (model.hasNoteAfter(steps * stepBeats())) return null;
        int ticks = ticks(), perStep = ticksPerStep();
        List<Note> notes = new ArrayList<>();
        for (int key = 0; key < Model.KEYS; key++) {
            Integer offset = null;
            for (int tick = 0; tick < ticks; tick++) {
                if (!Model.hasNote(clip, tick, key)) continue;
                if (offset == null) offset = offsetOf.applyAsInt(key);
                if (Math.floorMod(tick - offset, perStep) != 0) return null;
                NoteStep note = clip.getStep(0, tick, key);
                notes.add(new Note(tick, key, DrumGrid.step(tick, offset, ticks, perStep), offset, note.velocity(), note.duration(), note.isMuted()));
            }
        }
        return notes;
    }

    private void rewrite(List<Note> notes, int from, int to) {
        for (Note note : notes) clip.clearStep(0, note.tick(), note.key());
        look(to);
        setLoop(to);
        int perStep = ticksPerStep(to);
        double ratio = StepLengths.BEATS[to] / StepLengths.BEATS[from];
        for (Note note : notes) {
            int tick = DrumGrid.tick(note.step(), note.offset(), steps * perStep, perStep);
            write(tick, note.key(), note.velocity(), note.duration() * ratio, note.muted());
        }
    }

    void write(int tick, int key, double velocity, double duration, boolean muted) {
        clip.setStep(0, tick, key, (int) Math.round(velocity * 127), duration);
        if (muted) model.whenReady(() -> Model.hasNote(clip, tick, key), () -> clip.getStep(0, tick, key).setIsMuted(true), 10);
    }

    /** Lights of the arrow column: the lengths, the current one brighter. */
    void renderLengths(Surface surface) {
        for (int row = 0; row < choices; row++) surface.side(row, row == length() ? Led.YELLOW : Led.GREY);
    }
}
