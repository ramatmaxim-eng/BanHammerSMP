package fr.chillsmp.banhammer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.lang.reflect.Type;
import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.util.*;

public class HammerManager {

    private final BanHammerPlugin plugin;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    private final NamespacedKey banHammerKey;
    private final NamespacedKey unbanBeaconKey;

    private final Set<UUID> bannedPlayers = new HashSet<>();
    private final Map<UUID, ActiveHunt> activeHunts = new HashMap<>();
    private ActiveUnban activeUnban;

    private BossBar huntBossBar;
    private BossBar unbanBossBar;
    private BukkitTask tickTask;

    public record ActiveHunt(UUID hunter, UUID target, long endEpochMs) {}
    public record ActiveUnban(UUID initiator, UUID target, String world, int x, int y, int z, long endEpochMs) {}

    private record StorageData(Set<UUID> banned, Map<UUID, ActiveHunt> hunts, ActiveUnban unban) {}

    public HammerManager(BanHammerPlugin plugin) {
        this.plugin = plugin;
        this.banHammerKey = new NamespacedKey(plugin, "ban_hammer");
        this.unbanBeaconKey = new NamespacedKey(plugin, "unban_beacon");
    }

    public ItemStack createBanHammer() {
        ItemStack item = new ItemStack(Material.MACE);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("Bannisseur", NamedTextColor.RED));
        meta.lore(List.of(
                Component.text("Clic droit sur un joueur pour lancer une chasse.", NamedTextColor.GRAY),
                Component.text("Tuez la cible avant la fin du timer pour la bannir.", NamedTextColor.DARK_GRAY)
        ));
        meta.getPersistentDataContainer().set(banHammerKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    public ItemStack createUnbanBeacon() {
        ItemStack item = new ItemStack(Material.BEACON);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("Débannisseur", NamedTextColor.AQUA));
        meta.lore(List.of(
                Component.text("Posez ce bloc pour débannir un joueur.", NamedTextColor.GRAY),
                Component.text("Doit rester intact pendant 30 minutes.", NamedTextColor.DARK_GRAY)
        ));
        meta.getPersistentDataContainer().set(unbanBeaconKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    public boolean isBanHammer(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer().has(banHammerKey, PersistentDataType.BYTE);
    }

    public boolean isUnbanBeacon(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer().has(unbanBeaconKey, PersistentDataType.BYTE);
    }

    public void registerRecipes() {
        ShapedRecipe banRecipe = new ShapedRecipe(new NamespacedKey(plugin, "ban_hammer_recipe"), createBanHammer());
        banRecipe.shape("IEI", "ENE", " S ");
        banRecipe.setIngredient('I', Material.NETHERITE_INGOT);
        banRecipe.setIngredient('E', Material.END_CRYSTAL);
        banRecipe.setIngredient('N', Material.NETHER_STAR);
        banRecipe.setIngredient('S', Material.BREEZE_ROD);
        Bukkit.addRecipe(banRecipe);

        ShapedRecipe unbanRecipe = new ShapedRecipe(new NamespacedKey(plugin, "unban_beacon_recipe"), createUnbanBeacon());
        unbanRecipe.shape("NGN", "GTG", "OSO");
        unbanRecipe.setIngredient('N', Material.NETHER_STAR);
        unbanRecipe.setIngredient('G', Material.AMETHYST_SHARD);
        unbanRecipe.setIngredient('T', Material.TOTEM_OF_UNDYING);
        unbanRecipe.setIngredient('O', Material.OBSIDIAN);
        unbanRecipe.setIngredient('S', Material.ENCHANTED_GOLDEN_APPLE);
        Bukkit.addRecipe(unbanRecipe);
    }

    public boolean isBanned(UUID uuid) {
        return bannedPlayers.contains(uuid);
    }

    public Set<UUID> getBannedPlayers() {
        return Collections.unmodifiableSet(bannedPlayers);
    }

    public ActiveUnban getActiveUnban() {
        return activeUnban;
    }

    public boolean canStartUnbanWindow() {
        if (!plugin.getConfig().getBoolean("enforce-weekend-window", false)) return true;
        LocalDateTime now = LocalDateTime.now();
        DayOfWeek day = now.getDayOfWeek();
        boolean weekend = (day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY);
        int start = plugin.getConfig().getInt("weekend-start-hour", 12);
        int end = plugin.getConfig().getInt("weekend-end-hour", 22);
        return weekend && now.getHour() >= start && now.getHour() < end;
    }

    public void startHunt(Player hunter, Player target) {
        long durationMs = plugin.getConfig().getLong("hunt-duration-seconds", 3600) * 1000L;
        long end = System.currentTimeMillis() + durationMs;
        activeHunts.put(target.getUniqueId(), new ActiveHunt(hunter.getUniqueId(), target.getUniqueId(), end));

        String msg = "⚔ " + hunter.getName() + " a activé un BANNISSEUR contre " + target.getName() + " !";
        broadcastAlert(Component.text(msg, NamedTextColor.RED), "CHASSE AU BAN", NamedTextColor.DARK_RED);
        sendDiscord(msg);
        saveData();
    }

    public void handleKill(Player killer, Player victim) {
        ActiveHunt hunt = activeHunts.remove(victim.getUniqueId());
        if (hunt == null) return;
        if (System.currentTimeMillis() > hunt.endEpochMs()) return;

        bannedPlayers.add(victim.getUniqueId());
        String msg = "🔨 " + victim.getName() + " a été BANNI par " + killer.getName() + " via un bannisseur !";
        broadcastAlert(Component.text(msg, NamedTextColor.DARK_RED), "JOUEUR BANNI", NamedTextColor.RED);
        sendDiscord(msg);
        victim.kick(Component.text("Vous avez été banni par un bannisseur.", NamedTextColor.RED));
        saveData();
    }

    public void startUnban(Player initiator, OfflinePlayer target, Block block) {
        long durationMs = plugin.getConfig().getLong("unban-duration-seconds", 1800) * 1000L;
        long end = System.currentTimeMillis() + durationMs;
        Location loc = block.getLocation();
        activeUnban = new ActiveUnban(
                initiator.getUniqueId(),
                target.getUniqueId(),
                loc.getWorld().getName(),
                loc.getBlockX(),
                loc.getBlockY(),
                loc.getBlockZ(),
                end
        );

        String targetName = target.getName() != null ? target.getName() : target.getUniqueId().toString();
        String msg = "🛡 Débannissement de " + targetName + " lancé par " + initiator.getName() + " ! Protégez le bloc 30 min.";
        broadcastAlert(Component.text(msg, NamedTextColor.AQUA), "DÉBANNISSEMENT", NamedTextColor.AQUA);
        sendDiscord(msg);
        saveData();
    }

    public void cancelUnbanByBreak(Player breaker) {
        if (activeUnban == null) return;
        OfflinePlayer target = Bukkit.getOfflinePlayer(activeUnban.target());
        String targetName = target.getName() != null ? target.getName() : target.getUniqueId().toString();

        Location loc = new Location(Bukkit.getWorld(activeUnban.world()), activeUnban.x(), activeUnban.y(), activeUnban.z());
        if (loc.getWorld() != null) {
            loc.getBlock().setType(Material.AIR);
        }

        activeUnban = null;
        clearUnbanBossBar();

        String msg = "❌ Le débannissement de " + targetName + " a été annulé (bloc cassé par " + breaker.getName() + ") !";
        broadcastAlert(Component.text(msg, NamedTextColor.GOLD), "DÉBAN ÉCHOUÉ", NamedTextColor.RED);
        sendDiscord(msg);
        saveData();
    }

    public void startTasks() {
        tickTask = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    public void stopTasks() {
        if (tickTask != null) tickTask.cancel();
        clearHuntBossBar();
        clearUnbanBossBar();
    }

    private void tick() {
        long now = System.currentTimeMillis();

        activeHunts.entrySet().removeIf(e -> now > e.getValue().endEpochMs());
        if (!activeHunts.isEmpty()) {
            ActiveHunt first = activeHunts.values().iterator().next();
            long remSec = Math.max(0, (first.endEpochMs() - now) / 1000);
            String targetName = Bukkit.getOfflinePlayer(first.target()).getName();
            Component title = Component.text("Chasse en cours : " + targetName + " (" + formatTime(remSec) + ")", NamedTextColor.RED);
            float progress = Math.min(1f, Math.max(0f, remSec / (float) plugin.getConfig().getLong("hunt-duration-seconds", 3600)));
            if (huntBossBar == null) {
                huntBossBar = BossBar.bossBar(title, progress, BossBar.Color.RED, BossBar.Overlay.PROGRESS);
                Bukkit.getOnlinePlayers().forEach(p -> p.showBossBar(huntBossBar));
            } else {
                huntBossBar.name(title);
                huntBossBar.progress(progress);
            }
        } else {
            clearHuntBossBar();
        }

        if (activeUnban != null) {
            long remSec = (activeUnban.endEpochMs() - now) / 1000;
            if (remSec <= 0) {
                UUID unbannedId = activeUnban.target();
                bannedPlayers.remove(unbannedId);
                Location loc = new Location(Bukkit.getWorld(activeUnban.world()), activeUnban.x(), activeUnban.y(), activeUnban.z());
                if (loc.getWorld() != null) loc.getBlock().setType(Material.AIR);
                activeUnban = null;
                clearUnbanBossBar();

                String name = Bukkit.getOfflinePlayer(unbannedId).getName();
                String msg = "✅ " + name + " a été débanni avec succès !";
                broadcastAlert(Component.text(msg, NamedTextColor.GREEN), "JOUEUR DÉBANNI", NamedTextColor.GREEN);
                sendDiscord(msg);
                saveData();
            } else {
                String targetName = Bukkit.getOfflinePlayer(activeUnban.target()).getName();
                Component title = Component.text("Déban de " + targetName + " : " + formatTime(remSec), NamedTextColor.AQUA);
                float progress = Math.min(1f, Math.max(0f, remSec / (float) plugin.getConfig().getLong("unban-duration-seconds", 1800)));
                if (unbanBossBar == null) {
                    unbanBossBar = BossBar.bossBar(title, progress, BossBar.Color.BLUE, BossBar.Overlay.PROGRESS);
                    Bukkit.getOnlinePlayers().forEach(p -> p.showBossBar(unbanBossBar));
                } else {
                    unbanBossBar.name(title);
                    unbanBossBar.progress(progress);
                }
            }
        } else {
            clearUnbanBossBar();
        }
    }

    private void clearHuntBossBar() {
        if (huntBossBar != null) {
            Bukkit.getOnlinePlayers().forEach(p -> p.hideBossBar(huntBossBar));
            huntBossBar = null;
        }
    }

    private void clearUnbanBossBar() {
        if (unbanBossBar != null) {
            Bukkit.getOnlinePlayers().forEach(p -> p.hideBossBar(unbanBossBar));
            unbanBossBar = null;
        }
    }

    private void broadcastAlert(Component chat, String title, NamedTextColor color) {
        Bukkit.broadcast(chat);
        Title t = Title.title(Component.text(title, color), chat);
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.showTitle(t);
        }
    }

    private void sendDiscord(String content) {
        if (!plugin.getConfig().getBoolean("discord.enabled", false)) return;
        String url = plugin.getConfig().getString("discord.webhook-url", "");
        if (url == null || url.isBlank()) return;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> DiscordWebhook.post(url, content));
    }

    private String formatTime(long sec) {
        long m = sec / 60;
        long s = sec % 60;
        return String.format("%02d:%02d", m, s);
    }

    private File dataFile() {
        return new File(plugin.getDataFolder(), "data.json");
    }

    public void loadData() {
        File f = dataFile();
        if (!f.exists()) return;
        try (FileReader reader = new FileReader(f)) {
            Type type = new TypeToken<StorageData>() {}.getType();
            StorageData data = gson.fromJson(reader, type);
            if (data != null) {
                if (data.banned() != null) bannedPlayers.addAll(data.banned());
                if (data.hunts() != null) activeHunts.putAll(data.hunts());
                this.activeUnban = data.unban();
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Erreur chargement data.json : " + e.getMessage());
        }
    }

    public void saveData() {
        try {
            plugin.getDataFolder().mkdirs();
            StorageData data = new StorageData(bannedPlayers, activeHunts, activeUnban);
            try (FileWriter writer = new FileWriter(dataFile())) {
                gson.toJson(data, writer);
            }
        } catch (Exception e) {
            plugin.getLogger().warning("Erreur sauvegarde data.json : " + e.getMessage());
        }
    }

    public void reloadConfigValues() {
        plugin.reloadConfig();
    }
}
