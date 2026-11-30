package com.example.genreshop;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

public final class ShopCommand implements CommandExecutor, TabCompleter {

    private final GenreShop plugin;

    ShopCommand(GenreShop plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length >= 1 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("genreshop.admin")) {
                sender.sendMessage("権限がありません。");
                return true;
            }
            plugin.reload();
            sender.sendMessage("GenreShop の設定と価格を再読み込みしました。");
            return true;
        }

        if (!(sender instanceof Player p)) {
            sender.sendMessage("このコマンドはゲーム内から使ってください。");
            return true;
        }
        if (!p.hasPermission("genreshop.use")) {
            p.sendMessage("権限がありません。");
            return true;
        }

        if (args.length == 0) {
            plugin.gui().openMenu(p);
            return true;
        }

        if (args[0].equalsIgnoreCase("search")) {
            if (args.length < 2) {
                p.sendMessage("使い方: /shop search <アイテム名>  例: /shop search ダイヤ");
            } else {
                plugin.gui().openSearch(p, String.join(" ", Arrays.copyOfRange(args, 1, args.length)));
            }
            return true;
        }

        String genre = plugin.priceBook().resolveGenre(args[0]);
        if (genre == null) {
            p.sendMessage("そのジャンルはありません。ジャンル一覧を開きます。");
            plugin.gui().openMenu(p);
        } else {
            plugin.gui().openGenre(p, genre, 0);
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            for (String key : plugin.priceBook().genreKeys()) {
                if (key.startsWith(prefix)) out.add(key);
            }
            if ("search".startsWith(prefix)) out.add("search");
            if (sender.hasPermission("genreshop.admin") && "reload".startsWith(prefix)) out.add("reload");
        }
        return out;
    }
}
