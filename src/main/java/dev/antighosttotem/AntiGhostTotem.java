package dev.antighosttotem;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class AntiGhostTotem extends JavaPlugin implements Listener {

    private final Map<UUID, Long> lastDamage = new HashMap<>();
    private long combatMillis;
    private boolean enforceConsumption;
    private List<Integer> popResyncTicks;

    // Pop grace window: player UUID -> server tick until which lethal damage is blocked
    private final Map<UUID, Integer> protectedUntil = new HashMap<>();
    private int graceBaseTicks;
    private boolean pingCompensation;
    private int graceMaxTicks;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        combatMillis = getConfig().getLong("combat-seconds", 5) * 1000L;
        enforceConsumption = getConfig().getBoolean("enforce-totem-consumption", true);
        popResyncTicks = getConfig().getIntegerList("post-pop-resync-ticks");
        graceBaseTicks = getConfig().getInt("pop-grace-ticks", 4);
        pingCompensation = getConfig().getBoolean("pop-grace-ping-compensation", true);
        graceMaxTicks = getConfig().getInt("pop-grace-max-ticks", 10);
        long interval = Math.max(1, getConfig().getLong("resync-interval-ticks", 2));

        Bukkit.getPluginManager().registerEvents(this, this);

        // Keep client and server inventories in agreement while players are fighting.
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            long now = System.currentTimeMillis();
            lastDamage.entrySet().removeIf(e -> now - e.getValue() > combatMillis);
            for (UUID id : lastDamage.keySet()) {
                Player p = Bukkit.getPlayer(id);
                if (p != null && p.isOnline() && !p.isDead()) {
                    p.updateInventory();
                }
            }
        }, interval, interval);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p) {
            lastDamage.put(p.getUniqueId(), System.currentTimeMillis());
            // Push the authoritative state to the client right as damage lands.
            p.updateInventory();
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onResurrect(EntityResurrectEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;

        EquipmentSlot slot = e.getHand();
        int before = -1;
        if (slot != null) {
            ItemStack held = p.getInventory().getItem(slot);
            if (held != null && held.getType() == Material.TOTEM_OF_UNDYING) {
                before = held.getAmount();
            }
        }
        final int countBefore = before;

        // Open the grace window: block lethal hits while the re-equip packet is in flight.
        if (graceBaseTicks > 0) {
            int ticks = graceBaseTicks;
            if (pingCompensation) {
                ticks += p.getPing() / 50;
            }
            ticks = Math.min(ticks, graceMaxTicks);
            protectedUntil.put(p.getUniqueId(), Bukkit.getCurrentTick() + ticks);
        }

        if (enforceConsumption && slot != null && countBefore > 0) {
            // The server consumes the totem right after this event. Verify that happened.
            Bukkit.getScheduler().runTask(this, () -> {
                if (!p.isOnline()) return;
                ItemStack now = p.getInventory().getItem(slot);
                if (now != null && now.getType() == Material.TOTEM_OF_UNDYING
                        && now.getAmount() >= countBefore) {
                    if (countBefore <= 1) {
                        p.getInventory().setItem(slot, null);
                    } else {
                        now.setAmount(countBefore - 1);
                    }
                    getLogger().warning("Totem was not consumed for " + p.getName()
                            + " - removed it manually.");
                }
                p.updateInventory();
            });
        }

        for (int ticks : popResyncTicks) {
            Bukkit.getScheduler().runTaskLater(this, () -> {
                if (p.isOnline()) p.updateInventory();
            }, Math.max(1, ticks));
        }
    }

    // Runs before the MONITOR tracker above; cancels lethal damage inside the grace window.
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onLethalDuringGrace(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        Integer until = protectedUntil.get(p.getUniqueId());
        if (until == null) return;
        if (Bukkit.getCurrentTick() > until) {
            protectedUntil.remove(p.getUniqueId());
            return;
        }
        if (p.getHealth() - e.getFinalDamage() <= 0) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        lastDamage.remove(e.getPlayer().getUniqueId());
        protectedUntil.remove(e.getPlayer().getUniqueId());
    }
}
