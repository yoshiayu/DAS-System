# バックアップ・復旧

評価確定スナップショット、根拠、添付ファイル、操作履歴はすべてPostgreSQL内にあります。例ではComposeのDBサービスと既定のDB名を使用します。

```sh
docker compose exec -T postgres pg_dump -U das_app -Fc das_db > das_db.dump
```

バックアップはアクセス制御した保管先に暗号化して保存します。復旧時は別名のデータベースを用意し、先に復旧結果を確認します。

```sh
docker compose exec -T postgres createdb -U das_app das_recovery
docker compose exec -T postgres pg_restore -U das_app -d das_recovery --exit-on-error < das_db.dump
```

復旧先へ接続したDASでFlywayの履歴、クラスと評価件数、指定チームの確定得点、提出物の参照を確認します。
