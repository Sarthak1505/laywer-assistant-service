# Local sample data

Fake data for trying endpoints on your **local** Docker database (`lawyer-pg`). Never run against a real database.

| Script | What it does |
|---|---|
| `seed-due-cases.sql` | Adds a fake lawyer ("Sample Advocate", `SAMPLE/1/2020`) and 7 fake cases around today's date, some linked to Yashdeep. Safe to run twice. |
| `remove-sample-data.sql` | Deletes exactly that fake data. Real cases are untouched. |

```sh
cd lawyer-service
docker exec -i lawyer-pg psql -U postgres -d lawyerAssistant < dev-data/seed-due-cases.sql
docker exec -i lawyer-pg psql -U postgres -d lawyerAssistant < dev-data/remove-sample-data.sql
```

Fake CNRs all contain `99990`; fake titles start with `SAMPLE:`.
