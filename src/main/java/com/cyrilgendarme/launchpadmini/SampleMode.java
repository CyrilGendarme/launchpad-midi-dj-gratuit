package com.cyrilgendarme.launchpadmini;

import com.bitwig.extension.controller.api.*;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Sample sequencer ("User" button). The first four rows play and pick one of 32 samples, the other four are
 * its 32 steps, and the arrow column sets how long a step lasts.
 */
class SampleMode implements Mode {
    static final String TRACK = "Samples";
    private static final int SAMPLE_ROWS = 4, SAMPLES = 32, FIRST_KEY = 36, VELOCITY = 100;
    static final int STEPS = 32;
    /** Steps in the first versions: their patterns are recognized by their loop. */
    private static final int OLD_STEPS = 48;
    private final Model model;
    private final Pattern pattern;
    private final SettableStringValue folder;
    private int selected;

    SampleMode(Model model) {
        this.model = model;
        pattern = new Pattern(model, model.sampleClip, new int[] {STEPS}, StepLengths.BEATS.length, false, OLD_STEPS, key -> 0);
        folder = model.host.getPreferences().getStringSetting("Samples folder (first 32 files, optional)", "User mode", 300, "");
        folder.markInterested();
    }

    @Override
    public void enter() {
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
        if (row < SAMPLE_ROWS) {
            selected = row * Model.SIZE + col;
            model.track.playNote(FIRST_KEY + selected, VELOCITY);
            return;
        }
        int step = (row - SAMPLE_ROWS) * Model.SIZE + col, key = FIRST_KEY + selected;
        pattern.edit(() -> {
            int tick = step * pattern.ticksPerStep();
            boolean found = false;
            for (int t = tick; t < tick + pattern.ticksPerStep(); t++) {
                if (!Model.hasNote(pattern.clip, t, key)) continue;
                pattern.clip.clearStep(0, t, key);
                found = true;
            }
            if (!found) pattern.write(tick, key, VELOCITY / 127.0, pattern.stepBeats(), false);
        });
    }

    @Override
    public void side(int row) {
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
        for (int i = 0; i < SAMPLES; i++) {
            boolean exists = model.padExists(FIRST_KEY + i);
            Led led = i == selected ? Led.WHITE : exists ? Led.PURPLE : Led.OFF;
            surface.pad(i / Model.SIZE, i % Model.SIZE, led);
        }
        pattern.look();
        boolean hasClip = pattern.exists();
        int playing = pattern.playingStep(), key = FIRST_KEY + selected, perStep = pattern.ticksPerStep();
        for (int step = 0; step < STEPS; step++) {
            boolean on = false;
            for (int t = step * perStep; hasClip && t < (step + 1) * perStep; t++) on |= Model.hasNote(pattern.clip, t, key);
            Led led = on ? Led.ORANGE : step % 4 == 0 ? Led.GREY : Led.rgb(4, 4, 4);
            if (step == playing) led = on ? Led.WHITE : Led.DIM_GREEN;
            surface.pad(SAMPLE_ROWS + step / Model.SIZE, step % Model.SIZE, led);
        }
        pattern.renderLengths(surface);
        if (hasClip) surface.side(7, Model.slot(model.slots, model.scene()).isPlaying().get() ? Led.GREEN : Led.DIM_GREEN);
    }
}
