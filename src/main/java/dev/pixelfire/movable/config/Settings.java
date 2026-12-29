package dev.pixelfire.movable.config;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;

/** The contents of config.yml, with out-of-range values corrected. */
public record Settings(
    int activePerPlayer,
    int activeTotal,
    int visibleBlocks,
    int blockEntities,
    int riders,
    long budgetNanos,
    double shedAboveMspt,
    float viewRange,
    int idleTicks,
    int stowAfterTicks,
    int searchRadius,
    long keepMillis,
    boolean probe,
    CargoAccess cargoAccess,
    boolean push,
    double hurtAbove,
    double damagePerSpeed,
    Set<Material> fuels,
    Set<Material> notCraft) {

    public enum CargoAccess { EVERYONE, RIDERS, OWNER }

    public static Settings read(ConfigurationSection c, Consumer<String> problem) {
        List<String> notCraft = c.getStringList("detection.not-craft");
        return new Settings(
            Math.max(1, c.getInt("limits.active-per-player", 1)),
            Math.max(1, c.getInt("limits.active-total", 40)),
            Math.clamp(c.getInt("limits.visible-blocks", 2000), 1, 20_000),
            Math.max(1, c.getInt("limits.block-entities", 150)),
            Math.max(1, c.getInt("limits.riders", 24)),
            (long) (Math.clamp(c.getDouble("performance.budget-ms", 2), 0.1, 25) * 1_000_000),
            c.getDouble("performance.shed-above-mspt", 45),
            (float) Math.clamp(c.getDouble("performance.view-range", 2), 0.1, 16),
            Math.max(1, c.getInt("docking.idle-seconds", 5)) * 20,
            Math.max(1, c.getInt("docking.stow-after-seconds", 60)) * 20,
            Math.clamp(c.getInt("docking.search-radius", 3), 0, 8),
            Math.max(1, c.getLong("recovery.keep-minutes", 15)) * 60_000,
            c.getBoolean("protection.probe", true),
            access(c.getString("cargo.access", "owner"), problem),
            c.getBoolean("bystanders.push", true),
            Math.max(0, c.getDouble("bystanders.hurt-above", 8)),
            Math.max(0, c.getDouble("bystanders.damage-per-speed", 0.6)),
            Materials.parse(c.getStringList("fuel.items"), message -> problem.accept("config.yml: " + message)),
            Materials.parse(notCraft, message -> problem.accept("config.yml: " + message)));
    }

    private static CargoAccess access(String text, Consumer<String> problem) {
        try {
            return CargoAccess.valueOf(text.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            problem.accept("config.yml: cargo.access must be everyone, riders or owner");
            return CargoAccess.OWNER;
        }
    }
}
