# DAS | チーム開発総合評価・技術分析システム

講師向けの審査会評価ワークスペースです。学生とチームの管理、提出物と根拠の確認、GitHub活動・ソース差分・技術分析、正式評価の記録・確定、レーダー表示、PDF・Excel・CSV・JSON・PNG・SVG・ZIP出力を扱います。

## 起動

Docker Composeと、3000、8080、5432番の空きポートがある環境で実行します。

```sh
cp .env.example .env
# .env に POSTGRES_PASSWORD と DAS_ADMIN_PASSWORD を設定
docker compose up -d --build
```

ブラウザーで <http://localhost:3000> を開き、`DAS_ADMIN_USER` と `DAS_ADMIN_PASSWORD` でログインします。管理者の初回作成時にパスワードを使用します。.env の値を後から変更しても、既存アカウントのパスワードは変わりません。開発環境に別のPostgreSQLが稼働中なら `POSTGRES_PORT` を変更できます。環境別の手順は [環境構築](docs/SETUP.md) を参照してください。

## 通常の操作

1. 設定でクラスと講師アカウントを登録します。2026年度後期のクラスには公式評価基準が割り当てられます。
2. 学生は画面入力または既存Excelから登録できます。学生、チーム、担当役職を登録します。既存アプリを使うチームでは提供時点のコミットやタグを設定します。
3. 提出物と評価根拠を登録し、必要に応じてGitHub同期とコード分析を実行します。
4. 最終審査を開始し、評価入力でチーム・メンバー・役職を選択します。画面で直接入力するか、既存のExcelを読み込んで入力欄に反映します。
5. 根拠と判断を記録し、全項目が揃ったチームを確定します。
6. 確定した評価は評価画面から最終レポートPDFを出力できます。複数チームまたはクラス全体の出力には「レポート出力」を使います。

操作の詳細は [講師向けマニュアル](docs/INSTRUCTOR_GUIDE.md) を参照してください。

## 外部連携

公開リポジトリはトークンなしで読み取れます。非公開リポジトリやProjectsの項目には読み取り権限のあるトークンを設定します。AI支援を利用する場合は、ローカルOllamaまたは設定済みのOpenAIを選べます。動作構成と設定例は [環境構築](docs/SETUP.md) を参照してください。

## 仕様と検証

- [要件定義](docs/REQUIREMENTS.md) と [開発計画](docs/DEVELOPMENT_PLAN.md)
- [基本・詳細設計と構成図、画面遷移図、ER図](docs/DESIGN.md)
- [テーブル定義](docs/DATABASE.md) と [API仕様](docs/API.md)
- [採点仕様](docs/SCORING.md) と [トレーサビリティ](docs/TRACEABILITY.md)
- [分析とグラフ仕様](docs/ANALYSIS.md)
- [テスト仕様](docs/TEST_SPEC.md) と [結果](docs/TEST_RESULTS.md)
- [セキュリティ設定](docs/SECURITY.md) と [バックアップ・復旧](docs/RECOVERY.md)
- [開発状況](docs/PROJECT_STATUS.md)、[設計判断](docs/DECISIONS.md)、[既知の課題](docs/KNOWN_ISSUES.md)
