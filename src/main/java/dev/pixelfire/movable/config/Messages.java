package dev.pixelfire.movable.config;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.configuration.ConfigurationSection;

/** Player-facing wording from messages.yml. */
public final class Messages {
    private final ConfigurationSection source;

    public Messages(ConfigurationSection source) {
        this.source = source;
    }

    /** @param values alternating placeholder names and values; values are shown as plain text */
    public Component get(String key, Object... values) {
        TagResolver.Builder tags = TagResolver.builder();
        for (int i = 0; i < values.length; i += 2) {
            tags.resolver(Placeholder.unparsed((String) values[i], String.valueOf(values[i + 1])));
        }
        return MiniMessage.miniMessage().deserialize(source.getString(key, key), tags.build());
    }

    public void send(Audience to, String key, Object... values) {
        to.sendMessage(get("prefix").append(get(key, values)));
    }

    public void actionBar(Audience to, String key, Object... values) {
        to.sendActionBar(get(key, values));
    }
}
