package dev.pixelfire.movable.core.motion;

/** Which driving keys are held. */
public record Controls(boolean forward, boolean back, boolean left, boolean right, boolean up, boolean down) {
    public static final Controls NONE = new Controls(false, false, false, false, false, false);

    int steer() {
        return (right ? 1 : 0) - (left ? 1 : 0);
    }

    int push() {
        return (forward ? 1 : 0) - (back ? 1 : 0);
    }

    int lift() {
        return (up ? 1 : 0) - (down ? 1 : 0);
    }
}
