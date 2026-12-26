package fr.chillsmp.banhammer;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.List;

public class HammerCommand implements CommandExecutor, TabCompleter {

    private final HammerManager manager;

    public HammerCommand(HammerManager manager) {
        this.manager = manager;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sender.sendMessage(Component.text("Usage: /hammer <giveban|giveunban|list|status|reload>", NamedTextColor.YELLOW));
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "giveban" -> {
                if (!(sender instanceof Player p)) return true;
                p.getInventory().addItem(manager.createBanHammer());
                p.sendMessage(Component.text("Bannisseur donné.", NamedTextColor.RED));
            }
            case "giveunban" -> {
                if (!(sender instanceof Player p)) return true;
                p.getInventory().addItem(manager.createUnbanBeacon());
                p.sendMessage(Component.text("Débannisseur donné.", NamedTextColor.AQUA));
            }
            case "list" -> {
                if (manager.getBannedPlayers().isEmpty()) {
                    sender.sendMessage(Component.text("Aucun joueur banni.", NamedTextColor.GRAY));
                } else {
                    String names = manager.getBannedPlayers().stream()
                            .map(id -> {
                                OfflinePlayer op = Bukkit.getOfflinePlayer(id);
                                return op.getName() != null ? op.getName() : id.toString();
                            })
                            .reduce((a, b) -> a + ", " + b)
                            .orElse("");
                    sender.sendMessage(Component.text("Bannis : " + names, NamedTextColor.RED));
                }
            }
            case "status" -> {
                var u = manager.getActiveUnban();
                if (u == null) {
                    sender.sendMessage(Component.text("Aucun débannissement actif.", NamedTextColor.GRAY));
                } else {
                    long rem = Math.max(0, (u.endEpochMs() - System.currentTimeMillis()) / 1000);
                    sender.sendMessage(Component.text("Déban actif : " + u.target() + " (" + rem + "s restantes)", NamedTextColor.AQUA));
                }
            }
            case "reload" -> {
                manager.reloadConfigValues();
                sender.sendMessage(Component.text("Configuration rechargée.", NamedTextColor.GREEN));
            }
            default -> sender.sendMessage(Component.text("Sous-commande inconnue.", NamedTextColor.RED));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 1) {
            return List.of("giveban", "giveunban", "list", "status", "reload");
        }
        return List.of();
    }
}
