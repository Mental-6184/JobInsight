package com.jobinsight.controller;

import com.jobinsight.common.Result;
import com.jobinsight.entity.MusicTrack;
import com.jobinsight.security.LoginUser;
import com.jobinsight.security.RateLimit;
import com.jobinsight.service.MusicService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

@Tag(name = "背景音乐", description = "前台播放器曲库、MP3 流式播放与后台上传管理")
@RestController
@RequiredArgsConstructor
public class MusicController {

    private final MusicService musicService;

    @Operation(summary = "获取前台启用的音乐曲目列表")
    @GetMapping("/api/v1/music/tracks")
    public Result<List<MusicTrack>> publicTracks() {
        return Result.success(musicService.listPublicTracks());
    }

    @Operation(summary = "获取伴学热听榜与今日推荐曲目")
    @GetMapping("/api/v1/music/ranking")
    public Result<Map<String, Object>> publicRanking(@RequestParam(defaultValue = "5") int limit) {
        return Result.success(musicService.getPublicRanking(limit));
    }

    @Operation(summary = "记录一次真实音乐播放（用于排行榜与后台统计）")
    @RateLimit(maxRequests = 60, windowSeconds = 60, keyPrefix = "rl:music:play")
    @PostMapping("/api/v1/music/tracks/{id}/play")
    public Result<Map<String, Object>> recordPlay(@PathVariable Long id) {
        Long userId = null;
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && auth.getPrincipal() instanceof LoginUser lu) {
            userId = lu.getUserId();
        }
        return Result.success(musicService.recordPlay(id, userId));
    }

    @Operation(summary = "流式播放已上传的 MP3 文件（支持 Range 拖动进度）")
    @GetMapping("/api/v1/music/files/{fileName}")
    public ResponseEntity<InputStreamResource> streamFile(@PathVariable String fileName, HttpServletRequest request) throws IOException {
        Path path = musicService.resolveSafePath(fileName);
        if (!Files.exists(path) || !Files.isRegularFile(path)) {
            return ResponseEntity.notFound().build();
        }
        long fileLength = Files.size(path);
        String rangeHeader = request.getHeader(HttpHeaders.RANGE);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(musicService.resolveContentType(fileName)));
        headers.set(HttpHeaders.ACCEPT_RANGES, "bytes");
        headers.setCacheControl("public, max-age=86400");

        if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
            String[] parts = rangeHeader.substring("bytes=".length()).split("-");
            long start = parts[0].isBlank() ? 0 : Long.parseLong(parts[0].trim());
            long end = (parts.length > 1 && !parts[1].isBlank())
                    ? Long.parseLong(parts[1].trim())
                    : fileLength - 1;
            if (start < 0 || start >= fileLength || end < start) {
                return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
                        .header(HttpHeaders.CONTENT_RANGE, "bytes */" + fileLength)
                        .build();
            }
            end = Math.min(end, fileLength - 1);
            long contentLength = end - start + 1;
            RandomAccessFile raf = new RandomAccessFile(path.toFile(), "r");
            raf.seek(start);
            InputStream limited = new InputStream() {
                long remaining = contentLength;

                @Override
                public int read() throws IOException {
                    if (remaining <= 0) return -1;
                    int b = raf.read();
                    if (b != -1) remaining--;
                    return b;
                }

                @Override
                public int read(byte[] buf, int off, int len) throws IOException {
                    if (remaining <= 0) return -1;
                    int toRead = (int) Math.min(len, remaining);
                    int n = raf.read(buf, off, toRead);
                    if (n > 0) remaining -= n;
                    return n;
                }

                @Override
                public void close() throws IOException {
                    raf.close();
                }
            };
            headers.setContentLength(contentLength);
            headers.set(HttpHeaders.CONTENT_RANGE, "bytes " + start + "-" + end + "/" + fileLength);
            return new ResponseEntity<>(new InputStreamResource(limited), headers, HttpStatus.PARTIAL_CONTENT);
        }

        headers.setContentLength(fileLength);
        return new ResponseEntity<>(new InputStreamResource(Files.newInputStream(path)), headers, HttpStatus.OK);
    }

    @Operation(summary = "后台获取全部音乐曲目")
    @PreAuthorize("hasAnyRole('OPERATOR', 'ADMIN', 'SUPER_ADMIN')")
    @GetMapping("/api/v1/admin/music/tracks")
    public Result<List<MusicTrack>> adminTracks() {
        return Result.success(musicService.listAdminTracks());
    }

    @Operation(summary = "后台获取音乐播放统计与趋势报表")
    @PreAuthorize("hasAnyRole('OPERATOR', 'ADMIN', 'SUPER_ADMIN')")
    @GetMapping("/api/v1/admin/music/stats")
    public Result<Map<String, Object>> adminStats(@RequestParam(defaultValue = "14") int days) {
        return Result.success(musicService.getAdminStats(days));
    }

    @Operation(summary = "后台上传 MP3 音频文件")
    @PreAuthorize("hasAnyRole('OPERATOR', 'ADMIN', 'SUPER_ADMIN')")
    @PostMapping("/api/v1/admin/music/upload")
    public Result<Map<String, Object>> upload(@RequestParam("file") MultipartFile file) {
        return Result.success(musicService.uploadMp3(file));
    }

    @Operation(summary = "后台新增曲目")
    @PreAuthorize("hasAnyRole('OPERATOR', 'ADMIN', 'SUPER_ADMIN')")
    @PostMapping("/api/v1/admin/music/tracks")
    public Result<MusicTrack> create(@RequestBody MusicTrack req) {
        return Result.success(musicService.createTrack(req));
    }

    @Operation(summary = "后台更新曲目或绑定 MP3")
    @PreAuthorize("hasAnyRole('OPERATOR', 'ADMIN', 'SUPER_ADMIN')")
    @PutMapping("/api/v1/admin/music/tracks/{id}")
    public Result<MusicTrack> update(@PathVariable Long id, @RequestBody MusicTrack req) {
        return Result.success(musicService.updateTrack(id, req));
    }

    @Operation(summary = "后台删除曲目")
    @PreAuthorize("hasAnyRole('OPERATOR', 'ADMIN', 'SUPER_ADMIN')")
    @DeleteMapping("/api/v1/admin/music/tracks/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        musicService.deleteTrack(id);
        return Result.success();
    }
}
