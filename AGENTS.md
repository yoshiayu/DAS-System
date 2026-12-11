# DAS 開発ルール

- 正式仕様の出典は「2026年度_後期チーム開発実施要項.pdf」全16ページ。項目・配点・計算・提出物を独自に変更しない。
- Java 21、Spring Boot、Next.js、TypeScript、PostgreSQL 17、Flywayを使用する。正式計算はJavaで行い、画面は結果を表示する。
- GitHubは読取専用。学生のコードは実行しない。外部AIへの学生情報送信や有料API実行には事前承認が必要。
- 未評価と講師判断による未実施を区別する。採点には判断理由を要求し、評価証拠は任意とする。分析量から点数を自動設定しない。
- 進捗と検証は docs/PROJECT_STATUS.md、docs/TEST_RESULTS.md に記録する。
- バックエンドは `./gradlew test`、フロントエンドは `npm run typecheck` と `npm run build`。PostgreSQL 17での結合試験と外部APIの実接続結果は個別に記録する。
