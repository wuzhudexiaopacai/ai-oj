package com.github.wuzhudexiaopacai.oj.file.service;

import com.github.wuzhudexiaopacai.oj.file.config.FileUploadProperties;
import org.junit.jupiter.api.Test;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FileDownloadSignerTest {

    private static final String JWT_SECRET = "test-only-file-download-secret-with-enough-entropy";

    @Test
    void shouldVerifyValidSignatureAndRejectTampering() {
        FileUploadProperties properties = new FileUploadProperties();
        properties.setPresignExpireSeconds(600);
        FileDownloadSigner signer = new FileDownloadSigner(properties, JWT_SECRET);
        String objectKey = "files/md5/solution.zip";

        String url = signer.createUrl(objectKey);
        var params = UriComponentsBuilder.fromUriString(url).build().getQueryParams();
        long expires = Long.parseLong(Objects.requireNonNull(params.getFirst("expires")));
        String signature = params.getFirst("signature");

        assertTrue(url.startsWith("/api/file/download?"));
        assertTrue(signer.verify(objectKey, expires, signature));
        assertFalse(signer.verify("files/md5/other.zip", expires, signature));
        assertFalse(signer.verify(objectKey, expires + 1, signature));
        assertFalse(signer.verify(objectKey, expires, "forged"));
    }

    @Test
    void shouldRejectExpiredSignature() {
        FileUploadProperties properties = new FileUploadProperties();
        properties.setPresignExpireSeconds(-1);
        FileDownloadSigner signer = new FileDownloadSigner(properties, JWT_SECRET);
        String url = signer.createUrl("files/md5/solution.zip");
        var params = UriComponentsBuilder.fromUriString(url).build().getQueryParams();

        assertFalse(signer.verify("files/md5/solution.zip",
                Long.parseLong(Objects.requireNonNull(params.getFirst("expires"))), params.getFirst("signature")));
    }
}
