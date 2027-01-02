package com.cyrilgendarme.launchpadmini;

import static com.cyrilgendarme.launchpadmini.FakeBitwig.require;

import com.bitwig.extension.callback.ClipLauncherSlotBankPlaybackStateChangedCallback;
import com.bitwig.extension.callback.IndexedBooleanValueChangedCallback;
import com.bitwig.extension.callback.ShortMidiDataReceivedCallback;
import java.util.*;

/** Plays the Launchpad against a stand-in for Bitwig. Run with ./build.sh test (no test library needed). */
public class Tests {
    private static final String T = "host.LAUNCHPAD_MINI_DJ", SLOTS = T + ".clipLauncherSlotBank";
    private static final String DRUM_CLIP = T + ".LAUNCHPAD_MINI_DJ_DRUM_CLIP", SAMPLE_CLIP = T + ".LAUNCHPAD_MINI_DJ_SAMPLE_CLIP";
    private static final String WINDOW = "host.bank8", ALL = "host.bank64";
    private static final String PADS = T + ".createCursorDevice.createDrumPadBank";
    private static final String LAYOUT = "host.createApplication.panelLayout";

    private FakeBitwig bitwig;
    private LaunchpadMiniExtension extension;
    /** What the Launchpad shows, rebuilt from the messages it received. */
    private final Map<Integer, String> lights = new HashMap<>();
    private int read;

    interface Test { void run(Tests t) throws Exception; }

    public static void main(String[] args) {
        Map<String, Test> tests = new LinkedHashMap<>();
        tests.put("shifting notes never collides", t -> t.shift());
        tests.put("offsets are found again", t -> t.offsets());
        tests.put("volume steps", t -> t.volumes());
        tests.put("programmer mode in and out", t -> t.programmerMode());
        tests.put("arrows follow the Arrange view", t -> t.arrowsArrange());
        tests.put("arrows follow the Mix view", t -> t.arrowsMix());
        tests.put("session pads launch as on screen", t -> t.session());
        tests.put("drum steps", t -> t.drumSteps());
        tests.put("drum offset", t -> t.drumOffset());
        tests.put("drum offset with all steps filled", t -> t.drumOffsetFull());
        tests.put("an offset pad moves and selects another drum", t -> t.drumOffsetOther());
        tests.put("fast presses on the offsets all count", t -> t.drumOffsetFast());
        tests.put("reset brings loose notes to the steps", t -> t.drumReset());
        tests.put("drum mute", t -> t.drumMute());
        tests.put("drum step in an empty slot creates the clip", t -> t.drumNewClip());
        tests.put("a stale clip is never written", t -> t.staleClip());
        tests.put("Drums selects the drum track", t -> t.drumTrackFound());
        tests.put("Drums adds one track when there is none", t -> t.drumTrackCreated());
        tests.put("Shift + Drums adds a kit and leaves the others alone", t -> t.drumTrackAdded());
        tests.put("drum step length stretches the pattern", t -> t.drumStretch());
        tests.put("a new drum pattern has 32 steps", t -> t.drumLong());
        tests.put("a pattern of 16 steps grows when asked", t -> t.drumShort());
        tests.put("a longer loop and back is the same pattern", t -> t.drumLoopAndBack());
        tests.put("Keys again switches key and volume", t -> t.keysAgain());
        tests.put("volume of one drum", t -> t.drumVolume());
        tests.put("long press sets the volume of one step", t -> t.stepVolume());
        tests.put("faders on all 32 steps, and between offsets", t -> t.fadersAndOffsets());
        tests.put("every note survives every step length", t -> t.stretchRandom());
        tests.put("notes between steps are kept in place", t -> t.keepInPlace());
        tests.put("Drums and User open the drum editor", t -> t.drumEditor());
        tests.put("looking at a clip changes nothing", t -> t.lookOnly());
        tests.put("drums offset by an earlier version stay as they were", t -> t.oldOffsets());
        tests.put("drum launch and stop", t -> t.drumLaunch());
        tests.put("drum copy and paste", t -> t.drumCopy());
        tests.put("samples play and sequence", t -> t.samples());
        tests.put("step length stretches the pattern", t -> t.stretch());
        tests.put("patterns of 48 steps lose no note", t -> t.oldSamples());
        tests.put("volume of a sample and of one of its steps", t -> t.sampleVolume());
        tests.put("samples track is created", t -> t.createSamples());
        tests.put("keys shift one track", t -> t.keys());
        tests.put("keys add the device when missing", t -> t.keysInsert());
        tests.put("keys select a track", t -> t.keysSelect());
        tests.put("volume of the selected track", t -> t.volumeView());
        int failed = 0;
        for (var test : tests.entrySet()) {
            try {
                Tests t = new Tests();
                test.getValue().run(t);
                System.out.println("ok      " + test.getKey());
            } catch (Throwable e) {
                failed++;
                System.out.println("FAILED  " + test.getKey());
                e.printStackTrace(System.out);
            }
        }
        System.out.println((tests.size() - failed) + " of " + tests.size() + " passed");
        if (failed > 0) System.exit(1);
    }

    // Set up

    private void start() {
        bitwig = new FakeBitwig();
        lights.clear();
        read = 0;
        bitwig.set(LAYOUT, "ARRANGE");
        bitwig.set("host.getPreferences.getEnumSetting", Model.AUTO);
        bitwig.set(T + ".exists", true);
        bitwig.set(T + ".name", "Beat");
        bitwig.set(T + ".trackType", "Instrument");
        bitwig.set(T + ".hasNext", true);
        bitwig.set(WINDOW + ".sceneBank.itemCount", 12);
        for (int t = 0; t < 8; t++) {
            String track = WINDOW + "[" + t + "]";
            bitwig.set(track + ".exists", true);
            bitwig.set(track + ".position", t);
            bitwig.set(track + ".name", "Track " + t);
            bitwig.set(track + ".trackType", "Instrument");
            for (int s = 0; s < 8; s++) bitwig.set(track + ".clipLauncherSlotBank[" + s + "].exists", true);
            bitwig.set(WINDOW + ".sceneBank[" + t + "].exists", true);
        }
        extension = new LaunchpadMiniDefinition().createInstance(bitwig.host);
        extension.init();
        extension.flush();
    }

    private void drumMachine() {
        bitwig.set(T + ".createCursorDevice.hasDrumPads", true);
        machine(T);
        for (int key : new int[] {36, 38, 42}) {
            bitwig.set(PADS + "[" + key + "].exists", true);
            bitwig.set(PADS + "[" + key + "].name", "Pad " + key);
        }
    }

    /** Puts a Drum Machine on the track. */
    private void machine(String track) {
        String path = bitwig.matched.get(track + "/" + Model.DRUM_MACHINE);
        require(path != null, "no search for a Drum Machine on " + track);
        bitwig.set(path + "[0].exists", true);
    }

    private void clip(String path, double beats) {
        bitwig.set(SLOTS + "[0].hasContent", true);
        bitwig.set(path + ".exists", true);
        bitwig.set(path + ".getLoopLength", beats);
        bitwig.set(T + ".LAUNCHPAD_MINI_DJ_WHOLE_CLIP.exists", true);
        bitwig.set(path + ".playingStep", -1);
    }

    private void midi(int status, int number, int value) {
        ((ShortMidiDataReceivedCallback) bitwig.midi).midiReceived(status, number, value);
        extension.flush();
    }

    private void press(int cc) { midi(0xB0, cc, 127); midi(0xB0, cc, 0); }
    private void pad(int row, int col) { int n = Surface.padIndex(row, col); midi(0x90, n, 127); midi(0x90, n, 0); }
    private void side(int row) { press(Surface.sideIndex(row)); }
    private void shifted(Runnable action) { midi(0xB0, 19, 127); action.run(); midi(0xB0, 19, 0); }

    private String light(int index) {
        extension.flush();
        for (; read < bitwig.sysex.size(); read++) {
            String[] bytes = bitwig.sysex.get(read).split(" ");
            require(bytes[0].equals("F0") && bytes[bytes.length - 1].equals("F7"), "bad sysex " + bitwig.sysex.get(read));
            if (!bytes[6].equals("03")) continue;
            for (int i = 7; i < bytes.length - 1;) {
                int size = switch (bytes[i]) { case "03" -> 5; case "01" -> 4; default -> 3; };
                lights.put(Integer.parseInt(bytes[i + 1], 16), String.join(" ", Arrays.copyOfRange(bytes, i, i + size)));
                i += size;
            }
        }
        return lights.getOrDefault(index, "none");
    }

    private void lit(int index, Led led) {
        String shown = light(index);
        require(shown.equals(led.sysex(index).trim()), "light " + index + " is " + shown + ", expected " + led.sysex(index));
    }

    private void called(String call) { require(bitwig.calls.contains(call), "no call " + call + " in " + bitwig.calls); }
    private void notCalled(String part) { require(bitwig.calls.stream().noneMatch(c -> c.contains(part)), "unexpected " + part + " in " + bitwig.calls); }

    /** Ticks of the notes of a key inside the loop. */
    private Set<Integer> notes(String clip, int key) {
        Set<Integer> ticks = new TreeSet<>();
        double loop = ((Number) bitwig.values.getOrDefault(clip + ".getLoopLength", 0)).doubleValue();
        for (int x = 0; x < loop / bitwig.stepSizes.get(clip) - 1e-6; x++) if (bitwig.at(clip, x, key) != null) ticks.add(x);
        return ticks;
    }

    private List<Double> times(int key) { return new ArrayList<>(bitwig.notes.getOrDefault(key, new TreeMap<>()).keySet()); }

    private static void same(Object expected, Object actual) { require(expected.equals(actual), "expected " + expected + ", got " + actual); }

    // Arithmetic

    private void shift() {
        Random random = new Random(1);
        for (int run = 0; run < 5000; run++) {
            int length = 32 * (1 + random.nextInt(4)), delta = random.nextInt(9) - 4;
            BitSet ticks = new BitSet();
            boolean odd = random.nextBoolean();
            for (int t = odd ? 1 : 0; t < length; t += 2) if (run % 50 == 0 || random.nextInt(3) == 0) ticks.set(t);
            BitSet now = (BitSet) ticks.clone(), late = new BitSet(), expected = new BitSet();
            ticks.stream().forEach(t -> expected.set(Math.floorMod(t + delta, length)));
            for (DrumGrid.Move move : DrumGrid.shift(ticks, delta, length, 2)) {
                require(now.get(move.from()), "moves a missing note");
                now.clear(move.from());
                if (move.rewrite()) late.set(move.to());
                else { require(!now.get(move.to()), "collision"); now.set(move.to()); }
            }
            require(!now.intersects(late), "collision at the end");
            now.or(late);
            same(expected, now);
        }
    }

    private void offsets() {
        BitSet even = new BitSet(), odd = new BitSet();
        even.set(4); even.set(8); odd.set(3); odd.set(9);
        same(0, DrumGrid.offset(null, new BitSet(), 8));
        same(1, DrumGrid.offset(null, odd, 2));
        same(-1, DrumGrid.offset(-1, odd, 2));
        same(1, DrumGrid.offset(5, odd, 2)); // short steps limit it
        same(0, DrumGrid.offset(2, even, 2));
        same(-3, DrumGrid.offset(-3, new BitSet(), 8));
        same(3, DrumGrid.offset(3, even, 8)); // notes not all as far from their step: the saved one
        same(0, DrumGrid.offset(null, even, 8));
        for (int per : new int[] {2, 4, 8, 16, 32}) for (int offset = 1 - per; offset < per; offset++) for (int s = 0; s < 16; s++) {
            int tick = DrumGrid.tick(s, offset, 16 * per, per);
            same(s, DrumGrid.step(tick, offset, 16 * per, per));
            BitSet one = new BitSet();
            one.set(tick);
            same(offset, DrumGrid.offset(offset, one, per));
            if (Math.abs(offset) < per / 2) same(offset, DrumGrid.offset(null, one, per));
            same(Map.of(tick, s * per), DrumGrid.snap(one, offset, 16 * per, per));
        }
        Random random = new Random(4);
        for (int run = 0; run < 5000; run++) {
            BitSet ticks = new BitSet();
            for (int t = 0; t < 128; t++) if (random.nextInt(1 + run % 9) == 0) ticks.set(t);
            Map<Integer, Integer> places = DrumGrid.snap(ticks, random.nextInt(15) - 7, 128, 8);
            same(ticks.cardinality(), new HashSet<>(places.values()).size()); // no note lost
        }
    }

    private void volumes() {
        require(Math.abs(VolumeSteps.value(31) - 0.7937) < 0.0001, "0 dB");
        require(Math.abs(VolumeSteps.value(0) - 0.2510) < 0.0001, "-30 dB");
        for (int i = 0; i < 32; i++) same(i, VolumeSteps.closest(VolumeSteps.value(i)));
        same(31, VolumeSteps.closest(1));
        same(0, VolumeSteps.closest(0));
        same("-30.0 dB", VolumeSteps.name(0));
        same("-1.0 dB", VolumeSteps.name(30));
        same("0.0 dB", VolumeSteps.name(31));
    }

    // Modes

    private void programmerMode() {
        start();
        same("F0 00 20 29 02 0D 0E 01 F7", bitwig.sysex.get(0));
        lit(Surface.SESSION, Led.GREEN);
        extension.exit();
        same("F0 00 20 29 02 0D 0E 00 F7", bitwig.sysex.get(bitwig.sysex.size() - 1));
    }

    private void arrowsArrange() {
        start();
        press(Surface.DOWN);
        called(T + ".selectNext[]");
        bitwig.calls.clear();
        press(Surface.RIGHT);
        called(SLOTS + ".select[1]");
        notCalled("selectNext");
        lit(Surface.UP, Led.OFF);
        lit(Surface.LEFT, Led.WHITE);
        shifted(() -> press(Surface.RIGHT));
        called(SLOTS + ".select[9]");
        shifted(() -> press(Surface.RIGHT));
        called(SLOTS + ".select[11]");
        notCalled(".stop[]");
    }

    private void arrowsMix() {
        start();
        bitwig.set(LAYOUT, "MIX");
        press(Surface.RIGHT);
        called(T + ".selectNext[]");
        bitwig.calls.clear();
        press(Surface.DOWN);
        called(SLOTS + ".select[1]");
        notCalled("selectNext");
        bitwig.set(LAYOUT, "EDIT");
        bitwig.calls.clear();
        press(Surface.RIGHT);
        called(T + ".selectNext[]");
    }

    private void session() {
        start();
        bitwig.set(WINDOW + "[2].clipLauncherSlotBank[5].hasContent", true);
        pad(2, 5);
        called(WINDOW + "[2].clipLauncherSlotBank[5].launch[]");
        side(3);
        called(WINDOW + "[3].stop[]");
        side(7);
        called(WINDOW + "[7].stop[]");
        shifted(() -> pad(0, 4));
        called(WINDOW + ".sceneBank[4].launch[]");
        bitwig.set(LAYOUT, "MIX");
        bitwig.calls.clear();
        pad(5, 2);
        called(WINDOW + "[2].clipLauncherSlotBank[5].launch[]");
        side(3);
        called(WINDOW + ".sceneBank[3].launch[]");
    }

    private void drums() {
        start();
        drumMachine();
        clip(DRUM_CLIP, 4.0);
        press(Surface.DRUMS);
    }

    private void drumSteps() {
        drums();
        pad(4, 0);
        pad(5, 1);
        same(Set.of(0, 72), notes(DRUM_CLIP, 36));
        pad(4, 0);
        same(Set.of(72), notes(DRUM_CLIP, 36));
        pad(2, 1); // selects the second item, 38
        pad(4, 2);
        same(Set.of(16), notes(DRUM_CLIP, 38));
        lit(Surface.padIndex(0, 3), Led.OFF); // only three items
        lit(Surface.padIndex(0, 1), Led.GREEN);
        bitwig.set(DRUM_CLIP + ".playingStep", 18);
        lit(Surface.padIndex(4, 2), Led.WHITE);
    }

    private void drumOffset() {
        drums();
        pad(4, 0);
        pad(4, 4);
        String onStep = light(Surface.padIndex(2, 0));
        pad(3, 0); // each press moves it a bit further
        same(List.of(0.03125, 1.03125), times(36));
        lit(Surface.padIndex(2, 0), Led.GREY);
        String little = light(Surface.padIndex(3, 0));
        pad(3, 0);
        pad(3, 0);
        same(List.of(0.09375, 1.09375), times(36));
        require(!light(Surface.padIndex(3, 0)).equals(little), "brighter when further");
        called("host.showPopupNotification[Pad 36: offset +3/128]");
        pad(1, 0);
        same(List.of(0.0625, 1.0625), times(36));
        pad(2, 0); // back on the steps
        same(List.of(0.0, 1.0), times(36));
        lit(Surface.padIndex(2, 0), onStep);
        pad(1, 0);
        pad(1, 0); // the first step wraps to the end of the bar
        same(List.of(0.9375, 3.9375), times(36));
        pad(4, 1); // a new step gets the same offset
        same(List.of(0.1875, 0.9375, 3.9375), times(36));
        pad(4, 0);
        same(List.of(0.1875, 0.9375), times(36));
        pad(2, 0);
        same(List.of(0.25, 1.0), times(36));
        require(String.valueOf(bitwig.values.get("host.getDocumentState.getStringSetting")).contains("Beat|0|128|36=0"), "offset saved in the project");
        for (int i = 0; i < 12; i++) pad(3, 0); // stops just before the next step
        same(List.of(0.46875, 1.21875), times(36));
        called("host.showPopupNotification[Pad 36: offset +7/128 (the furthest)]");
        require(!light(Surface.padIndex(4, 1)).equals(light(Surface.padIndex(4, 2)).replace(String.format(" %02X ", Surface.padIndex(4, 2)), String.format(" %02X ", Surface.padIndex(4, 1)))), "still shown on step 2");
        for (int i = 0; i < 20; i++) pad(1, 0);
        same(List.of(0.03125, 0.78125), times(36));
    }

    private void drumOffsetOther() {
        drums();
        pad(4, 1);
        pad(3, 1); // 38: selects it, though it has no note yet
        pad(4, 2); // and its next notes have the offset
        same(Set.of(17), notes(DRUM_CLIP, 38));
        same(Set.of(8), notes(DRUM_CLIP, 36));
        pad(1, 0); // one press moves 36 and selects it
        same(Set.of(7), notes(DRUM_CLIP, 36));
        same(Set.of(17), notes(DRUM_CLIP, 38));
        pad(4, 0);
        same(Set.of(7, 127), notes(DRUM_CLIP, 36));
    }

    private void drumOffsetFull() {
        drums();
        for (int s = 0; s < 16; s++) pad(4 + s / 8, s % 8);
        for (int i = 1; i <= 7; i++) {
            pad(3, 0);
            int offset = i;
            same(16, notes(DRUM_CLIP, 36).size());
            require(notes(DRUM_CLIP, 36).stream().allMatch(t -> t % 8 == offset), "all moved by " + i);
        }
        pad(2, 0);
        same(16, notes(DRUM_CLIP, 36).size());
        require(notes(DRUM_CLIP, 36).stream().allMatch(t -> t % 8 == 0), "all on the steps");
    }

    private void drumOffsetFast() {
        drums();
        pad(4, 0);
        pad(4, 4);
        bitwig.freeze(); // Bitwig has not reported the moved notes yet
        pad(3, 0);
        pad(3, 0);
        pad(3, 0);
        pad(3, 1); // another drum
        bitwig.run(60);
        same(List.of(0.03125, 1.03125), times(36));
        bitwig.unfreeze();
        bitwig.run(60);
        same(List.of(0.09375, 1.09375), times(36));
        pad(0, 0);
        pad(0, 0); // selects 36 again
        bitwig.freeze();
        pad(4, 2); // a step just added moves with the others
        pad(1, 0);
        bitwig.run(60);
        bitwig.unfreeze();
        bitwig.run(60);
        same(List.of(0.0625, 0.5625, 1.0625), times(36));
        pad(4, 2);
        pad(3, 0);
        bitwig.freeze();
        pad(3, 0);
        pad(2, 0); // in the order of the presses
        press(Surface.RIGHT); // another scene: the waiting press is not for it
        bitwig.unfreeze();
        bitwig.run(1000);
        same(List.of(0.125, 1.125), times(36));
    }

    private void drumReset() {
        drums();
        FakeBitwig.Note note = new FakeBitwig.Note(0.5, 0.25, false);
        // Played by hand: late, early, two for one step, and exactly on it
        bitwig.notes.put(36, new TreeMap<>(Map.of(0.0625, note, 0.9375, note, 1.0, note, 2.0, note, 3.96875, note)));
        pad(2, 0);
        same(5, times(36).size());
        for (double time : new double[] {0, 1, 2}) require(times(36).contains(time), "a note at " + time + " in " + times(36));
        require(Math.abs(bitwig.notes.get(36).get(0.0).velocity() - 0.5) < 0.01, "same velocity");
    }

    private void drumMute() {
        drums();
        pad(4, 0);
        pad(0, 0);
        lit(Surface.padIndex(0, 0), Led.RED);
        require(bitwig.note(DRUM_CLIP, 0, 36).muted(), "note muted");
        pad(4, 3); // a new note of a muted item is muted too
        bitwig.run(1000);
        require(bitwig.note(DRUM_CLIP, 24, 36).muted(), "new note muted");
        pad(0, 0);
        require(bitwig.notes.get(36).values().stream().noneMatch(FakeBitwig.Note::muted), "all unmuted");
        pad(0, 2); // no note yet
        lit(Surface.padIndex(0, 2), Led.RED);
        pad(4, 1); // muting selected it: the steps are those of 42
        same(Set.of(8), notes(DRUM_CLIP, 42));
        pad(0, 0); // muting, then unmuting, selects too
        pad(2, 2);
        pad(0, 0);
        pad(4, 7);
        require(notes(DRUM_CLIP, 36).contains(56), "36 selected");
        same(Set.of(8), notes(DRUM_CLIP, 42));
    }

    private void drumNewClip() {
        start();
        drumMachine();
        bitwig.reaction = call -> { if (call.equals(SLOTS + ".createEmptyClip[0, 8]")) clip(DRUM_CLIP, 8.0); };
        press(Surface.DRUMS);
        pad(4, 1);
        bitwig.run(2000);
        same(List.of(0.25), times(36));
        bitwig.reaction = call -> {};
        notCalled("getLoopLength.set");
    }

    private void staleClip() {
        drums();
        // Bitwig still reports the clip of scene 1 after scene 3, empty, was selected
        ((IndexedBooleanValueChangedCallback) bitwig.observers.get(SLOTS + ".addIsSelectedObserver")).valueChanged(2, true);
        pad(4, 0);
        bitwig.run(3000);
        same(Set.of(), notes(DRUM_CLIP, 36));
        called(SLOTS + ".createEmptyClip[2, 8]");
    }

    private void drumTrackFound() {
        start();
        for (int i = 0; i < 5; i++) bitwig.set(ALL + "[" + i + "].exists", true);
        bitwig.set(ALL + "[1].name", "Samples"); // has a Drum Machine too, but is not the drum track
        machine(ALL + "[1]");
        machine(ALL + "[3]");
        machine(ALL + "[4]");
        press(Surface.DRUMS);
        called(ALL + "[3].selectInEditor[]");
        notCalled("createInstrumentTrack");
        machine(T); // now a drum track is selected: stay on it
        bitwig.calls.clear();
        press(Surface.DRUMS);
        notCalled("selectInEditor");
        bitwig.set(T + ".name", "Samples");
        press(Surface.DRUMS);
        called(ALL + "[3].selectInEditor[]");
    }

    private void drumTrackCreated() {
        start();
        bitwig.reaction = call -> {
            if (call.contains("createInstrumentTrack")) {
                bitwig.set(ALL + "[0].exists", true);
                bitwig.set(ALL + "[0].trackType", "Instrument");
            }
            if (call.startsWith(ALL + "[0].start")) {
                bitwig.set(T + ".name", "Drums");
                bitwig.set(T + ".createCursorDevice.hasDrumPads", true);
                machine(ALL + "[0]");
                machine(T);
            }
        };
        for (int i = 0; i < 4; i++) { press(Surface.DRUMS); bitwig.run(30); }
        bitwig.run(5000);
        press(Surface.DRUMS);
        bitwig.run(5000);
        same(1L, bitwig.calls.stream().filter(c -> c.contains("createInstrumentTrack")).count());
        called(ALL + "[0].name.set(Drums)");
        same(8L, bitwig.calls.stream().filter(c -> c.startsWith(PADS) && c.contains("insertBitwigDevice")).count());
        called(PADS + "[36].insertionPoint.insertBitwigDevice[32a4c607-039a-4998-be9c-578468f25454]");
    }

    private void drumTrackAdded() {
        start();
        bitwig.set(T + ".name", "Drums");
        bitwig.set(ALL + "[0].exists", true);
        bitwig.set(ALL + "[0].name", "Drums");
        bitwig.set(ALL + "[0].trackType", "Instrument");
        machine(ALL + "[0]");
        drumMachine(); // the old kit, selected
        bitwig.reaction = call -> {
            if (call.contains("createInstrumentTrack")) {
                bitwig.set(ALL + "[1].exists", true);
                bitwig.set(ALL + "[1].trackType", "Instrument");
            }
            if (call.startsWith(ALL + "[1].start")) bitwig.set(T + ".name", "Drums 2"); // the pads follow later
        };
        shifted(() -> press(Surface.DRUMS));
        bitwig.run(1000);
        called(ALL + "[1].name.set(Drums 2)");
        require(bitwig.calls.stream().noneMatch(c -> c.startsWith(PADS)), "nothing goes in the old kit");
        for (int key : new int[] {36, 38, 42}) bitwig.set(PADS + "[" + key + "].exists", false);
        bitwig.run(1000);
        for (int key = 36; key < 44; key++) called(PADS + "[" + key + "].insertionPoint.insertBitwigDevice[" + KIT_IDS.get(key - 36) + "]");
        notCalled(ALL + "[0].");
    }

    private static final List<String> KIT_IDS = List.of("32a4c607-039a-4998-be9c-578468f25454", "5c147bc8-7b62-408b-b057-c4023c4e1adb", "3df67ed2-4d70-4a86-a966-14762e2aeea4", "94fc934e-a4ba-44f1-aaaa-ae30920fab17", "03ec3a24-b3c9-4ba4-b6dc-855178d60de7", "9412c72e-acec-4345-acd1-ff5dc20bc2a4", "e1be73d9-ba43-4011-91b7-2178bc4af5ea", "38f52e07-2339-491e-9dd4-8bf6a95c2dae");

    private void drumStretch() {
        drums();
        pad(4, 0);
        pad(4, 4);
        pad(3, 0); // +1/128 of a bar: 1/32 beat
        same(List.of(0.03125, 1.03125), times(36));
        side(5); // 1 beat per step: the offset keeps its length
        called(DRUM_CLIP + ".getLoopLength.set(16.0)");
        called(DRUM_CLIP + ".showInEditor[]");
        same(List.of(0.03125, 4.03125), times(36));
        lit(Surface.sideIndex(5), Led.YELLOW);
        bitwig.run(300);
        for (int i = 0; i < 3; i++) pad(1, 0); // -1/64 of a bar, wrapping to the end
        same(List.of(3.9375, 15.9375), times(36));
        pad(5, 7);
        same(List.of(3.9375, 14.9375, 15.9375), times(36));
        bitwig.run(2000);
        side(2); // 1/8 beat per step: still the real offset
        same(List.of(0.4375, 1.8125, 1.9375), times(36));
        bitwig.run(2000);
        side(0); // 1/32 beat per step: no more than half a step
        called(DRUM_CLIP + ".getLoopLength.set(0.5)");
        same(List.of(0.109375, 0.453125, 0.484375), times(36));
        lit(Surface.padIndex(4, 0), light(Surface.padIndex(4, 4)));
        bitwig.run(2000);
        side(3); // and the offset is back
        same(List.of(0.9375, 3.6875, 3.9375), times(36));
        bitwig.run(2000);
        side(6); // only three items: nothing to scroll
        same(3, times(36).size());
    }

    private void lit(int index, String led) { same(led.substring(6), light(index).substring(6)); }

    private void oldOffsets() {
        drums();
        // Saved by the first versions: 36 at +1/16, a whole step, and 38 at -1/32
        ((com.bitwig.extension.callback.StringValueChangedCallback) bitwig.observers.get("host.getDocumentState.getStringSetting.addValueObserver"))
                .valueChanged("Beat|0|36=2;Beat|0|38=-1;");
        FakeBitwig.Note note = new FakeBitwig.Note(0.5, 0.25, false);
        bitwig.notes.put(36, new TreeMap<>(Map.of(0.25, note, 1.25, note)));
        bitwig.notes.put(38, new TreeMap<>(Map.of(0.875, note, 3.875, note)));
        require(!light(Surface.padIndex(1, 1)).endsWith("04 04 04"), "38 is early");
        side(4); // 1/2 beat per step, and back: the same pattern
        same(List.of(0.5, 2.5), times(36));
        same(List.of(1.875, 7.875), times(38));
        bitwig.run(2000);
        side(3);
        same(List.of(0.25, 1.25), times(36));
        same(List.of(0.875, 3.875), times(38));
        bitwig.run(2000);
        pad(1, 1); // moves on from there
        same(List.of(0.84375, 3.84375), times(38));
        pad(2, 1);
        same(List.of(0.0, 1.0), times(38));
        pad(3, 0);
        same(List.of(0.28125, 1.28125), times(36));
    }

    private void drumLaunch() {
        drums();
        side(7);
        called(SLOTS + ".launch[0]");
        bitwig.set(SLOTS + "[0].isPlaying", true);
        bitwig.calls.clear();
        side(7); // already playing: launched again, not stopped
        called(SLOTS + ".launch[0]");
        notCalled(".stop[]");
        bitwig.calls.clear();
        shifted(() -> side(6));
        called(T + ".stop[]");
        notCalled(".launch");
        press(Surface.RIGHT); // an empty scene
        bitwig.calls.clear();
        side(7);
        notCalled(".launch");
    }

    private void drumCopy() {
        drums();
        press(Surface.DOWN); // nothing copied
        notCalled("copySlotsOrScenes");
        lit(Surface.DOWN, Led.OFF);
        pad(4, 0);
        pad(3, 0);
        pad(3, 0); // +1/64
        pad(0, 2); // muted while empty
        press(Surface.UP);
        lit(Surface.UP, Led.GREEN);
        press(Surface.DOWN); // on itself
        notCalled("copySlotsOrScenes");
        notCalled("selectNext");
        press(Surface.RIGHT);
        press(Surface.RIGHT);
        lit(Surface.UP, Led.OFF);
        lit(Surface.DOWN, Led.GREEN);
        bitwig.set(LAYOUT, "MIX"); // left and right change scene in both views
        press(Surface.LEFT);
        called(SLOTS + ".select[1]");
        press(Surface.DOWN);
        called(SLOTS + "[1].replaceInsertionPoint.copySlotsOrScenes[[" + SLOTS + "[0]]]");
        same(1L, bitwig.calls.stream().filter(c -> c.contains("copySlotsOrScenes")).count());
        bitwig.set(SLOTS + "[1].hasContent", true);
        bitwig.set(DRUM_CLIP + ".clipLauncherSlot.sceneIndex", 1);
        bitwig.run(200);
        String saved = String.valueOf(bitwig.values.get("host.getDocumentState.getStringSetting"));
        require(saved.contains("Beat|1|128|36=2") && saved.contains("Beat|0|128|36=2"), "offsets copied: " + saved);
        lit(Surface.padIndex(0, 2), Led.RED);
        press(Surface.RIGHT);
        bitwig.set(T + ".name", "Other");
        bitwig.calls.clear();
        press(Surface.DOWN); // the copy is on another track
        notCalled("copySlotsOrScenes");
        shifted(() -> press(Surface.DOWN));
        called(T + ".selectNext[]");
    }

    private static final String LOOP = DRUM_CLIP + ".getLoopLength";

    private void drumLong() {
        start();
        drumMachine();
        bitwig.reaction = call -> { if (call.equals(SLOTS + ".createEmptyClip[0, 8]")) clip(DRUM_CLIP, 8.0); };
        press(Surface.DRUMS);
        lit(Surface.DRUMS, Led.ORANGE);
        pad(7, 7); // step 32 of a new clip: two bars
        bitwig.run(2000);
        bitwig.reaction = call -> {};
        same(List.of(7.75), times(36));
        pad(4, 0);
        same(List.of(0.0, 7.75), times(36));
        pad(3, 0); // +1/128
        same(List.of(0.03125, 7.78125), times(36));
        pad(2, 0);
        pad(1, 0); // -1/128: the first step wraps to the end
        same(List.of(7.71875, 7.96875), times(36));
        pad(2, 0);
        same(List.of(0.0, 7.75), times(36));
        notCalled("getLoopLength.set");
        press(Surface.DRUMS); // pressed again: the same rows
        lit(Surface.DRUMS, Led.ORANGE);
        lit(Surface.padIndex(7, 7), light(Surface.padIndex(4, 0)));
        side(4); // 1/2 beat per step: still 32 steps
        same(16.0, bitwig.values.get(LOOP));
        same(List.of(0.0, 15.5), times(36));
        bitwig.run(2000);
        lit(Surface.sideIndex(4), Led.YELLOW);
        side(5);
        same(32.0, bitwig.values.get(LOOP));
        bitwig.run(2000);
        side(3);
        same(8.0, bitwig.values.get(LOOP));
        bitwig.run(2000);
        lit(Surface.sideIndex(3), Led.YELLOW); // not 16 steps of 1/2 beat
    }

    private void drumShort() {
        drums(); // a pattern of 16 steps
        pad(4, 0);
        pad(3, 0);
        pad(3, 0);
        bitwig.run(2000);
        lit(Surface.sideIndex(3), Led.YELLOW);
        lit(Surface.padIndex(6, 0), Led.OFF); // after the loop
        lit(Surface.padIndex(5, 0), Led.GREY);
        pad(4, 4); // a step inside the loop leaves it alone
        same(4.0, bitwig.values.get(LOOP));
        pad(6, 0); // a step after it makes it 32 steps long
        same(8.0, bitwig.values.get(LOOP));
        same(List.of(0.0625, 1.0625, 4.0625), times(36));
    }

    private void drumLoopAndBack() {
        Random random = new Random(3);
        for (int run = 0; run < 40; run++) {
            drums();
            int[] keys = {36, 38, 42};
            pad(7, 0); // 32 steps
            pad(7, 0);
            for (int col = 0; col < 3; col++) {
                if (col > 0) pad(2, col);
                for (int s = 0; s < 32; s++) if (random.nextInt(3) == 0) pad(4 + s / 8, s % 8);
                int row = random.nextBoolean() ? 1 : 3;
                for (int i = random.nextInt(9); i > 0; i--) pad(row, col);
            }
            bitwig.run(2000);
            same(8.0, bitwig.values.get(LOOP));
            List<List<Double>> before = new ArrayList<>();
            for (int key : keys) before.add(times(key));
            Map<Integer, String> shown = new TreeMap<>();
            for (int row = 4; row < 6; row++) for (int col = 0; col < 8; col++) shown.put(Surface.padIndex(row, col), light(Surface.padIndex(row, col)));
            shifted(() -> side(3)); // 16 steps
            same(4.0, bitwig.values.get(LOOP));
            bitwig.run(2000);
            shown.forEach((pad, led) -> same(led, light(pad)));
            shifted(() -> side(3)); // and back
            same(8.0, bitwig.values.get(LOOP));
            for (int k = 0; k < 3; k++) same(before.get(k), times(keys[k]));
        }
        // A step after the loop with a silent note: pressing it makes it heard
        drums();
        pad(6, 0);
        bitwig.run(2000);
        shifted(() -> side(3));
        bitwig.run(2000);
        require(!light(Surface.padIndex(6, 0)).endsWith("00 00 00"), "silent note shown");
        pad(0, 0);
        require(bitwig.notes.get(36).get(4.0).muted(), "muted with the others");
        pad(6, 0);
        same(List.of(4.0), times(36));
        same(8.0, bitwig.values.get(LOOP));
    }

    /** Presses without releasing. */
    private void hold(int row, int col) { midi(0x90, Surface.padIndex(row, col), 127); }
    private void release(int row, int col) { midi(0x90, Surface.padIndex(row, col), 0); }

    private void drumVolume() {
        drums();
        String volume = PADS + "[38].volume.value";
        pad(2, 1); // selects 38
        pad(4, 0);
        bitwig.calls.clear();
        pad(0, 1); // the mute pad still mutes
        pad(0, 1);
        pad(2, 1); // pressed again: only the reset
        lit(Surface.padIndex(0, 7), Led.OFF);
        notCalled("volume");
        pad(2, 0); // 36
        bitwig.calls.clear();
        shifted(() -> pad(0, 1)); // the volume of 38, and nothing else
        require(bitwig.calls.stream().allMatch(c -> c.contains("showPopupNotification")), "only opens: " + bitwig.calls);
        lit(Surface.padIndex(0, 1), Led.pulse(Led.P_WHITE)); // second of the drums on the left
        pad(0, 7);
        require(Math.abs((Double) bitwig.values.get(volume) - 0.7937) < 0.0001, "0 dB");
        lit(Surface.padIndex(0, 7), Led.GREEN);
        lit(Surface.padIndex(7, 4), Led.FADER_GREEN);
        pad(7, 4);
        require(Math.abs((Double) bitwig.values.get(volume) - 0.2510) < 0.0001, "-30 dB");
        lit(Surface.padIndex(6, 4), Led.OFF);
        bitwig.calls.clear();
        pad(0, 0); // leaves, and mutes nothing
        require(bitwig.calls.stream().allMatch(c -> c.contains("showPopupNotification")), "only leaves: " + bitwig.calls);
        require(!light(Surface.padIndex(2, 1)).endsWith("00 00 00"), "the grid is back");
        same(List.of(0.0), times(38));
        pad(4, 0); // 38 is selected
        same(List.of(), times(38));
        shifted(() -> pad(3, 1)); // any pad above the steps
        same(List.of(), times(38));
        lit(Surface.padIndex(0, 1), Led.pulse(Led.P_WHITE));
        press(Surface.SESSION);
        press(Surface.DRUMS); // left by a mode button too
        shifted(() -> pad(4, 7)); // a step is still a step
        same(List.of(1.75), times(38));
        shifted(() -> pad(1, 1));
        bitwig.set(T + ".position", 4); // another track is selected on screen
        lit(Surface.padIndex(0, 7), Led.OFF);
    }

    private void stepVolume() {
        drums();
        pad(4, 0);
        pad(4, 1);
        pad(1, 0);
        pad(1, 0); // -1/64: the first step sounds at the end
        List<Double> before = times(36);
        hold(4, 0);
        same(before, times(36)); // nothing until the release
        bitwig.run(300);
        lit(Surface.padIndex(0, 7), Led.OFF);
        bitwig.run(200);
        lit(Surface.padIndex(0, 0), Led.pulse(Led.P_WHITE));
        lit(Surface.padIndex(0, 7), Led.OFF); // velocity 100: level 25 of 32
        lit(Surface.padIndex(7, 7), Led.YELLOW);
        release(4, 0);
        same(before, times(36));
        pad(7, 5); // level 9
        require(Math.abs(bitwig.notes.get(36).get(3.9375).velocity() - 36 / 127.) < 1e-9, "velocity 36, got " + bitwig.notes.get(36).get(3.9375).velocity() * 127);
        require(Math.abs(bitwig.notes.get(36).get(0.1875).velocity() - 100 / 127.) < 1e-9, "the other step is untouched");
        lit(Surface.padIndex(7, 5), Led.YELLOW);
        pad(0, 7);
        same(1.0, bitwig.notes.get(36).get(3.9375).velocity());
        notCalled("volume");
        pad(7, 0); // leaves: no step added
        same(before, times(36));
        pad(4, 1); // a short press still deletes
        same(List.of(3.9375), times(36));
        hold(5, 0); // an empty step: added at once, held for its volume
        same(List.of(1.9375, 3.9375), times(36));
        bitwig.run(500);
        release(5, 0);
        same(List.of(1.9375, 3.9375), times(36));
        lit(Surface.padIndex(2, 0), Led.pulse(Led.P_WHITE)); // step 9, on the third line of four
        pad(0, 0);
        hold(5, 0); // held while leaving the mode: nothing deleted, no fader later
        press(Surface.SESSION);
        press(Surface.DRUMS);
        bitwig.run(500);
        release(5, 0);
        same(List.of(1.9375, 3.9375), times(36));
        require(!light(Surface.padIndex(1, 0)).endsWith("00 00 00"), "no fader");
        hold(4, 0);
        hold(5, 0); // two steps pressed together: both deleted
        release(4, 0);
        release(5, 0);
        same(List.of(), times(36));
    }

    private void fadersAndOffsets() {
        drums();
        for (int step = 0; step < 32; step++) {
            int row = 4 + step / 8, col = step % 8;
            hold(row, col);
            bitwig.run(500);
            release(row, col);
            lit(Surface.padIndex(step / 4, step % 4), Led.pulse(Led.P_WHITE));
            pad(7 - step % 8, 4 + step / 8);
            pad(0, 0); // leaves
        }
        same(32, times(36).size());
        List<Double> set = bitwig.notes.get(36).values().stream().map(FakeBitwig.Note::velocity).toList();
        same(32L, set.stream().distinct().count()); // each step has the velocity chosen for it
        pad(3, 0);
        pad(3, 0);
        same(0.0625, times(36).get(0));
        same(set, bitwig.notes.get(36).values().stream().map(FakeBitwig.Note::velocity).toList()); // kept by an offset
        bitwig.freeze(); // Bitwig has not reported the next move yet
        pad(3, 0);
        shifted(() -> pad(3, 0));
        bitwig.unfreeze();
        bitwig.run(600);
        lit(Surface.padIndex(0, 0), Led.pulse(Led.P_WHITE));
        same(0.09375, times(36).get(0));
        pad(0, 4);
        require(bitwig.values.get(PADS + "[36].volume.value") instanceof Double v && v > 0.25, "the drum's own volume");
        same(set, bitwig.notes.get(36).values().stream().map(FakeBitwig.Note::velocity).toList());
        press(Surface.DRUMS); // pressed again, it leaves the fader
        hold(4, 3);
        bitwig.run(500);
        release(4, 3);
        pad(0, 7);
        same(1.0, bitwig.notes.get(36).get(0.84375).velocity());
        pad(0, 0);
        pad(2, 0);
        same(0.75, times(36).get(3));
        same(1.0, bitwig.notes.get(36).get(0.75).velocity()); // and by a reset
    }

    private void keysAgain() {
        start();
        selectable(3);
        press(Surface.KEYS);
        lit(Surface.KEYS, Led.BLUE);
        bitwig.calls.clear();
        press(Surface.KEYS);
        lit(Surface.KEYS, Led.GREEN);
        lit(Surface.sideIndex(3), Led.GREEN);
        lit(Surface.padIndex(3, 0), Led.WHITE);
        press(Surface.SESSION);
        press(Surface.KEYS);
        lit(Surface.KEYS, Led.GREEN); // the view it was left in
        press(Surface.KEYS);
        lit(Surface.KEYS, Led.BLUE);
        lit(Surface.sideIndex(3), Led.WHITE);
        notCalled("select");
    }

    private void stretchRandom() {
        Random random = new Random(2);
        for (int run = 0; run < 15; run++) {
            drums();
            int[] keys = {36, 38, 42};
            for (int col = 0; col < 3; col++) {
                if (col > 0) pad(2, col);
                for (int s = 0; s < 16; s++) if (random.nextInt(3) == 0) pad(4 + s / 8, s % 8);
                int row = random.nextBoolean() ? 1 : 3;
                for (int i = random.nextInt(9); i > 0; i--) pad(row, col);
            }
            List<List<Double>> before = new ArrayList<>();
            for (int key : keys) before.add(times(key));
            for (int i = 0; i < 8; i++) { side(random.nextInt(6)); bitwig.run(2000); }
            side(3);
            bitwig.run(2000);
            for (int k = 0; k < 3; k++) same(before.get(k), times(keys[k]));
        }
    }

    private void keepInPlace() {
        drums();
        clip(DRUM_CLIP, 8.0); // two bars of 1/16 notes, read as 16 steps of 1/2 beat
        extension.flush();
        TreeMap<Double, FakeBitwig.Note> notes = new TreeMap<>();
        for (double time = 0; time < 8; time += 0.25) notes.put(time, new FakeBitwig.Note(0.5, 0.25, false));
        bitwig.notes.put(36, new TreeMap<>(notes));
        lit(Surface.sideIndex(4), Led.YELLOW);
        side(3);
        called(DRUM_CLIP + ".getLoopLength.set(4.0)");
        same(notes, bitwig.notes.get(36));
        bitwig.run(2000);
        side(2); // notes after the loop now: still nothing moves
        same(notes, bitwig.notes.get(36));
        bitwig.run(2000);
        side(4);
        same(8.0, bitwig.values.get(DRUM_CLIP + ".getLoopLength"));
        same(notes, bitwig.notes.get(36));
    }

    private void drumEditor() {
        String show = "host.createApplication.action:show_pattern_editor_mode.invoke[]";
        drums();
        bitwig.run(3000); // the button opens the clip, then the drum editor
        called(DRUM_CLIP + ".showInEditor[]");
        require(bitwig.calls.lastIndexOf(show) > bitwig.calls.lastIndexOf(DRUM_CLIP + ".showInEditor[]"), "drum editor last");
        bitwig.calls.clear();
        side(5); // and so does a step length
        bitwig.run(3000);
        called(DRUM_CLIP + ".showInEditor[]");
        called(show);
        bitwig.calls.clear();
        press(Surface.DRUMS);
        press(Surface.SESSION); // left at once: nothing opens
        bitwig.run(3000);
        notCalled("showInEditor");
        notCalled(show);
        bitwig.set(SLOTS + "[0].hasContent", false);
        press(Surface.DRUMS); // no clip to show
        bitwig.run(3000);
        notCalled("showInEditor");
        notCalled(show);
        samplesMode();
        bitwig.run(3000);
        called(SAMPLE_CLIP + ".showInEditor[]");
        called(show);
    }

    private void lookOnly() {
        drums();
        clip(DRUM_CLIP, 12.0); // no step length gives 3 bars
        bitwig.calls.clear();
        press(Surface.SESSION);
        press(Surface.DRUMS);
        pad(2, 1);
        notCalled("showInEditor");
        notCalled("getLoopLength.set");
        pad(4, 0); // a first step makes the loop fit the 32 steps
        called(DRUM_CLIP + ".getLoopLength.set(8.0)");
    }

    private void samplesMode() {
        start();
        bitwig.set(T + ".name", "Samples");
        bitwig.set(ALL + "[5].exists", true);
        bitwig.set(ALL + "[5].name", "Samples");
        clip(SAMPLE_CLIP, 8.0);
        press(Surface.USER);
        called(ALL + "[5].selectInEditor[]");
    }

    private void samples() {
        samplesMode();
        pad(3, 7);
        called(T + ".playNote[67, 100]");
        pad(1, 1);
        called(T + ".playNote[45, 100]");
        pad(4, 0);
        pad(7, 7);
        same(List.of(0.0, 7.75), times(45));
        pad(7, 7);
        same(Set.of(0), notes(SAMPLE_CLIP, 45));
        for (int step = 0; step < 32; step++) require(!light(Surface.padIndex(4 + step / 8, step % 8)).endsWith("00 00 00"), "step " + step + " is dark");
        lit(Surface.sideIndex(3), Led.YELLOW);
    }

    private void stretch() {
        samplesMode();
        pad(0, 0);
        pad(4, 3);
        pad(0, 1);
        pad(5, 0);
        side(5); // 1 beat per step
        called(SAMPLE_CLIP + ".getLoopLength.set(32.0)");
        called(SAMPLE_CLIP + ".showInEditor[]");
        same(List.of(3.0), times(36));
        same(List.of(8.0), times(37));
        same(1.0, bitwig.notes.get(36).get(3.0).duration());
        bitwig.run(300);
        lit(Surface.sideIndex(5), Led.YELLOW);
        side(0);
        called(SAMPLE_CLIP + ".getLoopLength.set(1.0)");
    }

    private void sampleVolume() {
        samplesMode();
        for (int key : new int[] {36, 40}) bitwig.set(PADS + "[" + key + "].exists", true);
        String volume = PADS + "[40].volume.value";
        pad(0, 4); // picks sample 5
        lit(Surface.padIndex(0, 4), Led.WHITE);
        pad(4, 0);
        pad(4, 1);
        bitwig.calls.clear();
        pad(0, 4); // again: heard, and its volume
        called(T + ".playNote[40, 100]");
        lit(Surface.padIndex(1, 0), Led.pulse(Led.P_WHITE)); // four per row on the left
        pad(0, 7);
        require(Math.abs((Double) bitwig.values.get(volume) - 0.7937) < 0.0001, "0 dB");
        lit(Surface.padIndex(0, 7), Led.GREEN);
        same(1L, bitwig.calls.stream().filter(c -> c.contains("playNote")).count());
        pad(0, 0); // leaves, and plays nothing
        same(1L, bitwig.calls.stream().filter(c -> c.contains("playNote")).count());
        lit(Surface.padIndex(0, 4), Led.WHITE);
        same(List.of(0.0, 0.25), times(40));
        bitwig.calls.clear();
        hold(4, 1);
        bitwig.run(500);
        release(4, 1);
        same(List.of(0.0, 0.25), times(40));
        lit(Surface.padIndex(0, 1), Led.pulse(Led.P_WHITE));
        pad(7, 5); // level 9
        require(Math.abs(bitwig.notes.get(40).get(0.25).velocity() - 36 / 127.) < 1e-9, "velocity 36");
        require(Math.abs(bitwig.notes.get(40).get(0.0).velocity() - 100 / 127.) < 1e-9, "the other step is untouched");
        lit(Surface.padIndex(7, 5), Led.YELLOW);
        notCalled("volume");
        pad(7, 0); // leaves, and adds nothing
        same(List.of(0.0, 0.25), times(40));
        pad(4, 1); // short: deleted on release
        same(List.of(0.0), times(40));
        hold(7, 7); // an empty step: added, then its volume
        bitwig.run(500);
        release(7, 7);
        same(List.of(0.0, 7.75), times(40));
        lit(Surface.padIndex(7, 3), Led.pulse(Led.P_WHITE));
        press(Surface.USER); // left by the mode button too
        lit(Surface.padIndex(0, 4), Led.WHITE);
        pad(2, 0); // an empty pad, twice: no fader
        pad(2, 0);
        lit(Surface.padIndex(2, 0), Led.WHITE);
    }

    private void oldSamples() {
        samplesMode();
        // 48 steps of 1/2 beat, with notes on steps 1, 32, 33 and 48
        bitwig.set(SAMPLE_CLIP + ".getLoopLength", 24.0);
        FakeBitwig.Note note = new FakeBitwig.Note(0.5, 0.5, false);
        bitwig.notes.put(36, new TreeMap<>(Map.of(0.0, note, 15.5, note, 16.0, note, 23.5, note)));
        bitwig.calls.clear();
        lit(Surface.sideIndex(4), Led.YELLOW);
        lit(Surface.padIndex(4, 0), Led.ORANGE);
        lit(Surface.padIndex(7, 7), Led.ORANGE);
        pad(0, 0);
        notCalled("getLoopLength.set"); // looking and playing a sample change nothing
        pad(4, 1);
        called(SAMPLE_CLIP + ".getLoopLength.set(16.0)");
        same(List.of(0.0, 0.5, 15.5, 16.0, 23.5), times(36));
        bitwig.run(2000);
        lit(Surface.sideIndex(4), Led.YELLOW);
        side(5); // longer steps: the notes keep their time, and those after the loop play again
        same(List.of(0.0, 0.5, 15.5, 16.0, 23.5), times(36));
        called(SAMPLE_CLIP + ".getLoopLength.set(32.0)");
    }

    private void createSamples() {
        start();
        bitwig.set(ALL + "[0].exists", true);
        bitwig.set(ALL + "[0].trackType", "Instrument");
        bitwig.reaction = call -> {
            if (call.contains("createInstrumentTrack")) {
                bitwig.set(ALL + "[1].exists", true);
                bitwig.set(ALL + "[1].trackType", "Instrument");
            }
        };
        press(Surface.USER);
        notCalled("createInstrumentTrack");
        pad(0, 0);
        pad(0, 0);
        bitwig.run(2000);
        same(1L, bitwig.calls.stream().filter(c -> c.contains("createInstrumentTrack")).count());
        called(ALL + "[1].name.set(Samples)");
        called(ALL + "[1].startOfDeviceChainInsertionPoint.insertBitwigDevice[" + Model.DRUM_MACHINE + "]");
    }

    private String shifter(int track, String parameter) {
        return bitwig.values.keySet().stream().filter(k -> k.startsWith(WINDOW + "[" + track + "].devices") && k.contains(parameter)).findFirst().orElse("none");
    }

    /** Puts a device on the track: 0 note transposer, 1 pitch shifter, 2 drum machine. */
    private void device(int track, int which) { bitwig.set(devicePath(track, which) + "[0].exists", true); }

    private String devicePath(int track, int which) {
        Object id = List.of(Model.NOTE_TRANSPOSE, Model.PITCH_SHIFTER, Model.DRUM_MACHINE).get(which);
        return bitwig.matched.get(WINDOW + "[" + track + "]/" + id);
    }

    private void keys() {
        start();
        device(1, 0);
        press(Surface.KEYS);
        pad(1, 2);
        pad(1, 2);
        String parameter = shifter(1, "COARSE");
        same(2.0, ((Number) bitwig.values.get(parameter)).doubleValue());
        pad(1, 1);
        same(1.0, ((Number) bitwig.values.get(parameter)).doubleValue());
        lit(Surface.padIndex(1, 3), Led.DIM_ORANGE);
        lit(Surface.padIndex(1, 4), Led.OFF);
        lit(Surface.padIndex(1, 0), Led.WHITE);
        int held = Surface.padIndex(1, 2);
        midi(0x90, held, 127);
        bitwig.run(950); // held: again after 0.5 s, then every 0.2 s
        same(5.0, ((Number) bitwig.values.get(parameter)).doubleValue());
        press(Surface.DRUMS); // the release still stops it after a change of mode
        midi(0x90, held, 0);
        bitwig.run(2000);
        same(5.0, ((Number) bitwig.values.get(parameter)).doubleValue());
        press(Surface.KEYS);
        for (int i = 0; i < 20; i++) pad(1, 1);
        same(-12.0, ((Number) bitwig.values.get(parameter)).doubleValue());
        pad(1, 0);
        same(0.0, ((Number) bitwig.values.get(parameter)).doubleValue());
        same("none", shifter(2, "COARSE"));
        device(3, 2); // a drum machine: no key to shift
        bitwig.calls.clear();
        pad(3, 2);
        notCalled("insertBitwigDevice");
    }

    private void keysInsert() {
        start();
        press(Surface.KEYS);
        bitwig.reaction = call -> { if (call.contains("insertBitwigDevice")) { device(0, 0); device(4, 1); } };
        pad(0, 1);
        bitwig.run(10);
        called(WINDOW + "[0].startOfDeviceChainInsertionPoint.insertBitwigDevice[" + Model.NOTE_TRANSPOSE + "]");
        bitwig.run(2000);
        same(-1.0, ((Number) bitwig.values.get(shifter(0, "COARSE"))).doubleValue());
        // Pressed again before the device is there: one device, and both presses count
        bitwig.reaction = call -> {};
        for (int i = 0; i < 3; i++) pad(5, 2);
        same(1L, bitwig.calls.stream().filter(c -> c.startsWith(WINDOW + "[5].start")).count());
        device(5, 0);
        bitwig.run(2000);
        same(3.0, ((Number) bitwig.values.get(shifter(5, "COARSE"))).doubleValue());
        bitwig.reaction = call -> { if (call.contains("insertBitwigDevice")) device(4, 1); };
        bitwig.set(WINDOW + "[4].trackType", "Audio");
        bitwig.values.remove(devicePath(4, 1) + "[0].exists");
        pad(4, 2);
        bitwig.run(2000);
        called(WINDOW + "[4].endOfDeviceChainInsertionPoint.insertBitwigDevice[" + Model.PITCH_SHIFTER + "]");
        same(1.0, ((Number) bitwig.values.get(shifter(4, "PITCH"))).doubleValue());
    }

    /** Bitwig selects the tracks asked for, each with its volume; track 5 plays scene 9, the others nothing. */
    private void selectable(int first) {
        java.util.function.IntConsumer select = selected -> {
            for (int i = 0; i < 8; i++) bitwig.set(WINDOW + "[" + i + "].createEqualsValue", i == selected);
            bitwig.set(T + ".name", "Track " + selected);
            bitwig.set(SLOTS + "[9].isPlaying", selected == 5);
        };
        select.accept(first);
        bitwig.reaction = call -> {
            for (int i = 0; i < 8; i++) if (call.equals(WINDOW + "[" + i + "].selectInEditor[]")) select.accept(i);
        };
    }

    private void volumeView() {
        start();
        selectable(0);
        press(Surface.KEYS);
        lit(Surface.sideIndex(0), Led.WHITE);
        side(2);
        called(WINDOW + "[2].selectInEditor[]");
        lit(Surface.sideIndex(2), Led.GREEN);
        lit(Surface.padIndex(2, 0), Led.WHITE);
        String volume = T + ".volume.value";
        pad(0, 7); // top right: 0 dB
        require(Math.abs((Double) bitwig.values.get(volume) - 0.7937) < 0.0001, "0 dB");
        for (int row = 0; row < 8; row++) for (int col = 4; col < 8; col++) lit(Surface.padIndex(row, col), row == 0 && col == 7 ? Led.GREEN : Led.rgb(0, 40, 4));
        pad(7, 4); // bottom left: -30 dB
        require(Math.abs((Double) bitwig.values.get(volume) - 0.2510) < 0.0001, "-30 dB");
        lit(Surface.padIndex(7, 4), Led.GREEN);
        lit(Surface.padIndex(6, 4), Led.OFF);
        bitwig.set(volume, VolumeSteps.value(9) + 0.001); // changed on screen: the closest step
        lit(Surface.padIndex(6, 5), Led.GREEN);
        lit(Surface.padIndex(5, 5), Led.OFF);
        lit(Surface.padIndex(0, 4), Led.rgb(0, 40, 4));
        double before = (Double) bitwig.values.get(volume);
        for (int col = 1; col < 4; col++) pad(3, col); // nothing there
        same(before, bitwig.values.get(volume));
        lit(Surface.sideIndex(2), Led.GREEN);
        bitwig.run(1000);
        bitwig.calls.clear();
        pad(5, 0); // selects the track, and the clip it plays
        bitwig.run(1000);
        called(WINDOW + "[5].selectInEditor[]");
        called(SLOTS + ".select[9]");
        notCalled("volume");
        notCalled("launch");
        lit(Surface.sideIndex(5), Led.GREEN);
        side(7); // the arrow of another track moves there
        lit(Surface.sideIndex(7), Led.GREEN);
        bitwig.run(1000);
        same(SLOTS + ".select[9]", bitwig.calls.get(bitwig.calls.size() - 1)); // plays nothing: the scene stays
        press(Surface.DOWN);
        called(T + ".selectNext[]");
        press(Surface.RIGHT);
        called(SLOTS + ".select[10]");
        side(7); // the green arrow goes back
        lit(Surface.sideIndex(7), Led.WHITE);
        lit(Surface.padIndex(7, 1), Led.BLUE);
        side(7);
        lit(Surface.sideIndex(7), Led.GREEN);
        press(Surface.KEYS);
        lit(Surface.sideIndex(7), Led.WHITE);
        notCalled("insertBitwigDevice");
    }

    private void keysSelect() {
        start();
        selectable(0);
        device(1, 0);
        press(Surface.KEYS);
        lit(Surface.padIndex(0, 7), Led.GREY);
        pad(5, 6); // selects only
        bitwig.run(1000);
        called(WINDOW + "[5].selectInEditor[]");
        called(SLOTS + ".select[9]");
        notCalled("setRaw");
        notCalled("insertBitwigDevice");
        lit(Surface.sideIndex(5), Led.WHITE);
        lit(Surface.padIndex(5, 7), Led.GREY);
        lit(Surface.padIndex(0, 7), Led.OFF);
        pad(1, 2); // shifts and selects
        same(1.0, ((Number) bitwig.values.get(shifter(1, "COARSE"))).doubleValue());
        lit(Surface.sideIndex(1), Led.WHITE);
        bitwig.run(1000);
        bitwig.calls.clear();
        pad(1, 2); // selected already: the scene is left alone
        bitwig.run(1000);
        notCalled("select");
    }
}
