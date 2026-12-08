package com.github.wuzhudexiaopacai.oj.file.service;

import com.github.wuzhudexiaopacai.oj.common.core.exception.BizException;
import com.github.wuzhudexiaopacai.oj.common.core.result.ResultCode;
import com.github.wuzhudexiaopacai.oj.file.config.FileUploadProperties;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * 本地文件存储。业务文件与头像均限制在配置的存储根目录内。
 */
@Component
public class LocalFileStorage {

    private final Path storageRoot;

    public LocalFileStorage(FileUploadProperties properties) {
        this.storageRoot = Path.of(properties.getStorageRoot()).toAbsolutePath().normalize();
        try {
            Files.createDirectories(storageRoot.resolve("chunks"));
            Files.createDirectories(storageRoot.resolve("files"));
            Files.createDirectories(storageRoot.resolve("avatar"));
        } catch (IOException e) {
            throw new IllegalStateException("无法初始化本地文件存储目录: " + storageRoot, e);
        }
    }

    public void write(String objectKey, InputStream inputStream) throws IOException {
        Path target = resolve(objectKey);
        Files.createDirectories(target.getParent());
        Path temp = Files.createTempFile(target.getParent(), ".upload-", ".tmp");
        try {
            Files.copy(inputStream, temp, StandardCopyOption.REPLACE_EXISTING);
            moveAtomically(temp, target);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    public void merge(String objectKey, List<String> chunkKeys, long expectedSize) throws IOException {
        Path target = resolve(objectKey);
        Files.createDirectories(target.getParent());
        Path temp = Files.createTempFile(target.getParent(), ".merge-", ".tmp");
        long mergedSize = 0;
        try {
            try (OutputStream output = Files.newOutputStream(temp,
                    StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                for (String chunkKey : chunkKeys) {
                    Path chunk = resolve(chunkKey);
                    if (!Files.isRegularFile(chunk)) {
                        throw new IOException("分片文件不存在: " + chunkKey);
                    }
                    mergedSize += Files.copy(chunk, output);
                }
            }
            if (mergedSize != expectedSize) {
                throw new IOException("合并后文件大小与初始化声明不一致，期望 " + expectedSize + " 字节，实际 " + mergedSize + " 字节");
            }
            moveAtomically(temp, target);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    public boolean exists(String objectKey) {
        return Files.isRegularFile(resolve(objectKey));
    }

    public String readText(String objectKey, long maxSize) throws IOException {
        Path path = resolve(objectKey);
        if (!Files.isRegularFile(path)) {
            throw new BizException(ResultCode.NOT_FOUND, "文件不存在");
        }
        if (Files.size(path) > maxSize) {
            throw new BizException("文件超过 10MB，禁止读取文本内容");
        }
        try (InputStream input = Files.newInputStream(path)) {
            byte[] bytes = input.readNBytes(Math.toIntExact(maxSize + 1));
            if (bytes.length > maxSize) {
                throw new BizException("文件超过 10MB，禁止读取文本内容");
            }
            return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    public Resource resource(String objectKey) {
        Path path = resolve(objectKey);
        if (!Files.isRegularFile(path)) {
            throw new BizException(ResultCode.NOT_FOUND, "文件不存在或已清理");
        }
        return new FileSystemResource(path);
    }

    public void deleteChunks(String md5) throws IOException {
        Path directory = resolve("chunks/" + md5);
        if (!Files.exists(directory)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(directory)) {
            List<Path> ordered = paths.sorted(Comparator.reverseOrder()).toList();
            for (Path path : ordered) {
                Files.deleteIfExists(path);
            }
        }
    }

    public String avatarResourceLocation() {
        String location = storageRoot.resolve("avatar").toUri().toString();
        return location.endsWith("/") ? location : location + "/";
    }

    private Path resolve(String objectKey) {
        if (objectKey == null || objectKey.isBlank()) {
            throw new BizException("文件路径不能为空");
        }
        final Path path;
        try {
            path = storageRoot.resolve(objectKey).normalize();
        } catch (RuntimeException e) {
            throw new BizException("非法文件路径");
        }
        if (path.equals(storageRoot) || !path.startsWith(storageRoot)) {
            throw new BizException("非法文件路径");
        }
        return path;
    }

    private void moveAtomically(Path source, Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
