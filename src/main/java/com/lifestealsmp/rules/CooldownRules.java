package com.lifestealsmp.rules;

import com.lifestealsmp.LifestealSMP;
import com.lifestealsmp.core.Msg;
import com.lifestealsmp.core.PlayerStore;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.util.BoundingBox;

/** 21-minute delay (per player) between placing end crystals, and between placing respawn anchors. */
public final class CooldownRules implements Listener {
    private final LifestealSMP pl;

    public CooldownRules(LifestealSMP pl) { this.pl = pl; }

    private boolean blocked(Player p, String key, String what) {
        if (p.hasPermission("lifesteal.bypass.cooldowns")) return false;
        PlayerStore.PData d = pl.players.get(p.getUniqueId());
        long left = d.cooldowns.getOrDefault(key, 0L) - System.currentTimeMillis();
        if (left <= 0) return false;
        long s = left / 1000;
        Msg.send(p, "<red>You can place another " + what + " in <yellow>" + (s / 60) + "m " + (s % 60) + "s</yellow>.");
        return true;
    }

    private void start(Player p, String key, String cfgKey) {
        if (p.hasPermission("lifesteal.bypass.cooldowns")) return;
        long ms = pl.getConfig().getLong(cfgKey, 21) * 60_000L;
        pl.players.get(p.getUniqueId()).cooldowns.put(key, System.currentTimeMillis() + ms);
        pl.players.markDirty();
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCrystal(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getItem() == null || e.getItem().getType() != Material.END_CRYSTAL) return;
        Block b = e.getClickedBlock();
        if (b == null || (b.getType() != Material.OBSIDIAN && b.getType() != Material.BEDROCK)) return;
        Block above = b.getRelative(0, 1, 0);
        if (!above.getType().isAir()) return;
        BoundingBox box = BoundingBox.of(above.getLocation(), above.getLocation().add(1, 2, 1));
        if (!b.getWorld().getNearbyEntities(box, en -> !(en instanceof Item)).isEmpty()) return;   // vanilla would refuse too
        Player p = e.getPlayer();
        if (blocked(p, "end_crystal", "end crystal")) { e.setCancelled(true); return; }
        start(p, "end_crystal", "cooldowns.end-crystal-minutes");
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onAnchor(BlockPlaceEvent e) {
        if (e.getBlockPlaced().getType() != Material.RESPAWN_ANCHOR) return;
        Player p = e.getPlayer();
        if (blocked(p, "respawn_anchor", "respawn anchor")) { e.setCancelled(true); return; }
        start(p, "respawn_anchor", "cooldowns.respawn-anchor-minutes");
    }
}
