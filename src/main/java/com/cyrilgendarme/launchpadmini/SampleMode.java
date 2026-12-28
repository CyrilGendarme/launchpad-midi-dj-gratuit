package com.cyrilgendarme.launchpadmini;

import com.bitwig.extension.controller.api.*;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Sample sequencer ("User" button). The first two rows play and pick one of 16 samples, the other six are
 * its 48 steps, and the arrow column sets how long a step lasts.
 */
class SampleMode implements Mode {
    static final String TRACK = "Samples";
    private static final int SAMPLE_ROWS = 2, SAMPLES = 16, FIRST_KEY = 36, VELOCITY = 100;
    private final Model model;
    private final SettableStringValue folder;
    private int selected;
    private boolean creating;
    private double stepSize = -1;

    SampleMode(Model model) {
        this.model = model;
        folder = model.host.getPreferences().getStringSetting("Samples folder (first 16 files, optional)", "User mode", 300, "");
        folder.markInterested();
    }

    @Override
    public void enter() {
        int position = model.findTrack(TRACK);
        if (position >= 0) model.selectTrack(position);
        else model.say("Press a sample pad to create the \"" + TRACK + "\" track");
    }

    private boolean ready() { return model.track.exists().get() && TRACK.equalsIgnoreCase(model.track.name().get().trim()); }

    private Clip clip() { return model.sampleClip; }

    private int length() { return StepLengths.of(model.memory.get(model.clipKey() + "|len"), model.sampleClip.getLoopLength().get()); }

    /** Steps before the pattern starts again. */
    private int steps() {
        int steps = (int) Math.round(model.sampleClip.getLoopLength().get() / StepLengths.BEATS[length()]);
        return Math.max(1, Math.min(StepLengths.STEPS, steps));
    }

    private void useStepSize() {
        double wanted = StepLengths.BEATS[length()];
        if (wanted != stepSize) {
            stepSize = wanted;
            clip().setStepSize(wanted);
        }
    }

    @Override
    public void pad(int row, int col) {
        if (!ready()) {
            int position = model.findTrack(TRACK);
            if (position >= 0) model.selectTrack(position);
            else if (row < SAMPLE_ROWS) createTrack();
            return;
        }
        if (row < SAMPLE_ROWS) {
            selected = row * Model.SIZE + col;
            model.track.playNote(FIRST_KEY + selected, VELOCITY);
            return;
        }
        int step = (row - SAMPLE_ROWS) * Model.SIZE + col, key = FIRST_KEY + selected;
        withPattern(() -> {
            if (step >= steps()) return;
            if (Model.hasNote(clip(), step, key)) clip().clearStep(0, step, key);
            else clip().setStep(0, step, key, VELOCITY, StepLengths.BEATS[length()]);
        });
    }

    /** Runs the action on the selected clip; a clip created for it gets the 48 steps. */
    private void withPattern(Runnable action) {
        boolean isNew = !Model.slot(model.slots, model.scene()).hasContent().get();
        model.withClip(model.sampleClip, 4, () -> {
            if (isNew) model.sampleClip.getLoopLength().set(StepLengths.STEPS * StepLengths.BEATS[StepLengths.DEFAULT]);
            if (isNew) model.memory.put(model.clipKey() + "|len", StepLengths.DEFAULT);
            // Give Bitwig the time to report the new length
            if (isNew) model.host.scheduleTask(() -> { useStepSize(); action.run(); }, 60);
            else { useStepSize(); action.run(); }
        });
    }

    /** With shift, a step pad becomes the last step of the pattern. */
    @Override
    public void shiftPad(int row, int col) {
        if (row < SAMPLE_ROWS || !ready()) {
            pad(row, col);
            return;
        }
        int steps = (row - SAMPLE_ROWS) * Model.SIZE + col + 1;
        withPattern(() -> {
            model.sampleClip.getLoopLength().set(steps * StepLengths.BEATS[length()]);
            model.say("Pattern: " + steps + " steps");
        });
    }

    @Override
    public void side(int row) {
        if (row < StepLengths.BEATS.length && ready()) withPattern(() -> stretch(row));
        else if (row == 7 && ready()) model.togglePlay();
    }

    /** The pattern keeps its steps and plays them over the new length. */
    private void stretch(int to) {
        int steps = steps();
        double beats = StepLengths.BEATS[to];
        record Note(int step, int key, int velocity, boolean muted) {}
        List<Note> notes = new ArrayList<>();
        for (int key = FIRST_KEY; key < FIRST_KEY + SAMPLES; key++) {
            for (int step = 0; step < StepLengths.STEPS; step++) {
                if (!Model.hasNote(clip(), step, key)) continue;
                NoteStep note = clip().getStep(0, step, key);
                notes.add(new Note(step, key, (int) Math.round(note.velocity() * 127), note.isMuted()));
            }
        }
        for (Note note : notes) clip().clearStep(0, note.step(), note.key());
        model.memory.put(model.clipKey() + "|len", to);
        stepSize = beats;
        clip().setStepSize(beats);
        model.sampleClip.getLoopLength().set(steps * beats);
        for (Note note : notes) {
            clip().setStep(0, note.step(), note.key(), note.velocity(), beats);
            if (note.muted()) {
                model.whenReady(() -> Model.hasNote(clip(), note.step(), note.key()),
                        () -> clip().getStep(0, note.step(), note.key()).setIsMuted(true), 10);
            }
        }
        model.say("Step: " + StepLengths.NAMES[to] + (to < 6 ? " beat" : " beats"));
    }

    // Creation of the track

    private void createTrack() {
        if (creating) return;
        int tracks = instrumentTracks();
        if (model.all.itemCount().get() >= Model.TRACKS) {
            model.say("Too many tracks: create one named \"" + TRACK + "\" with a Drum Machine yourself");
            return;
        }
        creating = true;
        model.say("Creating the \"" + TRACK + "\" track...");
        model.application.createInstrumentTrack(-1);
        model.host.scheduleTask(() -> creating = false, 3000);
        model.whenReady(() -> instrumentTracks() > tracks, () -> {
            Track created = Model.track(model.all, lastInstrumentTrack());
            created.name().set(TRACK);
            created.selectInEditor();
            created.startOfDeviceChainInsertionPoint().insertBitwigDevice(Model.DRUM_MACHINE);
            model.whenReady(() -> ready() && model.drums.hasDrumPads().get(), this::loadSamples, 40);
        }, 20);
    }

    private int instrumentTracks() {
        int count = 0;
        for (int i = 0; i < Model.TRACKS; i++) if (isInstrument(i)) count++;
        return count;
    }

    /** New tracks go after the other ones. */
    private int lastInstrumentTrack() {
        int last = 0;
        for (int i = 0; i < Model.TRACKS; i++) if (isInstrument(i)) last = i;
        return last;
    }

    private boolean isInstrument(int position) {
        Track t = Model.track(model.all, position);
        return t.exists().get() && "Instrument".equals(t.trackType().get());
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
        boolean hasClip = model.hasClip(model.sampleClip);
        if (hasClip) useStepSize();
        int length = hasClip ? length() : StepLengths.DEFAULT, steps = hasClip ? steps() : StepLengths.STEPS;
        int playing = hasClip ? model.sampleClip.playingStep().get() : -1;
        for (int step = 0; step < steps; step++) {
            boolean on = hasClip && Model.hasNote(clip(), step, FIRST_KEY + selected);
            Led led = on ? Led.ORANGE : step % 4 == 0 ? Led.GREY : Led.rgb(4, 4, 4);
            if (step == playing) led = on ? Led.WHITE : Led.DIM_GREEN;
            surface.pad(SAMPLE_ROWS + step / Model.SIZE, step % Model.SIZE, led);
        }
        for (int row = 0; row < StepLengths.BEATS.length; row++) surface.side(row, row == length ? Led.YELLOW : Led.GREY);
        if (hasClip) surface.side(7, Model.slot(model.slots, model.scene()).isPlaying().get() ? Led.GREEN : Led.DIM_GREEN);
    }
}
