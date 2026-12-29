package com.cyrilgendarme.launchpadmini;

import com.bitwig.extension.controller.api.NoteStep;
import com.bitwig.extension.controller.api.PinnableCursorClip;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The selected clip as a number of steps that fill its loop: the loop lasts the number of steps times the
 * length of a step. The clip is read in "ticks", at least two per step. The clip may have fewer steps than the
 * pads show: only a step pressed after the loop, or {@link #switchLoop}, changes their number.
 */
class Pattern {
    private final Model model;
    final PinnableCursorClip clip;
    /** Numbers of steps that a clip can have, the smallest first. */
    private final int[] counts;
    final int choices;
    /** Steps on the pads, the largest of these numbers: a new clip gets as many. */
    private final int shown;
    /** True for the ticks of {@link DrumGrid}, so that the drum offsets keep their length; false for two per step. */
    private final boolean fineTicks;
    /** Number of steps that patterns had before, or 0. */
    private final int oldSteps;
    private final Offsets offsets;
    private double stepSize = -1;
    /** Shape just asked for, until Bitwig reports the new loop. */
    private String askedKey;
    private Shape asked;
    private boolean busy;

    /** Index in {@link StepLengths} of the length of a step, and number of steps in the loop. */
    private record Shape(int length, int count) {
        double beats() { return StepLengths.BEATS[length] * count; }
    }

    /** How far the notes of a key are from their steps, in ticks. */
    interface Offsets {
        int of(int key);
        /** The offset once steps have this many ticks. */
        default int with(int key, int perStep) { return of(key); }
    }

    Pattern(Model model, PinnableCursorClip clip, int[] counts, int choices, boolean fineTicks, int oldSteps, Offsets offsets) {
        this.model = model;
        this.clip = clip;
        this.counts = counts;
        shown = counts[counts.length - 1];
        this.choices = choices;
        this.fineTicks = fineTicks;
        this.oldSteps = oldSteps;
        this.offsets = offsets;
    }

    int shown() { return shown; }

    boolean exists() { return model.hasClip(clip); }

    private Shape shape() {
        if (!exists()) return new Shape(StepLengths.DEFAULT, shown);
        if (model.clipKey().equals(askedKey)) return asked;
        double loop = clip.getLoopLength().get();
        Integer saved = model.memory.get(memoryKey());
        boolean known = saved != null && saved >= 0 && saved < choices;
        // Two shapes can have the same loop, such as 16 steps of 1/2 beat and 32 of 1/4: the saved length tells
        for (int count : counts) if (known && StepLengths.filling(loop, count, choices) == saved) return new Shape(saved, count);
        for (int count : counts) {
            int filling = StepLengths.filling(loop, count, choices);
            if (filling >= 0) return new Shape(filling, count);
        }
        // An older pattern keeps the length of its steps, so its notes show on the same steps
        int old = oldSteps > 0 ? StepLengths.filling(loop, oldSteps, choices) : -1;
        return new Shape(old >= 0 ? old : known ? saved : StepLengths.DEFAULT, shown);
    }

    int length() { return shape().length(); }

    /** Steps in the loop. */
    int steps() { return shape().count(); }

    private String memoryKey() { return model.clipKey() + "|len" + counts[0]; }

    double stepBeats() { return StepLengths.BEATS[length()]; }

    int ticksPerStep() { return ticksPerStep(length()); }

    private int ticksPerStep(int length) {
        return fineTicks ? DrumGrid.ticksPerStep(StepLengths.BEATS[length]) : 2;
    }

    /** Ticks in the loop. */
    int ticks() {
        Shape shape = shape();
        return shape.count() * ticksPerStep(shape.length());
    }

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

    /** Runs the action on the clip, created if needed, once its loop has the length of all its steps. */
    void edit(Runnable action) { edit(0, action); }

    /** The same for an action on this step: the loop gets longer if the step is after it. */
    void edit(int step, Runnable action) {
        // The loop of a new clip does not tell its shape, when another one has the same
        Shape created = model.hasContent(model.scene()) ? null : new Shape(StepLengths.DEFAULT, shown);
        model.withClip(clip, (int) Math.round(shown * StepLengths.BEATS[StepLengths.DEFAULT]), () -> {
            Shape shape = created != null ? created : shape();
            look(shape.length());
            if (step < shape.count()) setLoop(shape); else resize(shape, shown);
            action.run();
        });
    }

    /** The clip was replaced: read its shape again. */
    void forget() { askedKey = null; }

    private void setLoop(Shape shape) {
        String key = model.clipKey();
        boolean isSet = Math.abs(clip.getLoopLength().get() - shape.beats()) < 1e-6;
        Integer saved = model.memory.get(memoryKey());
        boolean isSaved = saved == null ? isSet && shape.count() == counts[0] : saved == shape.length();
        if (!isSaved) model.memory.put(memoryKey(), shape.length());
        if (isSet) {
            if (key.equals(askedKey)) asked = shape;
            return;
        }
        askedKey = key;
        asked = shape;
        clip.getLoopLength().set(shape.beats());
        model.host.scheduleTask(() -> { if (key.equals(askedKey) && asked == shape) askedKey = null; }, 1000);
    }

    /**
     * Changes the number of steps, and nothing else: notes after a shorter loop stay in the clip, silent. Only the
     * first step of a key played early moves, as it sounds at the end of the loop: it changes places with
     * the note at the other end, so that going back restores both.
     */
    private void resize(Shape from, int count) {
        int perStep = ticksPerStep(from.length());
        for (int key = 0; key < Model.KEYS; key++) {
            int here = from.count() * perStep, there = count * perStep;
            if (!hasNoteNear(here, perStep, key) && !hasNoteNear(there, perStep, key)) continue;
            int offset = offsets.of(key);
            if (offset >= 0) continue;
            Note end = note(here + offset, key), other = note(there + offset, key);
            if (end != null) clip.clearStep(0, end.tick(), key);
            if (other != null) clip.clearStep(0, other.tick(), key);
            if (end != null) write(there + offset, key, end.velocity(), end.duration(), end.muted());
            if (other != null) write(here + offset, key, other.velocity(), other.duration(), other.muted());
        }
        setLoop(new Shape(from.length(), count));
    }

    /** True if there is a note in the step before this tick. */
    private boolean hasNoteNear(int tick, int perStep, int key) {
        for (int t = tick - perStep; t < tick; t++) if (Model.hasNote(clip, t, key)) return true;
        return false;
    }

    private Note note(int tick, int key) {
        if (!Model.hasNote(clip, tick, key)) return null;
        NoteStep note = clip.getStep(0, tick, key);
        return new Note(tick, key, 0, note.velocity(), note.duration(), note.isMuted());
    }

    /** Switches the loop between the smallest and the largest number of steps. */
    void switchLoop() {
        if (!exists() || busy) return;
        edit(() -> {
            Shape shape = shape();
            int count = shape.count() == shown ? counts[0] : shown;
            hold();
            resize(shape, count);
            model.say("Loop: " + count + " steps of " + name(shape.length()));
        });
    }

    /** Bitwig reports the new state a moment later: until then, another change would read the old one. */
    private void hold() {
        busy = true;
        model.host.scheduleTask(() -> busy = false, 200);
    }

    /**
     * Changes the length of a step, and shows the clip in the editor. The notes stay on their steps, so the
     * pattern plays faster or slower.
     * When some notes are not on a step, or lie after the loop, every note stays at its time instead: moving
     * them could put two notes on the same place, and lose one.
     */
    void setLength(int to) {
        if (to >= choices || busy) return;
        edit(() -> {
            model.showEditor(clip);
            Shape from = shape();
            if (from.length() != to) {
                hold();
                Shape target = new Shape(to, from.count());
                List<Note> notes = notesOnSteps();
                if (notes == null) {
                    look(to);
                    setLoop(target);
                    model.say("Step: " + name(to) + " (notes kept at their time: some are between the steps)");
                    return;
                }
                rewrite(notes, from, target);
            }
            model.say("Step: " + name(to));
        });
    }

    private static String name(int length) { return StepLengths.NAMES[length] + (length < 6 ? " beat" : " beats"); }

    private record Note(int tick, int key, int step, double velocity, double duration, boolean muted) {}

    /** Notes of the clip, or null if one is not on a step or is after the loop. */
    private List<Note> notesOnSteps() {
        if (model.hasNoteAfter(shape().beats())) return null;
        int ticks = ticks(), perStep = ticksPerStep();
        List<Note> notes = new ArrayList<>();
        for (int key = 0; key < Model.KEYS; key++) {
            Integer offset = null;
            for (int tick = 0; tick < ticks; tick++) {
                if (!Model.hasNote(clip, tick, key)) continue;
                if (offset == null) offset = offsets.of(key);
                if (Math.floorMod(tick - offset, perStep) != 0) return null;
                NoteStep note = clip.getStep(0, tick, key);
                notes.add(new Note(tick, key, DrumGrid.step(tick, offset, ticks, perStep), note.velocity(), note.duration(), note.isMuted()));
            }
        }
        return notes;
    }

    private void rewrite(List<Note> notes, Shape from, Shape to) {
        int perStep = ticksPerStep(to.length());
        Map<Integer, Integer> moved = new HashMap<>();
        for (Note note : notes) moved.computeIfAbsent(note.key(), key -> offsets.with(key, perStep));
        for (Note note : notes) clip.clearStep(0, note.tick(), note.key());
        look(to.length());
        setLoop(to);
        double ratio = StepLengths.BEATS[to.length()] / StepLengths.BEATS[from.length()];
        for (Note note : notes) {
            int tick = DrumGrid.tick(note.step(), moved.get(note.key()), to.count() * perStep, perStep);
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
