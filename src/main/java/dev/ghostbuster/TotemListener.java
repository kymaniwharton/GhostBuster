package dev.ghostbuster;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.EntityEffect;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public class TotemListener implements Listener {

    private final Ghostbuster plugin;

    /**
     * Players currently in a death-hold window.
     * The HoldData stores the scheduled task so we can cancel it early if the
     * totem fires before the window expires.
     */
    private final Map<UUID, HoldData> heldDeaths = new ConcurrentHashMap<>();

    public TotemListener(Ghostbuster plugin) {
        this.plugin = plugin;
    }

    // -------------------------------------------------------------------------
    // 1. Intercept fatal damage
    // -------------------------------------------------------------------------

    /**
     * HIGHEST priority — we see this before Paper's death processing.
     *
     * Low-ping players  (< 50 ms): delayTicks == 0 → we return immediately, vanilla handles it.
     * High-ping players (≥ 50 ms): if the player has NO totem yet (they're mid-swap), we cancel
     *   the event and poll every tick until either a totem appears in hand or the window expires.
     *   If they already have a totem, vanilla's EntityResurrectEvent handles it fine — we skip.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFatalDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;

        // Would this damage kill the player?
        if (player.getHealth() - event.getFinalDamage() > 0) return;

        int ping       = player.getPing();
        int delayTicks = plugin.getGhostbusterConfig().getDelayTicks(ping);

        // Low-ping path — never ghost, zero overhead.
        if (delayTicks == 0) return;

        UUID uuid = player.getUniqueId();

        // Don't stack holds.
        if (heldDeaths.containsKey(uuid)) return;

        // Player already has a totem in hand right now — vanilla's EntityResurrectEvent
        // will fire naturally. No need to interfere.
        if (hasTotem(player)) return;

        // Player has no totem yet but might swap one in during the hold window.
        event.setCancelled(true);

        double damage = event.getFinalDamage();

        // Poll every tick for a totem swap, up to delayTicks.
        BukkitTask task = new BukkitRunnable() {
            int ticksWaited = 0;

            @Override
            public void run() {
                Player target = plugin.getServer().getPlayer(uuid);

                // Player logged off — clean up silently.
                if (target == null || !target.isOnline()) {
                    heldDeaths.remove(uuid);
                    cancel();
                    return;
                }

                ticksWaited++;

                // Did the player swap a totem into hand during the hold window?
                if (hasTotem(target)) {
                    heldDeaths.remove(uuid);
                    cancel();
                    triggerTotemSave(target);
                    return;
                }

                // Hold window expired with no totem — kill the player normally.
                if (ticksWaited >= delayTicks) {
                    heldDeaths.remove(uuid);
                    cancel();
                    target.damage(damage);
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);

        heldDeaths.put(uuid, new HoldData(damage, task));
    }

    // -------------------------------------------------------------------------
    // 2. If vanilla's own totem logic fires (player already had totem in hand),
    //    just clear any stale hold entry — nothing else needed.
    // -------------------------------------------------------------------------

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onResurrect(EntityResurrectEvent event) {
        if (!(event.getEntity() instanceof Player player)) return;
        HoldData held = heldDeaths.remove(player.getUniqueId());
        if (held != null) held.task().cancel();
    }

    // -------------------------------------------------------------------------
    // Totem save — manually replicate vanilla totem behaviour + our message
    // -------------------------------------------------------------------------

    /**
     * Called when we catch a totem swap inside the hold window.
     * Vanilla would have done this automatically if the packet arrived in time;
     * we do it manually since we cancelled the original damage event.
     */
    private void triggerTotemSave(Player player) {
        // 1. Consume the totem from whichever hand holds it.
        consumeTotem(player);

        // 2. Set health to 1 (vanilla totem behaviour).
        player.setHealth(1.0);

        // 3. Apply vanilla totem effects:
        //    Regeneration II (45s), Absorption II (5s), Fire Resistance I (40s).
        player.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION,   900, 1, false, true, true));
        player.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION,     100, 1, false, true, true));
        player.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, 800, 0, false, true, true));

        // 4. Play vanilla totem sound.
        player.playSound(player.getLocation(), Sound.ITEM_TOTEM_USE, 1.0f, 1.0f);

        // 5. Trigger the totem particle animation client-side.
        //    EntityEffect.TOTEM_RESURRECT sends the 0x22 Entity Event packet,
        //    which is exactly what vanilla sends when a totem fires.
        player.playEffect(EntityEffect.TOTEM_RESURRECT);

        // 6. "You were saved from ghosting" action bar message.
        player.sendActionBar(
            Component.text("You were saved from ghosting", NamedTextColor.GREEN)
                     .decoration(TextDecoration.BOLD, false)
        );
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private void consumeTotem(Player player) {
        ItemStack main = player.getInventory().getItemInMainHand();
        ItemStack off  = player.getInventory().getItemInOffHand();

        if (isTotem(main)) {
            main.setAmount(main.getAmount() - 1);
            player.getInventory().setItemInMainHand(main.getAmount() == 0 ? null : main);
        } else if (isTotem(off)) {
            off.setAmount(off.getAmount() - 1);
            player.getInventory().setItemInOffHand(off.getAmount() == 0 ? null : off);
        }
    }

    private boolean hasTotem(Player player) {
        return isTotem(player.getInventory().getItemInMainHand())
            || isTotem(player.getInventory().getItemInOffHand());
    }

    private boolean isTotem(ItemStack item) {
        return item != null && item.getType() == Material.TOTEM_OF_UNDYING;
    }

    // -------------------------------------------------------------------------
    // Inner record
    // -------------------------------------------------------------------------

    private record HoldData(double damage, BukkitTask task) {}
}
