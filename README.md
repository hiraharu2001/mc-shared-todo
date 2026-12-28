<p align="center">
  <img src="src/main/resources/assets/shared-todo/icon.png" width="96" alt="">
</p>

<h1 align="center">Shared Todo</h1>

<p align="center">
  一緒に Minecraft を遊ぶ人と、やることリストを共有する mod。<br>
  サーバーに何も入れないので、<b>Realms でも使える</b>。
</p>

![Alice が足した項目が Bob の画面に出て、Bob が作業中にすると Alice の画面でも変わる](docs/images/demo.gif)

<p align="center"><sub>Alice が足した項目が、Bob の画面の右上に出る。Bob が取りかかると、Alice にも伝わる。</sub></p>

| 作業中のものが一番上に並ぶ | 参考の URL もメモに残せる |
| ---- | ---- |
| ![やることリストの画面](docs/images/list.png) | ![リンク付きのメモの画面](docs/images/note.png) |
| **1 つの項目を何人かで受け持てる** | **右上の一覧は、大きさを変えられる** |
| ![担当者を選ぶ画面](docs/images/assign.png) | ![右上の表示と、大きさを変える画面](docs/images/size.png) |

対応: Minecraft Java 版 26.4.1 / Fabric Loader 0.20.1 以上 / Fabric API

## 入れ方

リストを共有する全員が、自分のクライアントに入れる。サーバー側には何も入れない。

1. [Fabric Loader](https://fabricmc.net/use/installer/) と [Fabric API](https://modrinth.com/mod/fabric-api) を入れる
2. [Releases](https://github.com/hiraharu2001/mc-shared-todo/releases) から `mc-shared-todo-<version>.jar` を取り、ゲームディレクトリの `mods/` へ置く

## 使い方

`J` キーで開く（設定 → 操作設定 → マルチプレイで変更できる）。

- 上の欄に書いて Enter で追加する。文字をクリックすると書き直せる
- 項目にカーソルを合わせるとツルハシと人型のアイコンが出る。ツルハシで「作業中」にし、人型で担当者を選ぶ（8 人まで）
- 作業中の項目が一番上に並ぶ。担当のいない項目を作業中にすると、自分が担当になる
- 本のアイコンでメモを書く（600 文字まで）。URL は、押すと確認のうえブラウザで開く
- 目のアイコンで、プレイ中に右上へ出る一覧の有無と大きさ（50〜200%）を変える
- 右上の共有ボタンから、同じワールドにいる人を招待する。相手が参加すると、お互いのリストが 1 つに合わさる

リストはワールドごとに分かれ、`config/shared-todo/boards/` に保存される。

## 共有の仕組みと制限

mod 同士が、バニラの `/msg` で差分を送り合う。受け取った側の mod がチャット欄から隠すので、入れていない人にも届かず、画面には出ない。

- 相手が受け取ったと確かめられるまで、変更を相手ごとに覚えておき、届かなければ送り直す
- その場にいない人には、次に居合わせたときに届く。2 人が一度も同時に入らなければ、届かない
- 連投でキックされないよう、約 1.5 秒に 1 通へ抑えている。項目が多いと、最初の同期に時間がかかる
- 同じ項目や同じメモを同時に変えたときは、後の版だけが残る
- 送った文面は、サーバーの運営者やチャットのフィルターから見える。文面がフィルターに掛かる項目は相手に届かず、共有の画面に件数が出る。書き直せば届く
- チャットの表示設定を「コマンドのみ」か「非表示」にしている人には届かない
- `/msg` を独自のものに置き換えているサーバーでは動かない
- mod を入れていない人を招待すると、その人には招待文がささやきとして見える

## 開発

JDK は Nix の devShell で入る（`direnv allow` か `nix develop`）。

| コマンド | 内容 |
| ---- | ---- |
| `./gradlew build` | `build/libs/` に jar を作る |
| `./gradlew test` | 同期の試験。連投と文字数の制限をまねた仮想のサーバーで動かす |
| `./gradlew runClientGameTest` | 実際のゲームを起動し、1 人で画面を操作する試験 |
| `./gradlew runShareGameTest` | 専用サーバーと 2 つのクライアントを起動し、招待から共有の解除までを通す試験 |

画面の試験が撮ったスクリーンショットは `build/run/*/screenshots/` に残る。`runShareGameTest` は試験用のサーバーを立てるため、[Minecraft の EULA](https://aka.ms/MinecraftEULA) に同意したうえで `-PminecraftEula=true` を付けて動かす。

版は `gradle.properties` の `version` で決める。版を上げた変更を main に取り込んだら、そのコミットに注釈付きのタグ `v<version>` を付けて push する。メッセージには、変わったことと、前の版と同期できるかを書く。タグを push すると、GitHub Actions が jar を作り、そのメッセージを説明にしてリリースを公開する。

## ライセンス

[MIT License](LICENSE)

NOT AN OFFICIAL MINECRAFT PRODUCT. NOT APPROVED BY OR ASSOCIATED WITH MOJANG OR MICROSOFT.
（Minecraft の公式製品ではない。Mojang と Microsoft の承認を受けておらず、どちらとも関係がない。）
