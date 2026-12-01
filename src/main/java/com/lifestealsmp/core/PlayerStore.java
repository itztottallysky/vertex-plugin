package com.lifestealsmp.core;

import com.lifestealsmp.LifestealSMP;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** players.yml: hearts, strength, elimination and hunt progress for every player (online or not). */
public final class PlayerStore {

    public static final class PData {
        public String name = "unknown";
        public int hearts;
        public int strength;
        public boolean eliminated;
        public final Map<String, Integer> huntStep = new HashMap<>();
        public final Map<String, Long> huntReadyAt = new HashMap<>();
        public final Map<String, Long> cooldowns = new HashMap<>();

        public int step(String hunt) {
            return huntStep.getOrDefault(hunt, -1);
        }
    }

    private final LifestealSMP plugin;
    private final File file;
    private final Map<UUID, PData> players = new ConcurrentHashMap<>();
    private volatile boolean dirty;

    public PlayerStore(LifestealSMP plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "players.yml");
        load();
    }

    /** Get (or create with starting hearts). */
    public PData get(UUID id) {
        return players.computeIfAbsent(id, k -> {
            PData d = new PData();
            d.hearts = plugin.getConfig().getInt("lifesteal.start-hearts", 10);
            dirty = true;
            return d;
        });
    }

    /** Get without creating (safe from async threads). */
    public PData peek(UUID id) {
        return players.get(id);
    }

    public UUID findByName(String name) {
        for (Map.Entry<UUID, PData> e : players.entrySet()) {
            if (e.getValue().name.equalsIgnoreCase(name)) return e.getKey();
        }
        return null;
    }

    public void markDirty() {
        dirty = true;
    }

    public void saveIfDirty() {
        if (dirty) save();
    }

    private void load() {
        if (!file.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        ConfigurationSection root = y.getConfigurationSection("players");
        if (root == null) return;
        for (String key : root.getKeys(false)) {
            UUID id;
            try {
                id = UUID.fromString(key);
            } catch (IllegalArgumentException ex) {
                continue;
            }
            ConfigurationSection s = root.getConfigurationSection(key);
            if (s == null) continue;
            PData d = new PData();
            d.name = s.getString("name", "unknown");
            d.hearts = s.getInt("hearts", plugin.getConfig().getInt("lifesteal.start-hearts", 10));
            d.strength = s.getInt("strength", 0);
            d.eliminated = s.getBoolean("eliminated", false);
            ConfigurationSection cd = s.getConfigurationSection("cooldowns");
            if (cd != null) for (String ck : cd.getKeys(false)) d.cooldowns.put(ck, cd.getLong(ck));
            ConfigurationSection h = s.getConfigurationSection("hunts");
            if (h != null) {
                for (String hk : h.getKeys(false)) {
                    d.huntStep.put(hk, h.getInt(hk + ".step", -1));
                    d.huntReadyAt.put(hk, h.getLong(hk + ".ready", 0L));
                }
            }
            players.put(id, d);
        }
    }

    public synchronized void save() {
        YamlConfiguration y = new YamlConfiguration();
        for (Map.Entry<UUID, PData> e : players.entrySet()) {
            String p = "players." + e.getKey();
            PData d = e.getValue();
            y.set(p + ".name", d.name);
            y.set(p + ".hearts", d.hearts);
            y.set(p + ".strength", d.strength);
            y.set(p + ".eliminated", d.eliminated);
            for (Map.Entry<String, Long> cdEntry : d.cooldowns.entrySet()) y.set(p + ".cooldowns." + cdEntry.getKey(), cdEntry.getValue());
            for (Map.Entry<String, Integer> s : d.huntStep.entrySet()) {
                y.set(p + ".hunts." + s.getKey() + ".step", s.getValue());
            }
            for (Map.Entry<String, Long> s : d.huntReadyAt.entrySet()) {
                y.set(p + ".hunts." + s.getKey() + ".ready", s.getValue());
            }
        }
        try {
            plugin.getDataFolder().mkdirs();
            y.save(file);
            dirty = false;
        } catch (IOException ex) {
            plugin.getLogger().warning("Could not save players.yml: " + ex.getMessage());
        }
    }
}
