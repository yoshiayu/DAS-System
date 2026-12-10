# 設計判断

- Java 21とGradle 9.2.1を選択した。Java 21で起動・ビルドする条件を満たし、Spring Boot 4.0.10はGradle 9系に対応する。BootのBOMでSpring、JPA、Jackson、Flyway、JDBC、テスト依存関係を管理する。[Spring Boot公式](https://docs.spring.io/spring-boot/4.0/installing.html)
- Next.js 16.5.1とReact 19.2.9を固定した。Next.js 16系はActive LTSかつ手元のNode.js 20.20.0の条件を満たす。解決済みのバージョンはpackage-lock.jsonを使用する。[Next.jsサポートポリシー](https://nextjs.org/support-policy)
- PostgreSQL 17.12を使用する。Flyway PostgreSQLモジュールを追加し、DBスキーマとマスターの変更を履歴化する。[PostgreSQL 17.12](https://www.postgresql.org/docs/17/) [Flyway公式](https://documentation.red-gate.com/flyway/reference/database-driver-reference/postgresql-database)
- 役職編成は全5役職を1件ずつ割り当てる。兼任者、個人開発ともに正式評価の役職点は担当分の平均とする。表示は小数第2位までを基本とし、ランク判定は丸め前の値で行う。
- 開発期間から最終審査への切り替えは、管理者が審査実施時点を確認して操作する。PDFにある提出期限は成果物ごとに表示する。
- リビジョンとDBロックを併用し、確定したマスターと採点内容をスナップショットとして保存する。
- 端末の既存PostgreSQLと分離するため、検証には一時領域に構築したPostgreSQL 17.12の55432番を使用した。
