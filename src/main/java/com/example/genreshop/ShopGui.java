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
    private static final int SLOT_SELL_ALL = 49;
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
        final String genre;
        int page;
        final Map<Integer, PriceBook.Entry> items = new HashMap<>();

        GenreHolder(String genre, int page) {
            this.genre = genre;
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
            p.sendMessage(text("売れるアイテムが設定されていません。", NamedTextColor.RED));
            return;
        }
        int rows = Math.min(6, Math.max(3, (keys.size() + 8) / 9 + 2));
        MenuHolder holder = new MenuHolder();
        Inventory inv = Bukkit.createInventory(holder, rows * 9, Component.text("売却ショップ", NamedTextColor.DARK_GREEN));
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
        if (plugin.priceBook().entries(genre) == null) {
            openMenu(p);
            return;
        }
        GenreHolder holder = new GenreHolder(genre, page);
        Inventory inv = Bukkit.createInventory(holder, 54, Component.text(plugin.genreName(genre), NamedTextColor.DARK_GREEN));
        holder.bind(inv);
        render(p, holder);
        p.openInventory(inv);
    }

    /** 画面の中身を作り直す(クリック後もカーソル位置が動かないよう、開き直さずに更新する)。 */
    private void render(Player p, GenreHolder holder) {
        Inventory inv = holder.getInventory();
        inv.clear();
        holder.items.clear();

        List<PriceBook.Entry> entries = plugin.priceBook().entries(holder.genre);
        int pages = Math.max(1, (entries.size() + PER_PAGE - 1) / PER_PAGE);
        holder.page = Math.max(0, Math.min(holder.page, pages - 1));
        int start = holder.page * PER_PAGE;

        for (int i = 0; i < PER_PAGE && start + i < entries.size(); i++) {
            PriceBook.Entry e = entries.get(start + i);
            ItemStack it = new ItemStack(e.material());
            ItemMeta meta = it.getItemMeta();
            if (meta != null) {
                int owned = plugin.seller().countOwned(p, e.material());
                meta.lore(List.of(
                        text("売値: " + plugin.money(e.price()) + " / 個", NamedTextColor.GOLD),
                        text("所持数: " + owned, NamedTextColor.GRAY),
                        Component.empty(),
                        text("左クリック: 1個売る", NamedTextColor.YELLOW),
                        text("Shift+左クリック: 64個売る", NamedTextColor.YELLOW),
                        text("右クリック: 持っている分をすべて売る", NamedTextColor.YELLOW)));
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

        Seller.Plan est = plugin.seller().estimate(p, plugin.priceBook().priceMap(holder.genre));
        inv.setItem(SLOT_SELL_ALL, button(Material.HOPPER, "このジャンルを全部売る", NamedTextColor.GREEN,
                text("売れる所持品: " + est.total() + "個", NamedTextColor.GRAY),
                text("合計: " + plugin.money(est.money()), NamedTextColor.GOLD),
                text("クリックで売却", NamedTextColor.YELLOW)));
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
        if (slot == SLOT_SELL_ALL) {
            Seller.SellResult r = plugin.seller().sell(p, plugin.priceBook().priceMap(gh.genre), Integer.MAX_VALUE);
            report(p, r);
            render(p, gh);
            return;
        }

        PriceBook.Entry entry = gh.items.get(slot);
        if (entry == null) return;

        int limit;
        switch (click) {
            case LEFT -> limit = 1;
            case SHIFT_LEFT -> limit = 64;
            case RIGHT, SHIFT_RIGHT -> limit = Integer.MAX_VALUE;
            default -> { return; }
        }
        Seller.SellResult r = plugin.seller().sell(p, Map.of(entry.material(), entry.price()), limit);
        report(p, r);
        render(p, gh);
    }

    private void report(Player p, Seller.SellResult r) {
        switch (r.status()) {
            case OK -> {
                p.sendMessage(text(r.amount() + "個を売って " + plugin.money(r.money()) + " 受け取りました。", NamedTextColor.GREEN));
                if (plugin.getConfig().getBoolean("sound", true)) {
                    p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.3f);
                }
            }
            case NOTHING -> p.sendMessage(text("売れるアイテムを持っていません。(名前変更・エンチャント・耐久減少のあるものは売れません)", NamedTextColor.RED));
            case NO_ECONOMY -> p.sendMessage(text("経済プラグインが見つかりません。管理者に連絡してください。", NamedTextColor.RED));
            case FAILED -> p.sendMessage(text("売却に失敗しました。", NamedTextColor.RED));
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof ShopHolder) {
            e.setCancelled(true);
        }
    }
}
