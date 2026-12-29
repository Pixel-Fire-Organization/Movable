package dev.pixelfire.movable.config;

import dev.pixelfire.movable.core.motion.Drive;
import dev.pixelfire.movable.core.motion.Performance;
import dev.pixelfire.movable.core.motion.Performance.Throttle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;

/** One kind of vehicle, from a file in the types folder. */
public record CraftType(
    String id,
    Performance performance,
    int minBlocks,
    int maxBlocks,
    double fuelPerSecond,
    List<Requirement> required,
    Set<Material> forbidden) {

    /** A least share of the craft, in percent, that must be one of these blocks. */
    public record Requirement(String label, Set<Material> blocks, double percent) {
    }

    public Drive drive() {
        return performance.drive();
    }

    public String permission() {
        return "movable.type." + id;
    }

    /** @throws IllegalArgumentException naming what is wrong with the file */
    static CraftType read(String id, ConfigurationSection c, Consumer<String> problem) {
        Drive drive = choice(Drive.class, c, "drive", null);
        Throttle throttle = choice(Throttle.class, c, "throttle", Throttle.HOLD);
        int max = (int) number(c, "max-blocks", 500, 1, 50_000);
        int min = (int) number(c, "min-blocks", 2, 1, max);
        Performance performance = new Performance(
            drive,
            throttle,
            number(c, "max-speed", null, 0.1, 100),
            number(c, "reverse-speed", 0.0, 0, 100),
            number(c, "acceleration", 5.0, 0.01, 1000),
            number(c, "braking", 10.0, 0.01, 1000),
            number(c, "drag", 3.0, 0.01, 1000),
            number(c, "turn-rate", 45.0, 0, 360),
            number(c, "vertical-speed", 3.0, 0, 50),
            number(c, "climb", 1.0, 0, 8),
            number(c, "takeoff-speed", 10.0, 0.1, 100),
            number(c, "max-pitch", 30.0, 0, 80));
        List<Requirement> required = new ArrayList<>();
        ConfigurationSection shares = c.getConfigurationSection("required-blocks");
        if (shares != null) {
            for (String key : shares.getKeys(false)) {
                required.add(new Requirement(
                    key.replaceFirst("^#?minecraft:", ""), Materials.parse(key, problem), shares.getDouble(key)));
            }
        }
        return new CraftType(id, performance, min, max, number(c, "fuel.per-second", 0.0, 0, 10_000), required,
            Materials.parse(c.getStringList("forbidden-blocks"), problem));
    }

    private static double number(ConfigurationSection c, String key, Number fallback, double min, double max) {
        Object value = c.get(key, fallback);
        if (!(value instanceof Number number)) {
            throw new IllegalArgumentException(key + (value == null ? " is missing" : " must be a number"));
        }
        double result = number.doubleValue();
        if (!(result >= min && result <= max)) {
            throw new IllegalArgumentException(key + " must be from " + min + " to " + max);
        }
        return result;
    }

    private static <E extends Enum<E>> E choice(Class<E> type, ConfigurationSection c, String key, E fallback) {
        String text = c.getString(key);
        if (text == null) {
            if (fallback != null) {
                return fallback;
            }
            throw new IllegalArgumentException(key + " is missing");
        }
        try {
            return Enum.valueOf(type, text.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(key + " must be one of " + List.of(type.getEnumConstants()));
        }
    }
}
