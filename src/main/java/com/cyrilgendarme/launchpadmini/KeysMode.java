package com.cyrilgendarme.launchpadmini;

import com.bitwig.extension.controller.api.*;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;

/**
 * One track per row. The first three pads reset, lower and raise its key by semitones; the arrow turns the
 * row into the volume of the track, and back.
 */
class KeysMode implements Mode {
    private static final int RANGE = 12;
    /** Holding minus or plus: milliseconds before it repeats, then between two semitones. */
    private static final int HOLD = 500, REPEAT = 200;
    /** Changes with each press and release, which ends the repeats under way. */
    private int press;
    private final Model model;
    /** Positions of the tracks whose row shows the volume. */
    private final BitSet volumeRows = new BitSet();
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
            track.volume().value().markInterested();
            track.trackType().markInterested();
            track.name().markInterested();
            track.color().markInterested();
            notes[i] = shifter(track, Model.NOTE_TRANSPOSE, "COARSE");
            audio[i] = shifter(track, Model.PITCH_SHIFTER, "PITCH");
            drums[i] = device(track, Model.DRUM_MACHINE);
        }
    }

    private Device device(Track track, java.util.UUID id) {
        DeviceBank bank = track.createDeviceBank(1);
        bank.setDeviceMatcher(model.host.createBitwigDeviceMatcher(id));
        Device device = (Device) bank.getItemAt(0);
        device.exists().markInterested();
        return device;
    }

    private Shifter shifter(Track track, java.util.UUID id, String parameter) {
        Device device = device(track, id);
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
    public void pad(int row, int col) {
        Track track = Model.track(model.window, row);
        if (!track.exists().get()) return;
        if (volumeRows.get(track.position().get())) {
            track.volume().value().setImmediately(VolumeSteps.value(col));
            model.say(track.name().get() + ": " + VolumeSteps.name(col));
            return;
        }
        if (col > 2) return;
        shift(row, col);
        if (col > 0) repeat(row, col, track.position().get(), ++press, HOLD);
    }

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

    @Override
    public void side(int row) {
        Track track = Model.track(model.window, row);
        if (track.exists().get()) volumeRows.flip(track.position().get());
    }

    @Override
    public void render(Surface surface) {
        for (int row = 0; row < Model.SIZE; row++) {
            Track track = Model.track(model.window, row);
            if (!track.exists().get()) continue;
            boolean volume = volumeRows.get(track.position().get());
            surface.side(row, volume ? Led.GREEN : Led.GREY);
            if (volume) {
                int closest = VolumeSteps.closest(track.volume().value().get());
                for (int col = 0; col < Model.SIZE; col++) {
                    surface.pad(row, col, col == closest ? Led.GREEN : col < closest ? Led.rgb(0, 40, 4) : Led.OFF);
                }
                continue;
            }
            Shifter shifter = shifter(row);
            if (shifter == null) continue;
            int shift = shift(shifter);
            boolean playing = !track.isStopped().get();
            surface.pad(row, 0, shift != 0 ? Led.WHITE : Led.GREY);
            surface.pad(row, 1, playing ? Led.BLUE : Led.DIM_BLUE);
            surface.pad(row, 2, playing ? Led.ORANGE : Led.DIM_ORANGE);
            // The five other pads count the semitones: one pad each up to 5, then a second and third colour
            for (int i = 0; i < 5; i++) {
                int layer = Math.max(0, (Math.abs(shift) - i + 4) / 5);
                if (layer > 0) surface.pad(row, 3 + i, layer == 1 ? (shift < 0 ? Led.DIM_BLUE : Led.DIM_ORANGE)
                        : layer == 2 ? (shift < 0 ? Led.BLUE : Led.ORANGE) : Led.WHITE);
            }
        }
    }
}
