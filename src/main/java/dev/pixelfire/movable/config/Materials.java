package dev.pixelfire.movable.config;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;

/** Reads lists of blocks and block tags. */
final class Materials {
    private Materials() {
    }

    static Set<Material> parse(List<String> entries, Consumer<String> problem) {
        Set<Material> out = EnumSet.noneOf(Material.class);
        for (String entry : entries) {
            out.addAll(parse(entry, problem));
        }
        return out;
    }

    static Set<Material> parse(String entry, Consumer<String> problem) {
        String text = entry.trim().toLowerCase(Locale.ROOT);
        if (text.startsWith("#")) {
            NamespacedKey key = NamespacedKey.fromString(text.substring(1));
            Tag<Material> tag = key == null ? null : Bukkit.getTag(Tag.REGISTRY_BLOCKS, key, Material.class);
            if (tag == null) {
                problem.accept("unknown block tag " + entry);
                return Set.of();
            }
            return tag.getValues();
        }
        Material material = Material.matchMaterial(text);
        if (material == null) {
            problem.accept("unknown block or item " + entry);
            return Set.of();
        }
        return Set.of(material);
    }
}
