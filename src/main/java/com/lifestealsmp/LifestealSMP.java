package com.lifestealsmp;

import com.lifestealsmp.abilities.AbilityManager;
import com.lifestealsmp.abilities.BoostManager;
import com.lifestealsmp.core.DataStore;
import com.lifestealsmp.core.LifeListener;
import com.lifestealsmp.core.Msg;
import com.lifestealsmp.core.PlayerStore;
import com.lifestealsmp.dungeon.HuntListener;
import com.lifestealsmp.dungeon.LairManager;
import com.lifestealsmp.items.Items;
import com.lifestealsmp.potions.PotionListener;
import com.lifestealsmp.rules.CooldownRules;
import com.lifestealsmp.rules.EnchantRules;
import com.lifestealsmp.rules.ExplosiveBuffs;
import com.lifestealsmp.rules.TntCartRules;
import com.lifestealsmp.world.Extras;
import com.lifestealsmp.world.Hunts;
import com.lifestealsmp.world.MainStructures;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

public final class LifestealSMP extends JavaPlugin implements CommandExecutor, TabCompleter {
    public PlayerStore players;
    public DataStore data;
    public LifeListener life;
    public LairManager lairs;
    public HuntListener hunts;
    public Extras extras;
    public BoostManager boosts;
    public AbilityManager abilities;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        Items.init(this);
        players = new PlayerStore(this);
        data = new DataStore(this);
        life = new LifeListener(this);
        lairs = new LairManager(this);
        hunts = new HuntListener(this);
        extras = new Extras(this);
        boosts = new BoostManager(this);
        abilities = new AbilityManager(this);
        var pm = getServer().getPluginManager();
        pm.registerEvents(life, this);
        pm.registerEvents(lairs, this);
        pm.registerEvents(hunts, this);
        pm.registerEvents(extras, this);
        pm.registerEvents(boosts, this);
        pm.registerEvents(abilities, this);
        pm.registerEvents(new PotionListener(this), this);
        pm.registerEvents(new EnchantRules(this), this);
        pm.registerEvents(new CooldownRules(this), this);
        pm.registerEvents(new TntCartRules(this), this);
        pm.registerEvents(new ExplosiveBuffs(this), this);
        getCommand("lifesteal").setExecutor(this);
        getCommand("lifesteal").setTabCompleter(this);
        getCommand("withdraw").setExecutor(this);
        registerRecipes();

        Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) life.applyStrength(p);
            players.saveIfDirty();
        }, 100L, 100L);

        Bukkit.getScheduler().runTask(this, () -> {
            lairs.init();
            hunts.reload();
            if (getConfig().getBoolean("auto-setup", true) && !data.yaml().getBoolean("setup-done"))
                MainStructures.setup(this, null);
        });
    }

    @Override
    public void onDisable() {
        if (lairs != null) lairs.shutdown();
        if (players != null) players.save();
        if (data != null) data.save();
    }

    private void registerRecipes() {
        for (String id : List.of("heart", "revive")) {
            String base = "lifesteal.recipes." + id;
            if (!getConfig().getBoolean(base + ".enabled", true)) continue;
            try {
                ShapedRecipe r = new ShapedRecipe(new NamespacedKey(this, "recipe_" + id), Items.create(id));
                r.shape(getConfig().getStringList(base + ".shape").toArray(new String[0]));
                ConfigurationSection ing = getConfig().getConfigurationSection(base + ".ingredients");
                for (String k : ing.getKeys(false)) r.setIngredient(k.charAt(0), Material.matchMaterial(ing.getString(k)));
                Bukkit.addRecipe(r);
            } catch (Exception ex) {
                getLogger().warning("Could not register recipe '" + id + "': " + ex.getMessage());
            }
        }
    }

    // ================================================================ commands
    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        if (cmd.getName().equalsIgnoreCase("withdraw")) return withdraw(s, a);
        if (a.length == 0 || a[0].equalsIgnoreCase("help")) {
            Msg.send(s, "<yellow>/ls info</yellow> <gray>hearts & strength</gray>  <yellow>/ls structures</yellow> <gray>where the 4 hunts start</gray>");
            Msg.send(s, "<yellow>/withdraw [n]</yellow> <gray>turn hearts into items</gray>  <yellow>/ls revive <player></yellow>");
            if (s.hasPermission("lifesteal.admin"))
                Msg.send(s, "<red>Admin:</red> <gray>setup [force], give <p> <item> [n], hearts <p> <n>, strength <p> <n>, extra [i], shuffle, weapons, lair reset <hunt>, tp <hunt> <pedestal|gate|lair>");
            return true;
        }
        switch (a[0].toLowerCase()) {
            case "info" -> {
                if (!(s instanceof Player p)) return true;
                PlayerStore.PData d = players.get(p.getUniqueId());
                Msg.send(s, "<red>Hearts:</red> " + d.hearts + "/" + getConfig().getInt("lifesteal.max-hearts", 20)
                    + "  <gold>Strength:</gold> " + (d.strength > 0 ? "+" : "") + d.strength + " <gray>(min " + life.minStrength() + ", max +" + life.maxStrength() + ")");
            }
            case "structures" -> structures(s);
            case "revive" -> revive(s, a);
            default -> {
                if (!s.hasPermission("lifesteal.admin")) { Msg.send(s, "<red>No permission."); return true; }
                admin(s, a);
            }
        }
        return true;
    }

    private boolean withdraw(CommandSender s, String[] a) {
        if (!(s instanceof Player p)) return true;
        int n = 1;
        if (a.length > 0) {
            try { n = Integer.parseInt(a[0]); } catch (NumberFormatException e) { Msg.send(p, "<red>Use /withdraw <amount>"); return true; }
        }
        PlayerStore.PData d = players.get(p.getUniqueId());
        int min = getConfig().getInt("lifesteal.min-hearts-withdraw", 1);
        if (n < 1 || n > 64) { Msg.send(p, "<red>Amount must be 1-64."); return true; }
        if (lairs.inLair(p)) { Msg.send(p, "<red>You cannot withdraw hearts inside a lair."); return true; }
        if (d.hearts - n < min) { Msg.send(p, "<red>You must keep at least " + min + " heart(s)."); return true; }
        d.hearts -= n;
        life.applyHearts(p);
        players.markDirty();
        ItemStack it = Items.create("heart");
        it.setAmount(n);
        Items.give(p, it);
        Msg.send(p, "<red>Withdrew " + n + " heart(s).</red> <gray>You now have " + d.hearts + ".");
        return true;
    }

    private void revive(CommandSender s, String[] a) {
        if (!(s instanceof Player p)) return;
        if (a.length < 2) { Msg.send(p, "<red>Use /ls revive <player>"); return; }
        UUID id = players.findByName(a[1]);
        if (id == null) { Msg.send(p, "<red>No record of a player named " + Msg.esc(a[1]) + "."); return; }
        PlayerStore.PData d = players.get(id);
        if (!d.eliminated) { Msg.send(p, "<red>That player is not eliminated."); return; }
        ItemStack hand = p.getInventory().getItemInMainHand();
        if ("revive".equals(Items.id(hand))) hand.setAmount(hand.getAmount() - 1);
        else if (!p.hasPermission("lifesteal.admin")) { Msg.send(p, "<red>Hold a Revive Crystal in your main hand."); return; }
        d.eliminated = false;
        d.hearts = getConfig().getInt("lifesteal.revive-hearts", 4);
        players.markDirty();
        Bukkit.broadcast(Msg.raw(Msg.PREFIX + "<green>" + Msg.esc(d.name) + "</green> <gray>was revived by " + Msg.esc(p.getName()) + "!"));
    }

    private void structures(CommandSender s) {
        if (!getConfig().getBoolean("hunt.reveal-coordinates", true)) { Msg.send(s, "<gray>The structures must be discovered by exploring."); return; }
        for (Hunts.Hunt h : Hunts.ALL) {
            Location l = DataStore.dec(data.yaml().getString("hunts." + h.id() + ".pedestal"));
            String where = l == null ? "not built yet" : "~" + (Math.round(l.getX() / 50) * 50) + ", ~" + (Math.round(l.getZ() / 50) * 50);
            Msg.send(s, "<" + h.color() + ">" + h.name() + "</" + h.color() + "> <gray>" + where);
        }
    }

    private void admin(CommandSender s, String[] a) {
        switch (a[0].toLowerCase()) {
            case "setup" -> {
                if (data.yaml().getBoolean("setup-done") && !(a.length > 1 && a[1].equalsIgnoreCase("force"))) {
                    Msg.send(s, "<red>Already set up. Use <yellow>/ls setup force</yellow> to build a new set (old ones stay in the world).");
                    return;
                }
                MainStructures.setup(this, s);
            }
            case "give" -> {
                if (a.length < 3) { Msg.send(s, "<red>/ls give <player> <item> [n]  items: " + String.join(", ", Items.IDS) + ", map_<hunt>"); return; }
                Player t = Bukkit.getPlayerExact(a[1]);
                ItemStack it = Items.create(a[2].toLowerCase());
                if (t == null || it == null) { Msg.send(s, "<red>Unknown player or item."); return; }
                if (a.length > 3) try { it.setAmount(Math.max(1, Math.min(64, Integer.parseInt(a[3])))); } catch (NumberFormatException ignored) {}
                Items.give(t, it);
                Msg.send(s, "<green>Given.");
            }
            case "hearts", "strength" -> {
                if (a.length < 3) { Msg.send(s, "<red>/ls " + a[0] + " <player> <number>"); return; }
                UUID id = players.findByName(a[1]);
                if (id == null) { Msg.send(s, "<red>Unknown player."); return; }
                int v;
                try { v = Integer.parseInt(a[2]); } catch (NumberFormatException e) { Msg.send(s, "<red>Not a number."); return; }
                PlayerStore.PData d = players.get(id);
                if (a[0].equalsIgnoreCase("hearts")) { d.hearts = Math.max(0, Math.min(getConfig().getInt("lifesteal.max-hearts", 20), v)); if (d.hearts > 0) d.eliminated = false; }
                else d.strength = Math.max(life.minStrength(), Math.min(life.maxStrength(), v));
                players.markDirty();
                Player online = Bukkit.getPlayer(id);
                if (online != null) life.applyAll(online);
                Msg.send(s, "<green>Updated.");
            }
            case "extra" -> {
                if (!(s instanceof Player p)) return;
                Extras.Def forced = null;
                if (a.length > 1) try { forced = Extras.DEFS.get(Integer.parseInt(a[1]) % Extras.DEFS.size()); } catch (NumberFormatException ignored) {}
                Extras.Def d = extras.place(p.getWorld(), p.getLocation().getBlockX() + 8, p.getLocation().getBlockZ() + 8, forced);
                Msg.send(s, d == null ? "<red>Not dry land there." : "<green>Building <yellow>" + d.name());
            }
            case "lair" -> {
                if (a.length > 2 && a[1].equalsIgnoreCase("reset")) { lairs.reset(a[2]); Msg.send(s, "<green>Lair reset."); }
            }
            case "tp" -> {
                if (!(s instanceof Player p) || a.length < 3) { Msg.send(s, "<red>/ls tp <hunt> <pedestal|gate|lair>"); return; }
                Location l = switch (a[2].toLowerCase()) {
                    case "gate" -> DataStore.dec(data.yaml().getString("hunts." + a[1] + ".gate"));
                    case "lair" -> lairs.spawnOf(a[1]);
                    default -> DataStore.dec(data.yaml().getString("hunts." + a[1] + ".pedestal"));
                };
                if (l == null) { Msg.send(s, "<red>Unknown hunt or not built."); return; }
                p.teleport(l.clone().add(0.5, 1, 2.5));
            }
            case "shuffle" -> {
                List<String> ids = new ArrayList<>(List.of("emberfang", "voidstalker", "aegis", "gem"));
                Collections.shuffle(ids);
                int i = 0;
                for (Hunts.Hunt h : Hunts.ALL) data.yaml().set("lair-weapons." + h.id(), ids.get(i++));
                data.save();
                weaponsList(s);
            }
            case "weapons" -> weaponsList(s);
            default -> Msg.send(s, "<red>Unknown subcommand. Try /ls help");
        }
    }

    /** Which weapon each lair drops: data.yml (set by /ls shuffle) overrides config.yml, which overrides the built-in default. */
    public String weaponFor(Hunts.Hunt h) {
        return data.yaml().getString("lair-weapons." + h.id(), getConfig().getString("lair-weapons." + h.id(), h.weapon()));
    }

    private void weaponsList(CommandSender s) {
        for (Hunts.Hunt h : Hunts.ALL)
            Msg.send(s, "<yellow>" + h.name() + "</yellow> <gray>drops <white>" + AbilityManager.WEAPON_NAMES.getOrDefault(weaponFor(h), weaponFor(h)));
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String l, String[] a) {
        List<String> out = new ArrayList<>();
        if (a.length == 1) {
            out.addAll(List.of("help", "info", "structures", "revive"));
            if (s.hasPermission("lifesteal.admin")) out.addAll(List.of("setup", "give", "hearts", "strength", "extra", "shuffle", "weapons", "lair", "tp"));
        } else if (a.length == 3 && a[0].equalsIgnoreCase("give")) {
            out.addAll(Items.IDS);
            for (Hunts.Hunt h : Hunts.ALL) out.add("map_" + h.id());
        } else if (a.length == 2 && (a[0].equalsIgnoreCase("tp") || a[0].equalsIgnoreCase("lair"))) {
            for (Hunts.Hunt h : Hunts.ALL) out.add(h.id());
        } else if (a.length == 2) {
            for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        }
        String pre = a[a.length - 1].toLowerCase();
        out.removeIf(x -> !x.toLowerCase().startsWith(pre));
        return out;
    }
}
