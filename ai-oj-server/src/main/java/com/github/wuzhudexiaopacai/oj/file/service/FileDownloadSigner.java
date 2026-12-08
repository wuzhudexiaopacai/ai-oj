package com.github.wuzhudexiaopacai.oj.file.service;

import cn.hutool.core.util.StrUtil;
import com.github.wuzhudexiaopacai.oj.file.config.FileUploadProperties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;

/**
 * 业务文件短时下载地址签名，避免在 URL 中暴露长期有效的登录 JWT。
 */
@Component
public class FileDownloadSigner {

    private static final String HMAC_ALGORITHM = "HmacSHA256";

    private final FileUploadProperties properties;
    private final byte[] secret;

    public FileDownloadSigner(FileUploadProperties properties,
                              @Value("${ai-oj.jwt.secret}") String jwtSecret) {
        this.properties = properties;
        String configuredSecret = StrUtil.blankToDefault(properties.getDownloadSecret(), jwtSecret);
        this.secret = configuredSecret.getBytes(StandardCharsets.UTF_8);
    }

    public String createUrl(String objectKey) {
        long expires = Instant.now().plusSeconds(properties.getPresignExpireSeconds()).getEpochSecond();
        String signature = sign(objectKey, expires);
        return UriComponentsBuilder.fromPath("/api/file/download")
                .queryParam("key", objectKey)
                .queryParam("expires", expires)
                .queryParam("signature", signature)
                .build()
                .encode()
                .toUriString();
    }

    public boolean verify(String objectKey, long expires, String signature) {
        if (StrUtil.isBlank(objectKey) || StrUtil.isBlank(signature) || expires < Instant.now().getEpochSecond()) {
            return false;
        }
        String expected = sign(objectKey, expires);
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                signature.getBytes(StandardCharsets.UTF_8));
    }

    private String sign(String objectKey, long expires) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            mac.init(new SecretKeySpec(secret, HMAC_ALGORITHM));
            byte[] digest = mac.doFinal((objectKey + "\n" + expires).getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("无法生成文件下载签名", e);
        }
    }
}
