package com.lifestealsmp.world;

import com.lifestealsmp.LifestealSMP;
import com.lifestealsmp.items.Items;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Chest;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.EntityType;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** 24 extra structures that generate naturally in new chunks, with RARE (not OP) loot. */
public final class Extras implements Listener {
    public record Def(String name, int shape, Material a, Material b, Material c, int tier) {}

    public static final List<Def> DEFS = List.of(
        new Def("Forgotten Watchtower", 0, Material.COBBLESTONE, Material.MOSSY_COBBLESTONE, Material.SPRUCE_PLANKS, 0),
        new Def("Bandit Lookout", 0, Material.STONE_BRICKS, Material.COBBLESTONE, Material.DARK_OAK_PLANKS, 1),
        new Def("Mossy Spire", 0, Material.MOSSY_STONE_BRICKS, Material.STONE_BRICKS, Material.OAK_PLANKS, 1),
        new Def("Crumbled Chapel", 1, Material.STONE_BRICKS, Material.CRACKED_STONE_BRICKS, Material.COBBLESTONE, 0),
        new Def("Old Fort Ruins", 1, Material.DEEPSLATE_BRICKS, Material.CRACKED_DEEPSLATE_BRICKS, Material.COBBLED_DEEPSLATE, 1),
        new Def("Overgrown Ruins", 1, Material.MOSSY_COBBLESTONE, Material.COBBLESTONE, Material.MOSS_BLOCK, 0),
        new Def("Scorched Outpost", 1, Material.BLACKSTONE, Material.POLISHED_BLACKSTONE_BRICKS, Material.CRACKED_POLISHED_BLACKSTONE_BRICKS, 2),
        new Def("Moonlit Shrine", 2, Material.QUARTZ_BLOCK, Material.SMOOTH_QUARTZ, Material.CHISELED_QUARTZ_BLOCK, 2),
        new Def("Sun Shrine", 2, Material.SANDSTONE, Material.CUT_SANDSTONE, Material.CHISELED_SANDSTONE, 1),
        new Def("Blood Altar", 2, Material.NETHER_BRICKS, Material.RED_NETHER_BRICKS, Material.CRIMSON_PLANKS, 2),
        new Def("Frost Shrine", 2, Material.SNOW_BLOCK, Material.PACKED_ICE, Material.WHITE_CONCRETE, 1),
        new Def("Hollow Crypt", 3, Material.STONE_BRICKS, Material.COBBLESTONE, Material.OAK_PLANKS, 1),
        new Def("Skeleton Vault", 3, Material.DEEPSLATE_TILES, Material.DEEPSLATE_BRICKS, Material.COBBLED_DEEPSLATE, 2),
        new Def("Forsaken Tomb", 3, Material.MOSSY_STONE_BRICKS, Material.MOSSY_COBBLESTONE, Material.SPRUCE_PLANKS, 0),
        new Def("Sand Cairn", 4, Material.SANDSTONE, Material.CUT_SANDSTONE, Material.SMOOTH_SANDSTONE, 0),
        new Def("Stone Pyramid", 4, Material.STONE_BRICKS, Material.STONE, Material.COBBLESTONE, 1),
        new Def("Mud Ziggurat", 4, Material.MUD_BRICKS, Material.PACKED_MUD, Material.MUD, 2),
        new Def("Raider Camp", 5, Material.BROWN_WOOL, Material.RED_WOOL, Material.SPRUCE_LOG, 0),
        new Def("Hunter's Camp", 5, Material.GREEN_WOOL, Material.LIME_WOOL, Material.OAK_LOG, 1),
        new Def("Lost Caravan", 5, Material.WHITE_WOOL, Material.YELLOW_WOOL, Material.DARK_OAK_LOG, 2),
        new Def("Cursed Obelisk", 6, Material.BLACKSTONE, Material.POLISHED_BLACKSTONE, Material.CRYING_OBSIDIAN, 2),
        new Def("Whispering Monolith", 6, Material.STONE_BRICKS, Material.CHISELED_STONE_BRICKS, Material.SEA_LANTERN, 1),
        new Def("Wishing Well", 7, Material.COBBLESTONE, Material.MOSSY_COBBLESTONE, Material.OAK_PLANKS, 0),
        new Def("Deep Well", 7, Material.STONE_BRICKS, Material.MOSSY_STONE_BRICKS, Material.DARK_OAK_PLANKS, 1)
    );

    private final LifestealSMP pl;
    private final Random rnd = new Random();
    private final List<int[]> placed = new ArrayList<>();

    public Extras(LifestealSMP pl) {
        this.pl = pl;
        for (String s : pl.data.yaml().getStringList("extras")) {
            String[] p = s.split(";");
            try { placed.add(new int[]{Integer.parseInt(p[0]), Integer.parseInt(p[1])}); } catch (Exception ignored) {}
        }
    }

    @EventHandler
    public void onChunk(ChunkLoadEvent e) {
        FileConfiguration c = pl.getConfig();
        if (!e.isNewChunk() || !c.getBoolean("extras.enabled", true)) return;
        World w = e.getWorld();
        if (!w.getName().equals(c.getString("world", "world"))) return;
        if (rnd.nextDouble() > c.getDouble("extras.chance-per-new-chunk", 0.004)) return;
        int x = e.getChunk().getX() * 16 + 4 + rnd.nextInt(8), z = e.getChunk().getZ() * 16 + 4 + rnd.nextInt(8);
        double minD = c.getDouble("extras.min-distance-between", 160);
        if (Math.hypot(x - w.getSpawnLocation().getX(), z - w.getSpawnLocation().getZ()) < c.getDouble("extras.min-distance-from-spawn", 120)) return;
        for (int[] p : placed) if (Math.hypot(p[0] - x, p[1] - z) < minD) return;
        placed.add(new int[]{x, z});
        Bukkit.getScheduler().runTaskLater(pl, () -> place(w, x, z, null), 60L);
    }

    /** Builds one extra structure at x,z (random type unless forced). Returns the chosen definition or null if no dry spot. */
    public Def place(World w, int x, int z, Def forced) {
        int y = w.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES);
        String t = w.getBlockAt(x, y, z).getType().name();
        if (t.contains("WATER") || t.contains("LAVA") || t.contains("ICE") && forced == null) {
            placed.removeIf(p -> p[0] == x && p[1] == z);
            return null;
        }
        Def d = forced != null ? forced : DEFS.get(rnd.nextInt(DEFS.size()));
        Builder b = new Builder(w, x, y, z);
        b.onChest(blk -> {
            if (blk.getState() instanceof Chest ch) loot(ch.getBlockInventory(), d.tier(), rnd, pl.getConfig());
        });
        shape(d, b);
        List<String> store = new ArrayList<>();
        for (int[] p : placed) store.add(p[0] + ";" + p[1]);
        pl.data.yaml().set("extras", store);
        b.run(pl, () -> {
            if (d.tier() >= 1) {
                Location c = new Location(w, x + 0.5, y + 1, z + 0.5);
                for (int i = 0; i < d.tier() * 2; i++)
                    w.spawnEntity(c.clone().add(rnd.nextInt(5) - 2, 0, rnd.nextInt(5) - 2), rnd.nextBoolean() ? EntityType.ZOMBIE : EntityType.SKELETON);
            }
            pl.data.save();
        });
        pl.getLogger().info("Extra structure '" + d.name() + "' at " + x + " " + y + " " + z);
        return d;
    }

    private void shape(Def d, Builder b) {
        Material a = d.a(), m = d.b(), c = d.c(), air = Material.AIR;
        switch (d.shape()) {
            case 0 -> { // tower
                b.fill(-3, -4, -3, 3, -1, 3, m).fill(-3, 1, -3, 3, 12, 3, air).fill(-2, 0, -2, 2, 0, 2, a);
                b.walls(-2, 1, -2, 2, 8, 2, a).fill(-2, 4, -2, 2, 4, 2, c).set(0, 4, 1, air);
                for (int y = 1; y <= 4; y++) b.face(0, y, 1, Material.LADDER, BlockFace.NORTH);
                b.fill(-2, 8, -2, 2, 8, 2, c);
                for (int sx : new int[]{-2, 2}) for (int sz : new int[]{-2, 2}) b.set(sx, 9, sz, a);
                b.set(0, 1, -2, air).set(0, 2, -2, air).set(2, 6, 0, air).set(-2, 6, 0, air);
                b.chest(1, 1, -1).chest(-1, 5, -1);
                if (d.tier() >= 1) b.chest(0, 9, 0);
            }
            case 1 -> { // ruin
                b.fill(-7, -3, -7, 7, -1, 7, m).fill(-7, 1, -7, 7, 7, 7, air);
                for (int x = -5; x <= 5; x++) for (int z = -5; z <= 5; z++) if (rnd.nextDouble() < 0.75) b.set(x, 0, z, rnd.nextBoolean() ? a : m);
                for (int i = 0; i < 80; i++) {
                    double ang = i * Math.PI * 2 / 80;
                    int x = (int) Math.round(Math.cos(ang) * 6), z = (int) Math.round(Math.sin(ang) * 6);
                    int h = rnd.nextInt(4);
                    if (h > 0) b.fill(x, 1, z, x, h, z, rnd.nextBoolean() ? a : m);
                }
                for (int sx : new int[]{-3, 3}) for (int sz : new int[]{-3, 3}) b.fill(sx, 1, sz, sx, 3 + rnd.nextInt(3), sz, a);
                b.set(0, 0, 0, c).chest(0, 1, 0);
                if (d.tier() >= 1) b.set(4, 0, -3, a).chest(4, 1, -3);
            }
            case 2 -> { // shrine
                b.fill(-5, -4, -5, 5, -1, 5, a).fill(-5, 1, -5, 5, 9, 5, air);
                b.fill(-4, 0, -4, 4, 0, 4, a).fill(-3, 1, -3, 3, 1, 3, a).fill(-2, 2, -2, 2, 2, 2, m);
                for (int sx : new int[]{-2, 2}) for (int sz : new int[]{-2, 2}) b.fill(sx, 3, sz, sx, 6, sz, c);
                b.fill(-3, 7, -3, 3, 7, 3, c).set(0, 6, 0, Material.GLOWSTONE).chest(0, 3, 0);
            }
            case 3 -> { // crypt (underground)
                b.fill(0, 1, 0, 0, 2, 0, a).set(-1, 2, 0, a).set(1, 2, 0, a);
                b.hollow(-4, -9, -4, 4, -4, 3, a).fill(-3, -8, -3, 3, -5, 2, air);
                b.fill(0, -4, 2, 0, 1, 2, air).fill(0, -4, 3, 0, 1, 3, a);
                for (int y = -8; y <= 1; y++) b.face(0, y, 2, Material.LADDER, BlockFace.NORTH);
                b.set(0, -8, 0, Material.SOUL_LANTERN).set(-2, -7, -3, Material.COBWEB).set(3, -5, 1, Material.COBWEB);
                b.chest(-3, -8, -3).chest(3, -8, -3);
                if (d.tier() >= 1) b.chest(3, -8, 1);
            }
            case 4 -> { // pyramid
                b.fill(-7, -3, -7, 7, -1, 7, m).fill(-7, 1, -7, 7, 9, 7, air).fill(-6, 0, -6, 6, 0, 6, a);
                for (int l = 0; l <= 6; l++) { int h = 6 - l; b.fill(-h, 1 + l, -h, h, 1 + l, h, l % 2 == 0 ? a : m); }
                b.fill(0, 1, -6, 0, 2, -3, air).fill(-1, 1, -2, 1, 2, 2, air).set(1, 1, 2, Material.LANTERN);
                b.chest(0, 1, 1).chest(-1, 1, 2);
            }
            case 5 -> { // camp
                b.fill(-8, 1, -8, 8, 4, 8, air).set(0, 1, 0, Material.CAMPFIRE);
                b.set(2, 1, 0, c).set(-2, 1, 0, c).set(0, 1, 2, c);
                int[][] tents = {{-5, -1}, {5, -1}, {0, 5}};
                for (int[] t : tents)
                    for (int z = 0; z < 4; z++) {
                        b.set(t[0] - 1, 1, t[1] + z, z % 2 == 0 ? a : m).set(t[0] + 1, 1, t[1] + z, z % 2 == 0 ? a : m).set(t[0], 2, t[1] + z, a);
                    }
                b.chest(-5, 1, 1).chest(5, 1, 1);
                if (d.tier() >= 1) b.chest(0, 1, 7);
            }
            case 6 -> { // obelisk
                b.fill(-3, -4, -3, 3, -1, 3, m).fill(-3, 1, -3, 3, 17, 3, air).fill(-2, 0, -2, 2, 0, 2, m);
                for (int y = 1; y <= 14; y++) { int h = y < 3 ? 1 : 0; b.fill(-h, y, -h, h, y, h, a); }
                b.set(0, 15, 0, c).set(3, 1, 0, a).chest(2, 1, 0);
                if (d.tier() >= 2) b.set(-2, 1, 0, m).chest(-2, 1, 1);
            }
            default -> { // well
                b.fill(-4, 1, -4, 4, 6, 4, air).cyl(0, -8, 0, 3, 9, air);
                b.ring(0, -8, 0, 3, 9, a).disc(0, -9, 0, 3, a).ring(0, 1, 0, 3, 1, a);
                for (int y = -8; y <= 1; y++) b.face(0, y, 2, Material.LADDER, BlockFace.NORTH);
                for (int sx : new int[]{-3, 3}) for (int sz : new int[]{-3, 3}) b.fill(sx, 2, sz, sx, 4, sz, c);
                b.fill(-3, 5, -3, 3, 5, 3, c).set(0, 4, 0, Material.GLOWSTONE);
                b.chest(0, -8, -1);
                if (d.tier() >= 1) b.chest(-1, -8, 0);
            }
        }
    }

    /** Loot is intentionally modest. Hearts / strength / revive are rare and scale with tier. No netherite, no full gear. */
    public static void loot(Inventory inv, int tier, Random r, FileConfiguration cfg) {
        tier = Math.max(0, Math.min(2, tier));
        List<Integer> slots = new ArrayList<>();
        for (int i = 0; i < inv.getSize(); i++) slots.add(i);
        Collections.shuffle(slots, r);
        int idx = 0;
        List<ItemStack> items = new ArrayList<>();
        Material[] common = {Material.BREAD, Material.ARROW, Material.COAL, Material.IRON_INGOT, Material.GOLD_NUGGET,
            Material.STRING, Material.BONE, Material.TORCH, Material.COOKED_BEEF, Material.STICK, Material.LEATHER};
        int rolls = 4 + tier * 2;
        for (int i = 0; i < rolls; i++) items.add(new ItemStack(common[r.nextInt(common.length)], 1 + r.nextInt(i % 3 == 0 ? 8 : 4)));
        if (tier >= 1) {
            if (r.nextDouble() < 0.40) items.add(new ItemStack(Material.EXPERIENCE_BOTTLE, 3 + r.nextInt(6)));
            if (r.nextDouble() < 0.25) items.add(new ItemStack(Material.EMERALD, 1 + r.nextInt(3)));
            if (r.nextDouble() < 0.20) items.add(new ItemStack(Material.GOLDEN_APPLE));
            if (r.nextDouble() < 0.15) items.add(new ItemStack(Material.DIAMOND, 1 + r.nextInt(2)));
            if (r.nextDouble() < 0.12) items.add(new ItemStack(Material.ENDER_PEARL));
            if (r.nextDouble() < 0.10) items.add(new ItemStack(Material.IRON_CHESTPLATE));
        }
        if (tier >= 2) {
            if (r.nextDouble() < 0.35) items.add(new ItemStack(Material.DIAMOND, 1 + r.nextInt(3)));
            if (r.nextDouble() < 0.30) items.add(new ItemStack(Material.GOLDEN_APPLE));
            if (r.nextDouble() < 0.15) items.add(new ItemStack(Material.SHIELD));
            if (r.nextDouble() < 0.10) items.add(new ItemStack(Material.CROSSBOW));
            if (r.nextDouble() < 0.06) items.add(new ItemStack(Material.IRON_SWORD));
        }
        double mult = new double[]{0.6, 1.0, 1.8}[tier];
        if (r.nextDouble() < cfg.getDouble("extras.loot.heart-chance", 0.035) * mult) items.add(Items.create("heart"));
        if (r.nextDouble() < cfg.getDouble("extras.loot.strength-chance", 0.03) * mult) items.add(Items.create("strength_crystal"));
        if (r.nextDouble() < cfg.getDouble("extras.loot.revive-chance", 0.006) * mult) items.add(Items.create("revive"));
        for (ItemStack it : items) {
            if (idx >= slots.size()) break;
            inv.setItem(slots.get(idx++), it);
        }
    }
}
