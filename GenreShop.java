package com.example.genreshop;

import net.milkbowl.vault.economy.Economy;
import org.bukkit.Material;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.Locale;

public final class GenreShop extends JavaPlugin {

    private PriceBook priceBook;
    private Seller seller;
    private ShopGui gui;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (!new File(getDataFolder(), "prices.yml").exists()) {
            saveResource("prices.yml", false);
        }

        if (!new File(getDataFolder(), "custom-items.yml").exists()) {
            saveResource("custom-items.yml", false);
        }

        if (!new File(getDataFolder(), "search-aliases.yml").exists()) {
            saveResource("search-aliases.yml", false);
        }

        priceBook = new PriceBook(this);
        priceBook.load();
        seller = new Seller(this);
        gui = new ShopGui(this);
        getServer().getPluginManager().registerEvents(gui, this);

        ShopCommand command = new ShopCommand(this);
        PluginCommand pc = getCommand("shop");
        if (pc != null) {
            pc.setExecutor(command);
            pc.setTabCompleter(command);
        }

        // 経済プラグインは他プラグインの起動後に登録されることがあるので、1tick後に確認する
        getServer().getScheduler().runTask(this, () -> {
            if (economy() == null) {
                getLogger().warning("Vault対応の経済プラグイン(EssentialsX等)が見つかりません。売却はできません。");
            }
        });
    }

    public void reload() {
        reloadConfig();
        priceBook.load();
        for (Player p : getServer().getOnlinePlayers()) {
            if (p.getOpenInventory().getTopInventory().getHolder() instanceof ShopGui.ShopHolder) {
                p.closeInventory();
            }
        }
    }

    /** 毎回取得する(経済プラグインの登録順に依存しないため)。 */
    public Economy economy() {
        RegisteredServiceProvider<Economy> rsp = getServer().getServicesManager().getRegistration(Economy.class);
        return rsp == null ? null : rsp.getProvider();
    }

    public String money(double amount) {
        Economy eco = economy();
        return eco != null ? eco.format(amount) : String.format(Locale.ROOT, "%.2f", amount);
    }

    public String genreName(String key) {
        String fallback = switch (key) {
            case "redstone" -> "レッドストーン";
            case "firework" -> "花火";
            default -> key;
        };
        return getConfig().getString("genres." + key + ".name", fallback);
    }

    public Material genreIcon(String key) {
        Material m = Material.matchMaterial(getConfig().getString("genres." + key + ".icon", switch (key) {
            case "redstone" -> "REDSTONE";
            case "firework" -> "FIREWORK_ROCKET";
            default -> "PAPER";
        }));
        return m == null ? Material.PAPER : m;
    }

    public PriceBook priceBook() { return priceBook; }
    public Seller seller() { return seller; }
    public ShopGui gui() { return gui; }
}
