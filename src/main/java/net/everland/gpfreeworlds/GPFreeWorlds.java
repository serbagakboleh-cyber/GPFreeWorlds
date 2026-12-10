package net.everland.gpfreeworlds;

import me.ryanhamshire.GriefPrevention.Claim;
import me.ryanhamshire.GriefPrevention.GriefPrevention;
import me.ryanhamshire.GriefPrevention.PlayerData;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

public final class GPFreeWorlds extends JavaPlugin implements Listener {

    private final Set<String> freeWorlds = new HashSet<>();
    private final Set<UUID> buffered = new HashSet<>();
    private Material tool = Material.GOLDEN_SHOVEL;
    private int bufferBlocks = 1_000_000;
    private File dataFile;
    private YamlConfiguration data;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        for (String w : getConfig().getStringList("worlds")) {
            freeWorlds.add(w.toLowerCase(Locale.ROOT));
        }
        Material m = Material.matchMaterial(getConfig().getString("modification-tool", "GOLDEN_SHOVEL"));
        if (m != null) tool = m;
        bufferBlocks = getConfig().getInt("buffer-blocks", 1_000_000);

        dataFile = new File(getDataFolder(), "applied.yml");
        data = YamlConfiguration.loadConfiguration(dataFile);

        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::syncAll, 40L, 20L);
    }

    @Override
    public void onDisable() {
        buffered.clear();
        syncAll();
    }

    private void syncAll() {
        for (Player p : getServer().getOnlinePlayers()) {
            sync(p.getUniqueId());
        }
    }

    private boolean isFree(World w) {
        return w != null && freeWorlds.contains(w.getName().toLowerCase(Locale.ROOT));
    }

    private int freeArea(PlayerData pd) {
        int sum = 0;
        for (Claim c : new ArrayList<>(pd.getClaims())) {
            World w = c.getGreaterBoundaryCorner().getWorld();
            if (isFree(w)) sum += c.getArea();
        }
        return sum;
    }

    private void sync(UUID id) {
        try {
            PlayerData pd = GriefPrevention.instance.dataStore.getPlayerData(id);
            int applied = data.getInt("applied." + id, 0);
            int wanted = freeArea(pd) + (buffered.contains(id) ? bufferBlocks : 0);
            if (wanted == applied) return;
            pd.setBonusClaimBlocks(pd.getBonusClaimBlocks() - applied + wanted);
            GriefPrevention.instance.dataStore.savePlayerData(id, pd);
            data.set("applied." + id, wanted == 0 ? null : wanted);
            data.save(dataFile);
        } catch (IOException e) {
            getLogger().warning("Gagal menyimpan applied.yml: " + e.getMessage());
        } catch (Exception e) {
            getLogger().warning("Gagal sinkron poin claim: " + e);
        }
    }

    private void grantBuffer(Player p) {
        if (!isFree(p.getWorld())) return;
        UUID id = p.getUniqueId();
        buffered.add(id);
        sync(id);
        getServer().getScheduler().runTaskLater(this, () -> {
            buffered.remove(id);
            sync(id);
        }, 3L);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK && e.getAction() != Action.RIGHT_CLICK_AIR) return;
        if (e.getItem() == null || e.getItem().getType() != tool) return;
        grantBuffer(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        String first = e.getMessage().split(" ")[0].toLowerCase(Locale.ROOT);
        if (first.equals("/claim") || first.equals("/extendclaim") || first.equals("/expandclaim")) {
            grantBuffer(e.getPlayer());
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        sync(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onWorldChange(PlayerChangedWorldEvent e) {
        sync(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        buffered.remove(id);
        sync(id);
    }
          }
