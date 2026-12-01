package com.lifestealsmp.dungeon;

import com.lifestealsmp.LifestealSMP;
import com.lifestealsmp.core.DataStore;
import com.lifestealsmp.core.Msg;
import com.lifestealsmp.core.PlayerStore;
import com.lifestealsmp.items.Items;
import com.lifestealsmp.world.Hunts;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.*;

/** Map table -> Hunt Map -> trial shrines (clues + ambush) -> gate -> lair. */
public final class HuntListener implements Listener {
    private static final String[] ARROWS = {"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"};

    private final LifestealSMP pl;
    private final Map<String, String> markers = new HashMap<>();          // block key -> "hunt:P|G|index"
    private final Map<String, Location> pedestal = new HashMap<>(), gate = new HashMap<>();
    private final Map<String, List<Location>> shrines = new HashMap<>();
    private final Map<UUID, Long> gateConfirm = new HashMap<>();

    public HuntListener(LifestealSMP pl) {
        this.pl = pl;
        Bukkit.getScheduler().runTaskTimer(pl, this::compass, 20L, 10L);
    }

    public void reload() {
        markers.clear(); pedestal.clear(); gate.clear(); shrines.clear();
        YamlConfiguration y = pl.data.yaml();
        for (Hunts.Hunt h : Hunts.ALL) {
            String b = "hunts." + h.id();
            Location p = DataStore.dec(y.getString(b + ".pedestal"));
            if (p != null) { pedestal.put(h.id(), p); markers.put(DataStore.enc(p), h.id() + ":P"); }
            List<Location> list = new ArrayList<>();
            int i = 0;
            for (String s : y.getStringList(b + ".waypoints")) {
                Location l = DataStore.dec(s);
                if (l != null) { list.add(l); markers.put(DataStore.enc(l), h.id() + ":" + i); }
                i++;
            }
            shrines.put(h.id(), list);
            Location g = DataStore.dec(y.getString(b + ".gate"));
            if (g != null) { gate.put(h.id(), g); markers.put(DataStore.enc(g), h.id() + ":G"); }
        }
    }

    // ------------------------------------------------------------ clicking things
    @EventHandler
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        if (e.getAction() == Action.RIGHT_CLICK_BLOCK) {
            Block b = e.getClickedBlock();
            String key = b == null ? null : markers.get(DataStore.enc(b.getLocation()));
            if (key != null) { e.setCancelled(true); marker(p, key); return; }
        }
        if (e.getAction() == Action.RIGHT_CLICK_AIR || e.getAction() == Action.RIGHT_CLICK_BLOCK) {
            String hid = Items.huntOf(e.getItem());
            if (hid != null) { e.setCancelled(true); clue(p, hid); }
        }
    }

    private void marker(Player p, String key) {
        String[] k = key.split(":");
        Hunts.Hunt h = Hunts.get(k[0]);
        if (h == null) return;
        PlayerStore.PData d = pl.players.get(p.getUniqueId());
        int step = d.step(h.id());
        int n = shrines.getOrDefault(h.id(), List.of()).size();

        if (k[1].equals("P")) {
            if (step >= 0) {
                if (!hasMap(p, h.id())) Items.give(p, Items.huntMap(h.id()));
                Msg.send(p, "<gray>Your hunt is already underway. Hold your map to follow it.");
                clue(p, h.id());
                return;
            }
            long wait = d.huntReadyAt.getOrDefault(h.id(), 0L) - System.currentTimeMillis();
            if (wait > 0) { Msg.send(p, "<red>The map table is dormant. Try again in <yellow>" + (wait / 60000 + 1) + " min</yellow>."); return; }
            d.huntStep.put(h.id(), 0);
            pl.players.markDirty();
            Items.give(p, Items.huntMap(h.id()));
            p.playSound(p.getLocation(), Sound.BLOCK_ENCHANTMENT_TABLE_USE, 1f, 1f);
            Msg.send(p, "<" + h.color() + "><bold>" + h.name() + " Hunt begins!</bold>");
            clue(p, h.id());
        } else if (k[1].equals("G")) {
            if (step < n) { Msg.send(p, "<red>The gate is sealed. Complete the trials first" + (step < 0 ? " (use the map table)." : ".")); return; }
            long now = System.currentTimeMillis();
            Long t = gateConfirm.get(p.getUniqueId());
            if (t == null || now - t > 10_000) {
                gateConfirm.put(p.getUniqueId(), now);
                Msg.send(p, "<red><bold>WARNING:</bold></red> <gray>Beyond lies an army, a boss and a final boss. Dying costs hearts. Everyone within <yellow>"
                    + pl.getConfig().getInt("lair.party-radius", 8) + " blocks</yellow> comes with you. <yellow>Click again within 10s to enter.");
                return;
            }
            gateConfirm.remove(p.getUniqueId());
            int radius = pl.getConfig().getInt("lair.party-radius", 8);
            List<Player> party = new ArrayList<>();
            party.add(p);
            for (Player o : p.getWorld().getPlayers())
                if (o != p && !o.isDead() && o.getGameMode() == GameMode.SURVIVAL && o.getLocation().distance(p.getLocation()) <= radius) party.add(o);
            pl.lairs.start(p, h, party);
        } else {
            int idx = Integer.parseInt(k[1]);
            if (step == idx) {
                d.huntStep.put(h.id(), idx + 1);
                pl.players.markDirty();
                p.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.2f);
                pl.lairs.spawnAmbush(h, p.getLocation(), idx, p);
                Msg.send(p, "<green>Trial " + (idx + 1) + "/" + n + " complete!</green> <gray>Guardians awaken around you...");
                clue(p, h.id());
            } else if (step > idx) {
                Msg.send(p, "<gray>You already cleared this trial.");
            } else {
                Msg.send(p, "<gray>This shrine is dormant. Follow your map in order.");
            }
        }
    }

    private boolean hasMap(Player p, String hid) {
        for (ItemStack it : p.getInventory().getContents()) if (hid.equals(Items.huntOf(it))) return true;
        return false;
    }

    private void clue(Player p, String hid) {
        Hunts.Hunt h = Hunts.get(hid);
        if (h == null) return;
        int step = pl.players.get(p.getUniqueId()).step(hid);
        int n = shrines.getOrDefault(hid, List.of()).size();
        if (step < 0) { Msg.send(p, "<gray>This hunt is not active. Visit the <" + h.color() + ">" + h.name() + "</" + h.color() + "> map table."); return; }
        String where = step < n ? "Trial " + (step + 1) + "/" + n : "The Gate";
        Msg.send(p, "<" + h.color() + ">" + where + ":</" + h.color() + "> <italic><white>" + h.riddles()[Math.min(step, h.riddles().length - 1)]);
    }

    // ------------------------------------------------------------ action-bar compass while holding the map
    private Location target(Hunts.Hunt h, int step) {
        List<Location> s = shrines.getOrDefault(h.id(), List.of());
        if (step < 0) return pedestal.get(h.id());
        return step < s.size() ? s.get(step) : gate.get(h.id());
    }

    private void compass() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            String hid = Items.huntOf(p.getInventory().getItemInMainHand());
            if (hid == null) hid = Items.huntOf(p.getInventory().getItemInOffHand());
            if (hid == null) continue;
            Hunts.Hunt h = Hunts.get(hid);
            if (h == null) continue;
            int step = pl.players.get(p.getUniqueId()).step(hid);
            Location t = target(h, step);
            if (t == null || !t.getWorld().equals(p.getWorld())) continue;
            double dx = t.getX() + 0.5 - p.getX(), dz = t.getZ() + 0.5 - p.getZ();
            double rel = Math.toDegrees(Math.atan2(-dx, dz)) - p.getLocation().getYaw();
            rel = ((rel % 360) + 540) % 360 - 180;
            String arrow = ARROWS[Math.floorMod((int) Math.round(rel / 45.0), 8)];
            int n = shrines.getOrDefault(hid, List.of()).size();
            String label = step < 0 ? "Map Table" : step < n ? "Trial " + (step + 1) + "/" + n : "The Gate";
            p.sendActionBar(Msg.raw("<" + h.color() + "><bold>" + h.name() + "</bold></" + h.color() + "> <gray>| " + label + " <white><bold>" + arrow + " " + (int) Math.hypot(dx, dz) + "m"));
        }
    }
}
