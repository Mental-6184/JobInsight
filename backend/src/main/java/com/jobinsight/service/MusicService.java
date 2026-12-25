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

    private static final long MAX_AUDIO_BYTES = 15L * 1024L * 1024L;
    private static final Pattern SAFE_AUDIO_NAME = Pattern.compile("^[a-zA-Z0-9_-]{8,80}\\.(mp3|m4a|wav|ogg|flac|aac)$");
    private static final Set<String> ALLOWED_EXTS = Set.of(".mp3", ".m4a", ".wav", ".ogg", ".flac", ".aac");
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
        // 若为管理员上传的本地音频，尝试清理磁盘文件（不影响内置曲目）
        if (existing.getIsBuiltin() != null && existing.getIsBuiltin() == 0
                && StringUtils.hasText(existing.getFileName())
                && SAFE_AUDIO_NAME.matcher(existing.getFileName()).matches()) {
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
            throw new BusinessException(400, "请选择要上传的音频文件");
        }
        if (file.getSize() > MAX_AUDIO_BYTES) {
            throw new BusinessException(400, "单个音频文件不能超过 15MB");
        }
        String origName = StringUtils.hasText(file.getOriginalFilename()) ? file.getOriginalFilename() : "";
        String lowerName = origName.toLowerCase(Locale.ROOT);
        boolean extAllowed = ALLOWED_EXTS.stream().anyMatch(lowerName::endsWith);
        if (!extAllowed) {
            throw new BusinessException(400, "仅支持上传 MP3 / M4A / WAV / OGG / FLAC / AAC 格式音频文件");
        }
        String detectedExt;
        try (InputStream headStream = file.getInputStream()) {
            byte[] header = new byte[12];
            int read = headStream.readNBytes(header, 0, header.length);
            detectedExt = detectAudioFormat(header, read);
            if (detectedExt == null) {
                throw new BusinessException(400, "文件内容不是有效的音频格式（支持 MP3 / M4A / WAV / OGG / FLAC / AAC）");
            }
        } catch (BusinessException ex) {
            throw ex;
        } catch (IOException e) {
            throw new BusinessException(500, "读取上传文件失败");
        }

        // 使用魔数识别出的真实格式后缀存储，兼容被重命名为 .mp3 的 .m4a / AAC 文件
        String savedName = UUID.randomUUID().toString().replace("-", "") + "." + detectedExt;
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
            log.error("Failed to save uploaded audio", e);
            throw new BusinessException(500, "保存音频文件失败");
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("fileName", savedName);
        result.put("fileUrl", "/api/v1/music/files/" + savedName);
        result.put("originalName", origName);
        result.put("format", detectedExt);
        result.put("size", file.getSize());
        return result;
    }

    public Path resolveSafePath(String fileName) {
        if (!StringUtils.hasText(fileName) || !SAFE_AUDIO_NAME.matcher(fileName).matches()) {
            throw new BusinessException(400, "非法音频文件名");
        }
        Path dir = Paths.get(storageDir).toAbsolutePath().normalize();
        Path target = dir.resolve(fileName).normalize();
        if (!target.startsWith(dir)) {
            throw new BusinessException(400, "非法音频路径");
        }
        return target;
    }

    public String resolveContentType(String fileName) {
        if (!StringUtils.hasText(fileName)) return "audio/mpeg";
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".m4a")) return "audio/mp4";
        if (lower.endsWith(".wav")) return "audio/wav";
        if (lower.endsWith(".ogg")) return "audio/ogg";
        if (lower.endsWith(".flac")) return "audio/flac";
        if (lower.endsWith(".aac")) return "audio/aac";
        return "audio/mpeg";
    }

    private String detectAudioFormat(byte[] h, int read) {
        if (read < 4) return null;
        // 1. MP3: ID3v2 标签头
        if (h[0] == 'I' && h[1] == 'D' && h[2] == '3') {
            return "mp3";
        }
        // 2. M4A / MP4 (AAC/ALAC): bytes 4..7 == "ftyp"
        if (read >= 8 && h[4] == 'f' && h[5] == 't' && h[6] == 'y' && h[7] == 'p') {
            return "m4a";
        }
        // 3. WAV: "RIFF"...."WAVE"
        if (read >= 12 && h[0] == 'R' && h[1] == 'I' && h[2] == 'F' && h[3] == 'F'
                && h[8] == 'W' && h[9] == 'A' && h[10] == 'V' && h[11] == 'E') {
            return "wav";
        }
        // 4. OGG: "OggS"
        if (h[0] == 'O' && h[1] == 'g' && h[2] == 'g' && h[3] == 'S') {
            return "ogg";
        }
        // 5. FLAC: "fLaC"
        if (h[0] == 'f' && h[1] == 'L' && h[2] == 'a' && h[3] == 'C') {
            return "flac";
        }
        // 6. AAC (ADTS) / MPEG Audio Frame 同步字
        int b0 = h[0] & 0xFF;
        int b1 = h[1] & 0xFF;
        if (b0 == 0xFF && (b1 & 0xF6) == 0xF0) {
            return "aac";
        }
        if (b0 == 0xFF && (b1 & 0xE0) == 0xE0) {
            return "mp3";
        }
        return null;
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
