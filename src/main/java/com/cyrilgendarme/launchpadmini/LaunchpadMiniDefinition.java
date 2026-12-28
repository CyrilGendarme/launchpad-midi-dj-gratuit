package com.cyrilgendarme.launchpadmini;

import com.bitwig.extension.api.PlatformType;
import com.bitwig.extension.controller.AutoDetectionMidiPortNamesList;
import com.bitwig.extension.controller.ControllerExtensionDefinition;
import com.bitwig.extension.controller.api.ControllerHost;
import java.util.UUID;

public class LaunchpadMiniDefinition extends ControllerExtensionDefinition {
    private static final UUID ID = UUID.fromString("5c1f1f0e-7a0b-4c55-9a3e-0d7b6f2c91aa");

    @Override public String getName() { return "Launchpad Mini DJ"; }
    @Override public String getAuthor() { return "Cyril Gendarme"; }
    @Override public String getVersion() { return "1.0.0"; }
    @Override public UUID getId() { return ID; }
    @Override public String getHardwareVendor() { return "Novation"; }
    @Override public String getHardwareModel() { return "Launchpad Mini MK3 (DJ)"; }
    @Override public int getRequiredAPIVersion() { return 18; }
    @Override public int getNumMidiInPorts() { return 1; }
    @Override public int getNumMidiOutPorts() { return 1; }

    /** The second port of the Launchpad (MIDI), not the first one (DAW). */
    @Override
    public void listAutoDetectionMidiPortNames(AutoDetectionMidiPortNamesList list, PlatformType platform) {
        switch (platform) {
            case WINDOWS -> list.add(new String[] {"MIDIIN2 (LPMiniMK3 MIDI)"}, new String[] {"MIDIOUT2 (LPMiniMK3 MIDI)"});
            case MAC -> list.add(new String[] {"Launchpad Mini MK3 LPMiniMK3 MIDI Out"},
                                 new String[] {"Launchpad Mini MK3 LPMiniMK3 MIDI In"});
            case LINUX -> list.add(new String[] {"Launchpad Mini MK3 LPMiniMK3 MI"}, new String[] {"Launchpad Mini MK3 LPMiniMK3 MI"});
        }
    }

    @Override
    public LaunchpadMiniExtension createInstance(ControllerHost host) {
        return new LaunchpadMiniExtension(this, host);
    }
}
