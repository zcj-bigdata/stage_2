package com.zcj.common;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CommonTest {

    @Test
    void tokenizerKeepsOnlyLowercaseLetters() {
        assertEquals(List.of("mr", "darcy", "s", "house"), Tokenizer.tokenize("Mr. DARCY's house!"));
        assertEquals(List.of(), Tokenizer.tokenize("123 ... ---"));
    }

    @Test
    void splitDiscardsTheStartMarkerLine() {
        String raw = "Title: X\r\n*** START OF THE PROJECT GUTENBERG EBOOK X ***\r\nHello world\r\n"
                + "*** END OF THE PROJECT GUTENBERG EBOOK X ***\r\nfooter";
        GutenbergBook.Parts parts = GutenbergBook.split(raw);
        assertEquals("Title: X", parts.header());
        assertEquals("Hello world", parts.body());
    }

    @Test
    void splitRejectsTextsWithoutMarkers() {
        assertThrows(IllegalArgumentException.class, () -> GutenbergBook.split("no markers"));
    }

    @Test
    void parsesMetadataOfASampleBook() throws Exception {
        Path sample = Path.of("..", "sample_data", "pg1342.txt");
        GutenbergBook.Parts parts = GutenbergBook.split(Files.readString(sample));
        GutenbergBook.Metadata meta = GutenbergBook.parseHeader(parts.header());

        assertEquals("Pride and Prejudice", meta.title());
        assertEquals("Jane Austen", meta.author());
        assertEquals("en", meta.language());
        assertEquals(1998, meta.year());
        // Same tokens as in Stage 1: darcy appears 432 times in the body
        assertEquals(432, Tokenizer.tokenize(parts.body()).stream().filter("darcy"::equals).count());
    }

    @Test
    void emptyMetadataFieldDoesNotConsumeTheNextLine() {
        String header = String.join("\n",
                "Title: Some Book",
                "Author:",
                "Release date: June 1, 1998 [eBook #1342]",
                "Language:   ",
                "Credits: someone");

        GutenbergBook.Metadata meta = GutenbergBook.parseHeader(header);

        assertEquals("Some Book", meta.title());
        assertNull(meta.author());     // used to be "Release date: June 1, 1998 [eBook #1342]"
        assertNull(meta.language());   // used to be "credits: someone"
        assertEquals(1998, meta.year());
    }

    @Test
    void emptyFieldWithWindowsLineEndings() {
        GutenbergBook.Metadata meta = GutenbergBook.parseHeader("Title:\r\nAuthor: Jane Austen\r\n");
        assertNull(meta.title());
        assertEquals("Jane Austen", meta.author());
    }

    @Test
    void recordFileDiscardsOnlyTheUnterminatedTail() throws Exception {
        Path file = Files.createTempFile("records", ".txt");
        Files.writeString(file, "11\n84\n13");
        assertEquals(List.of("11", "84"), RecordFile.readCompleteLines(file));
        assertEquals("11\n84\n", Files.readString(file));

        RecordFile.append(file, "1342");
        assertEquals(List.of("11", "84", "1342"), RecordFile.readCompleteLines(file));

        Files.writeString(file, "13");   // the very first append was cut
        assertEquals(List.of(), RecordFile.readCompleteLines(file));
        assertEquals(0, Files.size(file));
        assertEquals(List.of(), RecordFile.readCompleteLines(file.resolveSibling("missing.txt")));
    }

    @Test
    void rangeLayoutGroupsBooksByThousands() {
        Datalake datalake = new Datalake(Path.of("datalake"));
        assertEquals(Path.of("datalake", "ranges", "001000-001999", "1342.body.txt"), datalake.bodyPath(1342));
        assertEquals(Path.of("datalake", "ranges", "000000-000999", "84.header.txt"), datalake.headerPath(84));
    }
}
