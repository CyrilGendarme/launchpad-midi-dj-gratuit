package com.cyrilgendarme.launchpadmini;

import com.bitwig.extension.controller.ControllerExtension;
import com.bitwig.extension.controller.ControllerExtensionDefinition;
import com.bitwig.extension.controller.api.ControllerHost;

public class LaunchpadMiniExtension extends ControllerExtension {
    /** Bottom right button: held, it changes what the other buttons do. */
    private static final int SHIFT = 19;
    private Surface surface;
    private Model model;
    private Mode session, drums, keys, user, mode;
    /** Mode in which a pad was last pressed: it also gets the release. */
    private Mode pressedIn;
    private boolean shift, shiftUsed;

    protected LaunchpadMiniExtension(ControllerExtensionDefinition definition, ControllerHost host) {
        super(definition, host);
    }

    @Override
    public void init() {
        ControllerHost host = (ControllerHost) getHost();
        surface = new Surface(host.getMidiOutPort(0));
        model = new Model(host);
        session = new SessionMode(model);
        drums = new DrumMode(model);
        keys = new KeysMode(model);
        user = new SampleMode(model);
        mode = session;
        host.getMidiInPort(0).setMidiCallback(this::midi);
        surface.enter();
        host.requestFlush();
        host.println("Launchpad Mini DJ ready");
    }

    @Override
    public void exit() { surface.leave(); }

    @Override
    public void flush() {
        surface.clear();
        renderArrows();
        surface.button(Surface.SESSION, mode == session ? mode.color() : Led.GREY);
        surface.button(Surface.DRUMS, mode == drums ? mode.color() : Led.GREY);
        surface.button(Surface.KEYS, mode == keys ? mode.color() : Led.GREY);
        surface.button(Surface.USER, mode == user ? mode.color() : Led.GREY);
        surface.button(Surface.LOGO, Led.GREY);
        mode.render(surface);
        if (shift) surface.button(SHIFT, Led.WHITE);
        surface.flush();
    }

    private void midi(int status, int number, int value) {
        boolean pressed = value > 0;
        if (status == 0xB0 && number == SHIFT) {
            shift(pressed);
        } else if (pressed && status == 0xB0) {
            shiftUsed = true;
            button(number);
        } else if (pressed && status == 0x90 && isPad(number)) {
            shiftUsed = true;
            int row = 8 - number / 10, col = number % 10 - 1;
            pressedIn = mode;
            if (shift) mode.shiftPad(row, col); else mode.pad(row, col);
        } else if (!pressed && status == 0x90 && isPad(number) && pressedIn != null) {
            pressedIn.release(8 - number / 10, number % 10 - 1);
        }
        ((ControllerHost) getHost()).requestFlush();
    }

    private static boolean isPad(int number) { return number >= 11 && number <= 88 && number % 10 >= 1 && number % 10 <= 8; }

    /** Alone, the shift button is the arrow of the last row: it acts when released. */
    private void shift(boolean pressed) {
        if (pressed) shiftUsed = false;
        else if (shift && !shiftUsed) mode.side(7);
        shift = pressed;
    }

    private void button(int cc) {
        switch (cc) {
            case Surface.UP, Surface.DOWN, Surface.LEFT, Surface.RIGHT -> arrow(cc);
            case Surface.SESSION -> open(session);
            case Surface.DRUMS -> open(drums);
            case Surface.KEYS -> open(keys);
            case Surface.USER -> open(user);
            default -> {
                if (cc % 10 != 9 || cc < 29 || cc > 89) return;
                int row = 8 - cc / 10;
                if (shift) mode.shiftSide(row); else mode.side(row);
            }
        }
    }

    private void open(Mode next) {
        boolean again = mode == next;
        mode = next;
        if (!again) model.cancelEditor();
        if (shift) mode.shiftEnter(); else if (again) mode.again(); else mode.enter();
    }

    // Arrows: the selection moves the way the arrow points on screen, unless the mode uses them

    private boolean isTrackArrow(int cc) { return model.tracksAreRows() == (cc == Surface.UP || cc == Surface.DOWN); }

    private static int direction(int cc) { return cc == Surface.UP || cc == Surface.LEFT ? -1 : 1; }

    private void arrow(int cc) {
        if (mode.arrow(cc, shift)) return;
        int by = direction(cc) * (shift ? Model.SIZE : 1);
        if (isTrackArrow(cc)) model.moveTrack(by); else model.moveScene(by);
    }

    private void renderArrows() {
        for (int cc = Surface.UP; cc <= Surface.RIGHT; cc++) {
            boolean can = isTrackArrow(cc) ? model.canMoveTrack(direction(cc)) : model.canMoveScene(direction(cc));
            surface.button(cc, can ? Led.WHITE : Led.OFF);
        }
    }
}
