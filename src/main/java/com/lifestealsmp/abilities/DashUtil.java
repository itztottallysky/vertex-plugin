package com.lifestealsmp.abilities;

import com.lifestealsmp.LifestealSMP;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

/** Moves a player forward in a few quick steps, stopping at walls. */
final class DashUtil {
    private DashUtil() {}

    interface Step { void on(Location from, Location to); }

    static void dash(LifestealSMP pl, Player p, Vector dir, double dist, int ticks, Step step) {
        final Vector d = dir.clone().normalize();
        final double per = dist / ticks;
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (!p.isOnline() || p.isDead() || t++ >= ticks) { cancel(); return; }
                World w = p.getWorld();
                Location from = p.getLocation();
                double allow = per;
                for (double h : new double[]{0.3, 1.5}) {
                    Location start = from.clone().add(0, h, 0);
                    RayTraceResult r = w.rayTraceBlocks(start, d, per + 0.5, FluidCollisionMode.NEVER, true);
                    if (r != null) allow = Math.min(allow, r.getHitPosition().distance(start.toVector()) - 0.5);
                }
                if (allow < 0.15) { cancel(); return; }
                Location to = from.clone().add(d.clone().multiply(allow));
                p.teleport(to);
                p.setFallDistance(0f);
                p.setVelocity(new Vector(0, 0, 0));
                if (step != null) step.on(from, to);
            }
        }.runTaskTimer(pl, 0L, 1L);
    }
}
