package com.cyrilgendarme.launchpadmini;

import com.bitwig.extension.controller.api.*;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Drum sequencer. Each column is an item of the drum machine: mute on the first row, then earlier, back on the
 * steps, and later. The last four rows are the 32 steps of the selected item.
 * A fader on the right columns takes over for the volume of one item, or of one step.
 */
class DrumMode implements Mode, StepVolume.Steps {
    private static final int VELOCITY = 100, FIRST_KEY = 36;
    private static final int EARLIER = 1, RESET = 2, LATER = 3, STEP_ROW = 4;
    /** Steps on the pads; a pattern can also have 16. */
    static final int MAX_STEPS = 32;
    /** Longest wait, in milliseconds, for Bitwig to report moved notes. */
    private static final int SETTLE = 500, SETTLE_CHECK = 20;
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
    /** First item shown, selected item: places in the list of items. */
    private int firstItem, selected;
    private final StepVolume volume;

    /** Presses on the offset pads that wait for the notes to be where the one before put them. */
    private final Deque<Runnable> waiting = new ArrayDeque<>();
    /** Where the notes of the last changed item will be, and on which clip; null once Bitwig reports them there. */
    private Moved moved;
    private record Moved(String clip, int key, BitSet ticks) {}

    /** Items muted while they have no note yet: their next notes are written muted. */
    private final Set<String> mutedEmpty = new HashSet<>();

    /** Scene of the copied pattern (-1: none), and the track it is on. */
    private int copied = -1, copiedPosition;
    private String copiedTrack;

    DrumMode(Model model) {
        this.model = model;
        pattern = new Pattern(model, model.drumClip, new int[] {16, MAX_STEPS}, 6, true, 0, new Pattern.Offsets() {
            @Override
            public int of(int key) { return offset(key, notes(key)); }

            /** Short steps limit the offset for a while: the saved one comes back with longer steps. */
            @Override
            public int with(int key, int perStep) {
                Integer saved = savedOffset(key);
                int now = of(key);
                return DrumGrid.limit(saved != null && DrumGrid.limit(saved, pattern.ticksPerStep()) == now ? saved : now, perStep);
            }
        });
        volume = new StepVolume(model, pattern, this);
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

    /** Saved offset in ticks. The first versions counted in 1/32 of a note, up to 1/16, and saved without the fraction. */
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

    private boolean isMuted(int key, BitSet ticks) {
        if (ticks.isEmpty()) return mutedEmpty.contains(memoryKey(key));
        for (int t = ticks.nextSetBit(0); t >= 0; t = ticks.nextSetBit(t + 1)) if (!clip().getStep(0, t, key).isMuted()) return false;
        return true;
    }

    @Override
    public String name(int key) {
        String name = model.padExists(key) ? model.pad(key).name().get() : "";
        return name.isBlank() ? "Key " + key : name;
    }

    /** Goes to the drum track: the selected one if it has a Drum Machine, else the first that has, else a new one. */
    @Override
    public void enter() {
        volume.close();
        if (!model.isDrumTrackSelected(SampleMode.TRACK)) {
            int position = model.findDrumTrack(SampleMode.TRACK);
            if (position >= 0) model.selectTrack(position);
            else model.createDrumTrack(TRACK, this::loadKit);
        }
        clamp(items());
        model.showEditorWhen(() -> model.isDrumTrackSelected(SampleMode.TRACK), model.drumClip);
    }

    @Override
    public Led color() { return Led.ORANGE; }

    /** Adds a track with the kit, next to the ones there are. */
    @Override
    public void shiftEnter() {
        volume.close();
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
        if (volume.pad(row, col)) return;
        List<Integer> items = items();
        clamp(items);
        if (row >= STEP_ROW) {
            Integer key = item(items, selected - firstItem);
            int step = (row - STEP_ROW) * Model.SIZE + col;
            if (key != null) volume.pressStep(key, step, row, col);
            return;
        }
        Integer key = item(items, col);
        if (key == null) return;
        selected = firstItem + col;
        if (row == 0) toggleMute(key); else pressOffset(key, row);
    }

    /** With shift, a pad above the steps opens the volume of its item. */
    @Override
    public void shiftPad(int row, int col) {
        List<Integer> items = items();
        clamp(items);
        Integer key = item(items, col);
        if (volume.isOpen() || row >= STEP_ROW || key == null) {
            pad(row, col);
            return;
        }
        selected = firstItem + col;
        volume.open(key);
    }

    @Override
    public void release(int row, int col) { volume.release(row, col); }

    /** Ticks of the notes of a key on this step. */
    @Override
    public BitSet notes(int key, int step) {
        BitSet all = notes(key), found = new BitSet();
        int offset = offset(key, all), length = pattern.ticks(), perStep = pattern.ticksPerStep();
        for (int t = all.nextSetBit(0); t >= 0; t = all.nextSetBit(t + 1)) if (DrumGrid.step(t, offset, length, perStep) == step) found.set(t);
        return found;
    }

    @Override
    public void toggleStep(int key, int step, boolean wasSilent) {
        int length = pattern.ticks(), perStep = pattern.ticksPerStep();
        BitSet ticks = notes(key), after = (BitSet) ticks.clone();
        int offset = offset(key, ticks);
        boolean found = false;
        for (int t = ticks.nextSetBit(0); t >= 0; t = ticks.nextSetBit(t + 1)) {
            if (DrumGrid.step(t, offset, length, perStep) == step) {
                if (wasSilent) return;
                clip().clearStep(0, t, key);
                after.clear(t);
                found = true;
            }
        }
        int tick = DrumGrid.tick(step, offset, length, perStep);
        if (!found) after.set(tick);
        expect(key, after);
        if (found) return;
        boolean muted = isMuted(key, ticks);
        pattern.write(tick, key, VELOCITY / 127.0, pattern.stepBeats(), muted);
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

    /** Each press moves the item from where the press before left it, however fast they come. */
    private void pressOffset(int key, int row) {
        String clip = model.clipKey();
        if (!pattern.exists()) {
            model.say(name(key));
            return;
        }
        waiting.add(() -> {
            if (!clip.equals(model.clipKey())) return;
            // Nothing to do: do not touch the loop either
            if (row == RESET && isOnSteps(key)) model.say(name(key) + ": on the steps");
            else pattern.edit(() -> move(key, row));
        });
        if (waiting.size() == 1) runWaiting();
    }

    private void runWaiting() {
        while (!waiting.isEmpty()) {
            if (moved != null && moved.clip().equals(model.clipKey()) && !notes(moved.key()).equals(moved.ticks())) {
                model.host.scheduleTask(this::runWaiting, SETTLE_CHECK);
                return;
            }
            moved = null;
            waiting.poll().run();
        }
    }

    private boolean isOnSteps(int key) {
        BitSet ticks = notes(key);
        return offset(key, ticks) == 0 && ticks.stream().allMatch(t -> t % pattern.ticksPerStep() == 0);
    }

    /** Has the next press on an offset pad wait until Bitwig reports these notes. */
    private void expect(int key, BitSet ticks) {
        Moved now = moved = new Moved(model.clipKey(), key, ticks);
        model.host.scheduleTask(() -> { if (moved == now) moved = null; }, SETTLE);
    }

    private void move(int key, int row) {
        BitSet ticks = notes(key);
        int length = pattern.ticks(), perStep = pattern.ticksPerStep(), offset = offset(key, ticks);
        int target = row == RESET ? 0 : DrumGrid.limit(offset + (row == LATER ? 1 : -1), perStep);
        String limit = row != RESET && target == offset ? " (the furthest)" : "";
        BitSet after = new BitSet();
        List<Runnable> rewrites = new ArrayList<>();
        if (row == RESET) {
            for (Map.Entry<Integer, Integer> note : DrumGrid.snap(ticks, offset, length, perStep).entrySet()) {
                after.set(note.getValue());
                if (!note.getKey().equals(note.getValue())) rewrites.add(lift(key, note.getKey(), note.getValue()));
            }
        } else {
            ticks.stream().forEach(t -> after.set(Math.floorMod(t + target - offset, length)));
            for (DrumGrid.Move move : DrumGrid.shift(ticks, target - offset, length, perStep)) {
                if (move.rewrite()) rewrites.add(lift(key, move.from(), move.to()));
                else clip().moveStep(0, move.from(), key, move.to() - move.from(), 0);
            }
        }
        rewrites.forEach(Runnable::run);
        model.memory.put(memoryKey(key), target);
        expect(key, after);
        model.say(name(key) + ": offset " + DrumGrid.name(target, pattern.stepBeats()) + limit);
    }

    /** Deletes a note; the result writes it again at its new place. */
    private Runnable lift(int key, int from, int to) {
        NoteStep note = clip().getStep(0, from, key);
        double velocity = note.velocity(), duration = note.duration();
        boolean muted = note.isMuted();
        clip().clearStep(0, from, key);
        return () -> pattern.write(to, key, velocity, duration, muted);
    }

    /** Up copies the pattern, down pastes it, left and right change scene. With shift, up and down change track. */
    @Override
    public boolean arrow(int cc, boolean shift) {
        volume.close();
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

    /** With shift, a step length switches the loop between 16 and 32 steps, and the seventh arrow stops the track. */
    @Override
    public void shiftSide(int row) {
        volume.close();
        moved = null;
        if (row == 6) model.track.stop();
        else if (row < pattern.choices) pattern.switchLoop();
        else side(row);
    }

    /** Six step lengths, then the next eight items; the last arrow launches the clip. */
    @Override
    public void side(int row) {
        volume.close();
        moved = null;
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
        if (volume.isOpen()) volume.render(surface, items.subList(firstItem, Math.min(items.size(), firstItem + Model.SIZE)));
        else renderItems(surface, items, hasClip);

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
            Led idle = isSelected ? Led.GREY : Led.rgb(4, 4, 4);
            int lit = offset < 0 ? EARLIER : offset > 0 ? LATER : RESET;
            // The further the item is from its steps, the brighter
            double far = offset == 0 ? 1 : 0.2 + 0.8 * Math.abs(offset) / Math.max(1, pattern.ticksPerStep() - 1);
            for (int row = EARLIER; row <= LATER; row++) surface.pad(row, col, row == lit ? color(key, isSelected ? far : 0.3 * far) : idle);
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
            surface.pad(STEP_ROW + step / Model.SIZE, step % Model.SIZE, led);
        }
    }

    /** True if there is a note on this step, counted from the end of the loop. */
    private boolean isSilent(int key, int step, int offset, int length, int perStep) {
        return Model.hasNote(clip(), length + DrumGrid.tick(step, offset, length, perStep), key);
    }

    @Override
    public Led color(int key, double brightness) {
        if (!model.padExists(key)) return Led.of(1, 0.6, 0, brightness);
        ColorValue color = model.pad(key).color();
        return Led.of(color.red(), color.green(), color.blue(), brightness);
    }
}
