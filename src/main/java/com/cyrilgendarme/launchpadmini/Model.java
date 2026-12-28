package com.cyrilgendarme.launchpadmini;

import com.bitwig.extension.controller.api.*;
import java.util.UUID;

/** The parts of Bitwig that the modes share: the 8x8 window, the selected track and its selected clip. */
class Model {
    static final UUID DRUM_MACHINE = UUID.fromString("8ea97e45-0255-40fd-bc7e-94419741e9d1");
    static final UUID NOTE_TRANSPOSE = UUID.fromString("0815cd9e-3a31-4429-a268-dabd952a3b68");
    static final UUID PITCH_SHIFTER = UUID.fromString("384fe469-6023-4f69-9560-e0c2eec2da49");
    static final int SIZE = 8, SCENES = 256, TRACKS = 64, KEYS = 128, WHOLE_STEPS = 256;
    static final String AUTO = "Follow the screen", TRACK_ROWS = "Tracks are rows", TRACK_COLUMNS = "Tracks are columns";

    final ControllerHost host;
    final Application application;
    final Transport transport;
    /** Bitwig's "Show Drum/Hybrid Editor" command: chosen again, it stays there. Null if this Bitwig has none. */
    private final Action drumEditor;
    /** Changes with each request to show the editor, which ends the one before. */
    private int showing;
    /** The 8 tracks and 8 scenes on the Launchpad. */
    final TrackBank window;
    /** Every track, to find one by name or select one. */
    final TrackBank all;
    final CursorTrack track;
    final ClipLauncherSlotBank slots;
    final PinnableCursorDevice drums;
    final DrumPadBank drumPads;
    /** The selected clip, on the grid of the drum mode, and of the user mode. */
    final PinnableCursorClip drumClip;
    final PinnableCursorClip sampleClip;
    /** The selected clip on a coarse grid, to see its notes after the loop. */
    private final PinnableCursorClip wholeClip;
    private static final double WHOLE_STEP = 0.25;
    final Memory memory;
    private final SettableEnumValue orientation;
    /** The Drum Machine of each track of {@link #all}, and of the selected track. */
    private final Device[] drumMachines = new Device[TRACKS];
    private final Device selectedDrumMachine;
    private boolean creating;
    /** True for the row of the window that shows the selected track. */
    private final BooleanValue[] isSelected = new BooleanValue[SIZE];
    /** Changes with each track selected by {@link #selectPlaying}, which ends the wait for the one before. */
    private int selecting;
    private int scene;
    private boolean tracksAreRows = true;

    Model(ControllerHost host) {
        this.host = host;
        application = host.createApplication();
        application.panelLayout().markInterested();
        drumEditor = application.getAction("show_pattern_editor_mode");
        transport = host.createTransport();
        transport.isPlaying().markInterested();

        orientation = host.getPreferences().getEnumSetting("Session grid and arrows", "Display",
                new String[] {AUTO, TRACK_ROWS, TRACK_COLUMNS}, AUTO);
        orientation.markInterested();

        SettableStringValue store = host.getDocumentState().getStringSetting("Offsets and step lengths", "Launchpad Mini DJ", Memory.MAX_CHARS, "");
        ((Setting) store).hide();
        memory = new Memory(store);

        track = host.createCursorTrack("LAUNCHPAD_MINI_DJ", "Launchpad Mini DJ", 0, SCENES, true);
        track.exists().markInterested();
        track.name().markInterested();
        track.position().markInterested();
        track.trackType().markInterested();
        track.volume().value().markInterested();
        track.hasNext().markInterested();
        track.hasPrevious().markInterested();
        slots = track.clipLauncherSlotBank();
        slots.addIsSelectedObserver((index, selected) -> { if (selected) followScene(index); });
        slots.addHasContentObserver((index, content) -> host.requestFlush());
        slots.addPlaybackStateObserver((index, state, queued) -> host.requestFlush());
        for (int i = 0; i < SCENES; i++) {
            slot(slots, i).hasContent().markInterested();
            slot(slots, i).isPlaying().markInterested();
        }

        window = host.createTrackBank(SIZE, 0, SIZE, true);
        window.followCursorTrack(track);
        window.sceneBank().scrollPosition().markInterested();
        window.sceneBank().itemCount().markInterested();
        window.sceneBank().setIndication(true);
        for (int i = 0; i < SIZE; i++) {
            isSelected[i] = track(window, i).createEqualsValue(track);
            isSelected[i].markInterested();
        }

        all = host.createTrackBank(TRACKS, 0, 0, true);
        all.itemCount().markInterested();
        for (int i = 0; i < TRACKS; i++) {
            Track t = track(all, i);
            t.exists().markInterested();
            t.name().markInterested();
            t.trackType().markInterested();
            drumMachines[i] = device(t, DRUM_MACHINE);
        }
        selectedDrumMachine = device(track, DRUM_MACHINE);

        drums = track.createCursorDevice("LAUNCHPAD_MINI_DJ_DRUMS", "Launchpad drums", 0, CursorDeviceFollowMode.FIRST_INSTRUMENT);
        drums.exists().markInterested();
        drums.hasDrumPads().markInterested();
        drumPads = drums.createDrumPadBank(KEYS);
        drumPads.scrollPosition().markInterested();
        for (int i = 0; i < KEYS; i++) {
            DrumPad pad = pad(drumPads, i);
            pad.exists().markInterested();
            pad.name().markInterested();
            pad.color().markInterested();
            pad.volume().value().markInterested();
        }

        drumClip = clip("LAUNCHPAD_MINI_DJ_DRUM_CLIP", DrumMode.MAX_STEPS * DrumGrid.ticksPerStep(1));
        sampleClip = clip("LAUNCHPAD_MINI_DJ_SAMPLE_CLIP", SampleMode.STEPS * 2);
        wholeClip = clip("LAUNCHPAD_MINI_DJ_WHOLE_CLIP", WHOLE_STEPS);
        wholeClip.setStepSize(WHOLE_STEP);
    }

    private PinnableCursorClip clip(String id, int width) {
        PinnableCursorClip clip = track.createLauncherCursorClip(id, id, width, KEYS);
        clip.exists().markInterested();
        clip.getLoopLength().markInterested();
        clip.playingStep().markInterested();
        clip.clipLauncherSlot().sceneIndex().markInterested();
        clip.addNoteStepObserver(step -> host.requestFlush());
        clip.scrollToKey(0);
        clip.scrollToStep(0);
        return clip;
    }

    // Direction of the screen

    /** True when the launcher shows one track per row (Arrange view), false for one per column (Mix view). */
    boolean tracksAreRows() {
        String choice = orientation.get();
        if (TRACK_ROWS.equals(choice)) return true;
        if (TRACK_COLUMNS.equals(choice)) return false;
        // The Edit view shows no launcher: it keeps the direction of the view before it
        String layout = application.panelLayout().get();
        if (Application.PANEL_LAYOUT_MIX.equals(layout)) tracksAreRows = false;
        if (Application.PANEL_LAYOUT_ARRANGE.equals(layout)) tracksAreRows = true;
        return tracksAreRows;
    }

    // Selected track and scene

    int scene() { return scene; }

    private void followScene(int index) {
        scene = index;
        window.sceneBank().scrollIntoView(index);
        host.requestFlush();
    }

    boolean canMoveTrack(int by) { return by < 0 ? track.hasPrevious().get() : track.hasNext().get(); }

    boolean canMoveScene(int by) { return by < 0 ? scene > 0 : scene < lastScene(); }

    private int lastScene() { return Math.min(SCENES, window.sceneBank().itemCount().get()) - 1; }

    void moveTrack(int by) {
        for (int i = 0; i < Math.abs(by); i++) {
            if (by < 0) track.selectPrevious(); else track.selectNext();
        }
        // Once Bitwig is on the new track, select its slot in the same scene
        int target = scene;
        host.scheduleTask(() -> select(target), 60);
    }

    void moveScene(int by) { select(Math.max(0, Math.min(lastScene(), scene + by))); }

    void select(int index) {
        if (index < 0) return;
        followScene(index);
        slots.select(index);
    }

    void selectTrack(int position) {
        if (position < 0 || position >= TRACKS) return;
        track(all, position).selectInEditor();
        // Once Bitwig is on the track, select its slot in the same scene
        int target = scene;
        host.scheduleTask(() -> select(target), 60);
    }

    boolean isSelected(int row) { return isSelected[row].get(); }

    /** Selects the track of this row of the window, and the clip that it plays; without one, the scene stays. */
    void selectPlaying(int row) {
        track(window, row).selectInEditor();
        selectPlaying(row, ++selecting, 10);
    }

    private void selectPlaying(int row, int current, int tries) {
        host.scheduleTask(() -> {
            if (current != selecting) return;
            if (isSelected(row)) select(playingScene());
            else if (tries > 0) selectPlaying(row, current, tries - 1);
        }, 50);
    }

    /** Scene of the clip that the selected track plays, or the selected scene. */
    private int playingScene() {
        for (int i = 0; i < SCENES; i++) if (slot(slots, i).isPlaying().get()) return i;
        return scene;
    }

    /** First device of this kind on the track; it may not exist. */
    Device device(Track track, UUID id) {
        DeviceBank bank = track.createDeviceBank(1);
        bank.setDeviceMatcher(host.createBitwigDeviceMatcher(id));
        Device device = (Device) bank.getItemAt(0);
        device.exists().markInterested();
        return device;
    }

    boolean isDrumTrackSelected(String except) {
        return track.exists().get() && selectedDrumMachine.exists().get() && !except.equalsIgnoreCase(track.name().get().trim());
    }

    /** Position of the first track with a Drum Machine, other than the one with this name, or -1. */
    int findDrumTrack(String except) {
        for (int i = 0; i < TRACKS; i++) {
            Track t = track(all, i);
            if (t.exists().get() && drumMachines[i].exists().get() && !except.equalsIgnoreCase(t.name().get().trim())) return i;
        }
        return -1;
    }

    /** Adds an instrument track with a Drum Machine after the other ones, selects it, then runs the action. One at a time. */
    void createDrumTrack(String name, Runnable whenCreated) {
        if (creating) return;
        if (all.itemCount().get() >= TRACKS) {
            say("Too many tracks: create one named \"" + name + "\" with a Drum Machine yourself");
            return;
        }
        creating = true;
        host.scheduleTask(() -> creating = false, 4000);
        say("Creating the \"" + name + "\" track...");
        int tracks = instrumentTracks();
        application.createInstrumentTrack(-1);
        whenReady(() -> instrumentTracks() > tracks, () -> {
            int position = lastInstrumentTrack();
            Track created = track(all, position);
            created.name().set(name);
            selectTrack(position);
            created.startOfDeviceChainInsertionPoint().insertBitwigDevice(DRUM_MACHINE);
            // Its Drum Machine is empty: until then, the pads are still those of the track before
            whenReady(() -> name.equals(track.name().get()) && drums.hasDrumPads().get() && !hasFilledPad(), whenCreated, 40);
        }, 20);
    }

    private boolean hasFilledPad() {
        for (int i = 0; i < KEYS; i++) if (pad(drumPads, i).exists().get()) return true;
        return false;
    }

    private int instrumentTracks() {
        int count = 0;
        for (int i = 0; i < TRACKS; i++) if (isInstrument(i)) count++;
        return count;
    }

    private int lastInstrumentTrack() {
        int last = 0;
        for (int i = 0; i < TRACKS; i++) if (isInstrument(i)) last = i;
        return last;
    }

    private boolean isInstrument(int position) {
        Track t = track(all, position);
        return t.exists().get() && "Instrument".equals(t.trackType().get());
    }

    /** Position of the track with this name, or -1. */
    int findTrack(String name) {
        for (int i = 0; i < TRACKS; i++) {
            Track t = track(all, i);
            if (t.exists().get() && name.equalsIgnoreCase(t.name().get().trim())) return i;
        }
        return -1;
    }

    // Selected clip

    boolean hasClip(PinnableCursorClip clip) {
        // The clip cursor stays on the previous clip when an empty slot is selected
        return slot(slots, scene).hasContent().get() && clip.exists().get()
                && clip.clipLauncherSlot().sceneIndex().get() == scene;
    }

    /** Runs the action on the selected clip, creating the clip first when the slot is empty. */
    void withClip(PinnableCursorClip clip, int beats, Runnable action) {
        if (hasClip(clip)) {
            action.run();
            return;
        }
        String type = track.trackType().get();
        if (!"Instrument".equals(type) && !"Hybrid".equals(type)) {
            say("Select an instrument track first");
            return;
        }
        if (!slot(slots, scene).hasContent().get()) slots.createEmptyClip(scene, beats);
        slots.select(scene);
        whenReady(() -> hasClip(clip), action, 20);
    }

    /** Waits for Bitwig, which carries out requests a moment later. */
    void whenReady(java.util.function.BooleanSupplier ready, Runnable action, int tries) {
        host.scheduleTask(() -> {
            if (ready.getAsBoolean()) action.run();
            else if (tries > 0) whenReady(ready, action, tries - 1);
            else say("Bitwig did not answer in time, press again");
        }, 50);
    }

    /** Name of the selected clip in the project's memory. */
    String clipKey() { return clipKey(scene); }

    String clipKey(int scene) { return track.name().get() + "|" + scene; }

    boolean hasContent(int scene) { return slot(slots, scene).hasContent().get(); }

    static boolean hasNote(Clip clip, int x, int key) { return "NoteOn".equals(clip.getStep(0, x, key).state().toString()); }

    /** True if the selected clip has a note at or after this time (looks at the first 64 beats). */
    boolean hasNoteAfter(double beats) {
        for (int x = (int) Math.ceil(beats / WHOLE_STEP - 1e-6); x < WHOLE_STEPS; x++) {
            for (int key = 0; key < KEYS; key++) if (hasNote(wholeClip, x, key)) return true;
        }
        return false;
    }

    void togglePlay() {
        if (!slot(slots, scene).hasContent().get()) return;
        if (slot(slots, scene).isPlaying().get()) track.stop(); else slots.launch(scene);
    }

    /** Opens the selected clip in Bitwig's drum/hybrid editor, rather than the piano roll. An open panel stays open. */
    void showEditor(PinnableCursorClip clip) {
        int current = ++showing;
        clip.showInEditor();
        if (drumEditor == null) return;
        // The command acts on the open editor, which may take a moment to open
        for (int delay : new int[] {100, 400}) {
            host.scheduleTask(() -> { if (current == showing) drumEditor.invoke(); }, delay);
        }
    }

    /** The same once Bitwig has selected the track, if there is a clip. Gives up after two seconds. */
    void showEditorWhen(java.util.function.BooleanSupplier ready, PinnableCursorClip clip) {
        showEditorWhen(ready, clip, ++showing, 8);
    }

    private void showEditorWhen(java.util.function.BooleanSupplier ready, PinnableCursorClip clip, int current, int tries) {
        host.scheduleTask(() -> {
            if (current != showing) return;
            if (ready.getAsBoolean() && hasClip(clip)) showEditor(clip);
            else if (tries > 1) showEditorWhen(ready, clip, current, tries - 1);
        }, 250);
    }

    void cancelEditor() { showing++; }

    // Drum pads

    /** Key of the pad at this place of the bank. */
    int key(int index) { return drumPads.scrollPosition().get() + index; }

    boolean padExists(int key) {
        int index = key - drumPads.scrollPosition().get();
        return index >= 0 && index < KEYS && pad(drumPads, index).exists().get();
    }

    DrumPad pad(int key) { return pad(drumPads, Math.max(0, Math.min(KEYS - 1, key - drumPads.scrollPosition().get()))); }

    // The API inside bitwig.jar has lost its generic types, hence the casts

    static Track track(TrackBank bank, int index) { return (Track) bank.getItemAt(index); }
    static ClipLauncherSlot slot(ClipLauncherSlotBank bank, int index) { return (ClipLauncherSlot) bank.getItemAt(index); }
    static Scene scene(TrackBank bank, int index) { return (Scene) bank.sceneBank().getItemAt(index); }
    static DrumPad pad(DrumPadBank bank, int index) { return (DrumPad) bank.getItemAt(index); }

    void say(String text) { host.showPopupNotification(text); }
}
