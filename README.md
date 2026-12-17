# 文字で鳴るカレンダーアラーム / Calendar Keyword Alarm

カレンダーの予定に含まれる文字列(キーワード)でアラームを設定できるAndroidアプリです。
Googleカレンダーと同期された予定を含む、端末カレンダーを読み取ります。

An Android alarm app driven by keywords in your calendar events.
Reads the device calendar provider, including synced Google Calendar events.

## 機能 / Features

- キーワード部分一致 / 正規表現、対象フィールド(タイトル・説明・場所)
- 時刻モード: 開始の○分前/後、時刻指定(当日/前日の○時○分)
- 曜日フィルタ、予定開始の時間帯フィルタ
- 対象カレンダーのON/OFF、サウンド選択、バイブ、スヌーズ
- 次のアラーム一覧、再起動後の復元、カレンダー変更時の再スケジュール
- 日本語 / English UI
- アプリ内更新(GitHub版のみ): GitHub Releases確認、APKダウンロード、インストール確認画面へ。
  Shizuku連携が有効なら確認画面なしのサイレントインストールも可能(任意)

- Keyword substring / regex matching on title, description, or location
- Offset mode (minutes before/after start) and fixed-time mode (same day / day before)
- Weekday and event start-time filters, per-calendar toggles, sound, vibration, snooze
- Upcoming alarms list, boot restore, reschedule on calendar changes
- Japanese / English UI
- In-app updates (GitHub flavor): checks GitHub Releases, downloads the APK,
  and opens the system installer. Optional silent install via Shizuku.

## プライバシー / Privacy

カレンダーの内容は端末外へ送信されません。OAuthやGoogle APIキーは使いません。
Calendar data never leaves the device. No OAuth, no Google API key.
詳細は [docs/PRIVACY_POLICY.md](docs/PRIVACY_POLICY.md)。

## 広告について / Ads

無料版にはAdMob広告が表示されます。公開ソースにはGoogle公式テスト広告IDのみを含み、
本番IDはストア向けビルド時に注入します(リポジトリへコミットしません)。
The free version shows AdMob ads. This repository contains only Google's official
test ad IDs; production IDs are injected at build time for store builds and are
never committed. See [docs/ADS_AND_RELEASE.md](docs/ADS_AND_RELEASE.md).

## ビルド / Build

- JDK 17、Android SDK(compileSdk 36 / targetSdk 36 / minSdk 26)
- `local.properties` に `sdk.dir` を設定
- GitHub版: `gradlew assembleGithubDebug` / `gradlew testGithubDebugUnitTest`
- Play版(更新チェッカー無効): `gradlew assemblePlayDebug`
- 署名付きrelease手順は [docs/ADS_AND_RELEASE.md](docs/ADS_AND_RELEASE.md)

## ライセンス / License

GPL-3.0([LICENSE](LICENSE))。Shizuku API(MIT)等のサードパーティ表記は
[docs/THIRD_PARTY_NOTICES.md](docs/THIRD_PARTY_NOTICES.md)。
