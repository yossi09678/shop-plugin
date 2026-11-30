# GenreShop

`/shop` でジャンル別の売却ショップを開くPaperプラグイン(Paper 26.2 / Java 25 / Vault必須)。

## ビルド
JDK 25 と Maven が入っている環境で:

    mvn clean package

`target/GenreShop.jar` を `plugins/` に入れる。Vault と経済プラグイン(EssentialsX など)も必要。

## 使い方
- `/shop` ジャンル一覧 / `/shop farming` ジャンルを直接開く / `/shop reload` 再読み込み(権限 genreshop.admin)
- 左クリック=1個、Shift+左=64個、右クリック=所持分すべて、ホッパー=そのジャンルを全部売る

## 設定
- `plugins/GenreShop/prices.yml` … 売値(Bloom Sell形式)
- `plugins/GenreShop/config.yml` … `min-stack-size`(既定2)、除外アイテム、ジャンル名とアイコン
