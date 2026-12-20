[English](README.md) | **日本語**

# Filament Tag Manager

複数規格の3Dプリンタ用フィラメントNFCタグ（およびQR／バーコードのキャッシュ）を**ロスレス中間モデル（`FilamentProfile` v2）**へ読み込み、互換タグ（現在は Anycubic ACE 形式の NTAG213/215/216）へ書き込むAndroidアプリです。将来的な TigerTag / OpenPrintTag 書込み拡張を見据え、`WriteReadiness` による書込み可否表示を備えています。

## 現在の実装状況
- NFC読取（`enableReaderMode`）：TigerTag / OpenSpool / Anycubic ACE
- 書込み：Anycubic ACE 互換形式（NTAG213/215/216・2枚連続書込み＋Verify・ロックバイト非書込み）
- ロスレス `FilamentProfile` v2 ＋ `WriteReadiness`（赤／黄＋自動補完プレビュー／緑）
- 市場シェア上位（約2σ）の常時表示素材チップ（`PLA`, `PETG`, `ABS`, `TPU`, `PA`, `ASA`, `PC`）＋カテゴリ別 `その他` ピッカー
- 初期シードJSON同梱：`app/src/main/assets/db/`（`exact_cache.json`, `domain_rules.json`）
- QRスキャンモード記憶（初回既定は `SINGLE`）・書込みボタン表示切替（Preference）
- 端末の戻るボタンをアプリ内ナビゲーションに統一（ホーム画面では2秒以内の2回押しで終了）
- **実機確認待ち:** Page 20 の色バイト順（`ABGR` / `ARGB`）は、ACE 2 Pro 実機検証用として設定画面から切替可能
- **M6（予定）:** `CameraX` + `ML Kit Barcode Scanning` によるカメラ読取統合

## ビルド方法（Android Studio）
- **Gradle 9.5** / AGP 8.7.2 / Java 25 で動作確認済み（`minSdk 29`, `compileSdk 35`）。
- 変換ロジックの単体テストはPC上でオフライン実行できます。
  ```bash
  python3 verify_codecs.py
  ```

## 免責・非スコープ
- 本アプリは非公式の互換ツールであり、Anycubic / Bambu Lab / Prusa Research / TigerTag Project とは無関係です。
- 署名付き独自タグ（Bambu Lab の RSA-2048 署名 MIFARE Classic 等）は**読取専用**です。タグのクローンや署名回避機能は意図的に実装していません。
- TigerTag 仕様および参照テーブルは CC-BY-4.0 / CC0-1.0 に準拠して参照しています。
