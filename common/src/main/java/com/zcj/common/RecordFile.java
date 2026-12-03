package com.zcj.common;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Append-only record files with one record per line ("1342\n").
 *
 * A record is complete only when its line ends with '\n': {@link #append} writes the id and
 * the newline in one write and forces them to disk. If a crash cuts an append, the file
 * ends with an unterminated record ("13" instead of "1342\n"). That fragment can look like
 * a valid id, so it must never be replayed: {@link #readCompleteLines} truncates the file
 * back to the end of the last complete line before returning the records.
 */
public final class RecordFile {

    private RecordFile() {
    }

    /**
     * Returns the complete lines of the file (empty list if it does not exist), after
     * removing an unterminated last record left by a crash.
     */
    public static List<String> readCompleteLines(Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            return List.of();
        }
        discardUnterminatedTail(file);
        return new ArrayList<>(Files.readAllLines(file, StandardCharsets.UTF_8));
    }

    /**
     * Truncates the file after its last '\n'. Returns the number of bytes removed
     * (0 if the file already ended with a complete line).
     */
    public static long discardUnterminatedTail(Path file) throws IOException {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.READ, StandardOpenOption.WRITE)) {
            long size = channel.size();
            long keep = size;
            ByteBuffer one = ByteBuffer.allocate(1);
            while (keep > 0) {
                one.clear();
                channel.read(one, keep - 1);
                if (one.get(0) == '\n') {
                    break;
                }
                keep--;
            }
            if (keep < size) {
                channel.truncate(keep);
                channel.force(true);
            }
            return size - keep;
        }
    }

    /** Appends one complete line and forces it to disk before returning. */
    public static void append(Path file, String line) throws IOException {
        try (FileChannel channel = FileChannel.open(file, StandardOpenOption.CREATE,
                StandardOpenOption.WRITE, StandardOpenOption.APPEND)) {
            ByteBuffer buffer = ByteBuffer.wrap((line + "\n").getBytes(StandardCharsets.UTF_8));
            while (buffer.hasRemaining()) {
                channel.write(buffer);
            }
            channel.force(true);
        }
    }
}
