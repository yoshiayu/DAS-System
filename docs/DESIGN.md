# 基本・詳細設計

## システム構成

```mermaid
flowchart LR
    B[ブラウザー] --> N[Next.js]
    N -->|同一オリジン API| S[Spring Boot Web MVC]
    S -->|JPA・JdbcClient| P[(PostgreSQL 17)]
    S -->|REST GET| G[GitHub API]
    S -->|任意の評価候補| A[Ollama または OpenAI]
    S -->|HTMLからPDF| C[Playwright Chromium]
```

Spring Securityがログインと書き込み権限を制御する。各サービスはクラス所属を検証してからデータを取得する。ジョブはPostgreSQLに登録し、処理待ちから実行状態への変更を原子的に行う。ワーカーはGitHubから取得した履歴とソース差分を永続化する。

## 画面遷移と連動選択

```mermaid
flowchart LR
    L[ログイン] --> D[ダッシュボード]
    D --> S[設定・監査]
    S --> U[学生管理]
    U --> T[チーム・役職]
    T --> G[GitHub・技術分析]
    T --> E[提出物・評価根拠]
    E --> I[評価入力]
    I --> C[総合評価・比較]
    C --> R[レポート出力]
    D --> M[評価基準]
```

クラスを選択すると、そのクラスのチームを取得し、チーム・学生・役職をリセットする。チームを選択すると、そのチームの学生だけを取得し、学生と役職をリセットする。学生を選択すると、その学生の当該チームでの役職だけを表示する。

評価入力で学生の指定がない場合はチーム共通評価を表示する。学生を選択すると個人開発と役職別のタブを表示する。役職を選択すると該当の評価項目を表示する。別の役職を選ぶ前に下書きを保存する。役職の逆引きはクラスに限定する。

## 採点データの流れ

評価セッションがクラスと正式評価マスターのバージョンを固定する。チーム単位で更新ロックを取得し、クライアントのリビジョンを照合してから変更を反映する。確定時はマスター、氏名、配点、採点明細、チーム集計を同じトランザクションで保存し、監査ログを記録する。再開時は再開理由と確定時点の内容を記録する。

## ER図

```mermaid
erDiagram
    classes ||--o{ students : has
    classes ||--o{ teams : has
    classes ||--o| evaluation_sessions : holds
    accounts ||--o{ account_classes : assigned
    classes ||--o{ account_classes : scoped
    teams ||--o{ team_members : includes
    students ||--o| team_members : participates
    team_members ||--o{ role_assignments : holds
    role_master ||--o{ role_assignments : types
    rubric_versions ||--o{ rubric_items : defines
    rubric_versions ||--o{ checklist_items : defines
    rubric_versions ||--o{ evaluation_sessions : pins
    evaluation_sessions ||--o{ team_assessments : records
    teams ||--o{ team_assessments : receives
    team_assessments ||--o{ assessment_items : contains
    teams ||--o{ evidence : owns
    evidence ||--o{ assessment_items : supports
    teams ||--o{ deliverables : submits
    teams ||--o{ deliverable_checks : reviews
    teams ||--o{ repositories : links
    repositories ||--o{ jobs : runs
```
