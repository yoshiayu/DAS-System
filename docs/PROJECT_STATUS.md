# 開発進捗

## YEASの改修進捗（2026年12月11日 JST）

| フェーズ | 進捗 | 判定の根拠 |
|---:|---:|---|
| 1 現行調査 | 100% | 採点46件・提出チェック61件、保存と帳票の経路を確認 |
| 2 企業選定と重複確認 | 2.2% | 1,000社目標に対し台帳に22社を選定。うち4社は未調査 |
| 3 個別調査 | 1.8% | 1,000社中18社で具体的な一次資料を確認 |
| 4 補助標準 | 100%（資料登録） | 指定された11資料を台帳に登録。本文・利用条件の未確認箇所は資料別に明記 |
| 5 横断分析・策定 | 100%（暫定項目） | 107項目の初案を作成。全業種の横断分析と正式基準の確定は未完了 |
| 6 DB・マスター | 100%（暫定機能） | 版、項目、出典、任意の証拠と提出物の参照を実装 |
| 7 Spring Boot | 100%（暫定機能） | 基準参照、証拠の任意化、チェックの一括保存、Excelと帳票を更新 |
| 8 Next.js | 100%（暫定機能） | 判定条件の展開、証拠選択、一括保存、JST表示を追加 |
| 9 Excel | 100%（暫定機能） | 参照用の基準・配点および任意の証拠ID・証拠名に対応 |
| 10 テスト | 100%（暫定版の受入経路） | Java 52件、Vitest 7件、Playwright 6件合格。任意の実接続5件は未実行。[実行結果](TEST_RESULTS.md) |
| 11 正式版の受入 | 0% | 有効調査1,000社・横断分析の完了が前提。暫定版の検証は実施 |

[調査集計](research/research-summary.md) · [暫定基準](standards/YEAS-v1.0.md)

| 変更範囲 | ファイル |
|---|---|
| 採点・基準・Excel | `AssessmentService.java`、`AssessmentController.java`、`AssessmentExcel.java`、`AssessmentTemplate.java`、`YeasCatalog.java` |
| 提出物・証拠・既存表示 | `EvidenceController.java`、`SchoolController.java`、`AiJobs.java`、`ReportController.java`、`ReportSections.java` |
| PostgreSQL | `V11__optional_assessment_evidence.sql`、`V12__yeas_catalog.sql`、`V13__yeas_draft_1.sql` |
| 画面 | `evaluation.tsx`、`operations.tsx`、`standards.tsx`、`api.ts`、`styles.css` |
| 試験 | `AssessmentExcelTest.java`、`PostgresIntegrationTest.java`、`assessment.e2e.ts`、`integrations.e2e.ts` |
| 運用資料・調査記録 | `AGENTS.md`、`docs/API.md`、`docs/SCORING.md`、`docs/INSTRUCTOR_GUIDE.md`、`docs/KNOWN_ISSUES.md`、`docs/PROJECT_STATUS.md`、`docs/TEST_RESULTS.md`、`docs/research/`、`docs/standards/` |

2026年12月10日（JST）。正式な評価基準を実装し、評価入力から確定済みレポート出力までローカルで通し検証した。実行環境、件数、出力内容は [テスト結果](TEST_RESULTS.md) に記録した。

| 領域 | 実装・検証状況 |
|---|---|
| 正式評価 | 46項目、61提出物チェック。1〜5名編成、役職兼務、100点換算と確定・再開に対応 |
| 入力・名簿 | アプリ内入力、チーム用の評価Excelテンプレート、Excelによる評価欄の自動入力に対応。Excel・CSV名簿は3モードの一括登録・部分更新、行別プレビュー、確定時の再検証と空テンプレートを提供 |
| 提出物 | 公式の締切日を表示し、締切日の翌日（JST）から未提出にも「期限超過」を表示。提出日時がある場合は提出時点で判定 |
| 権限 | 管理者・講師・閲覧者のログインとクラス範囲を検証。講師アカウントでの評価確定は追加確認が必要 |
| GitHub | Issue・コミットの差分同期、全期間の再取得とGitHub Actions実行結果の表示に対応。公開PRの承認レビューを実接続で確認。非公開リポジトリとProjects V2の実接続は未確認 |
| 分析 | コミット・PR・Issue、言語と使用技術、Java構造、DBとテスト成果物、提出文書を分析。JavaのPMD・Checkstyleの指摘を画面と確定帳票に出力 |
| AI | ローカルOllamaを実接続で確認。AI候補を記録し、講師が判断して正式評価に反映 |
| レポート | 学生・役職・チーム・複数チーム・クラス別出力と全クラスのPDF一括出力に対応。クラスの確定評価から共通の不足項目と教育改善案を集計 |
| 運用 | PostgreSQLのバックアップ復元を確認。Docker ComposeとWindows向けにCIを定義し、当該環境での実行は未確認 |

仕様上の残項目と外部環境の未検証範囲は [既知の課題](KNOWN_ISSUES.md) を参照。

## 2026年12月12日 フロントエンド配色

- 評価画面とログイン画面のページ背景を透明にし、入力パネルは半透明の白、サイドバーは淡い水色に変更した。主要ボタン、選択中のメニュー、フォーカスとグラフに青系のアクセントを適用した。
- ローカルのフロントエンドを本番ビルドに切り替え、既存バックエンド経由の認証APIの応答を確認した。採点・保存・認証は従来の処理を使用する。
