package com.zcj.indexing;

import com.zcj.common.Database;
import com.zcj.common.Datalake;
import com.zcj.common.GutenbergBook;
import org.openjdk.jmh.annotations.*;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Scaling of re-indexing with the size of the datamart (feedback of Stage 2).
 *
 * The 30- and 100-book pipeline runs of Stage 2 changed other conditions besides the number
 * of books, so they cannot isolate the cost of {@code DELETE FROM postings WHERE book_id = ?}.
 * Here only the starting size of the datamart changes: every datamart is built with
 * {@code startingBooks} books (the five sample books repeated with synthetic ids), and every
 * operation applies the same batch to it.
 *
 * <ul>
 *   <li>{@code deleteOneBook}: the DELETE of one book, inside a transaction that is rolled
 *       back, so the datamart never changes size.</li>
 *   <li>{@code reindexSameBatch}: re-indexes the same {@value #BATCH} books already in the
 *       datamart (each one DELETE + INSERT, committed). Re-indexing replaces the rows, so
 *       the size of the datamart stays at {@code startingBooks}.</li>
 * </ul>
 *
 * {@code postingsIndex=false} drops {@code idx_postings_book} to reproduce the Stage 2
 * schema; {@code true} is the corrected schema.
 *
 * Run from the repository root (about 10 minutes):
 * <pre>
 * ./mvnw -q install -DskipTests -pl common -am
 * ./mvnw -q -pl indexing-service test-compile exec:exec \
 *   -Dbenchmark.args="DeleteScalingBenchmark -rf csv -rff docs/benchmarks/indexing/delete-scaling.csv"
 * </pre>
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
@Fork(1)
@State(Scope.Benchmark)
public class DeleteScalingBenchmark {

    private static final List<Integer> SAMPLE_IDS = List.of(11, 84, 98, 1342, 1661);
    /** Synthetic ids: copy k of sample book s gets the id s * 1000 + k (e.g. 1342003). */
    private static final int BATCH = 5;

    @Param({"25", "50", "100", "200"})
    public int startingBooks;

    @Param({"false", "true"})
    public boolean postingsIndex;

    private Path folder;
    private Datalake datalake;
    private Connection connection;
    private PreparedStatement delete;
    /** The first BATCH books of the datamart: one copy of each sample book. */
    private int[] batch;

    @Setup(Level.Trial)
    public void setUp() throws Exception {
        Path samples = Path.of("sample_data").toAbsolutePath();
        folder = Files.createTempDirectory("delete-scaling-");
        datalake = new Datalake(folder.resolve("datalake"));
        connection = Database.open(folder.resolve("datamart.db").toString());
        Database.createSchema(connection);
        if (!postingsIndex) {
            try (Statement st = connection.createStatement()) {
                st.execute("DROP INDEX IF EXISTS idx_postings_book");
            }
        }

        batch = new int[BATCH];
        for (int i = 0; i < startingBooks; i++) {
            int sample = SAMPLE_IDS.get(i % SAMPLE_IDS.size());
            int bookId = sample * 1000 + i / SAMPLE_IDS.size();
            GutenbergBook.Parts parts = GutenbergBook.split(
                    Files.readString(samples.resolve("pg" + sample + ".txt"), StandardCharsets.UTF_8));
            Files.createDirectories(datalake.rangeDir(bookId));
            Files.writeString(datalake.bodyPath(bookId), parts.body(), StandardCharsets.UTF_8);
            Files.writeString(datalake.headerPath(bookId), parts.header(), StandardCharsets.UTF_8);
            BookIndexer.indexBook(connection, datalake, bookId);
            if (i < BATCH) {
                batch[i] = bookId;
            }
        }
        try (Statement st = connection.createStatement();
             ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM postings")) {
            rs.next();
            System.out.printf("%n[delete-scaling] %d books, %d postings, idx_postings_book=%s%n",
                    startingBooks, rs.getLong(1), postingsIndex);
        }
        delete = connection.prepareStatement("DELETE FROM postings WHERE book_id = ?");
    }

    @TearDown(Level.Trial)
    public void tearDown() throws Exception {
        delete.close();
        connection.close();
        try (Stream<Path> files = Files.walk(folder)) {
            for (Path p : files.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(p);
            }
        }
    }

    @Benchmark
    public int deleteOneBook() throws Exception {
        connection.setAutoCommit(false);
        try {
            delete.setInt(1, batch[0]);
            return delete.executeUpdate();
        } finally {
            connection.rollback();
            connection.setAutoCommit(true);
        }
    }

    @Benchmark
    public int reindexSameBatch() throws Exception {
        int postings = 0;
        for (int bookId : batch) {
            postings += BookIndexer.indexBook(connection, datalake, bookId).uniqueTerms();
        }
        return postings;
    }
}
