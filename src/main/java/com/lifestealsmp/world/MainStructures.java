package com.lifestealsmp.world;

import com.lifestealsmp.LifestealSMP;
import com.lifestealsmp.core.DataStore;
import com.lifestealsmp.core.Msg;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Builds the 4 main structures (map table), the trial shrines of each hunt, and the lair gate. */
public final class MainStructures {
    private MainStructures() {}

    private static void say(CommandSender s, String m) {
        Msg.send(s != null ? s : Bukkit.getConsoleSender(), m);
    }

    public static void setup(LifestealSMP pl, CommandSender sender) {
        FileConfiguration cfg = pl.getConfig();
        World w = Bukkit.getWorld(cfg.getString("world", "world"));
        if (w == null) {
            say(sender, "<red>World '" + cfg.getString("world", "world") + "' was not found. Check config.yml.");
            return;
        }
        say(sender, "<yellow>Building the 4 main structures, hunts and lairs. This takes a minute...");
        Random r = new Random();
        YamlConfiguration y = pl.data.yaml();
        List<Builder> all = new ArrayList<>();
        Location sp = w.getSpawnLocation();
        int minR = cfg.getInt("hunt.setup.min-radius", 700), maxR = cfg.getInt("hunt.setup.max-radius", 1800);
        int sMin = cfg.getInt("hunt.setup.step-min", 350), sMax = cfg.getInt("hunt.setup.step-max", 650);
        int n = cfg.getInt("hunt.waypoints", 3);

        for (Hunts.Hunt h : Hunts.ALL) {
            double ang = Math.toRadians(h.angle() + r.nextInt(21) - 10), rad = minR + r.nextDouble() * (maxR - minR);
            Location main = findSite(w, sp.getBlockX() + (int) (Math.cos(ang) * rad), sp.getBlockZ() + (int) (Math.sin(ang) * rad), 14, r);
            Builder mb = new Builder(w, main.getBlockX(), main.getBlockY(), main.getBlockZ());
            int[] ped = switch (h.id()) {
                case "ember" -> ember(mb, h);
                case "void" -> sanctum(mb, h);
                case "tide" -> temple(mb, h);
                default -> keep(mb, h);
            };
            all.add(mb);
            String base = "hunts." + h.id();
            y.set(base + ".main", DataStore.enc(main));
            y.set(base + ".pedestal", DataStore.enc(main.clone().add(ped[0], ped[1], ped[2])));

            List<String> wl = new ArrayList<>();
            Location prev = main;
            for (int k = 0; k <= n; k++) {              // n trial shrines, then the gate
                Location l = null;
                for (int t = 0; t < 12 && l == null; t++) {
                    double a = r.nextDouble() * Math.PI * 2, d = sMin + r.nextDouble() * (sMax - sMin);
                    Location c = findSite(w, prev.getBlockX() + (int) (Math.cos(a) * d), prev.getBlockZ() + (int) (Math.sin(a) * d), 5, r);
                    if (Math.hypot(c.getX() - sp.getX(), c.getZ() - sp.getZ()) < maxR * 1.7) l = c;
                }
                if (l == null) l = findSite(w, prev.getBlockX() + sMin, prev.getBlockZ(), 5, r);
                Builder sb = new Builder(w, l.getBlockX(), l.getBlockY(), l.getBlockZ());
                if (k < n) {
                    shrine(sb, h);
                    wl.add(DataStore.enc(l.clone().add(0, 1, 0)));
                } else {
                    gate(sb, h);
                    y.set(base + ".gate", DataStore.enc(l.clone().add(0, 1, 0)));
                }
                all.add(sb);
                prev = l;
            }
            y.set(base + ".waypoints", wl);
        }

        Builder.runAll(pl, all, () -> {
            y.set("setup-done", true);
            pl.data.save();
            pl.hunts.reload();
            pl.lairs.buildAll(() -> say(sender, "<green>Setup complete! Players can find the structures with <yellow>/ls structures</yellow>."));
        });
    }

    /** Finds dry, fairly flat ground near x,z. */
    public static Location findSite(World w, int x, int z, int flatRadius, Random r) {
        Location last = null;
        for (int i = 0; i < 40; i++) {
            int px = x + (i == 0 ? 0 : r.nextInt(121) - 60), pz = z + (i == 0 ? 0 : r.nextInt(121) - 60);
            int y = w.getHighestBlockYAt(px, pz, HeightMap.MOTION_BLOCKING_NO_LEAVES);
            last = new Location(w, px, y, pz);
            if (y > w.getMaxHeight() - 50 || y < w.getMinHeight() + 10) continue;
            if (!dry(w, px, y, pz)) continue;
            boolean ok = true;
            for (int dx : new int[]{-flatRadius, flatRadius})
                for (int dz : new int[]{-flatRadius, flatRadius}) {
                    int hy = w.getHighestBlockYAt(px + dx, pz + dz, HeightMap.MOTION_BLOCKING_NO_LEAVES);
                    if (Math.abs(hy - y) > 5 || !dry(w, px + dx, hy, pz + dz)) ok = false;
                }
            if (ok) return last;
        }
        return last;
    }

    private static boolean dry(World w, int x, int y, int z) {
        String t = w.getBlockAt(x, y, z).getType().name();
        return !t.contains("WATER") && !t.contains("LAVA") && !t.contains("ICE") && !t.contains("LEAVES") && !t.equals("KELP");
    }

    // ---------------------------------------------------------------- Ember Citadel
    private static int[] ember(Builder b, Hunts.Hunt h) {
        Material fl = h.floor(), wl = h.wall(), ac = h.accent(), li = h.light(), air = Material.AIR;
        b.fill(-14, -6, -14, 14, -1, 14, wl).fill(-14, 1, -14, 14, 24, 14, air);
        b.fill(-12, 0, -12, 12, 0, 12, fl).walls(-12, 1, -12, 12, 8, 12, wl);
        for (int i = -12; i <= 12; i += 2) b.set(i, 9, -12, wl).set(i, 9, 12, wl).set(-12, 9, i, wl).set(12, 9, i, wl);
        b.fill(-2, 1, -12, 2, 5, -12, air);
        for (int sx : new int[]{-12, 12})
            for (int sz : new int[]{-12, 12}) {
                b.walls(sx - 2, 1, sz - 2, sx + 2, 14, sz + 2, wl).fill(sx - 2, 14, sz - 2, sx + 2, 14, sz + 2, fl);
                b.set(sx - 2, 15, sz - 2, wl).set(sx + 2, 15, sz - 2, wl).set(sx - 2, 15, sz + 2, wl).set(sx + 2, 15, sz + 2, wl);
                b.set(sx, 15, sz, li).fill(sx, 1, sz, sx, 1, sz, Material.AIR);
            }
        for (int sx : new int[]{-8, 6}) for (int sz : new int[]{-5, 5}) b.fill(sx, 0, sz, sx + 2, 0, sz + 2, ac);
        b.set(0, 1, 0, Material.SOUL_CAMPFIRE);
        b.set(0, 1, -8, Material.CARTOGRAPHY_TABLE);
        b.set(-2, 1, -8, Material.NETHER_BRICK_FENCE).set(2, 1, -8, Material.NETHER_BRICK_FENCE);
        b.set(-2, 2, -8, Material.LANTERN).set(2, 2, -8, Material.LANTERN);
        return new int[]{0, 1, -8};
    }

    // ---------------------------------------------------------------- Void Sanctum (obelisk)
    private static int[] sanctum(Builder b, Hunts.Hunt h) {
        Material fl = h.floor(), wl = h.wall(), ac = h.accent(), li = h.light();
        b.cyl(0, -6, 0, 14, 6, Material.END_STONE).fill(-14, 1, -14, 14, 36, 14, Material.AIR);
        b.disc(0, 0, 0, 14, fl).disc(0, 0, 0, 5, ac).ring(0, 0, 0, 11, 1, wl);
        for (int y = 1; y <= 30; y++) {
            int half = y < 8 ? 2 : (y < 20 ? 1 : 0);
            b.fill(-half, y, -half, half, y, half, wl);
        }
        b.set(0, 31, 0, li);
        for (int sx : new int[]{-9, 9})
            for (int sz : new int[]{-9, 9}) {
                b.fill(sx, 1, sz, sx, 7, sz, wl).set(sx, 8, sz, li);
            }
        b.set(0, 1, -8, Material.CARTOGRAPHY_TABLE);
        b.set(-2, 1, -8, Material.END_ROD).set(2, 1, -8, Material.END_ROD);
        return new int[]{0, 1, -8};
    }

    // ---------------------------------------------------------------- Sunken Temple (stepped pyramid)
    private static int[] temple(Builder b, Hunts.Hunt h) {
        Material fl = h.floor(), wl = h.wall(), ac = h.accent(), li = h.light(), air = Material.AIR;
        b.fill(-12, -6, -12, 12, -1, 12, wl).fill(-12, 1, -12, 12, 20, 12, air);
        b.fill(-12, 0, -12, 12, 0, 12, fl);
        b.fill(-10, 1, -10, 10, 4, 10, wl);
        b.fill(-7, 5, -7, 7, 7, 7, fl);
        b.fill(-4, 8, -4, 4, 10, 4, wl);
        b.fill(-2, 11, -2, 2, 12, 2, fl);
        b.set(0, 13, 0, li);
        b.fill(-7, 1, -7, 7, 3, 7, air).fill(-1, 1, -10, 1, 2, -8, air);
        for (int sx : new int[]{-6, 6}) for (int sz : new int[]{-6, 6}) b.set(sx, 1, sz, li);
        b.disc(0, 0, 0, 3, ac);
        b.set(0, 1, 0, Material.CARTOGRAPHY_TABLE);
        return new int[]{0, 1, 0};
    }

    // ---------------------------------------------------------------- Bastion Keep (castle)
    private static int[] keep(Builder b, Hunts.Hunt h) {
        Material fl = h.floor(), wl = h.wall(), ac = h.accent(), li = h.light(), air = Material.AIR;
        b.fill(-17, -6, -17, 17, -1, 17, wl).fill(-17, 1, -17, 17, 28, 17, air);
        b.fill(-16, 0, -16, 16, 0, 16, fl).walls(-16, 1, -16, 16, 6, 16, wl);
        for (int i = -16; i <= 16; i += 2) b.set(i, 7, -16, wl).set(i, 7, 16, wl).set(-16, 7, i, wl).set(16, 7, i, wl);
        b.fill(-2, 1, -16, 2, 4, -16, air).fill(-2, 1, 16, 2, 4, 16, air).fill(-16, 1, -2, -16, 4, 2, air).fill(16, 1, -2, 16, 4, 2, air);
        for (int sx : new int[]{-16, 16})
            for (int sz : new int[]{-16, 16}) {
                b.ring(sx, 1, sz, 3, 10, wl).disc(sx, 11, sz, 3, fl).ring(sx, 12, sz, 3, 1, wl).set(sx, 12, sz, li);
            }
        b.ring(0, 1, 0, 8, 20, ac).fill(-1, 1, -9, 1, 3, -7, air);
        b.disc(0, 21, 0, 8, ac);
        for (int k = 0; k < 4; k++) b.disc(0, 22 + k, 0, 7 - 2 * k, ac);
        b.set(0, 26, 0, li);
        b.set(0, 1, -4, Material.CARTOGRAPHY_TABLE);
        b.set(-4, 1, -4, Material.LANTERN).set(4, 1, -4, Material.LANTERN);
        return new int[]{0, 1, -4};
    }

    // ---------------------------------------------------------------- Trial shrine (waypoint) and Gate
    private static void shrine(Builder b, Hunts.Hunt h) {
        b.fill(-4, -5, -4, 4, -1, 4, h.wall()).fill(-4, 1, -4, 4, 9, 4, Material.AIR);
        b.fill(-3, 0, -3, 3, 0, 3, h.floor()).fill(-1, 0, -1, 1, 0, 1, h.accent());
        for (int sx : new int[]{-3, 3})
            for (int sz : new int[]{-3, 3}) b.fill(sx, 1, sz, sx, 5, sz, h.wall()).set(sx, 6, sz, h.light());
        b.set(0, 1, 0, Material.LODESTONE);
    }

    private static void gate(Builder b, Hunts.Hunt h) {
        b.fill(-6, -5, -6, 6, -1, 6, h.wall()).fill(-6, 1, -6, 6, 12, 6, Material.AIR);
        b.fill(-5, 0, -5, 5, 0, 5, h.floor()).fill(-1, 0, -1, 1, 0, 1, Material.CRYING_OBSIDIAN);
        for (int sx : new int[]{-4, 4}) b.fill(sx, 1, 0, sx, 9, 1, h.wall()).set(sx, 10, 0, h.light());
        b.fill(-4, 10, 0, 4, 10, 1, h.wall());
        b.set(0, 1, 0, Material.RESPAWN_ANCHOR);
    }
}
