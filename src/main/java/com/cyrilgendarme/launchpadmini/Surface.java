package com.cyrilgendarme.launchpadmini;

import com.bitwig.extension.controller.api.MidiOut;
import java.util.Arrays;

/**
 * The lights of the Launchpad Mini MK3 in Programmer mode. Row 0 is the top row of the grid, column 0
 * the left one. Only the lights that changed are sent.
 */
public class Surface {
    public static final int UP = 91, DOWN = 92, LEFT = 93, RIGHT = 94;
    public static final int SESSION = 95, DRUMS = 96, KEYS = 97, USER = 98, LOGO = 99;
    private static final String HEADER = "F0 00 20 29 02 0D ";

    private final MidiOut out;
    private final Led[] wanted = new Led[100];
    private final Led[] sent = new Led[100];

    public Surface(MidiOut out) { this.out = out; }

    public static int padIndex(int row, int col) { return (8 - row) * 10 + col + 1; }
    /** Arrow at the right end of a row. */
    public static int sideIndex(int row) { return (8 - row) * 10 + 9; }

    public void enter() {
        out.sendSysex(HEADER + "0E 01 F7");
        Arrays.fill(sent, null);
    }

    public void leave() {
        clear();
        flush();
        out.sendSysex(HEADER + "0E 00 F7");
    }

    public void clear() { Arrays.fill(wanted, Led.OFF); }
    public void pad(int row, int col, Led led) { wanted[padIndex(row, col)] = led; }
    public void side(int row, Led led) { wanted[sideIndex(row)] = led; }
    public void button(int cc, Led led) { wanted[cc] = led; }

    public void flush() {
        StringBuilder message = new StringBuilder();
        for (int i = 11; i < 100; i++) {
            if (i % 10 == 0 || wanted[i] == null || wanted[i].equals(sent[i])) continue;
            message.append(wanted[i].sysex(i));
            sent[i] = wanted[i];
        }
        if (!message.isEmpty()) out.sendSysex(HEADER + "03 " + message + "F7");
    }
}
