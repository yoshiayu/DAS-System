# YEAS 暫定案の項目と出典

資料IDの文書名とURLは[出典台帳](../research/source-register.csv)で確認できます。

| 項目ID | 項目 | 採用候補の観点 | 参照資料ID |
|---|---|---|---|
| TEAM-01 | 要件定義 | 実装の判断基準を残す | REQ・SWEBOK |
| TEAM-02 | プロトタイプ | 実装前に利用の流れを検証する | REQ・QUALITY |
| TEAM-03 | 機能完成度 | 必要な機能が実際に使えることを確認する | QUALITY・SWEBOK |
| TEAM-04 | ソースコード品質 | 第三者が安全に修正できる構造にする | GOOGLE・LINE |
| TEAM-05 | データベース | データを安全かつ一貫して扱う | SWEBOK・DENA |
| TEAM-06 | テスト・品質保証 | リリース前の品質判断を再現する | MERCARI・ASVS |
| TEAM-07 | GitHub・Issue 管理 | 開発の意図と経過を追跡する | GITHUB・GITLAB |
| TEAM-08 | 発表スライド・発表 | 成果と制約を他者が判断できるようにする | DSS・PMBOK |
| PL-01 | スケジュール・進捗管理 | 遅れに対して計画を調整する | PMBOK・SCRUM |
| PL-02 | Issue・タスク管理 | 作業と完了責任を明確にする | PMBOK・GITHUB |
| PL-03 | 各リーダーの統括 | 各分野の作業を統合する | PMBOK・ITSS |
| PL-04 | 課題・リスク管理 | リスクを早く把握し対応する | PMBOK・AWS |
| PL-05 | 報告・連絡・相談 | 判断に必要な情報を適時共有する | ITSS・DSS |
| PL-06 | 意思決定・問題解決 | 代替案を比べて決定する | PMBOK・MS |
| TL-01 | 技術選定・システム構成 | 要件に合う構成を選ぶ | MS・SWEBOK |
| TL-02 | 開発環境管理 | 環境差による再現性低下を防ぐ | SPOTIFY・AWS |
| TL-03 | コーディング規約 | 品質基準をチームで共有する | LINE・GOOGLE |
| TL-04 | コードレビュー | レビューで変更品質を担保する | GOOGLE・GITLAB |
| TL-05 | 技術的問題解決 | 再現できる手順で問題を解決する | ITSS・SWEBOK |
| TL-06 | GitHub 管理 | 安全な変更確認と統合を支える | GITHUB・GITLAB |
| TL-07 | セキュリティ管理 | チームのセキュリティ上の漏れを減らす | ASVS・AWS |
| DL-01 | 要件定義管理 | 要求を実装と検証に渡せる形にする | REQ・DSS |
| DL-02 | 基本設計管理 | 外部から見える仕様を共有する | REQ・SWEBOK |
| DL-03 | 詳細設計管理 | 実装者が処理を再現できるようにする | SWEBOK・MS |
| DL-04 | プロトタイプ管理 | プロトタイプを要件確認に使う | REQ・QUALITY |
| DL-05 | ドキュメント整合性 | 文書の記載と実動作の差を減らす | REQ・SWEBOK |
| DL-06 | 変更・更新管理 | 仕様変更に追従できる記録を残す | REQ・MS |
| DBL-01 | DB 論理設計 | 業務上の関係をデータとして整理する | SWEBOK・ITSS |
| DBL-02 | DB 物理設計 | 適切に保存・検索できる構造にする | SWEBOK・DENA |
| DBL-03 | 正規化・制約管理 | 矛盾した状態を防止する | DENA・SWEBOK |
| DBL-04 | SQL・初期データ管理 | 初期状態を再現可能にする | AWS・SWEBOK |
| DBL-05 | データ整合性 | DBとアプリの間で整合を維持する | DENA・QUALITY |
| DBL-06 | DB 変更管理 | データを維持して構造を更新する | AWS・MS |
| DBL-07 | DB セキュリティ | 保存データへのアクセスを制限する | ASVS・ITSS |
| QAL-01 | テスト計画 | 限られた時間で重要な品質を確認する | SWEBOK・MERCARI |
| QAL-02 | テスト設計 | 期待どおりか失敗も含めて区別する | SWEBOK・CYBER |
| QAL-03 | 単体テスト | 処理単位の回帰を早く発見する | CYBER・SWEBOK |
| QAL-04 | 結合テスト | 処理の境界で連携不備を発見する | SWEBOK・DENA |
| QAL-05 | 総合テスト | 利用者の操作として品質を確認する | MERCARI・QUALITY |
| QAL-06 | 不具合管理 | 修正が問題を解消したことを確認する | GITHUB・SWEBOK |
| QAL-07 | 品質管理・報告 | 品質判断に必要な情報を共有する | MERCARI・DORA |
| INDIVIDUAL-01 | 実装能力・完成度 | 担当機能を利用者が使える形にする | DSS・SWEBOK |
| INDIVIDUAL-02 | タスク遂行能力 | 引き受けた仕事を追跡可能に進める | ITSS・SCRUM |
| INDIVIDUAL-03 | コード理解度 | 自分の変更を理解し説明する | ITSS・GOOGLE |
| INDIVIDUAL-04 | チームへの貢献 | 他のメンバーが進めやすくする | DSS・LINE |
| INDIVIDUAL-05 | コミュニケーション | 必要な連絡と確認を確実に行う | DSS・ITSS |
| REQUIREMENTS-01 | アプリケーション名 | 対象を一意に識別する | REQ |
| REQUIREMENTS-02 | チーム情報 | 作業と責任の所在を示す | ITSS・PMBOK |
| REQUIREMENTS-03 | 開発背景 | 開発判断の背景を残す | REQ・DSS |
| REQUIREMENTS-04 | 開発目的 | 開発の成功条件を明確にする | REQ・PMBOK |
| REQUIREMENTS-05 | ターゲットユーザー | 利用者に合わせて設計する | DSS・REQ |
| REQUIREMENTS-06 | 課題 | 機能と課題を結び付ける | REQ・DSS |
| REQUIREMENTS-07 | アプリ概要 | 提供する価値と構成を共有する | REQ |
| REQUIREMENTS-08 | 機能要件 | 実装とテストの対象を決める | REQ・SWEBOK |
| REQUIREMENTS-09 | 非機能要件 | 品質要求を確認可能にする | QUALITY・ASVS |
| REQUIREMENTS-10 | ユーザーストーリー | 利用者の目的から機能を検討する | DSS・REQ |
| REQUIREMENTS-11 | ユースケース | 利用者とシステムの関係を整理する | REQ・SWEBOK |
| REQUIREMENTS-12 | 使用技術 | 技術選定の前提を明確にする | MS・SPOTIFY |
| REQUIREMENTS-13 | 開発スケジュール | 予定を具体的に共有する | PMBOK・SCRUM |
| REQUIREMENTS-14 | 実装範囲 | 何を完成とするか合意する | REQ・PMBOK |
| PROTOTYPE-01 | 画面構成 | 目的に沿った画面群を揃える | QUALITY・REQ |
| PROTOTYPE-02 | 画面遷移 | 操作全体のつながりを検証する | REQ・QUALITY |
| PROTOTYPE-03 | UI | 操作対象を判別できるようにする | QUALITY |
| PROTOTYPE-04 | UX | 利用者が迷わず使えるようにする | QUALITY・DSS |
| PROTOTYPE-05 | 機能イメージ | 実装前に機能イメージを共有する | REQ・SWEBOK |
| PROTOTYPE-06 | 要件との整合性 | 試作が要求を満たすか照合する | REQ |
| APPLICATION-01 | 機能実装 | 必須機能を使える状態で提供する | QUALITY・REQ |
| APPLICATION-02 | バックエンド | 説明・保守可能なバックエンドを確認する | SWEBOK・GOOGLE |
| APPLICATION-03 | フロントエンド | 画面から処理を利用可能にする | QUALITY |
| APPLICATION-04 | データベース | データを安定して保存する | DENA・SWEBOK |
| APPLICATION-05 | バリデーション | 意図しない入力で問題が起きないようにする | ASVS・SWEBOK |
| APPLICATION-06 | エラー処理 | 失敗を診断し復帰できるようにする | QUALITY・AWS |
| APPLICATION-07 | セキュリティ | 必要な範囲だけアクセスさせる | ASVS |
| APPLICATION-08 | テスト | 変更の回帰を点検できるようにする | MERCARI・CYBER・SWEBOK |
| APPLICATION-09 | 不具合修正 | 把握した不具合を修正し確認する | GITHUB・SHOPIFY |
| APPLICATION-10 | 動作確認 | 提出時の再現性を確認する | SPOTIFY・AWS |
| SLIDES-01 | 表紙 | 発表対象を識別する | REQ |
| SLIDES-02 | メンバー紹介 | 参加者と役職を説明する | PMBOK・ITSS |
| SLIDES-03 | 開発背景 | 開発の背景を伝える | DSS・REQ |
| SLIDES-04 | 開発目的 | 発表の評価軸を伝える | PMBOK・DSS |
| SLIDES-05 | ターゲットユーザー | 誰のための成果か説明する | DSS・REQ |
| SLIDES-06 | 解決する課題 | 解決の焦点を明確にする | REQ・DSS |
| SLIDES-07 | アプリ概要 | 全体像を短時間で理解できるようにする | DSS |
| SLIDES-08 | 主な機能 | 機能と利用方法を具体的に示す | QUALITY・REQ |
| SLIDES-09 | 使用技術 | 技術選定を説明する | MS・ITSS |
| SLIDES-10 | システム構成 | 主要処理の流れを伝える | SWEBOK・MS |
| SLIDES-11 | 工夫した点 | 工夫の効果を確認する | DSS・QUALITY |
| SLIDES-12 | 開発中の課題 | 開発上の学びを説明できるようにする | PMBOK・SCRUM |
| SLIDES-13 | 解決方法 | 問題への対応と結果を伝える | PMBOK・AWS |
| SLIDES-14 | 各メンバーの成果 | 個人の貢献を成果に結び付ける | ITSS・DSS |
| SLIDES-15 | 今後の改善点 | 次の改善を計画できるようにする | SCRUM・PMBOK |
| SLIDES-16 | 振り返り | 経験を次の活動に活かす | SCRUM・DSS |
| REPOSITORY-01 | ソースコード | 提出対象の全体を再現できるようにする | GITHUB・SPOTIFY |
| REPOSITORY-02 | README.md | 第三者が概要と起動手順を把握できるようにする | SPOTIFY・AWS |
| REPOSITORY-03 | 要件定義書 | 最新版の要求を参照可能にする | REQ |
| REPOSITORY-04 | プロトタイプ | 試作を追跡可能にする | REQ・QUALITY |
| REPOSITORY-05 | 基本設計書 | 外部仕様を確認可能にする | REQ・SWEBOK |
| REPOSITORY-06 | 詳細設計書 | 内部設計から実装を追えるようにする | SWEBOK・MS |
| REPOSITORY-07 | データベース設計 | データ構造と制約を共有する | SWEBOK・DENA |
| REPOSITORY-08 | SQL | データ初期化を再現する | AWS・SWEBOK |
| REPOSITORY-09 | テストコード | 重要なテストを再実行できるようにする | CYBER・SWEBOK |
| REPOSITORY-10 | テスト結果 | 品質判断を参照可能にする | MERCARI・DORA |
| REPOSITORY-11 | Issue | 課題管理を開発の記録に残す | GITHUB・PMBOK |
| REPOSITORY-12 | Commit | 変更を理由とともに追えるようにする | GITHUB・SHOPIFY・AWS |
| REPOSITORY-13 | Pull Request | 統合前の検証を記録する | GOOGLE・GITHUB・GITLAB |
| REPOSITORY-14 | 各役職の活動記録 | 役職の遂行を可視化する | ITSS・PMBOK |
| REPOSITORY-15 | 発表用スライド | 発表資料の最終版を参照可能にする | DSS・REQ |
