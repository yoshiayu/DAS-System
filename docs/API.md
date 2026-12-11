# API設計

すべて `/api/v1` 配下です。OpenAPIはバックエンドの `/v3/api-docs`、Swagger UIは `/swagger-ui.html` を管理者セッションで参照できます。更新は取得したCSRFヘッダーを付与します。リクエストの形式は、ログインがURLエンコード、提出物登録がmultipart、その他の更新がJSONです。

| 領域 | パス | 主な入力と戻り値 |
|---|---|---|
| ログイン | GET /auth/csrf、GET /auth/me、POST /auth/login、POST /auth/logout | CSRF、現在の権限、セッション |
| クラス | GET/POST /classes、GET /academic-years、GET /semesters、GET /evaluation-sessions | 年度・学期・クラス、固定評価基準 |
| アカウント | POST /accounts | ユーザー名、パスワード、権限、担当クラス |
| 学生 | GET/POST /students、GET/PUT/DELETE /students/{id} | 学籍情報。DELETEは無効化 |
| 学生一括取り込み | POST /students/import/preview、POST /students/import/excel-preview、POST /students/import/csv-preview、POST /students/import | 共通プレビューと確定。既存対象はクラスIDと学籍番号で識別 |
| チーム | GET /classes/{classId}/teams、GET/POST /teams、GET/PUT /teams/{id} | `format` は1〜5の人数。`members` では各学生の `roles` に複数役職を指定可能 |
| 役職・候補 | GET /teams/{id}/members、GET /teams/{id}/members/{studentId}/roles、GET /roles、GET /roles/{role}/members | 連動候補と役職逆引き |
| 成果物 | GET/POST /deliverables、GET /deliverables/{id}/download、GET /deliverable-checks、PUT /deliverable-checks/{code} | teamId、ファイルまたはURL、照合状態 |
| 根拠 | GET/POST /evidence | teamId、確認内容、参照URL |
| GitHub | GET/POST /repositories、POST /repositories/{id}/connection-test、POST /repositories/{id}/sync、GET /github/{kind} | ref、同期ジョブID、収集結果 |
| 分析 | POST /analysis/jobs、GET /analysis/jobs/{id}、GET /analysis/{kind} | repositoryId、状態と結果 |
| フェーズ | PUT /evaluation-sessions/{id}/phase | 管理者操作で最終審査を開始 |
| 基準 | GET /rubrics、GET /rubrics/{id}/items | 版と出典付き評価項目 |
| 評価 | GET /assessments/teams/{id}、GET /assessments/students/{id}、GET /assessments、PUT /assessments/draft、POST /assessments/item-preview、POST /assessments/import/preview、POST /assessments/{calculate,finalize,reopen} | sessionId、teamId、revision、変更項目または理由 |
| AI | GET /ai/status、GET /ai/results、POST /ai/analyze | 項目コードと根拠を渡し、独立した候補を返す |
| 集計 | GET /dashboard、GET /charts/comparison | classId、sessionId。ダッシュボード数値と評価結果 |
| 出力 | GET /reports/download、POST /reports/generate | classId、sessionId、任意のチーム・学生・役職、format |
| 監査 | GET /audit-logs | classIdの操作履歴 |

HTTP 400は入力不正、401は未認証、403は権限不足、404は対象なし、409は状態競合、502は外部連携失敗です。

## 追加エンドポイント

| API | 入出力 |
|---|---|
| `POST /students/import/excel-preview`、`POST /students/import/csv-preview` | multipartの `classId`、`file`、任意の `mode`（`INSERT_ONLY`、`UPDATE_ONLY`、既定の `UPSERT`）。行別内訳・変更前後・エラー・`revision` を返す |
| `POST /students/import/preview` | JSONの `classId`、`text`（タブ区切り）、任意の `mode`。同じプレビューを返す |
| `POST /students/import` | `classId`、`mode`、`rows`（プレビュー各行の `source`）、`revision`。同じ状態を再確認して1トランザクションで確定する。状態が変わった場合は `applied:false` と再プレビューを返す |
| `PUT /students/{id}/class` | 未所属・未評価の学生を `classId` のクラスに移動。両クラスの書き込み権限が必要 |
| `GET /students/{id}/profile` | 学生情報、所属チーム、評価と参照できる根拠、本人に帰属した活動 |
| `GET /assessments/import/template` | `sessionId` と `teamId` を指定し、最終審査の未確定チーム用の `.xlsx` をダウンロード |
| `GET /yeas/catalog` | `classId` と任意の `version`。対応する版、暫定状態、項目ごとの判定条件・出典を返す |
| `PUT /deliverable-checks/batch` | `teamId`、`rubricId`、`checks`（`code`・`status`・`note`）で最大61項目を一括保存 |
| `GET /deliverables/{id}/content-review` | 添付の抽出本文と、対象区分のチェック項目名との一致 |
| `POST /repositories/{repoId}/sync` | `from` と `to` でJST日付を指定。日付省略時は差分同期を試みる。`{"full":true}` で保存済みの結果を使わずに取得 |
| `GET /github/workflows` | `repositoryId` で同期済みのGitHub Actions実行結果と取得状態を取得 |
| `GET /github/issue-classifications` | リポジトリ内の講師による分類 |
| `PUT /github/issues/{number}/classification` | リポジトリIDと分類を指定してDAS内に保存する |
| `GET /analysis/comparison` | クラス内の技術・言語の比較データ |
| `POST /ai/analyze` | 対象チーム、学生、項目、根拠を指定してジョブIDを受け取る |
| `GET /ai/jobs` / `GET /ai/jobs/{id}` | ジョブ状態と生成結果 |
| `GET /ai/results` / `POST /ai/results/{id}/review` | 候補の取得と講師判断履歴の記録 |
| `GET /assessments/narrative` / `PUT /assessments/narrative` | 講師所見の表示・保存。確定した評価の所見は再開してから編集する |
| `GET /charts/roles` | 確定済みの担当役職に対応する点数 |
| `GET /reports/download` | PDF・XLSX・CSV・JSON・PNG・SVG・ZIP。単一チームは `teamId`、複数チームは `teamIds`（カンマ区切りのID）で指定。POSTでは `teamIds` を配列で指定できる。 |
| `GET /reports/class-bundle` | 指定クラスまたは閲覧可能な全クラスのPDFをZIPで返す |
