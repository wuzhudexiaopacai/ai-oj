package com.github.wuzhudexiaopacai.oj.file.controller;

import com.github.wuzhudexiaopacai.oj.common.core.annotation.Idempotent;
import com.github.wuzhudexiaopacai.oj.common.core.exception.BizException;
import com.github.wuzhudexiaopacai.oj.common.core.result.Result;
import com.github.wuzhudexiaopacai.oj.common.core.result.ResultCode;
import com.github.wuzhudexiaopacai.oj.common.web.result.PageResult;
import com.github.wuzhudexiaopacai.oj.file.dto.FileMergeRequest;
import com.github.wuzhudexiaopacai.oj.file.dto.FilePageQueryDTO;
import com.github.wuzhudexiaopacai.oj.file.dto.UploadInitRequest;
import com.github.wuzhudexiaopacai.oj.file.service.FileDownloadSigner;
import com.github.wuzhudexiaopacai.oj.file.service.FileService;
import com.github.wuzhudexiaopacai.oj.file.service.LocalFileStorage;
import com.github.wuzhudexiaopacai.oj.file.vo.FileRecordVO;
import com.github.wuzhudexiaopacai.oj.file.vo.UploadInitVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;

/**
 * 文件用户侧接口，统一由 ApiWebMvcConfig 添加 /api 前缀。
 *
 * @author wuzhudexiaopacai
 * @since 1.0
 */
@Tag(name = "文件上传接口", description = "分片上传/秒传/断点续传、头像上传与签名下载；用户接口需登录，管理端分页需 file:manage 权限")
@RestController
@RequestMapping("/file")
@RequiredArgsConstructor
public class FileController {

    private final FileService fileService;
    private final FileDownloadSigner fileDownloadSigner;
    private final LocalFileStorage localFileStorage;

    @Operation(summary = "上传头像（仅图片，最大 2MB）",
            description = "以 multipart 表单字段 file 提交头像图片；仅支持 JPG/PNG/GIF/WEBP，大小不超过 2MB。返回可匿名访问的相对路径（如 /files/avatar/xxx.png），仅头像目录对外开放。需登录。")
    @PostMapping("/avatar")
    public Result<String> uploadAvatar(@RequestPart("file") MultipartFile file) {
        return Result.ok(fileService.uploadAvatar(file));
    }

    @Operation(summary = "初始化分片上传（秒传/断点续传）",
            description = "以文件 MD5 为幂等键初始化上传：命中已完成记录直接秒传（uploaded=true），命中上传中记录返回 Redis 已传分片用于断点续传，否则新建记录并投递延时清理消息。返回 fileId、秒传标记、已传分片序号与约定的分片大小（默认 5MB）。需登录。")
    @PostMapping("/upload/init")
    public Result<UploadInitVO> init(@Valid @RequestBody UploadInitRequest request) {
        return Result.ok(fileService.initUpload(request));
    }

    @Operation(summary = "上传分片",
            description = "上传单个分片：multipart 字段 file 为分片二进制，md5 定位上传会话，seq 从 1 开始且不得超过初始化时的 chunkTotal；分片以 chunks/{md5}/{seq} 临时文件写入本地磁盘，并把序号记入 Redis。同一 md5+seq 带 60 秒幂等锁，重复提交会被拒绝。需登录。")
    @PostMapping("/upload/chunk")
    @Idempotent(key = "'chunk:' + #md5 + ':' + #seq", expire = 60, message = "该分片正在上传中，请勿重复提交")
    public Result<Void> uploadChunk(@Parameter(description = "文件 MD5（32 位十六进制），用于定位上传会话", required = true, example = "d41d8cd98f00b204e9800998ecf8427e") @RequestParam("md5") String md5,
                                    @Parameter(description = "分片序号，从 1 开始，最大不超过初始化时的 chunkTotal", required = true, example = "1") @RequestParam("seq") Integer seq,
                                    @RequestPart("file") MultipartFile file) {
        fileService.uploadChunk(md5, seq, file);
        return Result.ok();
    }

    @Operation(summary = "合并分片",
            description = "先校验 Redis 中 1..chunkTotal 分片齐全，再顺序合并并校验文件大小，原子写入 files/{md5}/{安全文件名}；随后删除临时分片并把记录状态置为已完成。已完成记录的重复请求直接返回成功。需登录。")
    @PostMapping("/upload/merge")
    @Idempotent(key = "'merge:' + #request.md5", expire = 60, message = "合并请求处理中，请勿重复提交")
    public Result<UploadInitVO> merge(@Valid @RequestBody FileMergeRequest request) {
        return Result.ok(fileService.merge(request));
    }

    @Operation(summary = "获取文件预签名下载 URL",
            description = "根据文件记录 ID 生成本地短时 HMAC 签名 GET URL，默认 600 秒后失效；仅上传者或 file:manage 管理员可生成。需登录。")
    @GetMapping("/{id}/url")
    public Result<String> url(@Parameter(description = "文件记录 ID（雪花 ID）", required = true, example = "1850000000000000001") @PathVariable("id") Long id) {
        return Result.ok(fileService.getPresignedUrl(id));
    }

    @Operation(summary = "签名下载业务文件",
            description = "凭短时 HMAC 签名下载文件，无需把登录 JWT 放入 URL；签名错误、过期或文件不存在时拒绝访问。")
    @GetMapping("/download")
    public ResponseEntity<Resource> download(@RequestParam("key") String key,
                                             @RequestParam("expires") long expires,
                                             @RequestParam("signature") String signature) {
        if (!fileDownloadSigner.verify(key, expires, signature)) {
            throw new BizException(ResultCode.FORBIDDEN, "下载链接无效或已过期");
        }
        Resource resource = localFileStorage.resource(key);
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(resource.getFilename(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .contentType(MediaTypeFactory.getMediaType(resource).orElse(MediaType.APPLICATION_OCTET_STREAM))
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .body(resource);
    }

    @Operation(summary = "文件分页（管理端）",
            description = "管理端分页查询 file_record，需要 file:manage 权限；支持文件名模糊匹配、业务类型与状态精确筛选，结果按创建时间倒序。页码从 1 开始，每页默认 10 条。")
    @GetMapping("/page")
    @PreAuthorize("hasAuthority('file:manage')")
    public Result<PageResult<FileRecordVO>> page(@ParameterObject FilePageQueryDTO query) {
        return Result.ok(fileService.page(query));
    }
}
