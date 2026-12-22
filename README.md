# RSSリーダー (Android 2.3 / API 9)

## ビルド (GitHub Actions)
このフォルダの中身をリポジトリ直下に置いて push する (.github フォルダも含める)。
Actions の成果物 `rssreader-apk` に debug APK が入る。

## ビルド (PC)
JDK 8 / Gradle 4.10.3 / SDK platform 28・build-tools 28.0.3。
先に https://curl.se/ca/cacert.pem を `app/src/main/res/raw/cacert.pem` に保存してから
`gradle :app:assembleDebug`。

## 設計上のポイント
- Android 2.3 は OS 内蔵の org.bouncycastle が優先されるため、`bcshade` で legacy.bc にリネーム。
- 証明書は cacert.pem のみを信頼。署名・期限・CA制約・ホスト名を検証。失効確認はしない。
- TLS 1.2 / 1.3。HTTPS から HTTP へのリダイレクトは拒否。
- 上限: 本文 4MB、100件。
- bctls-jdk15on は 1.70 で更新終了 (以後の修正は入らない)。後継は jdk15to18 版。
- debug 鍵は Actions の実行ごとに変わるので、上書きインストールできないときは一度削除する。
