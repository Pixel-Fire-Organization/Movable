package dev.pixelfire.movable.config;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

/** All vehicle types that loaded. */
public final class CraftTypes {
    private final Map<String, CraftType> types;

    private CraftTypes(Map<String, CraftType> types) {
        this.types = Collections.unmodifiableMap(types);
    }

    /** Loads every .yml file. One that is broken is reported and left out. */
    public static CraftTypes load(File folder, Consumer<String> problem) {
        Map<String, CraftType> types = new TreeMap<>();
        File[] files = folder.listFiles((dir, name) -> name.endsWith(".yml"));
        if (files != null) {
            Arrays.sort(files);
            for (File file : files) {
                String id = file.getName().substring(0, file.getName().length() - 4).toLowerCase(Locale.ROOT);
                String where = "types/" + file.getName() + ": ";
                try {
                    YamlConfiguration yaml = new YamlConfiguration();
                    yaml.load(file);
                    types.put(id, CraftType.read(id, yaml, message -> problem.accept(where + message)));
                } catch (IOException | InvalidConfigurationException | IllegalArgumentException e) {
                    problem.accept(where + e.getMessage() + " (type not loaded)");
                }
            }
        }
        return new CraftTypes(types);
    }

    public CraftType get(String id) {
        return types.get(id.toLowerCase(Locale.ROOT));
    }

    public Collection<CraftType> all() {
        return types.values();
    }
}
