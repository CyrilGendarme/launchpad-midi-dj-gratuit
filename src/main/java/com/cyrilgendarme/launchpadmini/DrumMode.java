package com.cyrilgendarme.launchpadmini;

import com.bitwig.extension.controller.api.*;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Drum sequencer. Each column is an item of the drum machine: mute on the first row, offset on the next ones.
 * The last rows are the steps of the selected item. Two views: five offsets and 16 steps, or three and 32.
 * A fader on the right columns takes over for the volume of one item, or of one step.
 */
class DrumMode implements Mode {
    private static final int VELOCITY = 100, FIRST_KEY = 36, MAX_VELOCITY = 127;
    /** Milliseconds after which a press on a step is a long one. */
    private static final int LONG_PRESS = 400;
    private static final int STEPS = 16;
    static final int MAX_STEPS = 32;
    private static final String TRACK = "Drums";
    /** Bitwig's own drum instruments for a new track, one per column: minimal house, from the most used to the least. */
    private static final List<String> KIT = List.of(
            "32a4c607-039a-4998-be9c-578468f25454", // v9 Kick
            "5c147bc8-7b62-408b-b057-c4023c4e1adb", // v9 Hat Closed
            "3df67ed2-4d70-4a86-a966-14762e2aeea4", // v9 Clap
            "94fc934e-a4ba-44f1-aaaa-ae30920fab17", // v9 Hat Open
            "03ec3a24-b3c9-4ba4-b6dc-855178d60de7", // v8 Maracas, as a shaker
            "9412c72e-acec-4345-acd1-ff5dc20bc2a4", // v8 Rimshot
            "e1be73d9-ba43-4011-91b7-2178bc4af5ea", // v8 Tom, as low percussion
            "38f52e07-2339-491e-9dd4-8bf6a95c2dae"); // v9 Ride
    private final Model model;
    private final Pattern pattern;
    /** True for the view with 32 steps. */
    private boolean longView;
    /** First item shown, selected item: places in the list of items. */
    private int firstItem, selected;
    /** What the fader sets, or null when it is not shown. */
    private Target target;
    /** Steps being pressed, by pad. */
    private final Map<Integer, Hold> holds = new HashMap<>();

    /** An item, or one of its steps (-1: none), on the track and scene where it was chosen. */
    private record Target(int key, int step, String track, int position, int scene) {}

    /** A pressed step. If it had a note, the release deletes it, unless the press was a long one. */
    private record Hold(Target step, boolean hadNote) {}

    /** Items muted while they have no note yet: their next notes are written muted. */
    private final Set<String> mutedEmpty = new HashSet<>();

    /** Scene of the copied pattern (-1: none), and the track it is on. */
    private int copied = -1, copiedPosition;
    private String copiedTrack;

    DrumMode(Model model) {
        this.model = model;
        pattern = new Pattern(model, model.drumClip, new int[] {STEPS, MAX_STEPS}, 6, true, 0, key -> offset(key, notes(key)));
    }

    /** Keys of the items: the filled pads of the drum machine, or every key from C1 for another instrument. */
    private List<Integer> items() {
        List<Integer> keys = new ArrayList<>();
        if (model.drums.hasDrumPads().get()) {
            for (int i = 0; i < Model.KEYS; i++) if (Model.pad(model.drumPads, i).exists().get()) keys.add(model.key(i));
        } else {
            for (int key = FIRST_KEY; key < Model.KEYS; key++) keys.add(key);
        }
        return keys;
    }

    private Integer item(List<Integer> items, int col) {
        return firstItem + col < items.size() ? items.get(firstItem + col) : null;
    }

    private Clip clip() { return model.drumClip; }

    private BitSet notes(int key) {
        BitSet ticks = new BitSet();
        for (int t = 0, length = pattern.ticks(); t < length; t++) if (Model.hasNote(clip(), t, key)) ticks.set(t);
        return ticks;
    }

    private String memoryKey(int key) { return model.clipKey() + "|" + DrumGrid.SMALLEST_OFFSET + "|" + key; }

    private int offset(int key, BitSet ticks) { return DrumGrid.offset(savedOffset(key), ticks, pattern.ticksPerStep()); }

    /**
     * Saved offset in ticks. The first versions counted in 1/32 of a note, up to 1/16, and saved without the
     * fraction: those drums keep their offset, even the one that no pad has any more.
     */
    private Integer savedOffset(int key) {
        Integer saved = model.memory.get(memoryKey(key));
        if (saved != null) return saved;
        Integer old = model.memory.get(model.clipKey() + "|" + key);
        if (old == null) return null;
        double oldTick = Math.min(0.125, pattern.stepBeats() / 2), tick = pattern.stepBeats() / pattern.ticksPerStep();
        return (int) Math.round(old * oldTick / tick);
    }

    /** Saves the old offsets in ticks: what they stand for depends on the step length, about to change. */
    private void convertOldOffsets() {
        for (int key = 0; key < Model.KEYS; key++) {
            if (model.memory.get(memoryKey(key)) == null && savedOffset(key) != null) model.memory.put(memoryKey(key), savedOffset(key));
        }
    }

    /** True if the offset is larger than those of the pads; the outer pad on its side then stands for it. */
    private boolean isBeyond(int offset) { return Math.abs(offset) > largest(); }

    /** Largest offset with a pad, in ticks. */
    private int largest() { return longView ? 1 : 2; }

    private int offsetRows() { return 2 * largest() + 1; }

    /** First row of the steps, under the mutes and the offsets. */
    private int stepRow() { return 1 + offsetRows(); }

    /** Offset of a row, counted from the first offset row, and back. */
    private int offsetAt(int row) { return row - largest(); }

    private int rowOf(int offset) { return Math.max(-largest(), Math.min(largest(), offset)) + largest(); }

    private boolean isMuted(int key, BitSet ticks) {
        if (ticks.isEmpty()) return mutedEmpty.contains(memoryKey(key));
        for (int t = ticks.nextSetBit(0); t >= 0; t = ticks.nextSetBit(t + 1)) if (!clip().getStep(0, t, key).isMuted()) return false;
        return true;
    }

    private String name(int key) {
        String name = model.padExists(key) ? model.pad(key).name().get() : "";
        return name.isBlank() ? "Key " + key : name;
    }

    /** Goes to the drum track: the selected one if it has a Drum Machine, else the first that has, else a new one. */
    @Override
    public void enter() {
        closeFader();
        if (!model.isDrumTrackSelected(SampleMode.TRACK)) {
            int position = model.findDrumTrack(SampleMode.TRACK);
            if (position >= 0) model.selectTrack(position);
            else model.createDrumTrack(TRACK, this::loadKit);
        }
        clamp(items());
        model.showEditorWhen(() -> model.isDrumTrackSelected(SampleMode.TRACK), model.drumClip);
    }

    /** Changes the view, and nothing in the clip. From another track, goes back to the drum track first. */
    @Override
    public void again() {
        if (!model.isDrumTrackSelected(SampleMode.TRACK)) {
            enter();
            return;
        }
        closeFader();
        longView = !longView;
        pattern.show(longView ? MAX_STEPS : STEPS);
        model.say("Drums: " + pattern.shown() + " steps");
    }

    @Override
    public Led color() { return longView ? Led.PINK : Led.ORANGE; }

    /** Adds a track with the kit, next to the ones there are. */
    @Override
    public void shiftEnter() {
        closeFader();
        String name = TRACK;
        for (int i = 2; model.findTrack(name) >= 0; i++) name = TRACK + " " + i;
        model.createDrumTrack(name, this::loadKit);
        firstItem = selected = 0;
    }

    private void loadKit() {
        for (int i = 0; i < KIT.size(); i++) model.pad(FIRST_KEY + i).insertionPoint().insertBitwigDevice(UUID.fromString(KIT.get(i)));
        model.say("\"" + model.track.name().get() + "\" track ready");
    }

    private void clamp(List<Integer> items) {
        if (firstItem >= items.size()) firstItem = 0;
        if (selected < firstItem || selected >= firstItem + Model.SIZE) selected = firstItem;
    }

    @Override
    public void pad(int row, int col) {
        if (target() != null) {
            // A press outside the fader leaves it, and does nothing else
            if (col >= Fader.FIRST_COLUMN) setVolume(Fader.level(row, col)); else closeFader();
            return;
        }
        List<Integer> items = items();
        clamp(items);
        if (row >= stepRow()) {
            Integer key = item(items, selected - firstItem);
            int step = (row - stepRow()) * Model.SIZE + col;
            if (key != null) pressStep(key, step, row * Model.SIZE + col);
            return;
        }
        Integer key = item(items, col);
        if (key == null) return;
        if (row == 0) {
            selected = firstItem + col;
            toggleMute(key);
        } else {
            // The lit pad is the current offset: pressing it selects the item and moves nothing
            int offset = offset(key, notes(key));
            boolean wasSelected = selected == firstItem + col;
            boolean selects = !wasSelected && isBeyond(offset) && rowOf(offset) == row - 1;
            selected = firstItem + col;
            if (wasSelected && offsetAt(row - 1) == offset) {
                openFader(targetOf(key, -1));
                return;
            }
            boolean moves = pattern.exists() && offsetAt(row - 1) != offset && !selects;
            if (moves) pattern.edit(() -> setOffset(key, offsetAt(row - 1)));
            else model.say(name(key));
        }
    }

    private void pressStep(int key, int step, int pad) {
        // A note after the loop was silent: the press makes it heard, it does not delete it
        boolean wasSilent = pattern.exists() && step >= pattern.steps();
        boolean hadNote = pattern.exists() && !wasSilent && !notes(key, step).isEmpty();
        if (!hadNote) pattern.edit(step, () -> toggleStep(key, step, wasSilent));
        Hold hold = new Hold(targetOf(key, step), hadNote);
        holds.put(pad, hold);
        model.host.scheduleTask(() -> {
            if (holds.get(pad) != hold || !isHere(hold.step())) return;
            openFader(hold.step());
            model.host.requestFlush();
        }, LONG_PRESS);
    }

    @Override
    public void release(int row, int col) {
        Hold hold = holds.remove(row * Model.SIZE + col);
        if (hold == null || !hold.hadNote() || !isHere(hold.step())) return;
        pattern.edit(() -> toggleStep(hold.step().key(), hold.step().step(), false));
    }

    // Volume of an item or of a step

    private Target targetOf(int key, int step) {
        return new Target(key, step, model.track.name().get(), model.track.position().get(), model.scene());
    }

    /** True while its track is selected, and its scene too for a step. */
    private boolean isHere(Target t) { return t.equals(new Target(t.key(), t.step(), model.track.name().get(), model.track.position().get(), t.step() < 0 ? t.scene() : model.scene())); }

    /** What the fader sets. It closes by itself when the item or the note is gone. */
    private Target target() {
        if (target != null && !(isHere(target) && exists(target))) target = null;
        return target;
    }

    private boolean exists(Target t) {
        return t.step() < 0 ? model.padExists(t.key()) : pattern.exists() && !notes(t.key(), t.step()).isEmpty();
    }

    private void openFader(Target t) {
        holds.clear();
        if (!exists(t)) {
            if (t.step() < 0) model.say(name(t.key()) + ": no volume, as it is not a pad of a Drum Machine");
            return;
        }
        target = t;
        model.say(volumeName(t));
    }

    private void closeFader() {
        holds.clear();
        target = null;
    }

    private void setVolume(int level) {
        if (target.step() < 0) {
            model.pad(target.key()).volume().value().setImmediately(VolumeSteps.value(level));
            model.say(name(target.key()) + ": " + VolumeSteps.name(level));
            return;
        }
        double velocity = Math.round((level + 1.0) * MAX_VELOCITY / VolumeSteps.COUNT) / (double) MAX_VELOCITY;
        BitSet ticks = notes(target.key(), target.step());
        for (int t = ticks.nextSetBit(0); t >= 0; t = ticks.nextSetBit(t + 1)) clip().getStep(0, t, target.key()).setVelocity(velocity);
        model.say(name(target.key()) + ", step " + (target.step() + 1) + ": velocity " + Math.round(velocity * MAX_VELOCITY));
    }

    private String volumeName(Target t) {
        return t.step() < 0 ? name(t.key()) + ": " + VolumeSteps.name(level(t)) + " (volume of the drum)"
                : name(t.key()) + ", step " + (t.step() + 1) + ": velocity " + Math.round(velocity(t) * MAX_VELOCITY);
    }

    private double velocity(Target t) { return clip().getStep(0, notes(t.key(), t.step()).nextSetBit(0), t.key()).velocity(); }

    /** Level of the fader closest to the volume. */
    private int level(Target t) {
        if (t.step() < 0) return VolumeSteps.closest(model.pad(t.key()).volume().value().get());
        return Math.max(0, (int) Math.round(velocity(t) * VolumeSteps.COUNT) - 1);
    }

    /** The fader, green for an item and yellow for a step. On its left, four per row, the items or the steps: the one it sets pulses. */
    private void renderFader(Surface surface, List<Integer> items) {
        boolean isItem = target.step() < 0;
        Fader.render(surface, level(target), isItem ? Led.GREEN : Led.YELLOW, isItem ? Led.FADER_GREEN : Led.FADER_YELLOW);
        for (int i = 0; i < (isItem ? Model.SIZE : pattern.shown()); i++) {
            Led led;
            if (isItem) {
                Integer key = item(items, i);
                led = key == null ? Led.OFF : key == target.key() ? Led.pulse(Led.P_WHITE) : color(key, 0.3);
            } else {
                led = i == target.step() ? Led.pulse(Led.P_WHITE) : i >= pattern.steps() ? Led.OFF
                        : notes(target.key(), i).isEmpty() ? Led.rgb(4, 4, 4) : color(target.key(), 0.3);
            }
            surface.pad(i / Fader.FIRST_COLUMN, i % Fader.FIRST_COLUMN, led);
        }
    }

    /** Ticks of the notes of a key on this step. */
    private BitSet notes(int key, int step) {
        BitSet all = notes(key), found = new BitSet();
        int offset = offset(key, all), length = pattern.ticks(), perStep = pattern.ticksPerStep();
        for (int t = all.nextSetBit(0); t >= 0; t = all.nextSetBit(t + 1)) if (DrumGrid.step(t, offset, length, perStep) == step) found.set(t);
        return found;
    }

    private void toggleStep(int key, int step, boolean wasSilent) {
        int length = pattern.ticks(), perStep = pattern.ticksPerStep();
        BitSet ticks = notes(key);
        int offset = offset(key, ticks);
        boolean found = false;
        for (int t = ticks.nextSetBit(0); t >= 0; t = ticks.nextSetBit(t + 1)) {
            if (DrumGrid.step(t, offset, length, perStep) == step) {
                if (wasSilent) return;
                clip().clearStep(0, t, key);
                found = true;
            }
        }
        if (found) return;
        boolean muted = isMuted(key, ticks);
        pattern.write(DrumGrid.tick(step, offset, length, perStep), key, VELOCITY / 127.0, pattern.stepBeats(), muted);
    }

    private void toggleMute(int key) {
        if (!pattern.exists()) return;
        BitSet ticks = notes(key);
        boolean muted = !isMuted(key, ticks);
        if (muted) mutedEmpty.add(memoryKey(key)); else mutedEmpty.remove(memoryKey(key));
        // The notes after the loop too: they may be heard again later
        for (int t = 0; t < MAX_STEPS * pattern.ticksPerStep(); t++) if (Model.hasNote(clip(), t, key)) clip().getStep(0, t, key).setIsMuted(muted);
        model.say(name(key) + (muted ? " muted" : " unmuted") + " in this clip");
    }

    private void setOffset(int key, int target) {
        int length = pattern.ticks(), perStep = pattern.ticksPerStep();
        BitSet ticks = notes(key);
        List<Runnable> rewrites = new ArrayList<>();
        for (DrumGrid.Move move : DrumGrid.shift(ticks, target - offset(key, ticks), length, perStep)) {
            if (move.rewrite()) {
                NoteStep note = clip().getStep(0, move.from(), key);
                double velocity = note.velocity(), duration = note.duration();
                boolean muted = note.isMuted();
                clip().clearStep(0, move.from(), key);
                rewrites.add(() -> pattern.write(move.to(), key, velocity, duration, muted));
            } else {
                clip().moveStep(0, move.from(), key, move.to() - move.from(), 0);
            }
        }
        rewrites.forEach(Runnable::run);
        model.memory.put(memoryKey(key), target);
        model.say(name(key) + ": offset " + (DrumGrid.isShort(pattern.stepBeats()) ? DrumGrid.SHORT_NAMES : DrumGrid.OFFSET_NAMES)[target + 2]);
    }

    /** Up copies the pattern, down pastes it, left and right change scene. With shift, up and down change track. */
    @Override
    public boolean arrow(int cc, boolean shift) {
        closeFader();
        switch (cc) {
            case Surface.UP -> { if (shift) model.moveTrack(-1); else copy(); }
            case Surface.DOWN -> { if (shift) model.moveTrack(1); else paste(); }
            case Surface.LEFT -> model.moveScene(shift ? -Model.SIZE : -1);
            default -> model.moveScene(shift ? Model.SIZE : 1);
        }
        return true;
    }

    private void copy() {
        if (!model.hasContent(model.scene())) {
            model.say("No pattern to copy in this scene");
            return;
        }
        copied = model.scene();
        copiedTrack = model.track.name().get();
        copiedPosition = model.track.position().get();
        model.say("Pattern of scene " + (copied + 1) + " copied");
    }

    private boolean canPaste() {
        return copied >= 0 && copied != model.scene() && model.track.name().get().equals(copiedTrack)
                && model.track.position().get() == copiedPosition && model.hasContent(copied);
    }

    /** Bitwig copies the whole clip itself, as one action that it can undo. */
    private void paste() {
        if (!canPaste()) {
            model.say(copied < 0 ? "Nothing copied yet" : copied == model.scene() ? "Go to another scene to paste" : "The copied pattern is not on this track any more");
            return;
        }
        int target = model.scene();
        Model.slot(model.slots, target).replaceInsertionPoint().copySlotsOrScenes(Model.slot(model.slots, copied));
        String from = model.clipKey(copied) + "|", to = model.clipKey(target) + "|";
        model.memory.copy(from, to);
        mutedEmpty.removeIf(key -> key.startsWith(to));
        for (String key : List.copyOf(mutedEmpty)) if (key.startsWith(from)) mutedEmpty.add(to + key.substring(from.length()));
        pattern.forget();
        // The clip is a new one: have the clip cursor follow it
        model.host.scheduleTask(() -> { if (model.scene() == target) model.select(target); }, 100);
        model.say("Pattern of scene " + (copied + 1) + " pasted in scene " + (target + 1));
    }

    private void launch() {
        if (model.hasContent(model.scene())) model.slots.launch(model.scene());
        else model.say("No pattern in this scene yet");
    }

    /** With shift, a step length gives the loop as many steps as the view shows, and the seventh arrow stops the track. */
    @Override
    public void shiftSide(int row) {
        closeFader();
        if (row == 6) model.track.stop();
        else if (row < pattern.choices) pattern.fitLoop();
        else side(row);
    }

    /** Six step lengths, then the next eight items; the last arrow launches the clip. */
    @Override
    public void side(int row) {
        closeFader();
        if (row < pattern.choices) convertOldOffsets();
        if (row < pattern.choices) pattern.setLength(row);
        else if (row == 6) selected = firstItem = firstItem + Model.SIZE < items().size() ? firstItem + Model.SIZE : 0;
        else launch();
    }

    @Override
    public void render(Surface surface) {
        List<Integer> items = items();
        clamp(items);
        boolean hasClip = pattern.exists();
        pattern.look();
        if (target() != null) renderFader(surface, items); else renderItems(surface, items, hasClip);

        surface.button(Surface.UP, model.hasContent(model.scene()) ? copied == model.scene() ? Led.GREEN : Led.WHITE : Led.OFF);
        surface.button(Surface.DOWN, canPaste() ? Led.GREEN : Led.OFF);
        surface.button(Surface.LEFT, model.canMoveScene(-1) ? Led.WHITE : Led.OFF);
        surface.button(Surface.RIGHT, model.canMoveScene(1) ? Led.WHITE : Led.OFF);
        pattern.renderLengths(surface);
        if (items.size() > Model.SIZE) surface.side(6, Led.BLUE);
        if (hasClip) surface.side(7, Model.slot(model.slots, model.scene()).isPlaying().get() ? Led.GREEN : Led.DIM_GREEN);
    }

    private void renderItems(Surface surface, List<Integer> items, boolean hasClip) {
        for (int col = 0; col < Model.SIZE; col++) {
            Integer key = item(items, col);
            if (key == null) continue;
            boolean isSelected = selected == firstItem + col;
            BitSet ticks = hasClip ? notes(key) : new BitSet();
            surface.pad(0, col, isMuted(key, ticks) ? Led.RED : ticks.isEmpty() ? Led.DIM_GREEN : Led.GREEN);
            int offset = offset(key, ticks);
            for (int row = 0; row < offsetRows(); row++) {
                boolean current = row == rowOf(offset);
                surface.pad(row + 1, col, current && isBeyond(offset) ? Led.pulse(Led.P_WHITE) : current ? color(key, isSelected ? 1 : 0.3) : isSelected ? Led.GREY : Led.OFF);
            }
        }
        Integer key = item(items, selected - firstItem);
        if (key != null) renderSteps(surface, key, hasClip);
    }

    private void renderSteps(Surface surface, int key, boolean hasClip) {
        BitSet ticks = hasClip ? notes(key) : new BitSet();
        int offset = offset(key, ticks), length = pattern.ticks(), perStep = pattern.ticksPerStep();
        BitSet on = new BitSet();
        for (int t = ticks.nextSetBit(0); t >= 0; t = ticks.nextSetBit(t + 1)) on.set(DrumGrid.step(t, offset, length, perStep));
        int playing = pattern.playingStep();
        int steps = pattern.steps();
        for (int step = 0; step < pattern.shown(); step++) {
            Led led = on.get(step) ? color(key, 1) : step % 4 == 0 ? Led.GREY : Led.rgb(4, 4, 4);
            // After the loop: dark, or dim where a silent note waits
            if (step >= steps) led = hasClip && isSilent(key, step - steps, offset, length, perStep) ? color(key, 0.1) : Led.OFF;
            if (step == playing) led = on.get(step) ? Led.WHITE : Led.DIM_GREEN;
            surface.pad(stepRow() + step / Model.SIZE, step % Model.SIZE, led);
        }
    }

    /** True if there is a note on this step, counted from the end of the loop. */
    private boolean isSilent(int key, int step, int offset, int length, int perStep) {
        return Model.hasNote(clip(), length + DrumGrid.tick(step, offset, length, perStep), key);
    }

    private Led color(int key, double brightness) {
        if (!model.padExists(key)) return Led.of(1, 0.6, 0, brightness);
        ColorValue color = model.pad(key).color();
        return Led.of(color.red(), color.green(), color.blue(), brightness);
    }
}
