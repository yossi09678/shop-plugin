package com.example.genreshop;

import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Map;

/** ショップ側がアイテムを売る処理(プレイヤーはお金を払って買う)。 */
public final class Seller {

    public enum Status { OK, FULL, NO_MONEY, NO_ECONOMY, FAILED }

    public record BuyResult(Status status, int requested, int amount, double cost) {}

    private final GenreShop plugin;

    Seller(GenreShop plugin) {
        this.plugin = plugin;
    }

    /** 渡せる最大個数(空きスロット+同じアイテムのスタックの余り)。 */
    private static int freeSpace(Player p, ItemStack template) {
        int max = template.getMaxStackSize();
        int space = 0;
        for (ItemStack s : p.getInventory().getStorageContents()) {
            if (s == null || s.getType().isAir()) {
                space += max;
            } else if (s.isSimilar(template)) {
                space += Math.max(0, max - s.getAmount());
            }
        }
        return space;
    }

    public double balance(Player p) {
        Economy eco = plugin.economy();
        return eco == null ? 0 : eco.getBalance(p);
    }

    public BuyResult buy(Player p, PriceBook.Entry entry, int requested) {
        ItemStack template = entry.item();
        double unitPrice = entry.price();
        Economy eco = plugin.economy();
        if (eco == null) return new BuyResult(Status.NO_ECONOMY, requested, 0, 0);

        int n = Math.min(requested, freeSpace(p, template));
        if (n <= 0) return new BuyResult(Status.FULL, requested, 0, 0);

        int affordable = (int) Math.floor((eco.getBalance(p) + 1e-9) / unitPrice);
        if (affordable <= 0) return new BuyResult(Status.NO_MONEY, requested, 0, 0);
        n = Math.min(n, affordable);

        double cost = Math.round(unitPrice * n * 100.0) / 100.0;
        EconomyResponse r = eco.withdrawPlayer(p, cost);
        if (!r.transactionSuccess()) return new BuyResult(Status.FAILED, requested, 0, 0);

        ItemStack give = template.clone();
        give.setAmount(n);
        Map<Integer, ItemStack> left = p.getInventory().addItem(give);
        if (!left.isEmpty()) {
            // 念のための返金(通常は起きない)
            int back = left.values().stream().mapToInt(ItemStack::getAmount).sum();
            double refund = Math.round(unitPrice * back * 100.0) / 100.0;
            eco.depositPlayer(p, refund);
            n -= back;
            cost = Math.round((cost - refund) * 100.0) / 100.0;
            if (n <= 0) return new BuyResult(Status.FULL, requested, 0, 0);
        }
        return new BuyResult(Status.OK, requested, n, cost);
    }
}
