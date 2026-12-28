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

### Arrows, in every mode but Drums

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
3. If there is none, it adds a "Drums" track with a minimal house kit.

**Drums again** switches between two views. The Drums button shows which one, and the mode reopens in the view you
left:

| | First view (orange) | Second view (pink) |
|---|---|---|
| Row 1 | Mute | Mute |
| Offset | Rows 2 to 6: -1/64, -1/128, 0, +1/128, +1/64 | Rows 2 to 4: -1/128, 0, +1/128 |
| Steps | Rows 7 and 8: 16 steps | Rows 5 to 8: 32 steps |

If another track is selected, Drums goes back to the drum track first.

**Shift + Drums** adds another track with this kit, for example "Drums 2". The tracks you have are left alone.

| Column | 1 | 2 | 3 | 4 | 5 | 6 | 7 | 8 |
|---|---|---|---|---|---|---|---|---|
| Sound | Kick | Closed hat | Clap | Open hat | Shaker | Rimshot | Low percussion | Ride |
| Bitwig device | v9 Kick | v9 Hat Closed | v9 Clap | v9 Hat Open | v8 Maracas | v8 Rimshot | v8 Tom | v9 Ride |

The sounds go from C1 up, the most used on the left. This order is a matter of taste, not a measured ranking. The
closed hat does not cut the open hat: set that in the Drum Machine if you want it.

The mode edits the selected clip of the selected track. Each column is one item of its Drum Machine, lowest pad
first. If you then move to another instrument with the arrows, the columns are the keys from C1 up.

- **Mute** acts on the item in this clip only (green: on, red: muted), and selects it.
- **Offset** moves the item by a fraction of a bar: 1/64 and 1/128 are about 30 and 15 ms at 126 BPM.
- **Steps** are those of the selected item.
- **Volume of a drum:** press the lit offset pad of the drum that is already selected. The four right columns become a
  green fader for its volume in the Drum Machine: 32 steps, from -30 dB to 0 dB.
- **Volume of one step:** hold a step for 0.4 s. The fader is yellow and sets the velocity of that step only, from 4 to
  127. Holding an empty step adds it first. How much quieter a step gets depends on the instrument: Bitwig's drum
  devices have a Velocity Sensitivity setting for it, at 50 % in this kit but only 20 % for the two hats and the ride.
- While a fader is shown, the four left columns show the drums, or the steps in lines of four. The one being set pulses.
  Pressing any of them only goes back to the grid.

- One press on an offset pad selects the item and sets its offset. To select it without moving it, press its lit
  pad, which is the offset it already has.
- A step with a note is deleted when you release it, as holding it opens its volume.
- The offset moves every note of the item. A note pushed before the start goes to the end of the loop.
- Pressing a step in an empty slot creates a clip.
- With steps of 1/32 beat, the offsets are one step and half a step.
- A drum can have an offset that has no pad: 1/64 in the second view, or 1/16 and 1/32 set with an earlier version. It
  keeps it, and its outer pad pulses white: press it to select the drum, and again to give it the offset of the pad.
- For other offsets, change `SMALLEST_OFFSET` in `DrumGrid.java` and build.

| Arrow column | Action |
|---|---|
| 1 to 6 | Length of a step: 1/32, 1/16, 1/8, 1/4, 1/2 or 1 **beat** |
| 7 | Next 8 items, then back to the first |
| 8 | Launch the clip of the current scene. Pressed again, it starts over |
| Shift + 1 to 6 | Give the loop as many steps as the view shows, 16 or 32 |
| Shift + 7 | Stop the drum track |

In this mode the four top arrows are different, in every Bitwig view:

| Top arrow | Action |
|---|---|
| Up | Copy the pattern of the current scene: all drums, step length, offsets and mutes |
| Down | Paste it into the current scene. It replaces the clip there; undo in Bitwig brings that clip back |
| Left / right | Previous or next scene (Shift: by 8) |
| Shift + up / down | Previous or next track |

You paste the copied clip as it is **when you paste**, with any change made since you copied it. It has to be on
the same track.

See [Steps and loop](#steps-and-loop).

### User: sample sequencer

It plays a track named **Samples** that holds a Drum Machine, with one sample per pad from C1. If there is
no such track, press a sample pad: the extension creates it. It then loads the first 32 audio files of the
folder set in the controller's settings, or leaves the pads empty for you to drop samples on.

| Row | Action |
|---|---|
| 1 to 4 | Play one of the 32 samples and select it |
| 5 to 8 | 32 steps of the selected sample |

- **Volume of a sample:** press the sample that is already selected. It plays, and the four right columns become the
  same green fader as in Drums. The first sample is selected at the start.
- **Volume of one step:** hold a step for 0.4 s, as in Drums. The yellow fader sets the velocity of that step only.
  Whether a sample gets quieter depends on the velocity setting of its Sampler.
- To leave a fader, press any pad in the four left columns: they show the samples, or the steps in lines of four.
- **Arrow column 1 to 7:** length of a step, 1/32, 1/16, 1/8, 1/4, 1/2, 1 or 2 **beats**.
- **Arrow column 8:** plays or stops the pattern.

### Steps and loop

In User, every step pad is always a step. The loop is the number of steps times the length of a step:

| Step (beats) | 1/32 | 1/16 | 1/8 | 1/4 | 1/2 | 1 | 2 |
|---|---|---|---|---|---|---|---|
| Drums, 16 steps | 1/2 beat | 1 beat | 2 beats | 1 bar | 2 bars | 4 bars | |
| Drums, 32 steps | 1 beat | 2 beats | 1 bar | 2 bars | 4 bars | 8 bars | |
| User, 32 steps | 1 beat | 2 beats | 1 bar | 2 bars | 4 bars | 8 bars | 16 bars |

- A drum pattern has 16 or 32 steps. A new one has as many as the view shows. Switching views never changes it:
  - The first view shows the first 16 steps of a pattern of 32, and does not shorten it.
  - The second view shows a pattern of 16 with its last two rows dark. Pressing a step there makes the loop 32
    steps long; the second half is empty but for that step.
  - **Shift + a step length** makes the loop 16 steps in the first view, 32 in the second. Notes after a loop of 16
    stay in the clip, silent. The second view shows them dim, and pressing one makes the loop 32 steps again.
- Pressing Drums, User or a step length also opens the clip in Bitwig's **drum/hybrid editor**. An open panel stays
  open. Without a clip in the slot, nothing opens.
- Pressing Drums again, to switch views, does not open the editor.
- Changing the step length keeps the notes on their steps, so the pattern plays faster or slower.
- If a clip has notes between the steps or after the loop, its notes stay at their time and only the loop
  changes. No note is deleted. Notes after the loop are not played until the loop is long enough again.
- User patterns made with an earlier version had 48 steps. They play in full until you press a step or a step length:
  the loop then becomes 32 steps. The notes of steps 33 to 48 stay in the clip, after the loop, but are not played.
- Opening a clip changes nothing. If its loop does not fit any step length, the first step you press sets it.

### Keys: key and volume

Each row is one of the 8 tracks shown in Session. The arrow of the selected track is lit white, or green in the
volume view.

**Keys again** switches between the two views. The Keys button is blue for the key view and green for the volume
view, and the mode reopens in the view you left.

**Key view:**

- **Column 1:** back to the original key.
- **Columns 2 and 3:** one semitone down or up per press, up to 12. Hold to keep going.
- **Columns 4 to 8:** show the shift (blue: down, orange: up).
- **Any pad of a row** also selects its track. Columns 4 to 8 do only that.
- **Arrow column:** opens the volume view on the track of that row.

**Volume view**, for the selected track:

- **Column 1:** selects a track. The selected one is white, the others have their track color, brighter when they
  play.
- **Columns 5 to 8:** its volume in 32 steps of about 1 dB, from -30 dB at the bottom of column 5 to 0 dB at the top
  of column 8. The volume fills each column from the bottom, up to the closest step.
- **Arrow column:** the green arrow goes back to the key view. Another arrow moves to
  its track.

Selecting a track on the grid also selects the clip that it plays. The four top arrows move through tracks and
scenes in both views, as in Session.

The first shift adds a device to the track: **Note Transpose** before an instrument, **Pitch Shifter** at the
end of an audio track or group. If the track already has one, that one is used, and reset sets it to 0. Tracks
with a Drum Machine have no key, so they are left alone.

## Good to know

- The Launchpad is in Programmer mode while the extension runs, so its built-in Drums, Keys and User layouts
  are replaced.
- Holding **Session** opens the Launchpad's own setup menu. That comes from the device.
- Offsets and step lengths are saved in the Bitwig project, by track name and scene. After a rename, notes stay
  as they are, but a larger offset from an earlier version is then shown as 0.
- Undo in Bitwig works on everything the Launchpad writes.
- Limits: 64 tracks, 256 scenes. Only notes on MIDI channel 1 are shown.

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
| `Surface`, `Led`, `Fader` | Lights |
| `SessionMode`, `DrumMode`, `SampleMode`, `KeysMode` | The four modes |
| `Pattern` | Steps, step length and loop of the selected clip |
| `DrumGrid`, `VolumeSteps`, `StepLengths` | Offsets, volumes and step lengths |
| `StepVolume` | Volume of a drum, a sample or a step |
| `Memory` | What is saved in the project |
| `src/test` | Stand-in for Bitwig and the tests |
