package com.example.genreshop;

import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Map;

/** インベントリからアイテムを取り、Vault経済でお金を入れる処理。 */
public final class Seller {

    public enum Status { OK, NOTHING, NO_ECONOMY, FAILED }

    public record SellResult(Status status, int amount, double money) {}

    public record Plan(int[] take, int total, double money) {}

    private final GenreShop plugin;

    Seller(GenreShop plugin) {
        this.plugin = plugin;
    }

    /** 名前変更・エンチャント・耐久減少などが無い「まっさらな」アイテムだけ売れる(事故防止)。 */
    private static boolean isPlain(ItemStack s) {
        return s.isSimilar(new ItemStack(s.getType()));
    }

    public int countOwned(Player p, Material m) {
        int n = 0;
        for (ItemStack s : p.getInventory().getStorageContents()) {
            if (s != null && s.getType() == m && isPlain(s)) n += s.getAmount();
        }
        return n;
    }

    public Plan plan(ItemStack[] contents, Map<Material, Double> prices, int limit) {
        int[] take = new int[contents.length];
        int total = 0;
        double money = 0;
        for (int i = 0; i < contents.length; i++) {
            ItemStack s = contents[i];
            if (s == null) continue;
            Double price = prices.get(s.getType());
            if (price == null || !isPlain(s)) continue;
            int n = Math.min(s.getAmount(), limit - total);
            if (n <= 0) break;
            take[i] = n;
            total += n;
            money += n * price;
        }
        return new Plan(take, total, Math.round(money * 100.0) / 100.0);
    }

    /** 売ったらいくらになるか(売らない)。 */
    public Plan estimate(Player p, Map<Material, Double> prices) {
        return plan(p.getInventory().getStorageContents(), prices, Integer.MAX_VALUE);
    }

    public SellResult sell(Player p, Map<Material, Double> prices, int limit) {
        ItemStack[] contents = p.getInventory().getStorageContents();
        Plan plan = plan(contents, prices, limit);
        if (plan.total() == 0) return new SellResult(Status.NOTHING, 0, 0);

        Economy eco = plugin.economy();
        if (eco == null) return new SellResult(Status.NO_ECONOMY, 0, 0);

        // 先にお金を入れて、成功したらアイテムを減らす
        EconomyResponse r = eco.depositPlayer(p, plan.money());
        if (!r.transactionSuccess()) return new SellResult(Status.FAILED, 0, 0);

        for (int i = 0; i < contents.length; i++) {
            int n = plan.take()[i];
            if (n <= 0) continue;
            ItemStack s = contents[i];
            if (s.getAmount() <= n) {
                contents[i] = null;
            } else {
                s.setAmount(s.getAmount() - n);
            }
        }
        p.getInventory().setStorageContents(contents);
        return new SellResult(Status.OK, plan.total(), plan.money());
    }
}
