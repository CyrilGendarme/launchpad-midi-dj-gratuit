package com.cyrilgendarme.launchpadmini;

import com.bitwig.extension.controller.api.*;
import java.util.HashMap;
import java.util.Map;

/**
 * One track per row, one of them selected. The first three pads reset, lower and raise the key of a track by
 * semitones. The arrow of a row opens the volume view on its track: the first column then selects a track, and
 * the last four are its volume.
 */
class KeysMode implements Mode {
    private static final int RANGE = 12;
    /** Holding minus or plus: milliseconds before it repeats, then between two semitones. */
    private static final int HOLD = 500, REPEAT = 200;
    /** Changes with each press and release, which ends the repeats under way. */
    private int press;
    private final Model model;
    /** First column of the volume, which fills from the bottom, column after column. */
    private static final int VOLUME = 4;
    private boolean volumeView;
    /** Shifts pressed while Bitwig is still adding the device, by position of the track. */
    private final Map<Integer, Integer> waiting = new HashMap<>();
    private final Shifter[] notes = new Shifter[Model.SIZE], audio = new Shifter[Model.SIZE];
    private final Device[] drums = new Device[Model.SIZE];

    /** A transpose device of a track, if it has one. */
    private record Shifter(Device device, Parameter semitones) {}

    KeysMode(Model model) {
        this.model = model;
        for (int i = 0; i < Model.SIZE; i++) {
            Track track = Model.track(model.window, i);
            track.trackType().markInterested();
            track.name().markInterested();
            track.color().markInterested();
            notes[i] = shifter(track, Model.NOTE_TRANSPOSE, "COARSE");
            audio[i] = shifter(track, Model.PITCH_SHIFTER, "PITCH");
            drums[i] = model.device(track, Model.DRUM_MACHINE);
        }
    }

    private Shifter shifter(Track track, java.util.UUID id, String parameter) {
        Device device = model.device(track, id);
        Parameter semitones = device.createSpecificBitwigDevice(id).createParameter(parameter);
        semitones.value().markInterested();
        return new Shifter(device, semitones);
    }

    /** Notes are transposed before the instrument, audio is shifted at the end of the chain. Null: this track has no key. */
    private Shifter shifter(int row) {
        String type = Model.track(model.window, row).trackType().get();
        if ("Instrument".equals(type) || "Hybrid".equals(type)) return drums[row].exists().get() ? null : notes[row];
        return "Audio".equals(type) || "Group".equals(type) ? audio[row] : null;
    }

    private int shift(Shifter shifter) {
        return shifter.device().exists().get() ? (int) Math.round(shifter.semitones().value().getRaw()) : 0;
    }

    @Override
    public void again() {
        volumeView = !volumeView;
        model.say(volumeView ? "Keys: volume" : "Keys: key");
    }

    @Override
    public Led color() { return volumeView ? Led.GREEN : Led.BLUE; }

    @Override
    public void pad(int row, int col) {
        if (volumeView) {
            volumePad(row, col);
            return;
        }
        Track track = Model.track(model.window, row);
        if (!track.exists().get()) return;
        if (!model.isSelected(row)) model.selectPlaying(row);
        if (col > 2) return;
        shift(row, col);
        if (col > 0) repeat(row, col, track.position().get(), ++press, HOLD);
    }

    private void volumePad(int row, int col) {
        if (col == 0) {
            if (Model.track(model.window, row).exists().get()) model.selectPlaying(row);
        } else if (col >= VOLUME && model.track.exists().get()) {
            int step = step(row, col);
            model.track.volume().value().setImmediately(VolumeSteps.value(step));
            model.say(model.track.name().get() + ": " + VolumeSteps.name(step));
        }
    }

    private static int step(int row, int col) { return (col - VOLUME) * Model.SIZE + Model.SIZE - 1 - row; }

    @Override
    public void release() { press++; }

    private void repeat(int row, int col, int position, int current, int delay) {
        model.host.scheduleTask(() -> {
            // The row may show another track by now
            if (press != current || Model.track(model.window, row).position().get() != position) return;
            shift(row, col);
            repeat(row, col, position, current, REPEAT);
        }, delay);
    }

    private void shift(int row, int col) {
        Track track = Model.track(model.window, row);
        Shifter shifter = shifter(row);
        if (shifter == null) {
            model.say(track.name().get() + ": no key to shift on this track");
            return;
        }
        int position = track.position().get();
        boolean exists = shifter.device().exists().get();
        int current = exists ? shift(shifter) : waiting.getOrDefault(position, 0);
        int target = col == 0 ? 0 : Math.max(-RANGE, Math.min(RANGE, current + (col == 1 ? -1 : 1)));
        if (exists) {
            set(track, shifter, target);
            return;
        }
        boolean isAdding = waiting.containsKey(position);
        if (!isAdding && target == 0) return;
        waiting.put(position, target);
        if (isAdding) return;
        if (shifter == notes[row]) track.startOfDeviceChainInsertionPoint().insertBitwigDevice(Model.NOTE_TRANSPOSE);
        else track.endOfDeviceChainInsertionPoint().insertBitwigDevice(Model.PITCH_SHIFTER);
        model.host.scheduleTask(() -> waiting.remove(position), 3000);
        model.whenReady(() -> track.position().get() == position && shifter.device().exists().get(),
                () -> set(track, shifter, waiting.getOrDefault(position, target)), 40);
    }

    private void set(Track track, Shifter shifter, int semitones) {
        shifter.semitones().value().setRaw(semitones);
        model.say(track.name().get() + ": " + (semitones > 0 ? "+" : "") + semitones + " semitones");
    }

    /** Opens the volume of this track; the arrow of the selected track closes it. */
    @Override
    public void side(int row) {
        if (!Model.track(model.window, row).exists().get()) return;
        boolean selected = model.isSelected(row);
        volumeView = !(volumeView && selected);
        if (!selected) model.selectPlaying(row);
    }

    @Override
    public void render(Surface surface) {
        for (int row = 0; row < Model.SIZE; row++) {
            Track track = Model.track(model.window, row);
            if (!track.exists().get()) continue;
            boolean selected = model.isSelected(row);
            surface.side(row, !selected ? Led.GREY : volumeView ? Led.GREEN : Led.WHITE);
            if (volumeView) surface.pad(row, 0, selected ? Led.WHITE : color(track));
            else renderKey(surface, row, track, selected);
        }
        if (volumeView && model.track.exists().get()) renderVolume(surface);
    }

    /** Colour of the track, brighter when it plays. */
    private static Led color(Track track) {
        ColorValue color = track.color();
        return Led.of(color.red(), color.green(), color.blue(), track.isStopped().get() ? 0.12 : 0.6);
    }

    private void renderVolume(Surface surface) {
        int closest = VolumeSteps.closest(model.track.volume().value().get());
        for (int row = 0; row < Model.SIZE; row++) {
            for (int col = VOLUME; col < Model.SIZE; col++) {
                int step = step(row, col);
                if (step <= closest) surface.pad(row, col, step == closest ? Led.GREEN : Led.rgb(0, 40, 4));
            }
        }
    }

    private void renderKey(Surface surface, int row, Track track, boolean selected) {
        // The five last pads select the track: a faint light shows which one is
        if (selected) for (int col = 3; col < Model.SIZE; col++) surface.pad(row, col, Led.GREY);
        Shifter shifter = shifter(row);
        if (shifter == null) return;
        int shift = shift(shifter);
        boolean playing = !track.isStopped().get();
        surface.pad(row, 0, shift != 0 ? Led.WHITE : Led.GREY);
        surface.pad(row, 1, playing ? Led.BLUE : Led.DIM_BLUE);
        surface.pad(row, 2, playing ? Led.ORANGE : Led.DIM_ORANGE);
        // They also count the semitones: one pad each up to 5, then a second and third colour
        for (int i = 0; i < 5; i++) {
            int layer = Math.max(0, (Math.abs(shift) - i + 4) / 5);
            if (layer > 0) surface.pad(row, 3 + i, layer == 1 ? (shift < 0 ? Led.DIM_BLUE : Led.DIM_ORANGE)
                    : layer == 2 ? (shift < 0 ? Led.BLUE : Led.ORANGE) : Led.WHITE);
        }
    }
}
