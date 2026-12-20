package me.cruguard;

import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayDeque;
import java.util.Date;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class CruGuard extends JavaPlugin implements Listener {
    private final Map<UUID, Integer> flags = new HashMap<>();
    private final Map<UUID, Integer> hoverTicks = new HashMap<>();
    private final Map<UUID, Deque<Long>> attacks = new HashMap<>();
    private final Map<UUID, Location> lastLocations = new HashMap<>();
    private BukkitTask movementTask;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        Bukkit.getPluginManager().registerEvents(this, this);
        for (Player player : Bukkit.getOnlinePlayers()) {
            lastLocations.put(player.getUniqueId(), player.getLocation().clone());
        }
        movementTask = Bukkit.getScheduler().runTaskTimer(this, this::checkMovement, 1L, 1L);
        getLogger().info("CruGuard enabled. Automatic punishment duration: 3 days.");
    }

    @Override
    public void onDisable() {
        if (movementTask != null) movementTask.cancel();
        flags.clear();
        hoverTicks.clear();
        attacks.clear();
        lastLocations.clear();
    }

    private void checkMovement() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            Location now = player.getLocation();
            Location before = lastLocations.put(id, now.clone());
            if (before == null || player.hasPermission("cruguard.bypass") ||
                    player.isInsideVehicle() || player.isFlying() || player.getAllowFlight() ||
                    player.isGliding() || player.isSwimming() || player.isClimbing() ||
                    player.isDead()) {
                hoverTicks.remove(id);
                continue;
            }

            double dx = now.getX() - before.getX();
            double dz = now.getZ() - before.getZ();
            double horizontal = Math.sqrt(dx * dx + dz * dz);

            if (getConfig().getBoolean("detection.speed.enabled", true)) {
                double limit = getConfig().getDouble("detection.speed.max-blocks-per-tick", 0.82);
                // A generous threshold avoids ordinary sprinting and most minor lag spikes.
                if (horizontal > limit && !player.isOnGround()) {
                    flag(player, "Speed");
                }
            }

            if (getConfig().getBoolean("detection.fly.enabled", true)) {
                boolean exemptEffect = player.hasPotionEffect(org.bukkit.potion.PotionEffectType.LEVITATION)
                        || player.hasPotionEffect(org.bukkit.potion.PotionEffectType.SLOW_FALLING)
                        || player.hasPotionEffect(org.bukkit.potion.PotionEffectType.JUMP_BOOST);
                double dy = now.getY() - before.getY();
                if (!player.isOnGround() && !exemptEffect && Math.abs(dy) <
                        getConfig().getDouble("detection.fly.vertical-change-threshold", 0.025)) {
                    int ticks = hoverTicks.merge(id, 1, Integer::sum);
                    if (ticks == getConfig().getInt("detection.fly.hover-ticks", 28)) {
                        flag(player, "Fly/Hover");
                    }
                } else {
                    hoverTicks.remove(id);
                }
            }
        }
    }

    @EventHandler
    public void onMove(PlayerMoveEvent event) {
        if (event.getTo() == null) return;
        if (!event.getFrom().getWorld().equals(event.getTo().getWorld())) {
            lastLocations.put(event.getPlayer().getUniqueId(), event.getTo().clone());
        }
    }

    @EventHandler
    public void onAttack(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player player)) return;
        if (player.hasPermission("cruguard.bypass") ||
                !getConfig().getBoolean("detection.combat.enabled", true)) return;

        Entity target = event.getEntity();
        double reach = player.getEyeLocation().distance(target.getLocation());
        double maxReach = getConfig().getDouble("detection.combat.max-reach", 4.15);
        if (reach > maxReach) flag(player, "Reach");

        long now = System.currentTimeMillis();
        Deque<Long> times = attacks.computeIfAbsent(player.getUniqueId(), k -> new ArrayDeque<>());
        times.addLast(now);
        while (!times.isEmpty() && now - times.peekFirst() > 1000L) times.removeFirst();
        int maximum = getConfig().getInt("detection.combat.max-attacks-per-second", 22);
        if (times.size() > maximum) flag(player, "AutoClicker");
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        lastLocations.put(player.getUniqueId(), player.getLocation().clone());
        // Persistent Bukkit name ban expiry is enforced by the server itself.
        if (Bukkit.getBanList(BanList.Type.NAME).isBanned(player.getName())) {
            var entry = Bukkit.getBanList(BanList.Type.NAME).getBanEntry(player.getName());
            if (entry != null && entry.getExpiration() != null &&
                    entry.getExpiration().before(new Date())) {
                Bukkit.getBanList(BanList.Type.NAME).pardon(player.getName());
            }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        flags.remove(id);
        hoverTicks.remove(id);
        attacks.remove(id);
        lastLocations.remove(id);
    }

    private void flag(Player player, String check) {
        UUID id = player.getUniqueId();
        int count = flags.merge(id, 1, Integer::sum);
        String alert = color(getConfig().getString("messages.alert",
                "&c%player% &7flagged for &f%check% &8(&c%flags%&8)"))
                .replace("%player%", player.getName())
                .replace("%check%", check)
                .replace("%flags%", String.valueOf(count));

        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online.hasPermission("cruguard.admin")) online.sendMessage(alert);
        }
        getLogger().warning(player.getName() + " flagged: " + check + " (" + count + ")");

        if (count >= Math.max(1, getConfig().getInt("detection.flags-to-ban", 3))) {
            ban(player, check);
        }
    }

    private void ban(Player player, String check) {
        long seconds = getConfig().getLong("punishment.duration-seconds", 259200L);
        Date expiry = new Date(System.currentTimeMillis() + seconds * 1000L);
        String reason = getConfig().getString("punishment.reason", "Unfair Advantage") +
                " (" + check + ")";
        Bukkit.getBanList(BanList.Type.NAME).addBan(player.getName(), reason, expiry, "CruGuard");

        String kick = color(getConfig().getString("punishment.kick-message",
                "&cCruGuard AntiCheat\\n&fYou have been banned for 3 days."))
                .replace("%reason%", reason);
        Bukkit.broadcastMessage(color(getConfig().getString("messages.ban-broadcast",
                "&c%player% &7was banned by CruGuard. &8Reason: &f%reason%"))
                .replace("%player%", player.getName()).replace("%reason%", reason));
        player.kickPlayer(kick);
        flags.remove(player.getUniqueId());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!command.getName().equalsIgnoreCase("cruguard")) return false;
        if (!sender.hasPermission("cruguard.admin")) {
            sender.sendMessage(color("&cYou do not have permission."));
            return true;
        }
        if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
            reloadConfig();
            sender.sendMessage(color(getConfig().getString("messages.prefix", "") +
                    getConfig().getString("messages.reload", "&aReloaded.")));
            return true;
        }
        sender.sendMessage(color("&cUsage: /cruguard reload"));
        return true;
    }

    private String color(String input) {
        return ChatColor.translateAlternateColorCodes('&', input == null ? "" : input);
    }
}
