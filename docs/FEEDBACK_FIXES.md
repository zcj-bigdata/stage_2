# Stage 2 feedback: corrections

| # | Finding | Repair | Regression test |
|---|---------|--------|-----------------|
| 1 | An empty metadata field (`Author:` with nothing after it) took the next line as its value | `GutenbergBook`: the value must be on the label's line (`[ \t]*([^\r\n]*)` instead of `\s*(.+)`); an empty value gives `null` | `CommonTest.emptyMetadataFieldDoesNotConsumeTheNextLine`, `emptyFieldWithWindowsLineEndings` |
| 2 | An unterminated numeric record (`13` left by a crash while appending `1342\n`) was ended with `\n` and replayed as a valid id | New `common/RecordFile`: on load, truncates the file after its last `\n`, so the fragment is never replayed; used by `ControlState` and `IngestionService` | `CommonTest.recordFileDiscardsOnlyTheUnterminatedTail`, `ControlStateTest.unterminatedNumericRecordIsDiscardedBeforeReplay`, updated `IngestionServiceTest.lineCutByACrashIsNotGluedToTheNextId` |
| 3 | On Java 17 the request timeout only covers the headers: a stalled body blocks the Control Module | `ServiceClient`: `sendAsync` + `get(timeout)` over the whole body; on expiry the exchange is cancelled and `HttpTimeoutException` is thrown (same type as before, so `Orchestrator` is unchanged) | `ServiceClientTest.stalledBodyIsCutAtTheDeadline` (a server that sends headers and part of the body, then stalls) |
| 4 | `DELETE FROM postings WHERE book_id = ?` scanned the whole table | `Database.createSchema`: `CREATE INDEX IF NOT EXISTS idx_postings_book ON postings(book_id)` (also added to existing datamarts on start-up) | `DeleteScalingBenchmark` + `docs/benchmarks/indexing/delete-scaling/` |

Verification: run `./mvnw clean package` (all tests, previous 48 + new).
