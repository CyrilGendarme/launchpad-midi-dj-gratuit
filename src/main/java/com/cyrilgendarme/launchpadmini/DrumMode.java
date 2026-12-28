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
    private static final int STEP_ROWS = 6, STEPS = 16, VELOCITY = 100, FIRST_KEY = 36;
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
    /** First item shown, selected item: places in the list of items. */
    private int firstItem, selected;
    private int bar;
    /** Items muted while they have no note yet: their next notes are written muted. */
    private final Set<String> mutedEmpty = new HashSet<>();

    DrumMode(Model model) { this.model = model; }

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

    private int length() {
        int ticks = (int) Math.round(model.drumClip.getLoopLength().get() / DrumGrid.TICK_BEATS);
        return Math.max(DrumGrid.TICKS_PER_STEP, Math.min(DrumGrid.TICKS_PER_BAR * DrumGrid.MAX_BARS, ticks));
    }

    private int bars() { return (length() + DrumGrid.TICKS_PER_BAR - 1) / DrumGrid.TICKS_PER_BAR; }

    private BitSet notes(int key) {
        BitSet ticks = new BitSet();
        for (int t = 0, length = length(); t < length; t++) if (Model.hasNote(clip(), t, key)) ticks.set(t);
        return ticks;
    }

    private String memoryKey(int key) { return model.clipKey() + "|" + key; }

    private int offset(int key, BitSet ticks) { return DrumGrid.offset(model.memory.get(memoryKey(key)), ticks); }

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
    }

    private void loadKit() {
        KIT.forEach((key, id) -> model.pad(key).insertionPoint().insertBitwigDevice(UUID.fromString(id)));
        model.say("\"" + TRACK + "\" track ready");
    }

    private void clamp(List<Integer> items) {
        if (firstItem >= items.size()) firstItem = 0;
        if (selected < firstItem || selected >= firstItem + Model.SIZE) selected = firstItem;
        if (bar >= DrumGrid.MAX_BARS) bar = 0;
    }

    @Override
    public void pad(int row, int col) {
        List<Integer> items = items();
        clamp(items);
        if (row >= STEP_ROWS) {
            Integer key = item(items, selected - firstItem);
            int step = bar * STEPS + (row - STEP_ROWS) * Model.SIZE + col;
            if (key != null) model.withClip(model.drumClip, 4, () -> toggleStep(key, step));
            return;
        }
        Integer key = item(items, col);
        if (key == null) return;
        if (row == 0) {
            toggleMute(key);
        } else if (selected != firstItem + col) {
            // The first press only selects, so that looking at an item never moves it
            selected = firstItem + col;
            model.say(name(key));
        } else if (model.hasClip(model.drumClip)) {
            setOffset(key, row - 1);
        }
    }

    private void toggleStep(int key, int step) {
        int length = length();
        if (step * DrumGrid.TICKS_PER_STEP >= length) return;
        BitSet ticks = notes(key);
        int offset = offset(key, ticks);
        boolean found = false;
        for (int t = ticks.nextSetBit(0); t >= 0; t = ticks.nextSetBit(t + 1)) {
            if (DrumGrid.step(t, offset, length) == step) {
                clip().clearStep(0, t, key);
                found = true;
            }
        }
        if (found) return;
        boolean muted = isMuted(key, ticks);
        write(key, DrumGrid.tick(step, offset, length), VELOCITY / 127.0, DrumGrid.TICKS_PER_STEP * DrumGrid.TICK_BEATS, muted);
    }

    private void write(int key, int tick, double velocity, double duration, boolean muted) {
        clip().setStep(0, tick, key, (int) Math.round(velocity * 127), duration);
        if (muted) model.whenReady(() -> Model.hasNote(clip(), tick, key), () -> clip().getStep(0, tick, key).setIsMuted(true), 10);
    }

    private void toggleMute(int key) {
        if (!model.hasClip(model.drumClip)) return;
        BitSet ticks = notes(key);
        boolean muted = !isMuted(key, ticks);
        if (muted) mutedEmpty.add(memoryKey(key)); else mutedEmpty.remove(memoryKey(key));
        for (int t = ticks.nextSetBit(0); t >= 0; t = ticks.nextSetBit(t + 1)) clip().getStep(0, t, key).setIsMuted(muted);
        model.say(name(key) + (muted ? " muted" : " unmuted") + " in this clip");
    }

    private void setOffset(int key, int row) {
        int length = length();
        BitSet ticks = notes(key);
        int target = DrumGrid.OFFSETS[row];
        List<Runnable> rewrites = new ArrayList<>();
        for (DrumGrid.Move move : DrumGrid.shift(ticks, target - offset(key, ticks), length)) {
            if (move.rewrite()) {
                NoteStep note = clip().getStep(0, move.from(), key);
                double velocity = note.velocity(), duration = note.duration();
                boolean muted = note.isMuted();
                clip().clearStep(0, move.from(), key);
                rewrites.add(() -> write(key, move.to(), velocity, duration, muted));
            } else {
                clip().moveStep(0, move.from(), key, move.to() - move.from(), 0);
            }
        }
        rewrites.forEach(Runnable::run);
        model.memory.put(memoryKey(key), target);
        model.say(name(key) + ": offset " + DrumGrid.OFFSET_NAMES[row]);
    }

    @Override
    public void side(int row) {
        List<Integer> items = items();
        if (row < DrumGrid.MAX_BARS) {
            if (row < bars()) bar = row;
        } else if (row == 4) {
            if (firstItem > 0) selected = firstItem = firstItem - Model.SIZE;
        } else if (row == 5) {
            if (firstItem + Model.SIZE < items.size()) selected = firstItem = firstItem + Model.SIZE;
        } else if (row == 6) {
            model.togglePlay();
        }
    }

    /** With shift, the first four arrows set the length of the clip in bars. */
    @Override
    public void shiftSide(int row) {
        if (row >= DrumGrid.MAX_BARS) {
            side(row);
            return;
        }
        model.withClip(model.drumClip, 4, () -> {
            double beats = (row + 1) * DrumGrid.TICKS_PER_BAR * DrumGrid.TICK_BEATS;
            model.drumClip.getLoopLength().set(beats);
            bar = Math.min(bar, row);
            model.say("Clip length: " + (row + 1) + (row == 0 ? " bar" : " bars"));
        });
    }

    @Override
    public void render(Surface surface) {
        List<Integer> items = items();
        clamp(items);
        boolean hasClip = model.hasClip(model.drumClip);
        for (int col = 0; col < Model.SIZE; col++) {
            Integer key = item(items, col);
            if (key == null) continue;
            boolean isSelected = selected == firstItem + col;
            BitSet ticks = hasClip ? notes(key) : new BitSet();
            surface.pad(0, col, isMuted(key, ticks) ? Led.RED : ticks.isEmpty() ? Led.DIM_GREEN : Led.GREEN);
            int offset = offset(key, ticks);
            for (int row = 0; row < DrumGrid.OFFSETS.length; row++) {
                boolean current = DrumGrid.OFFSETS[row] == offset;
                surface.pad(row + 1, col, current ? color(key, isSelected ? 1 : 0.3) : isSelected ? Led.GREY : Led.OFF);
            }
        }
        if (hasClip) bar = Math.min(bar, bars() - 1);
        Integer key = item(items, selected - firstItem);
        if (key != null) renderSteps(surface, key, hasClip);

        for (int row = 0; row < DrumGrid.MAX_BARS; row++) {
            if (row < (hasClip ? bars() : 1)) surface.side(row, row == bar ? Led.WHITE : Led.GREY);
        }
        if (firstItem > 0) surface.side(4, Led.BLUE);
        if (firstItem + Model.SIZE < items.size()) surface.side(5, Led.BLUE);
        if (hasClip) surface.side(6, Model.slot(model.slots, model.scene()).isPlaying().get() ? Led.GREEN : Led.DIM_GREEN);
    }

    private void renderSteps(Surface surface, int key, boolean hasClip) {
        int length = hasClip ? length() : DrumGrid.TICKS_PER_BAR;
        BitSet ticks = hasClip ? notes(key) : new BitSet();
        int offset = offset(key, ticks);
        BitSet steps = new BitSet();
        for (int t = ticks.nextSetBit(0); t >= 0; t = ticks.nextSetBit(t + 1)) steps.set(DrumGrid.step(t, offset, length));
        int playing = hasClip ? model.drumClip.playingStep().get() : -1;
        for (int i = 0; i < STEPS; i++) {
            int step = bar * STEPS + i;
            if (step * DrumGrid.TICKS_PER_STEP >= length) break;
            Led led = steps.get(step) ? color(key, 1) : i % 4 == 0 ? Led.GREY : Led.rgb(4, 4, 4);
            if (playing >= 0 && playing / DrumGrid.TICKS_PER_STEP == step) led = steps.get(step) ? Led.WHITE : Led.DIM_GREEN;
            surface.pad(STEP_ROWS + i / Model.SIZE, i % Model.SIZE, led);
        }
    }

    private Led color(int key, double brightness) {
        if (!model.padExists(key)) return Led.of(1, 0.6, 0, brightness);
        ColorValue color = model.pad(key).color();
        return Led.of(color.red(), color.green(), color.blue(), brightness);
    }
}
