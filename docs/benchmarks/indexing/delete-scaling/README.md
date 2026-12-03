# Re-indexing cost vs. datamart size (Stage 2 feedback)

**Question.** Does re-indexing a book get slower as the datamart grows, and does an index
on `postings(book_id)` remove that growth?

The 30- and 100-book pipeline runs of Stage 2 changed other conditions besides the number
of books, so their difference cannot be attributed to the document count alone. Here only
the starting size of the datamart changes: the same batch is applied to datamarts of
25, 50, 100 and 200 books, with and without `idx_postings_book`.

## Java benchmark (the one to report)

`indexing-service/src/test/java/com/zcj/indexing/DeleteScalingBenchmark.java` (JMH)

| Parameter | Values |
|-----------|--------|
| `startingBooks` | 25, 50, 100, 200 (the five sample books repeated with synthetic ids) |
| `postingsIndex` | `false` = Stage 2 schema, `true` = corrected schema |

| Benchmark | What it measures |
|-----------|------------------|
| `deleteOneBook` | `DELETE FROM postings WHERE book_id = ?` for one book, rolled back (size unchanged) |
| `reindexSameBatch` | Re-index the same 5 books already in the datamart (DELETE + INSERT, committed) |

```bash
./mvnw -q install -DskipTests -pl common -am
./mvnw -q -pl indexing-service test-compile exec:exec \
  -Dbenchmark.args="DeleteScalingBenchmark -rf csv -rff docs/benchmarks/indexing/delete-scaling/delete_scaling_jmh.csv"
```

Record the host (CPU, RAM, disk, OS, Java) next to the CSV, as in the other benchmark folders.

## Preliminary check (Python sqlite3, not the Java service)

`sqlite_simulation.py` reproduces the `postings` schema and the tokenizer with Python's
`sqlite3` and times the DELETE of one book (median of 7, rolled back). It was run on a
Linux cloud container, not on the lab host, so only the trend is meaningful:

| Books | Postings | DELETE without index (ms) | DELETE with index (ms) |
|------:|---------:|--------------------------:|-----------------------:|
| 25 | 168 980 | 13.2 | 15.2 |
| 50 | 337 960 | 23.1 | 17.2 |
| 100 | 675 920 | 35.7 | 22.5 |
| 200 | 1 351 840 | 70.3 | 18.6 |

(`sqlite_simulation.csv`. A single run with 7 repetitions per point; the values with the
index fluctuate by a few ms between runs, the linear growth without it is stable.)

Without the index the DELETE scans the whole `postings` table (the primary key starts with
`term`), so its cost grows linearly with the datamart. With the index it reads only the
rows of the book. The remaining growth comes from maintaining two B-trees, not from a full
scan. With very small datamarts (25 books) the index costs slightly more, because the
DELETE also has to update it.
