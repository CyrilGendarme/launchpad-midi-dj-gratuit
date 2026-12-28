package com.cyrilgendarme.launchpadmini;

import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The volume of one pad of the Drum Machine, or of one step of a sequencer: a fader on the right columns that
 * takes over from the grid. A long press on a step opens it; a short one adds or deletes the step.
 */
class StepVolume {
    private static final int LONG_PRESS = 400, MAX_VELOCITY = 127;

    /** The sequencer that the steps belong to. */
    interface Steps {
        /** Ticks of the notes of a key on this step. */
        BitSet notes(int key, int step);
        void toggleStep(int key, int step, boolean wasSilent);
        String name(int key);
        Led color(int key, double brightness);
    }

    private final Model model;
    private final Pattern pattern;
    private final Steps steps;
    /** What the fader sets, or null when it is not shown. */
    private Target target;
    /** Steps being pressed, by pad. */
    private final Map<Integer, Hold> holds = new HashMap<>();

    /** A key, or one of its steps (-1: none), on the track and scene where it was chosen. */
    private record Target(int key, int step, String track, int position, int scene) {
        boolean isKey() { return step < 0; }
    }

    /** A pressed step. If it had a note, the release deletes it, unless the press was a long one. */
    private record Hold(Target step, boolean hadNote) {}

    StepVolume(Model model, Pattern pattern, Steps steps) {
        this.model = model;
        this.pattern = pattern;
        this.steps = steps;
    }

    /** True if the fader is shown: the press is then for it. Outside the fader, a press leaves it and does nothing else. */
    boolean pad(int row, int col) {
        if (!isOpen()) return false;
        if (col >= Fader.FIRST_COLUMN) set(Fader.level(row, col)); else close();
        return true;
    }

    void pressStep(int key, int step, int row, int col) {
        // A note after the loop was silent: the press makes it heard, it does not delete it
        boolean wasSilent = pattern.exists() && step >= pattern.steps();
        boolean hadNote = pattern.exists() && !wasSilent && !steps.notes(key, step).isEmpty();
        if (!hadNote) pattern.edit(step, () -> steps.toggleStep(key, step, wasSilent));
        int pad = row * Model.SIZE + col;
        Hold hold = new Hold(targetOf(key, step), hadNote);
        holds.put(pad, hold);
        model.host.scheduleTask(() -> {
            if (holds.get(pad) != hold || !isHere(hold.step())) return;
            open(hold.step());
            model.host.requestFlush();
        }, LONG_PRESS);
    }

    void release(int row, int col) {
        Hold hold = holds.remove(row * Model.SIZE + col);
        if (hold == null || !hold.hadNote() || !isHere(hold.step())) return;
        pattern.edit(() -> steps.toggleStep(hold.step().key(), hold.step().step(), false));
    }

    private Target targetOf(int key, int step) {
        return new Target(key, step, model.track.name().get(), model.track.position().get(), model.scene());
    }

    /** True while its track is selected, and its scene too for a step. */
    private boolean isHere(Target t) {
        Target here = targetOf(t.key(), t.step());
        return t.track().equals(here.track()) && t.position() == here.position() && (t.isKey() || t.scene() == here.scene());
    }

    /** The fader closes by itself when the pad or the note is gone. */
    boolean isOpen() {
        if (target != null && !(isHere(target) && exists(target))) target = null;
        return target != null;
    }

    private boolean exists(Target t) {
        return t.isKey() ? model.padExists(t.key()) : pattern.exists() && !steps.notes(t.key(), t.step()).isEmpty();
    }

    /** Shows the volume of this pad of the Drum Machine. */
    void open(int key) { open(targetOf(key, -1)); }

    private void open(Target t) {
        holds.clear();
        if (exists(t)) {
            target = t;
            say(t, t.isKey() ? VolumeSteps.name(level(t)) : "velocity " + Math.round(velocity(t) * MAX_VELOCITY));
        } else if (t.isKey()) {
            model.say(steps.name(t.key()) + ": no volume, as it is not a pad of a Drum Machine");
        }
    }

    void close() {
        holds.clear();
        target = null;
    }

    private void say(Target t, String volume) {
        model.say(steps.name(t.key()) + (t.isKey() ? "" : ", step " + (t.step() + 1)) + ": " + volume);
    }

    private void set(int level) {
        if (target.isKey()) {
            model.pad(target.key()).volume().value().setImmediately(VolumeSteps.value(level));
            say(target, VolumeSteps.name(level));
            return;
        }
        long velocity = Math.round((level + 1.0) * MAX_VELOCITY / VolumeSteps.COUNT);
        BitSet ticks = steps.notes(target.key(), target.step());
        for (int t = ticks.nextSetBit(0); t >= 0; t = ticks.nextSetBit(t + 1)) {
            pattern.clip.getStep(0, t, target.key()).setVelocity(velocity / (double) MAX_VELOCITY);
        }
        say(target, "velocity " + velocity);
    }

    private double velocity(Target t) {
        return pattern.clip.getStep(0, steps.notes(t.key(), t.step()).nextSetBit(0), t.key()).velocity();
    }

    /** Level of the fader closest to the volume. */
    private int level(Target t) {
        if (t.isKey()) return VolumeSteps.closest(model.pad(t.key()).volume().value().get());
        return Math.max(0, (int) Math.round(velocity(t) * VolumeSteps.COUNT) - 1);
    }

    /** The fader, green for a pad and yellow for a step. On its left, four per row, these pads or the steps: the one it sets pulses. */
    void render(Surface surface, List<Integer> keys) {
        Fader.render(surface, level(target), target.isKey() ? Led.GREEN : Led.YELLOW, target.isKey() ? Led.FADER_GREEN : Led.FADER_YELLOW);
        for (int i = 0; i < (target.isKey() ? keys.size() : pattern.shown()); i++) {
            Led led;
            if (i == (target.isKey() ? keys.indexOf(target.key()) : target.step())) led = Led.pulse(Led.P_WHITE);
            else if (target.isKey()) led = steps.color(keys.get(i), 0.3);
            else if (i >= pattern.steps()) led = Led.OFF;
            else led = steps.notes(target.key(), i).isEmpty() ? Led.rgb(4, 4, 4) : steps.color(target.key(), 0.3);
            surface.pad(i / Fader.FIRST_COLUMN, i % Fader.FIRST_COLUMN, led);
        }
    }
}
