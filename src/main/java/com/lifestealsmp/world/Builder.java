package com.lifestealsmp.world;

import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Directional;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Collects block placements (relative to an origin) and places them over several ticks to avoid lag. */
public final class Builder {
    private record Op(int x, int y, int z, BlockData d) {}

    private final World w;
    private final int ox, oy, oz;
    private final List<Op> ops = new ArrayList<>();
    private final List<int[]> chests = new ArrayList<>();
    private Consumer<Block> filler = b -> {};

    public Builder(World w, int ox, int oy, int oz) {
        this.w = w;
        this.ox = ox;
        this.oy = oy;
        this.oz = oz;
    }

    public Builder onChest(Consumer<Block> f) { filler = f; return this; }

    public Builder set(int x, int y, int z, Material m) { return set(x, y, z, m.createBlockData()); }

    public Builder set(int x, int y, int z, BlockData d) {
        ops.add(new Op(ox + x, oy + y, oz + z, d));
        return this;
    }

    public Builder face(int x, int y, int z, Material m, BlockFace f) {
        BlockData d = m.createBlockData();
        if (d instanceof Directional dd) dd.setFacing(f);
        return set(x, y, z, d);
    }

    /** Marks a spot for a loot chest (placed after everything else, needs a block below it). */
    public Builder chest(int x, int y, int z) {
        chests.add(new int[]{ox + x, oy + y, oz + z});
        return this;
    }

    public Builder fill(int x1, int y1, int z1, int x2, int y2, int z2, Material m) {
        BlockData d = m.createBlockData();
        for (int x = Math.min(x1, x2); x <= Math.max(x1, x2); x++)
            for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y++)
                for (int z = Math.min(z1, z2); z <= Math.max(z1, z2); z++)
                    set(x, y, z, d);
        return this;
    }

    /** Four vertical walls only (no floor, no roof). */
    public Builder walls(int x1, int y1, int z1, int x2, int y2, int z2, Material m) {
        int ax = Math.min(x1, x2), bx = Math.max(x1, x2), az = Math.min(z1, z2), bz = Math.max(z1, z2);
        BlockData d = m.createBlockData();
        for (int x = ax; x <= bx; x++)
            for (int z = az; z <= bz; z++)
                if (x == ax || x == bx || z == az || z == bz)
                    for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y++) set(x, y, z, d);
        return this;
    }

    /** Hollow box: walls + floor + roof. */
    public Builder hollow(int x1, int y1, int z1, int x2, int y2, int z2, Material m) {
        int ax = Math.min(x1, x2), bx = Math.max(x1, x2), ay = Math.min(y1, y2), by = Math.max(y1, y2);
        int az = Math.min(z1, z2), bz = Math.max(z1, z2);
        BlockData d = m.createBlockData();
        for (int x = ax; x <= bx; x++)
            for (int y = ay; y <= by; y++)
                for (int z = az; z <= bz; z++)
                    if (x == ax || x == bx || y == ay || y == by || z == az || z == bz) set(x, y, z, d);
        return this;
    }

    public Builder disc(int cx, int y, int cz, int r, Material m) {
        BlockData d = m.createBlockData();
        for (int x = -r; x <= r; x++)
            for (int z = -r; z <= r; z++)
                if (Math.sqrt(x * x + z * z) <= r + 0.5) set(cx + x, y, cz + z, d);
        return this;
    }

    public Builder cyl(int cx, int y, int cz, int r, int h, Material m) {
        for (int i = 0; i < h; i++) disc(cx, y + i, cz, r, m);
        return this;
    }

    /** Hollow round wall, about 1.5 blocks thick so mobs can't slip through diagonals. */
    public Builder ring(int cx, int y, int cz, int r, int h, Material m) {
        BlockData d = m.createBlockData();
        for (int x = -r - 1; x <= r + 1; x++)
            for (int z = -r - 1; z <= r + 1; z++) {
                double dist = Math.sqrt(x * x + z * z);
                if (dist <= r + 0.5 && dist > r - 1)
                    for (int i = 0; i < h; i++) set(cx + x, y + i, cz + z, d);
            }
        return this;
    }

    public Builder dome(int cx, int y, int cz, int r, Material m) {
        BlockData d = m.createBlockData();
        for (int x = -r; x <= r; x++)
            for (int yy = 0; yy <= r; yy++)
                for (int z = -r; z <= r; z++) {
                    double dist = Math.sqrt(x * x + yy * yy + z * z);
                    if (dist <= r + 0.5 && dist > r - 1) set(cx + x, y + yy, cz + z, d);
                }
        return this;
    }

    public int size() { return ops.size(); }

    public void run(Plugin pl, Runnable done) {
        final int perTick = pl.getConfig().getInt("build.ops-per-tick", 5000);
        final long budget = pl.getConfig().getLong("build.ms-per-tick", 20) * 1_000_000L;
        new BukkitRunnable() {
            int i = 0;

            @Override
            public void run() {
                long end = System.nanoTime() + budget;
                int n = 0;
                while (i < ops.size() && n < perTick) {
                    Op o = ops.get(i++);
                    n++;
                    if (o.y() < w.getMinHeight() || o.y() >= w.getMaxHeight()) continue;
                    w.getBlockAt(o.x(), o.y(), o.z()).setBlockData(o.d(), false);
                    if ((n & 63) == 0 && System.nanoTime() > end) break;
                }
                if (i >= ops.size()) {
                    cancel();
                    for (int[] c : chests) {
                        Block b = w.getBlockAt(c[0], c[1], c[2]);
                        b.setType(Material.CHEST, false);
                        filler.accept(b);
                    }
                    if (done != null) done.run();
                }
            }
        }.runTaskTimer(pl, 1L, 1L);
    }

    /** Runs builders one after another. */
    public static void runAll(Plugin pl, List<Builder> list, Runnable done) {
        if (list.isEmpty()) {
            if (done != null) done.run();
            return;
        }
        list.get(0).run(pl, () -> runAll(pl, list.subList(1, list.size()), done));
    }
}
