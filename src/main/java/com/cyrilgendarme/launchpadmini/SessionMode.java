package com.cyrilgendarme.launchpadmini;

import com.bitwig.extension.controller.api.*;

/** The clip launcher, laid out as on screen. */
class SessionMode implements Mode {
    private final Model model;

    SessionMode(Model model) {
        this.model = model;
        for (int t = 0; t < Model.SIZE; t++) {
            Track track = Model.track(model.window, t);
            track.exists().markInterested();
            track.position().markInterested();
            track.arm().markInterested();
            track.isStopped().markInterested();
            for (int s = 0; s < Model.SIZE; s++) {
                ClipLauncherSlot slot = Model.slot(track.clipLauncherSlotBank(), s);
                slot.exists().markInterested();
                slot.hasContent().markInterested();
                slot.color().markInterested();
                slot.isSelected().markInterested();
                slot.isPlaying().markInterested();
                slot.isPlaybackQueued().markInterested();
                slot.isRecording().markInterested();
                slot.isRecordingQueued().markInterested();
                slot.isStopQueued().markInterested();
            }
            Model.scene(model.window, t).exists().markInterested();
        }
    }

    @Override
    public Led color() { return Led.GREEN; }

    private Track track(int row, int col) { return Model.track(model.window, model.tracksAreRows() ? row : col); }

    private int sceneOf(int row, int col) { return model.tracksAreRows() ? col : row; }

    @Override
    public void pad(int row, int col) {
        Track track = track(row, col);
        ClipLauncherSlot slot = Model.slot(track.clipLauncherSlotBank(), sceneOf(row, col));
        if (!track.exists().get() || !slot.exists().get()) return;
        slot.select();
        if (slot.hasContent().get()) slot.launch();
        else if (track.arm().get()) slot.record();
    }

    /** With shift, a pad acts on its whole column. */
    @Override
    public void shiftPad(int row, int col) { line(!model.tracksAreRows(), col); }

    /** The arrow acts on its whole row. */
    @Override
    public void side(int row) { line(model.tracksAreRows(), row); }

    private void line(boolean isTrack, int index) {
        if (isTrack) Model.track(model.window, index).stop();
        else Model.scene(model.window, index).launch();
    }

    @Override
    public void render(Surface surface) {
        for (int row = 0; row < Model.SIZE; row++) {
            for (int col = 0; col < Model.SIZE; col++) {
                Track track = track(row, col);
                if (track.exists().get()) surface.pad(row, col, led(track, Model.slot(track.clipLauncherSlotBank(), sceneOf(row, col))));
            }
            if (model.tracksAreRows()) {
                Track track = Model.track(model.window, row);
                if (track.exists().get()) surface.side(row, track.isStopped().get() ? Led.DIM_RED : Led.RED);
            } else if (Model.scene(model.window, row).exists().get()) {
                surface.side(row, Led.DIM_GREEN);
            }
        }
    }

    private Led led(Track track, ClipLauncherSlot slot) {
        if (!slot.exists().get()) return Led.OFF;
        if (slot.isRecordingQueued().get()) return Led.flash(Led.P_RED);
        if (slot.isRecording().get()) return Led.pulse(Led.P_RED);
        if (slot.isPlaybackQueued().get()) return Led.flash(Led.P_GREEN);
        if (slot.isStopQueued().get()) return Led.flash(Led.P_WHITE);
        if (slot.isPlaying().get()) return Led.pulse(Led.P_GREEN);
        if (slot.hasContent().get()) {
            ColorValue color = slot.color();
            return Led.of(color.red(), color.green(), color.blue(), slot.isSelected().get() ? 1 : 0.35);
        }
        if (slot.isSelected().get()) return Led.GREY;
        return track.arm().get() ? Led.rgb(6, 0, 0) : Led.OFF;
    }
}
