"""Count only eligible, uniquely identified companies in the research ledger."""
import csv
from collections import Counter
from pathlib import Path

directory = Path(__file__).parent
with (directory / "source-register.csv").open(encoding="utf-8-sig", newline="") as handle:
    sources = {row["source_id"]: row for row in csv.DictReader(handle)}
with (directory / "company-research.csv").open(encoding="utf-8-sig", newline="") as handle:
    records = list(csv.DictReader(handle))

ids = set()
names = set()
count_by_category = Counter()
source_ids = set()
statuses = Counter()
for row in records:
    statuses[row["status"]] += 1
    if row["status"] != "VALID":
        continue
    source = sources[row["source_id"]]
    company = row["company_id"]
    name = row["company_name"].casefold().strip()
    if company in ids or name in names:
        raise ValueError(f"重複した有効企業 {company}")
    if source["url"] != row["url"] or any(not row[key].strip() for key in ("finding", "usable_element", "decision", "researched_at_jst")):
        raise ValueError(f"有効根拠が不足 {company}")
    ids.add(company)
    names.add(name)
    source_ids.add(row["source_id"])
    count_by_category[row["category"]] += 1

print(f"有効調査 {len(ids)}社 / 1000社")
print(f"目標までの未確認 {max(0, 1000 - len(ids))}社 / 台帳で調査待ち {statuses['PENDING']}社")
print(f"企業の有効出典 {len(source_ids)}件 / 補助標準 {sum(source['type']=='STD' for source in sources.values())}件")
print(f"重複除外 {statuses['DUPLICATE']}件 / 資料不足 {statuses['NO_SOURCE']}件")
for category, count in sorted(count_by_category.items()):
    print(f"{category} {count}社")
