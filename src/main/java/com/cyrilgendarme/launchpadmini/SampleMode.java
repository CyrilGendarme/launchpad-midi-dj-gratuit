package com.cyrilgendarme.launchpadmini;

import com.bitwig.extension.controller.api.*;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Locale;
import java.util.stream.IntStream;

/**
 * Sample sequencer ("User" button). The first four rows play and pick one of 32 samples, the other four are
 * its 32 steps, and the arrow column sets how long a step lasts.
 */
class SampleMode implements Mode, StepVolume.Steps {
    static final String TRACK = "Samples";
    private static final int SAMPLE_ROWS = 4, SAMPLES = 32, FIRST_KEY = 36, VELOCITY = 100;
    private static final List<Integer> KEYS = IntStream.range(FIRST_KEY, FIRST_KEY + SAMPLES).boxed().toList();
    static final int STEPS = 32;
    /** Steps in the first versions: their patterns are recognized by their loop. */
    private static final int OLD_STEPS = 48;
    private final Model model;
    private final Pattern pattern;
    private final SettableStringValue folder;
    private final StepVolume volume;
    private int selected;

    SampleMode(Model model) {
        this.model = model;
        pattern = new Pattern(model, model.sampleClip, new int[] {STEPS}, StepLengths.BEATS.length, false, OLD_STEPS, key -> 0);
        volume = new StepVolume(model, pattern, this);
        folder = model.host.getPreferences().getStringSetting("Samples folder (first 32 files, optional)", "User mode", 300, "");
        folder.markInterested();
    }

    @Override
    public void enter() {
        volume.close();
        int position = model.findTrack(TRACK);
        if (position >= 0) model.selectTrack(position);
        else model.say("Press a sample pad to create the \"" + TRACK + "\" track");
        model.showEditorWhen(this::ready, model.sampleClip);
    }

    @Override
    public Led color() { return Led.PURPLE; }

    private boolean ready() { return model.track.exists().get() && TRACK.equalsIgnoreCase(model.track.name().get().trim()); }

    @Override
    public void pad(int row, int col) {
        if (!ready()) {
            int position = model.findTrack(TRACK);
            if (position >= 0) model.selectTrack(position);
            else if (row < SAMPLE_ROWS) model.createDrumTrack(TRACK, this::loadSamples);
            return;
        }
        if (volume.pad(row, col)) return;
        if (row < SAMPLE_ROWS) {
            int pressed = row * Model.SIZE + col, key = FIRST_KEY + pressed;
            model.track.playNote(key, VELOCITY);
            if (pressed == selected && model.padExists(key)) volume.open(key);
            selected = pressed;
            return;
        }
        volume.pressStep(FIRST_KEY + selected, (row - SAMPLE_ROWS) * Model.SIZE + col, row, col);
    }

    @Override
    public void release(int row, int col) { volume.release(row, col); }

    @Override
    public BitSet notes(int key, int step) {
        BitSet ticks = new BitSet();
        int perStep = pattern.ticksPerStep();
        for (int t = step * perStep; t < (step + 1) * perStep; t++) if (Model.hasNote(pattern.clip, t, key)) ticks.set(t);
        return ticks;
    }

    @Override
    public void toggleStep(int key, int step, boolean wasSilent) {
        BitSet ticks = notes(key, step);
        for (int t = ticks.nextSetBit(0); t >= 0; t = ticks.nextSetBit(t + 1)) pattern.clip.clearStep(0, t, key);
        if (ticks.isEmpty()) pattern.write(step * pattern.ticksPerStep(), key, VELOCITY / 127.0, pattern.stepBeats(), false);
    }

    @Override
    public String name(int key) {
        String name = model.padExists(key) ? model.pad(key).name().get() : "";
        return name.isBlank() ? "Sample " + (key - FIRST_KEY + 1) : name;
    }

    /** Colour of the samples and steps beside the fader: dim, or off for an empty pad. */
    @Override
    public Led color(int key, double brightness) { return model.padExists(key) ? Led.DIM_PURPLE : Led.OFF; }

    @Override
    public void side(int row) {
        volume.close();
        if (!ready()) return;
        if (row < pattern.choices) pattern.setLength(row);
        else model.togglePlay();
    }

    private void loadSamples() {
        List<File> files = files(folder.get());
        for (int i = 0; i < files.size(); i++) {
            model.pad(FIRST_KEY + i).insertionPoint().insertFile(files.get(i).getAbsolutePath());
        }
        model.say(files.isEmpty() ? "Drop your samples on the Drum Machine, from pad C1" : files.size() + " samples loaded");
    }

    static List<File> files(String folder) {
        if (folder == null || folder.isBlank()) return List.of();
        String path = folder.trim().startsWith("~") ? System.getProperty("user.home") + folder.trim().substring(1) : folder.trim();
        File[] found = new File(path).listFiles(f -> f.isFile() && f.getName().toLowerCase(Locale.ROOT).matches(".*\\.(wav|aif|aiff|flac|mp3|ogg)"));
        if (found == null) return List.of();
        Arrays.sort(found);
        return Arrays.asList(found).subList(0, Math.min(SAMPLES, found.length));
    }

    @Override
    public void render(Surface surface) {
        if (!ready()) {
            for (int i = 0; i < SAMPLES; i++) surface.pad(i / Model.SIZE, i % Model.SIZE, Led.DIM_PURPLE);
            return;
        }
        pattern.look();
        if (volume.isOpen()) volume.render(surface, KEYS); else renderGrid(surface);
        pattern.renderLengths(surface);
        if (pattern.exists()) surface.side(7, Model.slot(model.slots, model.scene()).isPlaying().get() ? Led.GREEN : Led.DIM_GREEN);
    }

    private void renderGrid(Surface surface) {
        for (int i = 0; i < SAMPLES; i++) {
            boolean exists = model.padExists(FIRST_KEY + i);
            Led led = i == selected ? Led.WHITE : exists ? Led.PURPLE : Led.OFF;
            surface.pad(i / Model.SIZE, i % Model.SIZE, led);
        }
        boolean hasClip = pattern.exists();
        int playing = pattern.playingStep(), key = FIRST_KEY + selected;
        for (int step = 0; step < STEPS; step++) {
            boolean on = hasClip && !notes(key, step).isEmpty();
            Led led = on ? Led.ORANGE : step % 4 == 0 ? Led.GREY : Led.rgb(4, 4, 4);
            if (step == playing) led = on ? Led.WHITE : Led.DIM_GREEN;
            surface.pad(SAMPLE_ROWS + step / Model.SIZE, step % Model.SIZE, led);
        }
    }
}
