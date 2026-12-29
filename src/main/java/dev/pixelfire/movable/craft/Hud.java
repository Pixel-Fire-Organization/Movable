package dev.pixelfire.movable.craft;

import dev.pixelfire.movable.core.motion.Performance.Throttle;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;

/** The pilot's instruments, on the action bar. */
final class Hud {
    private static final String[] POINTS = {"S", "SW", "W", "NW", "N", "NE", "E", "SE"};
    private static final int LEVER_CELLS = 10;


    void show(Craft craft, Player pilot) {
        TextComponent.Builder line = Component.text();
        line.append(Component.text(String.format("%.0f b/s", craft.speed()), NamedTextColor.WHITE));
        if (craft.type.performance().throttle() == Throttle.LEVER) {
            int filled = (int) Math.round(Math.abs(craft.motion.lever) * LEVER_CELLS);
            line.append(Component.text("  "))
                .append(Component.text("|".repeat(filled),
                    craft.motion.lever < 0 ? NamedTextColor.GOLD : NamedTextColor.GREEN))
                .append(Component.text("|".repeat(LEVER_CELLS - filled), NamedTextColor.DARK_GRAY));
        }
        line.append(Component.text("  Y " + Math.round(craft.motion.y), NamedTextColor.AQUA));
        int point = Math.floorMod(Math.round(craft.motion.heading / 45f), 8);
        line.append(Component.text("  " + POINTS[point], NamedTextColor.GRAY));
        if (craft.type.fuelPerSecond() > 0) {
            line.append(Component.text("  Fuel " + Math.round(craft.record.fuel) + " s",
                craft.record.fuel > 20 ? NamedTextColor.YELLOW : NamedTextColor.RED));
        }
        pilot.sendActionBar(line.build());
    }
}
