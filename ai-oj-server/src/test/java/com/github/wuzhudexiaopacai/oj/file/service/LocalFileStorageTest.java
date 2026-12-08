package com.github.wuzhudexiaopacai.oj.file.service;

import com.github.wuzhudexiaopacai.oj.common.core.exception.BizException;
import com.github.wuzhudexiaopacai.oj.file.config.FileUploadProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LocalFileStorageTest {

    @TempDir
    Path tempDir;

    private LocalFileStorage storage;

    @BeforeEach
    void setUp() {
        FileUploadProperties properties = new FileUploadProperties();
        properties.setStorageRoot(tempDir.toString());
        storage = new LocalFileStorage(properties);
    }

    @Test
    void shouldMergeChunksInOrderAndCleanThem() throws Exception {
        write("chunks/md5/1", "hello ");
        write("chunks/md5/2", "world");

        storage.merge("files/md5/case.in", List.of("chunks/md5/1", "chunks/md5/2"), 11);

        assertEquals("hello world", storage.readText("files/md5/case.in", 100));
        storage.deleteChunks("md5");
        assertFalse(Files.exists(tempDir.resolve("chunks/md5")));
    }

    @Test
    void shouldNotPublishMergedFileWhenSizeMismatches() throws Exception {
        write("chunks/md5/1", "abc");

        assertThrows(IOException.class,
                () -> storage.merge("files/md5/case.in", List.of("chunks/md5/1"), 4));

        assertFalse(storage.exists("files/md5/case.in"));
        assertTrue(storage.exists("chunks/md5/1"));
    }

    @Test
    void shouldRejectPathTraversalAndAbsolutePaths() {
        assertThrows(BizException.class, () -> storage.exists("../outside"));
        assertThrows(BizException.class, () -> storage.exists("files/../../outside"));
        assertThrows(BizException.class, () -> storage.resource(tempDir.resolve("outside").toString()));
    }

    @Test
    void shouldLimitTextReads() throws Exception {
        write("files/md5/large.in", "123456");

        assertThrows(BizException.class, () -> storage.readText("files/md5/large.in", 5));
    }

    private void write(String key, String value) throws IOException {
        storage.write(key, new ByteArrayInputStream(value.getBytes(StandardCharsets.UTF_8)));
    }
}
