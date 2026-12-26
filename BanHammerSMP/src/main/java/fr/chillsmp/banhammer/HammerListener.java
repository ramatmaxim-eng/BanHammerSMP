package fr.chillsmp.banhammer;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class HammerListener implements Listener {

    private final BanHammerPlugin plugin;
    private final HammerManager manager;

    public HammerListener(BanHammerPlugin plugin, HammerManager manager) {
        this.plugin = plugin;
        this.manager = manager;
    }

    @EventHandler
    public void onPreLogin(AsyncPlayerPreLoginEvent event) {
        if (manager.isBanned(event.getUniqueId())) {
            event.disallow(
                    AsyncPlayerPreLoginEvent.Result.KICK_BANNED,
                    Component.text("Vous êtes banni par un bannisseur. Attendez qu'un débannisseur réussisse !", NamedTextColor.RED)
            );
        }
    }

    @EventHandler
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (!(event.getRightClicked() instanceof Player target)) return;

        Player hunter = event.getPlayer();
        ItemStack hand = hunter.getInventory().getItemInMainHand();
        if (!manager.isBanHammer(hand)) return;

        event.setCancelled(true);
        hand.subtract(1);
        manager.startHunt(hunter, target);
        hunter.sendMessage(Component.text("Chasse lancée contre " + target.getName() + " !", NamedTextColor.RED));
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        Player killer = victim.getKiller();
        if (killer != null) {
            manager.handleKill(killer, victim);
        }
    }

    @EventHandler
    public void onPlace(BlockPlaceEvent event) {
        ItemStack item = event.getItemInHand();
        if (!manager.isUnbanBeacon(item)) return;

        Player player = event.getPlayer();
        if (manager.getActiveUnban() != null) {
            event.setCancelled(true);
            player.sendMessage(Component.text("Un débannissement est déjà en cours !", NamedTextColor.RED));
            return;
        }
        if (!manager.canStartUnbanWindow()) {
            event.setCancelled(true);
            player.sendMessage(Component.text("Les débannisseurs ne sont actifs que pendant la fenêtre du week-end.", NamedTextColor.RED));
            return;
        }

        List<UUID> banned = new ArrayList<>(manager.getBannedPlayers());
        if (banned.isEmpty()) {
            event.setCancelled(true);
            player.sendMessage(Component.text("Aucun joueur n'est actuellement banni.", NamedTextColor.YELLOW));
            return;
        }

        OfflinePlayer target = Bukkit.getOfflinePlayer(banned.get(0));
        manager.startUnban(player, target, event.getBlockPlaced());
    }

    @EventHandler
    public void onBreak(BlockBreakEvent event) {
        HammerManager.ActiveUnban unban = manager.getActiveUnban();
        if (unban == null) return;

        var loc = event.getBlock().getLocation();
        if (loc.getWorld().getName().equals(unban.world())
                && loc.getBlockX() == unban.x()
                && loc.getBlockY() == unban.y()
                && loc.getBlockZ() == unban.z()) {
            manager.cancelUnbanByBreak(event.getPlayer());
        }
    }
}
