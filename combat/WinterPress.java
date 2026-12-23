package com.saofulldive.client.combat;

/** Preserve a press that begins and ends between two client ticks. Ignore key repeat. */
final class WinterPress {
    private boolean held;
    private boolean pending;
    private boolean waitForUp;

    void edge(boolean down) {
        if (down && !held && !waitForUp) pending = true;
        held = down;
        if (!down) waitForUp = false;
    }

    boolean poll(boolean physical) {
        edge(physical);
        boolean pressed = pending;
        pending = false;
        return pressed;
    }

    boolean down() { return held && !waitForUp; }

    void cancel() {
        waitForUp = held;
        pending = false;
    }
}
