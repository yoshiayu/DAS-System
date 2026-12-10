# テーブル定義

型、必須列、制約とインデックスの完全な定義は [Flyway V1](../backend/src/main/resources/db/migration/V1__schema.sql) に記載する。[V2](../backend/src/main/resources/db/migration/V2__official_2026_late.sql) は正式マスター、[V3](../backend/src/main/resources/db/migration/V3__ai_scope.sql) はAI候補の参照制約を定義する。

| テーブル | 主キー | 内容 |
|---|---|---|
| accounts | username | ログイン、パスワードハッシュ、システム権限 |
| classes | id | 年度、学期、クラス |
| account_classes | username, class_id | 講師・閲覧者の参照範囲 |
| students | id | クラス、学籍番号、氏名、GitHubアカウント |
| teams | id | クラス、チーム名、開発形式、プロジェクト、ベースライン |
| team_members | team_id, student_id | チーム所属。クラス一致を複合外部キーで保証 |
| role_master | code | PDF定義の役職と責任 |
| role_assignments | team_id, role_code | 学生の役職。兼任時は複数行 |
| rubric_versions | id | 年度、学期、PDF名、SHA-256、有効状態 |
| rubric_items | rubric_id, code | 評価項目、順序、ページ、配点 |
| checklist_items | rubric_id, code | 提出物区分、提出期限、出典 |
| evaluation_sessions | id | クラスと固定評価基準、フェーズ |
| team_assessments | session_id, team_id | リビジョン、確定情報、JSONスナップショット |
| assessment_items | session_id, team_id, student_key, item_code | 採点段階、根拠、判断、置換活動。student_key=0 はチーム共通 |
| evidence | id | 根拠名、検証記録、参照URL、登録者 |
| deliverables | id | 区分、ファイル名とバイト列またはURL、提出日時 |
| deliverable_checks | team_id, rubric_id, item_code | 確認状態、メモ |
| repositories | id | GitHubオーナー、リポジトリ、参照 |
| jobs | id | 永続分析ジョブ、実行状態、結果JSON |
| ai_results | id | 独立したAI候補、モデル、プロンプトハッシュ |
| audit_logs | id | 操作アカウント、日時、対象、変更情報 |

既存のマイグレーションを適用済みの環境ではSQLを変更せず、新しいバージョンで変更する。日時は `timestamptz`、提出期限は `date`、UIの表示は Asia/Tokyo。
