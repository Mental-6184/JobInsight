package com.jobinsight.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jobinsight.entity.MusicTrack;
import com.jobinsight.exception.BusinessException;
import com.jobinsight.mapper.MusicTrackMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class MusicService {

    private static final long MAX_MP3_BYTES = 15L * 1024L * 1024L;
    private static final Pattern SAFE_MP3_NAME = Pattern.compile("^[a-zA-Z0-9_-]{8,80}\\.mp3$");
    private static final Set<String> VALID_CATEGORIES = Set.of("GEM", "JAY", "EMO", "INSTRUMENTAL");

    private final MusicTrackMapper trackMapper;

    @Value("${jobinsight.music.storage-dir:./data/music}")
    private String storageDir;

    public List<MusicTrack> listPublicTracks() {
        return trackMapper.selectList(new LambdaQueryWrapper<MusicTrack>()
                .eq(MusicTrack::getEnabled, 1)
                .orderByAsc(MusicTrack::getSortOrder)
                .orderByAsc(MusicTrack::getId));
    }

    public List<MusicTrack> listAdminTracks() {
        return trackMapper.selectList(new LambdaQueryWrapper<MusicTrack>()
                .orderByAsc(MusicTrack::getSortOrder)
                .orderByAsc(MusicTrack::getId));
    }

    public MusicTrack createTrack(MusicTrack req) {
        if (!StringUtils.hasText(req.getTitle())) {
            throw new BusinessException(400, "请输入曲目名称");
        }
        MusicTrack track = new MusicTrack();
        track.setTitle(req.getTitle().trim());
        track.setArtist(StringUtils.hasText(req.getArtist()) ? req.getArtist().trim() : "未知歌手");
        track.setCategory(normalizeCategory(req.getCategory()));
        track.setFileName(trimOrNull(req.getFileName()));
        track.setFileUrl(validateAudioUrl(req.getFileUrl()));
        track.setDurationSec(req.getDurationSec() != null && req.getDurationSec() > 0 ? req.getDurationSec() : 0);
        track.setSortOrder(req.getSortOrder() != null ? req.getSortOrder() : 100);
        track.setEnabled(req.getEnabled() != null ? (req.getEnabled() == 0 ? 0 : 1) : 1);
        track.setIsBuiltin(0);
        trackMapper.insert(track);
        return track;
    }

    public MusicTrack updateTrack(Long id, MusicTrack req) {
        MusicTrack existing = trackMapper.selectById(id);
        if (existing == null) {
            throw new BusinessException(404, "曲目不存在");
        }
        if (StringUtils.hasText(req.getTitle())) {
            existing.setTitle(req.getTitle().trim());
        }
        if (req.getArtist() != null) {
            existing.setArtist(StringUtils.hasText(req.getArtist()) ? req.getArtist().trim() : "未知歌手");
        }
        if (req.getCategory() != null) {
            existing.setCategory(normalizeCategory(req.getCategory()));
        }
        if (req.getFileName() != null) {
            existing.setFileName(trimOrNull(req.getFileName()));
        }
        if (req.getFileUrl() != null) {
            existing.setFileUrl(validateAudioUrl(req.getFileUrl()));
        }
        if (req.getDurationSec() != null && req.getDurationSec() >= 0) {
            existing.setDurationSec(req.getDurationSec());
        }
        if (req.getSortOrder() != null) {
            existing.setSortOrder(req.getSortOrder());
        }
        if (req.getEnabled() != null) {
            existing.setEnabled(req.getEnabled() == 0 ? 0 : 1);
        }
        trackMapper.updateById(existing);
        return existing;
    }

    public void deleteTrack(Long id) {
        MusicTrack existing = trackMapper.selectById(id);
        if (existing == null) {
            return;
        }
        trackMapper.deleteById(id);
        // 若为管理员上传的本地 MP3，尝试清理磁盘文件（不影响内置曲目）
        if (existing.getIsBuiltin() != null && existing.getIsBuiltin() == 0
                && StringUtils.hasText(existing.getFileName())
                && SAFE_MP3_NAME.matcher(existing.getFileName()).matches()) {
            try {
                Path target = resolveSafePath(existing.getFileName());
                Files.deleteIfExists(target);
            } catch (Exception e) {
                log.debug("Skip deleting music file {}: {}", existing.getFileName(), e.getMessage());
            }
        }
    }

    public Map<String, Object> uploadMp3(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(400, "请选择要上传的 MP3 文件");
        }
        if (file.getSize() > MAX_MP3_BYTES) {
            throw new BusinessException(400, "单个 MP3 文件不能超过 15MB");
        }
        String origName = StringUtils.hasText(file.getOriginalFilename()) ? file.getOriginalFilename() : "";
        if (!origName.toLowerCase(Locale.ROOT).endsWith(".mp3")) {
            throw new BusinessException(400, "仅支持上传 .mp3 格式音频文件");
        }
        try (InputStream headStream = file.getInputStream()) {
            byte[] header = new byte[4];
            int read = headStream.read(header);
            if (!isValidMp3Header(header, read)) {
                throw new BusinessException(400, "文件内容不是有效的 MP3 音频，请检查文件格式");
            }
        } catch (BusinessException ex) {
            throw ex;
        } catch (IOException e) {
            throw new BusinessException(500, "读取上传文件失败");
        }

        String savedName = UUID.randomUUID().toString().replace("-", "") + ".mp3";
        try {
            Path dir = Paths.get(storageDir).toAbsolutePath().normalize();
            Files.createDirectories(dir);
            Path target = dir.resolve(savedName).normalize();
            if (!target.startsWith(dir)) {
                throw new BusinessException(400, "非法文件路径");
            }
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (BusinessException ex) {
            throw ex;
        } catch (IOException e) {
            log.error("Failed to save uploaded mp3", e);
            throw new BusinessException(500, "保存 MP3 文件失败");
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("fileName", savedName);
        result.put("fileUrl", "/api/v1/music/files/" + savedName);
        result.put("originalName", origName);
        result.put("size", file.getSize());
        return result;
    }

    public Path resolveSafePath(String fileName) {
        if (!StringUtils.hasText(fileName) || !SAFE_MP3_NAME.matcher(fileName).matches()) {
            throw new BusinessException(400, "非法音频文件名");
        }
        Path dir = Paths.get(storageDir).toAbsolutePath().normalize();
        Path target = dir.resolve(fileName).normalize();
        if (!target.startsWith(dir)) {
            throw new BusinessException(400, "非法音频路径");
        }
        return target;
    }

    private boolean isValidMp3Header(byte[] h, int read) {
        if (read < 2) return false;
        // ID3v2 标签头: "ID3"
        if (read >= 3 && h[0] == 'I' && h[1] == 'D' && h[2] == '3') {
            return true;
        }
        // MPEG Audio Frame 同步字: 0xFF 0xE0..0xFF
        int b0 = h[0] & 0xFF;
        int b1 = h[1] & 0xFF;
        return b0 == 0xFF && (b1 & 0xE0) == 0xE0;
    }

    private String normalizeCategory(String category) {
        if (!StringUtils.hasText(category)) return "INSTRUMENTAL";
        String upper = category.trim().toUpperCase(Locale.ROOT);
        return VALID_CATEGORIES.contains(upper) ? upper : "INSTRUMENTAL";
    }

    private String validateAudioUrl(String url) {
        if (!StringUtils.hasText(url)) return null;
        String clean = url.trim();
        if (clean.startsWith("/music/") || clean.startsWith("/api/v1/music/files/")) {
            return clean;
        }
        throw new BusinessException(400, "仅允许引用站内已上传或内置的 MP3 音频地址");
    }

    private String trimOrNull(String s) {
        return StringUtils.hasText(s) ? s.trim() : null;
    }
}
