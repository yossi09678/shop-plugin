package com.example.genreshop;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.*;

public final class ShopGui implements Listener {

    private static final int PER_PAGE = 45;
    private static final int SLOT_PREV = 45;
    private static final int SLOT_INFO = 46;
    private static final int SLOT_BACK = 48;
    private static final int SLOT_BALANCE = 49;
    private static final int SLOT_NEXT = 53;

    abstract static class ShopHolder implements InventoryHolder {
        private Inventory inventory;

        @Override
        public Inventory getInventory() { return inventory; }

        void bind(Inventory inventory) { this.inventory = inventory; }
    }

    static final class MenuHolder extends ShopHolder {
        final Map<Integer, String> genres = new HashMap<>();
    }

    static final class GenreHolder extends ShopHolder {
        final List<PriceBook.Entry> entries;
        int page;
        final Map<Integer, PriceBook.Entry> items = new HashMap<>();

        GenreHolder(List<PriceBook.Entry> entries, int page) {
            this.entries = entries;
            this.page = page;
        }
    }

    private final GenreShop plugin;

    ShopGui(GenreShop plugin) {
        this.plugin = plugin;
    }

    private static Component text(String s, NamedTextColor c) {
        return Component.text(s, c).decoration(TextDecoration.ITALIC, false);
    }

    private static ItemStack button(Material m, String name, NamedTextColor color, Component... lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        if (meta != null) {
            meta.displayName(text(name, color));
            meta.lore(List.of(lore));
            it.setItemMeta(meta);
        }
        return it;
    }

    // ---------- 画面を開く ----------

    public void openMenu(Player p) {
        List<String> keys = new ArrayList<>(plugin.priceBook().genreKeys());
        if (keys.isEmpty()) {
            p.sendMessage(text("売っているアイテムが設定されていません。", NamedTextColor.RED));
            return;
        }
        int rows = Math.min(6, Math.max(3, (keys.size() + 8) / 9 + 2));
        MenuHolder holder = new MenuHolder();
        Inventory inv = Bukkit.createInventory(holder, rows * 9, Component.text("ショップ", NamedTextColor.DARK_GREEN));
        holder.bind(inv);

        for (int i = 0; i < keys.size() && 9 + i < rows * 9 - 9; i++) {
            String key = keys.get(i);
            int count = plugin.priceBook().entries(key).size();
            int slot = 9 + i;
            inv.setItem(slot, button(plugin.genreIcon(key), plugin.genreName(key), NamedTextColor.GREEN,
                    text(count + "種類のアイテム", NamedTextColor.GRAY),
                    text("クリックで開く", NamedTextColor.YELLOW)));
            holder.genres.put(slot, key);
        }
        p.openInventory(inv);
    }

    public void openGenre(Player p, String genre, int page) {
        List<PriceBook.Entry> list = plugin.priceBook().entries(genre);
        if (list == null) {
            openMenu(p);
            return;
        }
        openList(p, list, plugin.genreName(genre), page);
    }

    public void openSearch(Player p, String query) {
        List<PriceBook.Entry> results = plugin.priceBook().search(query);
        if (results.isEmpty()) {
            p.sendMessage(text("「" + query + "」に合うアイテムはありません。(日本語で見つからないときは、diamond のように英語でも試してください)", NamedTextColor.RED));
            return;
        }
        openList(p, results, "検索: " + query, 0);
    }

    private void openList(Player p, List<PriceBook.Entry> list, String title, int page) {
        GenreHolder holder = new GenreHolder(list, page);
        Inventory inv = Bukkit.createInventory(holder, 54, Component.text(title, NamedTextColor.DARK_GREEN));
        holder.bind(inv);
        render(p, holder);
        p.openInventory(inv);
    }

    /** 画面の中身を作り直す(クリック後もカーソル位置が動かないよう、開き直さずに更新する)。 */
    private void render(Player p, GenreHolder holder) {
        Inventory inv = holder.getInventory();
        inv.clear();
        holder.items.clear();

        List<PriceBook.Entry> entries = holder.entries;
        int pages = Math.max(1, (entries.size() + PER_PAGE - 1) / PER_PAGE);
        holder.page = Math.max(0, Math.min(holder.page, pages - 1));
        int start = holder.page * PER_PAGE;

        for (int i = 0; i < PER_PAGE && start + i < entries.size(); i++) {
            PriceBook.Entry e = entries.get(start + i);
            ItemStack it = e.item().clone();
            it.setAmount(1);
            ItemMeta meta = it.getItemMeta();
            if (meta != null) {
                meta.lore(List.of(
                        text("価格: " + plugin.money(e.price()) + " / 個", NamedTextColor.GOLD),
                        Component.empty(),
                        text("左クリック: 1個買う", NamedTextColor.YELLOW),
                        text("右クリック: 16個買う", NamedTextColor.YELLOW),
                        text("Shift+左クリック: 64個買う", NamedTextColor.YELLOW)));
                it.setItemMeta(meta);
            }
            inv.setItem(i, it);
            holder.items.put(i, e);
        }

        if (holder.page > 0) {
            inv.setItem(SLOT_PREV, button(Material.ARROW, "前のページ", NamedTextColor.AQUA));
        }
        if (holder.page < pages - 1) {
            inv.setItem(SLOT_NEXT, button(Material.ARROW, "次のページ", NamedTextColor.AQUA));
        }
        inv.setItem(SLOT_INFO, button(Material.PAPER, "ページ " + (holder.page + 1) + " / " + pages, NamedTextColor.GRAY));
        inv.setItem(SLOT_BACK, button(Material.OAK_DOOR, "ジャンル一覧へ戻る", NamedTextColor.WHITE));

        String bal = plugin.economy() == null ? "不明" : plugin.money(plugin.seller().balance(p));
        inv.setItem(SLOT_BALANCE, button(Material.GOLD_INGOT, "所持金", NamedTextColor.GOLD,
                text(bal, NamedTextColor.YELLOW)));
    }

    // ---------- クリック処理 ----------

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        Inventory top = e.getView().getTopInventory();
        if (!(top.getHolder() instanceof ShopHolder holder)) return;

        e.setCancelled(true); // ショップ画面中はアイテム移動を一切させない
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (!top.equals(e.getClickedInventory())) return;

        int slot = e.getSlot();

        if (holder instanceof MenuHolder menu) {
            String genre = menu.genres.get(slot);
            if (genre != null) openGenre(p, genre, 0);
            return;
        }

        if (holder instanceof GenreHolder gh) {
            handleGenreClick(p, gh, slot, e.getClick());
        }
    }

    private void handleGenreClick(Player p, GenreHolder gh, int slot, ClickType click) {
        if (slot == SLOT_PREV) {
            if (gh.page > 0) { gh.page--; render(p, gh); }
            return;
        }
        if (slot == SLOT_NEXT) {
            gh.page++; render(p, gh);
            return;
        }
        if (slot == SLOT_BACK) {
            openMenu(p);
            return;
        }

        PriceBook.Entry entry = gh.items.get(slot);
        if (entry == null) return;

        int amount;
        switch (click) {
            case LEFT -> amount = 1;
            case RIGHT, SHIFT_RIGHT -> amount = 16;
            case SHIFT_LEFT -> amount = 64;
            default -> { return; }
        }
        Seller.BuyResult r = plugin.seller().buy(p, entry, amount);
        report(p, r);
        render(p, gh);
    }

    private void report(Player p, Seller.BuyResult r) {
        switch (r.status()) {
            case OK -> {
                String msg = r.amount() + "個買って " + plugin.money(r.cost()) + " 支払いました。";
                if (r.amount() < r.requested()) {
                    msg += "(お金かインベントリの空きが足りず、" + r.amount() + "個だけ買いました)";
                }
                p.sendMessage(text(msg, NamedTextColor.GREEN));
                if (plugin.getConfig().getBoolean("sound", true)) {
                    p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.3f);
                }
            }
            case FULL -> p.sendMessage(text("インベントリがいっぱいです。", NamedTextColor.RED));
            case NO_MONEY -> p.sendMessage(text("お金が足りません。", NamedTextColor.RED));
            case NO_ECONOMY -> p.sendMessage(text("経済プラグインが見つかりません。管理者に連絡してください。", NamedTextColor.RED));
            case FAILED -> p.sendMessage(text("購入に失敗しました。", NamedTextColor.RED));
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof ShopHolder) {
            e.setCancelled(true);
        }
    }
}
