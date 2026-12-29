package dev.pixelfire.movable.interact;

import dev.pixelfire.movable.config.CraftType;
import dev.pixelfire.movable.craft.CraftManager;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.block.Block;
import org.bukkit.block.Sign;
import org.bukkit.block.sign.Side;
import org.bukkit.block.sign.SignSide;
import org.bukkit.entity.Player;

/** Reads and writes the signs that mark a craft's helm. */
public final class HelmSigns {
    static final String TAG = "[movable]";

    /** What a helm says. The type is null when there is no such type. */
    public record Helm(String typeName, CraftType type, String name) {
    }

    private HelmSigns() {
    }

    static String plain(Component line) {
        return line == null ? "" : PlainTextComponentSerializer.plainText().serialize(line).trim();
    }

    /** The helm at this block, or null when it is not one. */
    public static Helm read(CraftManager manager, Block block) {
        if (!(block.getState(false) instanceof Sign sign)) {
            return null;
        }
        SignSide front = sign.getSide(Side.FRONT);
        if (!plain(front.line(0)).equalsIgnoreCase(TAG)) {
            return null;
        }
        String typeName = plain(front.line(1));
        CraftType type = manager.types().get(typeName);
        String name = plain(front.line(2));
        return new Helm(typeName, type, name.isEmpty() ? capital(typeName) : name);
    }

    static String capital(String text) {
        return text.isEmpty() ? text : text.substring(0, 1).toUpperCase(Locale.ROOT) + text.substring(1);
    }

    static Component title() {
        return Component.text("[Movable]", NamedTextColor.DARK_AQUA, TextDecoration.BOLD);
    }

    static boolean mayLaunch(Player player, CraftType type) {
        return player.hasPermission("movable.pilot")
            && (player.hasPermission("movable.type.*") || player.hasPermission(type.permission()));
    }
}
