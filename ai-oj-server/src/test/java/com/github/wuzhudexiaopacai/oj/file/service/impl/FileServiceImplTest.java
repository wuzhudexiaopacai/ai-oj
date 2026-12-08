package com.github.wuzhudexiaopacai.oj.file.service.impl;

import com.github.wuzhudexiaopacai.oj.common.core.dto.LoginUser;
import com.github.wuzhudexiaopacai.oj.common.core.exception.BizException;
import com.github.wuzhudexiaopacai.oj.file.config.FileUploadProperties;
import com.github.wuzhudexiaopacai.oj.file.dto.FileCleanMessage;
import com.github.wuzhudexiaopacai.oj.file.dto.FileMergeRequest;
import com.github.wuzhudexiaopacai.oj.file.dto.UploadInitRequest;
import com.github.wuzhudexiaopacai.oj.file.entity.FileRecord;
import com.github.wuzhudexiaopacai.oj.file.mapper.FileRecordMapper;
import com.github.wuzhudexiaopacai.oj.file.service.FileDownloadSigner;
import com.github.wuzhudexiaopacai.oj.file.service.LocalFileStorage;
import com.github.wuzhudexiaopacai.oj.file.vo.UploadInitVO;
import com.github.wuzhudexiaopacai.oj.server.LocalDelayScheduler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.SetOperations;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FileServiceImplTest {

    private static final String MD5 = "d41d8cd98f00b204e9800998ecf8427e";
    private static final long CHUNK_SIZE = 5_242_880L;

    @Mock
    private FileRecordMapper fileRecordMapper;
    @Mock
    private LocalFileStorage localFileStorage;
    @Mock
    private FileDownloadSigner fileDownloadSigner;
    @Mock
    private FileUploadProperties fileUploadProperties;
    @Mock
    private RedisTemplate<String, Object> redisTemplate;
    @Mock
    private HashOperations<String, Object, Object> hashOperations;
    @Mock
    private SetOperations<String, Object> setOperations;
    @Mock
    private LocalDelayScheduler localDelayScheduler;

    @InjectMocks
    private FileServiceImpl fileService;

    @BeforeEach
    void setUp() {
        lenient().when(redisTemplate.opsForHash()).thenReturn(hashOperations);
        lenient().when(fileUploadProperties.getChunkSize()).thenReturn(CHUNK_SIZE);
        lenient().when(fileUploadProperties.getMaxFileSizeBytes()).thenReturn(1_073_741_824L);
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void initShouldResetCleanedRecordSoSameFileCanUploadAgain() {
        login(1L, List.of("USER"));
        FileRecord cleaned = recordOf(9L, FileServiceImpl.STATUS_CLEANED);
        when(fileRecordMapper.selectOne(any())).thenReturn(cleaned);
        when(fileUploadProperties.getChunkExpireMinutes()).thenReturn(30L);
        when(fileUploadProperties.getCleanDelaySeconds()).thenReturn(600L);

        UploadInitVO vo = fileService.initUpload(requestOf());

        assertEquals(9L, vo.getFileId());
        assertFalse(vo.getUploaded());
        assertTrue(vo.getUploadedChunks().isEmpty());
        ArgumentCaptor<FileRecord> captor = ArgumentCaptor.forClass(FileRecord.class);
        verify(fileRecordMapper).updateById(captor.capture());
        FileRecord reset = captor.getValue();
        assertEquals(FileServiceImpl.STATUS_UPLOADING, reset.getStatus());
        assertEquals(0, reset.getChunkDone());
        assertEquals(1, reset.getChunkTotal());
        assertEquals(1L, reset.getUploaderId());
        verify(fileRecordMapper, never()).insert(any(FileRecord.class));
        verify(hashOperations).putAll(eq("file:upload:" + MD5), anyMap());
        verify(localDelayScheduler).publishLater(any(FileCleanMessage.class), eq(600L), eq(TimeUnit.SECONDS));
    }

    @Test
    void initShouldFastUploadWhenRecordCompleted() {
        login(1L, List.of("USER"));
        when(fileRecordMapper.selectOne(any())).thenReturn(recordOf(3L, FileServiceImpl.STATUS_COMPLETED));

        UploadInitVO vo = fileService.initUpload(requestOf());

        assertEquals(3L, vo.getFileId());
        assertTrue(vo.getUploaded());
        verify(fileRecordMapper, never()).updateById(any(FileRecord.class));
        verify(fileRecordMapper, never()).insert(any(FileRecord.class));
    }

    @Test
    void initShouldCreateOwnRecordWhenOtherUserAlreadyUploadedSameMd5() {
        login(2L, List.of("USER"));
        FileRecord otherCompleted = completedRecord(5L, 1L);
        when(fileRecordMapper.selectOne(any())).thenReturn(null, otherCompleted);
        when(localFileStorage.exists(otherCompleted.getObjectName())).thenReturn(true);

        UploadInitVO vo = fileService.initUpload(requestOf());

        assertTrue(vo.getUploaded());
        ArgumentCaptor<FileRecord> captor = ArgumentCaptor.forClass(FileRecord.class);
        verify(fileRecordMapper).insert(captor.capture());
        FileRecord created = captor.getValue();
        assertEquals(2L, created.getUploaderId());
        assertEquals(FileServiceImpl.STATUS_COMPLETED, created.getStatus());
        assertEquals(otherCompleted.getObjectName(), created.getObjectName());
        assertEquals("local", created.getBucket());
        assertEquals(MD5, created.getMd5());
    }

    @Test
    void initShouldRejectInvalidMd5() {
        login(1L, List.of("USER"));
        UploadInitRequest request = requestOf();
        request.setMd5("../../outside");

        assertThrows(BizException.class, () -> fileService.initUpload(request));
        verify(fileRecordMapper, never()).insert(any(FileRecord.class));
    }

    @Test
    void initShouldRejectChunkTotalNotMatchingFileSize() {
        login(1L, List.of("USER"));
        UploadInitRequest request = requestOf();
        request.setChunkTotal(100);

        assertThrows(BizException.class, () -> fileService.initUpload(request));
        verify(fileRecordMapper, never()).insert(any(FileRecord.class));
    }

    @Test
    void uploadChunkShouldRejectWhenSessionBelongsToAnotherUser() throws Exception {
        login(2L, List.of("USER"));
        when(fileRecordMapper.selectOne(any())).thenReturn(null);

        assertThrows(BizException.class, () -> fileService.uploadChunk(MD5, 1, chunkOf(CHUNK_SIZE)));
        verify(localFileStorage, never()).write(any(), any());
    }

    @Test
    void uploadChunkShouldRejectOversizedChunk() throws Exception {
        login(1L, List.of("USER"));
        FileRecord uploading = recordOf(11L, FileServiceImpl.STATUS_UPLOADING);
        uploading.setChunkTotal(2);
        when(fileRecordMapper.selectOne(any())).thenReturn(uploading);

        assertThrows(BizException.class, () -> fileService.uploadChunk(MD5, 1, chunkOf(CHUNK_SIZE + 1)));
        verify(localFileStorage, never()).write(any(), any());
    }

    @Test
    void mergeShouldMergeInOrderAndDeleteTempChunks() throws Exception {
        login(1L, List.of("USER"));
        FileRecord uploading = recordOf(11L, FileServiceImpl.STATUS_UPLOADING);
        uploading.setFileName("solution.zip");
        uploading.setChunkTotal(2);
        when(fileRecordMapper.selectOne(any())).thenReturn(uploading);
        when(redisTemplate.opsForSet()).thenReturn(setOperations);
        when(setOperations.members("file:chunks:" + MD5)).thenReturn(Set.of(1, 2));

        UploadInitVO vo = fileService.merge(mergeRequestOf());

        assertTrue(vo.getUploaded());
        verify(localFileStorage).merge("files/" + MD5 + "/solution.zip",
                List.of("chunks/" + MD5 + "/1", "chunks/" + MD5 + "/2"), 1024L);
        verify(localFileStorage).deleteChunks(MD5);
        ArgumentCaptor<FileRecord> captor = ArgumentCaptor.forClass(FileRecord.class);
        verify(fileRecordMapper).updateById(captor.capture());
        assertEquals(FileServiceImpl.STATUS_COMPLETED, captor.getValue().getStatus());
    }

    @Test
    void mergeShouldSanitizeStorageFileName() throws Exception {
        login(1L, List.of("USER"));
        FileRecord uploading = recordOf(11L, FileServiceImpl.STATUS_UPLOADING);
        uploading.setFileName("../../solution.zip");
        when(fileRecordMapper.selectOne(any())).thenReturn(uploading);
        when(redisTemplate.opsForSet()).thenReturn(setOperations);
        when(setOperations.members("file:chunks:" + MD5)).thenReturn(Set.of(1));

        fileService.merge(mergeRequestOf());

        verify(localFileStorage).merge(eq("files/" + MD5 + "/.._.._solution.zip"), any(), eq(1024L));
    }

    @Test
    void mergeShouldSucceedEvenWhenTempChunkCleanupFails() throws Exception {
        login(1L, List.of("USER"));
        FileRecord uploading = recordOf(12L, FileServiceImpl.STATUS_UPLOADING);
        uploading.setFileName("solution.zip");
        when(fileRecordMapper.selectOne(any())).thenReturn(uploading);
        when(redisTemplate.opsForSet()).thenReturn(setOperations);
        when(setOperations.members("file:chunks:" + MD5)).thenReturn(Set.of(1));
        doThrow(new IOException("磁盘清理不可用")).when(localFileStorage).deleteChunks(MD5);

        UploadInitVO vo = fileService.merge(mergeRequestOf());

        assertTrue(vo.getUploaded());
        verify(fileRecordMapper).updateById(any(FileRecord.class));
    }

    @Test
    void cleanUploadShouldDeleteTempChunks() throws Exception {
        when(fileRecordMapper.selectById(13L)).thenReturn(recordOf(13L, FileServiceImpl.STATUS_UPLOADING));

        fileService.cleanUpload(13L, MD5);

        verify(localFileStorage).deleteChunks(MD5);
        verify(fileRecordMapper).updateById(any(FileRecord.class));
    }

    @Test
    void presignedUrlShouldRejectOtherUser() {
        login(7L, List.of("USER"));
        when(fileRecordMapper.selectById(9L)).thenReturn(completedRecord(9L, 1L));

        assertThrows(BizException.class, () -> fileService.getPresignedUrl(9L));
        verify(fileDownloadSigner, never()).createUrl(any());
    }

    @Test
    void presignedUrlShouldAllowUploader() {
        login(1L, List.of("USER"));
        when(fileRecordMapper.selectById(9L)).thenReturn(completedRecord(9L, 1L));
        when(fileDownloadSigner.createUrl(any())).thenReturn("/api/file/download?signed");

        assertEquals("/api/file/download?signed", fileService.getPresignedUrl(9L));
    }

    @Test
    void presignedUrlShouldAllowFileManager() {
        login(7L, List.of("file:manage"));
        when(fileRecordMapper.selectById(9L)).thenReturn(completedRecord(9L, 1L));
        when(fileDownloadSigner.createUrl(any())).thenReturn("/api/file/download?signed");

        assertEquals("/api/file/download?signed", fileService.getPresignedUrl(9L));
    }

    private void login(Long userId, List<String> authorities) {
        LoginUser loginUser = LoginUser.builder().id(userId).username("u").authorities(authorities).build();
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(loginUser, null, List.of()));
    }

    private FileRecord completedRecord(Long id, Long uploaderId) {
        FileRecord record = new FileRecord();
        record.setId(id);
        record.setUploaderId(uploaderId);
        record.setStatus(FileServiceImpl.STATUS_COMPLETED);
        record.setObjectName("files/" + MD5 + "/solution.zip");
        return record;
    }

    private FileRecord recordOf(Long id, int status) {
        FileRecord record = new FileRecord();
        record.setId(id);
        record.setMd5(MD5);
        record.setStatus(status);
        record.setFileSize(1024L);
        record.setChunkTotal(1);
        return record;
    }

    private UploadInitRequest requestOf() {
        UploadInitRequest request = new UploadInitRequest();
        request.setMd5(MD5);
        request.setFileName("solution.zip");
        request.setSize(1024L);
        request.setChunkTotal(1);
        return request;
    }

    private org.springframework.web.multipart.MultipartFile chunkOf(long size) {
        org.springframework.web.multipart.MultipartFile file =
                org.mockito.Mockito.mock(org.springframework.web.multipart.MultipartFile.class);
        lenient().when(file.getSize()).thenReturn(size);
        lenient().when(file.isEmpty()).thenReturn(false);
        return file;
    }

    private FileMergeRequest mergeRequestOf() {
        FileMergeRequest request = new FileMergeRequest();
        request.setMd5(MD5);
        return request;
    }
}
