# 環境構築

## Docker Compose

macOSまたはWindowsでDocker DesktopとCompose v2を利用します。WindowsはWSL 2を有効にしてください。ルートの `.env.example` を `.env` にコピーし、DBと管理者用パスワードを設定します。管理者パスワードは12文字以上、UTF-8で72バイト以下です。

- 起動と再ビルドは `docker compose up -d --build`。
- ログは `docker compose logs -f backend frontend`。
- 停止は `docker compose stop`。
- ヘルスチェックは `http://localhost:8080/actuator/health`。
- 起動状態の確認は `docker compose ps`。

## macOS・Windowsで個別起動

Java 21、Node.js 20.20.0以上、PostgreSQL 17を準備し、`das_db` と所有者のロールを作成します。Spring Bootを起動するシェルに `SPRING_DATASOURCE_URL`、`SPRING_DATASOURCE_USERNAME`、`SPRING_DATASOURCE_PASSWORD`、`DAS_ADMIN_USER`、`DAS_ADMIN_PASSWORD` を設定します。HTTPのローカル環境に限り `DAS_SECURE_COOKIE=false` を指定します。

- macOSは `cd backend` の後に `./gradlew bootRun`。JavaのPATHが別バージョンなら `export JAVA_HOME=$(/usr/libexec/java_home -v 21)`。
- WindowsはPowerShellから `cd backend` の後に `.\gradlew.bat bootRun`。
- フロントエンドは別シェルで `cd frontend`、`npm ci`、`npm run dev -- --hostname 127.0.0.1`。APIのポートを変えた場合は `BACKEND_URL` を設定します。
- PDF出力には `./gradlew installReportBrowser` またはインストール済みChromiumを使用します。macOSのChromeを使う場合は `DAS_CHROMIUM_PATH` をChrome実行ファイル、`PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD` を `1` に設定します。
- GitHubプライベートリポジトリへの読み取りには `GITHUB_TOKEN` を設定します。AIは既定で無効です。

## Docker ComposeでOllamaを併用

```bash
docker compose -f compose.yaml -f compose.ollama.yaml up -d --build
docker compose -f compose.yaml -f compose.ollama.yaml exec ollama ollama pull qwen2.5:1.5b
```

モデルを変える場合は、`OLLAMA_MODEL` と `ollama pull` のモデル名を合わせます。AIを使わない場合は基本の `compose.yaml` を使用します。GitHub Projectsや非公開リポジトリには対象を読み取れるトークンを設定してください。未認証APIで上限に達したジョブは、上限解除時刻を実行履歴に表示します。

## 検証用の実接続テスト

テストはクラスと確定評価を作成するため、検証用の空のPostgreSQLを使用します。Javaの結合試験には `DAS_TEST_JDBC_URL`、`DAS_TEST_DB_USER`、`DAS_TEST_DB_PASSWORD` を設定して `./gradlew test` を実行します。ブラウザー試験には起動済みのフロントエンドURLと管理者情報を `DAS_TEST_FRONTEND`、`DAS_TEST_ADMIN_USER`、`DAS_TEST_ADMIN_PASSWORD` に設定し、`frontend` で `npm run test:e2e` を実行します。

| 環境変数を `1` に設定 | 実接続テスト |
|---|---|
| `DAS_TEST_LIVE` | DASがローカルOllamaを使用して評価候補を生成 |
| `DAS_TEST_ARCHIVE_LIVE` | 公開GitHubのソースZIPを比較。基準コミットには `DAS_TEST_GITHUB_BASELINE` を指定可能 |
| `DAS_TEST_GITHUB_LIVE` | 公開GitHubのIssue・コミット・PR・ブランチを同期 |
| `DAS_TEST_REVIEW_LIVE` | 公開PRから承認レビューを取得 |
| `DAS_TEST_DELTA_LIVE` | 公開GitHubを全期間取得し、続けて差分同期して重複がないことを確認 |

Javaの `DAS_TEST_ACTIONS_LIVE=1` は公開リポジトリのGitHub Actionsから実行結果を読み取ります。
