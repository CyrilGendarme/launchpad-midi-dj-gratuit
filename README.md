# Launchpad Mini DJ for Bitwig

A free Bitwig Studio extension that turns a **Novation Launchpad Mini MK3** into a clip launcher that
follows the screen, a drum sequencer, a sample sequencer and a key and volume controller.

It replaces Bitwig's own Launchpad Mini MK3 script.

## State

- Tested in simulation: `./build.sh test` plays the Launchpad against a stand-in for Bitwig.
- It loads in Bitwig 6.1.3 with a real Launchpad Mini MK3. Each mode still has to be **checked there**: the
  offsets, the shift on audio tracks and the creation of the "Samples" track first.
- Written against the API of Bitwig 6.1.3 (it asks for API 18).

## Install

1. Put [`dist/LaunchpadMiniDJ.bwextension`](dist/LaunchpadMiniDJ.bwextension) in Bitwig's `Extensions` folder:
   - Linux: `~/Bitwig Studio/Extensions`
   - Windows and Mac: `Documents/Bitwig Studio/Extensions`
2. In Bitwig, open **Settings > Controllers** and remove or turn off the current Launchpad Mini controller.
   Two scripts cannot share the Launchpad.
3. Choose **Add controller > Novation > Launchpad Mini MK3 (DJ)**.
4. Pick the **MIDI** port for both input and output, not the DAW port:

| System | Input | Output |
|---|---|---|
| Linux | `Launchpad Mini MK3 LPMiniMK3 MI` | `Launchpad Mini MK3 LPMiniMK3 MI` |
| Windows | `MIDIIN2 (LPMiniMK3 MIDI)` | `MIDIOUT2 (LPMiniMK3 MIDI)` |
| Mac | `Launchpad Mini MK3 LPMiniMK3 MIDI Out` | `Launchpad Mini MK3 LPMiniMK3 MIDI In` |

To go back, remove this controller and add Bitwig's own again.

## Use

Rows are counted from the top, columns from the left. The **arrow column** is the round column on the right.
Its last button (Stop Solo Mute) is also **Shift**: tap it for its own action, or hold it to change what
another button does.

### Arrows, in every mode

The four arrows move the selected track and scene in the direction they point **on screen**:

| Bitwig view | Up / down | Left / right |
|---|---|---|
| Arrange (one track per row) | track | scene |
| Mix (one track per column) | scene | track |

Shift + arrow moves by 8. The Edit view has no launcher and keeps the direction of the view before it. You
can fix the direction in the controller's settings.

### Session: clips

The grid is laid out like the launcher on screen.

- **Pad:** launches the clip. An empty slot is selected, or recorded if the track is armed.
- **Arrow column:** acts on its row, so it stops the track (Arrange) or launches the scene (Mix).
- **Shift + pad:** acts on the pad's column, so it launches the scene (Arrange) or stops the track (Mix).

### Drums: drum sequencer

Pressing **Drums** goes to your drum track:

1. If the selected track has a Drum Machine, it stays there.
2. Otherwise it selects the first track with one. The "Samples" track of the User mode does not count.
3. If there is none, it adds a "Drums" track: a Drum Machine with Bitwig's v9 kick, rimshot, snare, clap,
   closed hat, tom, open hat and crash.

The mode edits the selected clip of the selected track. Each column is one item of its Drum Machine, lowest pad
first. If you then move to another instrument with the arrows, the columns are the keys from C1 up.

| Row | Action |
|---|---|
| 1 | Mute or unmute the item in this clip only (green: on, red: muted) |
| 2 to 6 | Offset of the item: -1/16, -1/32, 0, +1/32, +1/16 (note values) |
| 7 and 8 | 16 steps of the selected item, 1/16 note each |

- The first press on an offset pad of another column only **selects** that item. The next press changes its offset.
- The offset moves every note of the item. A note pushed before the start goes to the end of the loop.
- Pressing a step in an empty slot creates a clip of one bar.

| Arrow column | Action |
|---|---|
| 1 to 4 | Show bar 1 to 4. With Shift: set the clip to 1, 2, 3 or 4 bars |
| 5 and 6 | Previous or next 8 items |
| 7 | Play or stop the clip |

### User: sample sequencer

It plays a track named **Samples** that holds a Drum Machine, with one sample per pad from C1. If there is
no such track, press a sample pad: the extension creates it. It then loads the first 16 audio files of the
folder set in the controller's settings, or leaves the pads empty for you to drop samples on.

| Row | Action |
|---|---|
| 1 and 2 | Play one of the 16 samples and select it |
| 3 to 8 | 48 steps of the selected sample |

- **Arrow column 1 to 7:** length of a step, 1/32, 1/16, 1/8, 1/4, 1/2, 1 or 2 **beats**. It applies to the
  whole pattern, which keeps its steps and plays faster or slower.
- **Shift + step pad:** makes that step the last one of the pattern. 16 or 32 steps stay in time with 4/4.
- **Arrow column 8:** plays or stops the pattern.

### Keys: key and volume

Each row is one of the 8 tracks shown in Session.

- **Column 1:** back to the original key.
- **Columns 2 and 3:** one semitone down or up per press, up to 12. Hold to keep going.
- **Columns 4 to 8:** show the shift (blue: down, orange: up).
- **Arrow column:** turns the row into the track's volume, and back. The eight pads are -30, -24, -18, -14,
  -10, -6, -3 and 0 dB. When the volume is between two of them, the closest one lights up.

The first shift adds a device to the track: **Note Transpose** before an instrument, **Pitch Shifter** at the
end of an audio track or group. If the track already has one, that one is used, and reset sets it to 0. Tracks
with a Drum Machine have no key, so they are left alone.

## Good to know

- The Launchpad is in Programmer mode while the extension runs, so its built-in Drums, Keys and User layouts
  are replaced.
- Holding **Session** opens the Launchpad's own setup menu. That comes from the device.
- Offsets and step lengths are saved in the Bitwig project, by track name and scene. After a rename, notes stay
  as they are, but an offset of 1/16 is then shown as plain steps.
- Undo in Bitwig works on everything the Launchpad writes.
- Limits: 64 tracks, 256 scenes, 4 bars in Drums. Only notes on MIDI channel 1 are shown.

## Build

You need a JDK (21 or newer) and Bitwig, whose own API is used. Nothing is downloaded.

```bash
./build.sh test install
```

Set `BITWIG_JAR` if Bitwig is not in its usual folder. On Windows, run the script in Git Bash.

| File | Role |
|---|---|
| `LaunchpadMiniExtension` | Buttons, arrows, choice of mode |
| `Model` | Selected track, scene and clip in Bitwig |
| `Surface`, `Led` | Lights |
| `SessionMode`, `DrumMode`, `SampleMode`, `KeysMode` | The four modes |
| `DrumGrid`, `VolumeSteps`, `StepLengths` | Offsets, volumes and step lengths |
| `Memory` | What is saved in the project |
| `src/test` | Stand-in for Bitwig and the tests |
