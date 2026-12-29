package dev.pixelfire.movable.craft;

/** Why something was not done, as a key in messages.yml and its placeholder values. */
public record Refusal(String key, Object... values) {
}
