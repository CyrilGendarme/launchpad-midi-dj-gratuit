package com.cyrilgendarme.launchpadmini;

import com.bitwig.extension.controller.api.*;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Drum sequencer. Each column is an item of the drum machine: mute on the first row, offset on the next
 * five. The last two rows are the 16 steps of the selected item.
 */
class DrumMode implements Mode {
    private static final int STEP_ROWS = 6, VELOCITY = 100, FIRST_KEY = 36;
    static final int STEPS = 16;
    private static final String TRACK = "Drums";
    /** Bitwig's own drum instruments for a new track, by key: a set of eight, one per column. */
    private static final Map<Integer, String> KIT = Map.of(
            36, "32a4c607-039a-4998-be9c-578468f25454",  // v9 Kick
            37, "f88c7dda-c8cd-456f-8bdf-ac25fa5bfea1",  // v9 Rimshot
            38, "90600c24-04c5-412e-b978-6d3cef1522da",  // v9 Snare
            39, "3df67ed2-4d70-4a86-a966-14762e2aeea4",  // v9 Clap
            42, "5c147bc8-7b62-408b-b057-c4023c4e1adb",  // v9 Hat Closed
            45, "60f69854-fda1-4538-9ff1-c1553ea25224",  // v9 Tom
            46, "94fc934e-a4ba-44f1-aaaa-ae30920fab17",  // v9 Hat Open
            49, "84bd7819-2007-46e0-b930-b4dacff1974a"); // v9 Crash
    private final Model model;
    private final Pattern pattern;
    /** First item shown, selected item: places in the list of items. */
    private int firstItem, selected;
    /** Items muted while they have no note yet: their next notes are written muted. */
    private final Set<String> mutedEmpty = new HashSet<>();

    /** Scene of the copied pattern (-1: none), and the track it is on. */
    private int copied = -1, copiedPosition;
    private String copiedTrack;

    DrumMode(Model model) {
        this.model = model;
        pattern = new Pattern(model, model.drumClip, STEPS, 6, true, 0);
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
    private static boolean isBeyond(int offset) { return Math.abs(offset) > 2; }

    private static int rowOf(int offset) { return Math.max(-2, Math.min(2, offset)) + 2; }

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
        if (!model.isDrumTrackSelected(SampleMode.TRACK)) {
            int position = model.findDrumTrack(SampleMode.TRACK);
            if (position >= 0) model.selectTrack(position);
            else model.createDrumTrack(TRACK, this::loadKit);
        }
        clamp(items());
        model.showEditorWhen(() -> model.isDrumTrackSelected(SampleMode.TRACK), model.drumClip);
    }

    private void loadKit() {
        KIT.forEach((key, id) -> model.pad(key).insertionPoint().insertBitwigDevice(UUID.fromString(id)));
        model.say("\"" + TRACK + "\" track ready");
    }

    private void clamp(List<Integer> items) {
        if (firstItem >= items.size()) firstItem = 0;
        if (selected < firstItem || selected >= firstItem + Model.SIZE) selected = firstItem;
    }

    @Override
    public void pad(int row, int col) {
        List<Integer> items = items();
        clamp(items);
        if (row >= STEP_ROWS) {
            Integer key = item(items, selected - firstItem);
            int step = (row - STEP_ROWS) * Model.SIZE + col;
            if (key != null) pattern.edit(() -> toggleStep(key, step));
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
            boolean selects = selected != firstItem + col && isBeyond(offset) && rowOf(offset) == row - 1;
            selected = firstItem + col;
            boolean moves = pattern.exists() && DrumGrid.OFFSETS[row - 1] != offset && !selects;
            if (moves) pattern.edit(() -> setOffset(key, row - 1));
            else model.say(name(key));
        }
    }

    private void toggleStep(int key, int step) {
        int length = pattern.ticks(), perStep = pattern.ticksPerStep();
        BitSet ticks = notes(key);
        int offset = offset(key, ticks);
        boolean found = false;
        for (int t = ticks.nextSetBit(0); t >= 0; t = ticks.nextSetBit(t + 1)) {
            if (DrumGrid.step(t, offset, length, perStep) == step) {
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
        for (int t = ticks.nextSetBit(0); t >= 0; t = ticks.nextSetBit(t + 1)) clip().getStep(0, t, key).setIsMuted(muted);
        model.say(name(key) + (muted ? " muted" : " unmuted") + " in this clip");
    }

    private void setOffset(int key, int row) {
        int length = pattern.ticks(), perStep = pattern.ticksPerStep();
        BitSet ticks = notes(key);
        int target = DrumGrid.OFFSETS[row];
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
        model.say(name(key) + ": offset " + (DrumGrid.isShort(pattern.stepBeats()) ? DrumGrid.SHORT_NAMES : DrumGrid.OFFSET_NAMES)[row]);
    }

    /** Up copies the pattern, down pastes it, left and right change scene. With shift, up and down change track. */
    @Override
    public boolean arrow(int cc, boolean shift) {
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

    /** With shift, the seventh arrow stops the track. */
    @Override
    public void shiftSide(int row) {
        if (row == 6) model.track.stop(); else side(row);
    }

    /** Six step lengths, then the next eight items; the last arrow launches the clip. */
    @Override
    public void side(int row) {
        if (row < pattern.choices) convertOldOffsets();
        if (row < pattern.choices) pattern.setLength(row, key -> offset(key, notes(key)));
        else if (row == 6) selected = firstItem = firstItem + Model.SIZE < items().size() ? firstItem + Model.SIZE : 0;
        else launch();
    }

    @Override
    public void render(Surface surface) {
        List<Integer> items = items();
        clamp(items);
        boolean hasClip = pattern.exists();
        pattern.look();
        for (int col = 0; col < Model.SIZE; col++) {
            Integer key = item(items, col);
            if (key == null) continue;
            boolean isSelected = selected == firstItem + col;
            BitSet ticks = hasClip ? notes(key) : new BitSet();
            surface.pad(0, col, isMuted(key, ticks) ? Led.RED : ticks.isEmpty() ? Led.DIM_GREEN : Led.GREEN);
            int offset = offset(key, ticks);
            for (int row = 0; row < DrumGrid.OFFSETS.length; row++) {
                boolean current = row == rowOf(offset);
                surface.pad(row + 1, col, current && isBeyond(offset) ? Led.pulse(Led.P_WHITE) : current ? color(key, isSelected ? 1 : 0.3) : isSelected ? Led.GREY : Led.OFF);
            }
        }
        Integer key = item(items, selected - firstItem);
        if (key != null) renderSteps(surface, key, hasClip);

        surface.button(Surface.UP, model.hasContent(model.scene()) ? copied == model.scene() ? Led.GREEN : Led.WHITE : Led.OFF);
        surface.button(Surface.DOWN, canPaste() ? Led.GREEN : Led.OFF);
        surface.button(Surface.LEFT, model.canMoveScene(-1) ? Led.WHITE : Led.OFF);
        surface.button(Surface.RIGHT, model.canMoveScene(1) ? Led.WHITE : Led.OFF);
        pattern.renderLengths(surface);
        if (items.size() > Model.SIZE) surface.side(6, Led.BLUE);
        if (hasClip) surface.side(7, Model.slot(model.slots, model.scene()).isPlaying().get() ? Led.GREEN : Led.DIM_GREEN);
    }

    private void renderSteps(Surface surface, int key, boolean hasClip) {
        BitSet ticks = hasClip ? notes(key) : new BitSet();
        int offset = offset(key, ticks), length = pattern.ticks(), perStep = pattern.ticksPerStep();
        BitSet on = new BitSet();
        for (int t = ticks.nextSetBit(0); t >= 0; t = ticks.nextSetBit(t + 1)) on.set(DrumGrid.step(t, offset, length, perStep));
        int playing = pattern.playingStep();
        for (int step = 0; step < STEPS; step++) {
            Led led = on.get(step) ? color(key, 1) : step % 4 == 0 ? Led.GREY : Led.rgb(4, 4, 4);
            if (step == playing) led = on.get(step) ? Led.WHITE : Led.DIM_GREEN;
            surface.pad(STEP_ROWS + step / Model.SIZE, step % Model.SIZE, led);
        }
    }

    private Led color(int key, double brightness) {
        if (!model.padExists(key)) return Led.of(1, 0.6, 0, brightness);
        ColorValue color = model.pad(key).color();
        return Led.of(color.red(), color.green(), color.blue(), brightness);
    }
}
