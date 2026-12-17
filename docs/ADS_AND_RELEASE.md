# 広告とリリース手順 / Ads and release

## 広告IDの扱い(ソース公開との整合)

- 公開リポジトリにはGoogle公式テスト広告IDのみを置く
  (アプリID `ca-app-pub-3940256099942544~3347511713`、バナー/インタースティシャルもテストID)。
- 本番のAdMobアプリID/広告ユニットIDは、ストア向けビルド時にだけ注入し、コミットしない。
  注入箇所: `AndroidManifest.xml` の `com.google.android.gms.ads.APPLICATION_ID` と
  `ads/Ads.kt` の `AdIds`。CIでは環境変数/シークレットから置換する。
- 広告方針: バナー常設、インタースティシャルはルール保存完了時のみ・1日最大2回・初日なし。
  UMP同意フローを起動時に実行する。Pro(広告削除)は後付け(`Prefs.isPro` で広告停止済みの構造)。

## フレーバー

- `github`: アプリ内更新チェッカー+Shizukuサイレントインストール有効
  (`BuildConfig.UPDATE_CHECK_ENABLED=true`)。GitHub Releases / サードパーティ配信向け。
- `play`: 更新チェッカー無効。Google Play配布向け(Playの更新経路と競合しない)。

## 署名付きreleaseビルド

1. 署名鍵を作成する(一度作ったら厳重保管。紛失すると更新配布できない):
   `keytool -genkeypair -v -keystore release.jks -alias calendaralarm -keyalg RSA -keysize 2048 -validity 10000`
2. プロジェクトルートに `keystore.properties`(gitignore済み)を作る:
   ```
   storeFile=/path/to/release.jks
   storePassword=...
   keyAlias=calendaralarm
   keyPassword=...
   ```
3. ビルド:
   - GitHub Releases用APK: `gradlew assembleGithubRelease`
     → `app/build/outputs/apk/github/release/app-github-release.apk`
   - Play用AAB: `gradlew bundlePlayRelease`
     → `app/build/outputs/bundle/playRelease/app-play-release.aab`
4. GitHub Releasesへタグ `vX.Y.Z`(versionNameと一致)とAPKを添付する。
   アプリ内更新チェッカーは最新リリースのタグと `.apk` アセットを見る。

## 配信先の調査結果(2026-12-18確認)

- Google Play: 開発者登録US$25、新規個人アカウントはテスター12人・14日間のクローズドテスト要件、
  データセーフティ申告、USE_EXACT_ALARMの権限宣言が必要。AdMob可。
- GitHub Releases: 無料、審査なし。署名付きAPKを添付。アプリ内更新はこの経路を前提。
- APKPure: 開発者コンソール登録無料、APK/XAPK提出、審査あり(目安24〜48時間)。広告入り可。
- Uptodown: 開発者コンソール登録無料、公開無料、審査あり。
  過剰・侵入的な広告のアプリは不可(本アプリの頻度制限で回避)。アプリ内課金・サードパーティSDK制限なし。
- F-Droid: 不可。公式Inclusion PolicyでAdMob等のプロプライエタリ広告/トラッキングSDKが
  厳密に禁止されており、広告入りビルドは掲載できない。出すなら広告なしフレーバーが別途必要。
