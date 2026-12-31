package com.jobinsight.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jobinsight.entity.MusicTrack;
import com.jobinsight.exception.BusinessException;
import com.jobinsight.mapper.MusicTrackMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.*;
import java.time.LocalDate;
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
    private final JdbcTemplate jdbcTemplate;

    private static final Map<String, String> CATEGORY_LABELS = Map.of(
            "INSTRUMENTAL", "温柔纯音",
            "GEM", "邓紫棋",
            "JAY", "周杰伦",
            "EMO", "Emo 温柔"
    );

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
        track.setPlayCount(0L);
        trackMapper.insert(track);
        return track;
    }

    public Map<String, Object> recordPlay(Long trackId, Long userId) {
        MusicTrack existing = trackMapper.selectById(trackId);
        if (existing == null || !Integer.valueOf(1).equals(existing.getEnabled())) {
            throw new BusinessException(404, "曲目不存在或已停用");
        }
        jdbcTemplate.update(
                "UPDATE music_track SET play_count = COALESCE(play_count, 0) + 1 WHERE id = ? AND deleted = 0",
                trackId
        );
        jdbcTemplate.update(
                "INSERT INTO music_play_log (track_id, user_id, play_date) VALUES (?, ?, ?)",
                trackId, userId, java.sql.Date.valueOf(LocalDate.now())
        );
        Long latestCount = queryLong("SELECT COALESCE(play_count, 0) FROM music_track WHERE id = ?", trackId);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("trackId", trackId);
        res.put("playCount", latestCount);
        return res;
    }

    public Map<String, Object> getPublicRanking(int limit) {
        int safeLimit = Math.min(Math.max(limit, 3), 10);
        List<MusicTrack> playable = trackMapper.selectList(new LambdaQueryWrapper<MusicTrack>()
                .eq(MusicTrack::getEnabled, 1)
                .isNotNull(MusicTrack::getFileUrl)
                .ne(MusicTrack::getFileUrl, "")
                .orderByDesc(MusicTrack::getPlayCount)
                .orderByAsc(MusicTrack::getSortOrder)
                .orderByAsc(MusicTrack::getId));

        long totalPlays = playable.stream().mapToLong(t -> t.getPlayCount() == null ? 0L : t.getPlayCount()).sum();
        long todayPlays = queryLong("SELECT COUNT(*) FROM music_play_log WHERE play_date = ?",
                java.sql.Date.valueOf(LocalDate.now()));

        MusicTrack dailyPick = null;
        if (!playable.isEmpty()) {
            // 按日期确定性轮换一首「今日推荐」
            List<MusicTrack> sortedById = new ArrayList<>(playable);
            sortedById.sort(Comparator.comparing(MusicTrack::getId));
            int pickIdx = (int) Math.floorMod(LocalDate.now().toEpochDay(), sortedById.size());
            dailyPick = sortedById.get(pickIdx);
        }

        List<Map<String, Object>> topTracks = playable.stream().limit(safeLimit).map(t -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", t.getId());
            m.put("title", t.getTitle());
            m.put("artist", t.getArtist());
            m.put("category", t.getCategory());
            m.put("categoryLabel", CATEGORY_LABELS.getOrDefault(t.getCategory(), t.getCategory()));
            m.put("fileUrl", t.getFileUrl());
            m.put("durationSec", t.getDurationSec() == null ? 0 : t.getDurationSec());
            m.put("playCount", t.getPlayCount() == null ? 0L : t.getPlayCount());
            return m;
        }).toList();

        Map<String, Object> dailyPickMap = null;
        if (dailyPick != null) {
            dailyPickMap = new LinkedHashMap<>();
            dailyPickMap.put("id", dailyPick.getId());
            dailyPickMap.put("title", dailyPick.getTitle());
            dailyPickMap.put("artist", dailyPick.getArtist());
            dailyPickMap.put("category", dailyPick.getCategory());
            dailyPickMap.put("fileUrl", dailyPick.getFileUrl());
            dailyPickMap.put("playCount", dailyPick.getPlayCount() == null ? 0L : dailyPick.getPlayCount());
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("totalPlays", totalPlays);
        res.put("todayPlays", todayPlays);
        res.put("hasPlays", totalPlays > 0);
        res.put("dailyPick", dailyPickMap);
        res.put("topTracks", topTracks);
        return res;
    }

    public Map<String, Object> getAdminStats(int days) {
        int safeDays = Math.min(Math.max(days, 7), 30);
        LocalDate today = LocalDate.now();
        LocalDate startDate = today.minusDays(safeDays - 1);

        List<MusicTrack> allTracks = listAdminTracks();
        long totalTracks = allTracks.size();
        long playableCount = allTracks.stream().filter(t -> StringUtils.hasText(t.getFileUrl())).count();
        long pendingCount = totalTracks - playableCount;
        long totalPlays = allTracks.stream().mapToLong(t -> t.getPlayCount() == null ? 0L : t.getPlayCount()).sum();

        long todayPlays = queryLong("SELECT COUNT(*) FROM music_play_log WHERE play_date = ?",
                java.sql.Date.valueOf(today));
        long weekPlays = queryLong("SELECT COUNT(*) FROM music_play_log WHERE play_date >= ?",
                java.sql.Date.valueOf(today.minusDays(6)));
        long uniqueListeners7d = queryLong(
                "SELECT COUNT(DISTINCT COALESCE(CAST(user_id AS CHAR), CONCAT('anon-', id))) " +
                        "FROM music_play_log WHERE play_date >= ? AND user_id IS NOT NULL",
                java.sql.Date.valueOf(today.minusDays(6)));

        // 每日播放趋势
        List<Map<String, Object>> trendRows = jdbcTemplate.queryForList("""
                SELECT play_date,
                       COUNT(*) AS plays,
                       COUNT(DISTINCT user_id) AS listeners
                FROM music_play_log
                WHERE play_date >= ?
                GROUP BY play_date
                ORDER BY play_date ASC
                """, java.sql.Date.valueOf(startDate));
        Map<LocalDate, Map<String, Object>> trendMap = new HashMap<>();
        for (Map<String, Object> r : trendRows) {
            Object d = r.get("play_date");
            LocalDate ld = d instanceof java.sql.Date sd ? sd.toLocalDate()
                    : (d instanceof LocalDate l ? l : LocalDate.parse(String.valueOf(d)));
            trendMap.put(ld, r);
        }
        List<Map<String, Object>> dailyTrend = new ArrayList<>();
        for (int i = 0; i < safeDays; i++) {
            LocalDate d = startDate.plusDays(i);
            Map<String, Object> r = trendMap.get(d);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("date", d.toString());
            item.put("plays", r != null ? toLong(r.get("plays")) : 0L);
            item.put("listeners", r != null ? toLong(r.get("listeners")) : 0L);
            dailyTrend.add(item);
        }

        // 今日每首歌播放数
        List<Map<String, Object>> todayByTrackRows = jdbcTemplate.queryForList("""
                SELECT track_id, COUNT(*) AS cnt
                FROM music_play_log
                WHERE play_date = ?
                GROUP BY track_id
                """, java.sql.Date.valueOf(today));
        Map<Long, Long> todayTrackMap = new HashMap<>();
        for (Map<String, Object> r : todayByTrackRows) {
            todayTrackMap.put(toLong(r.get("track_id")), toLong(r.get("cnt")));
        }

        // TOP 10 播放排行（优先有音频的曲目）
        List<MusicTrack> sortedTracks = new ArrayList<>(allTracks);
        sortedTracks.sort(Comparator
                .comparingLong((MusicTrack t) -> t.getPlayCount() == null ? 0L : t.getPlayCount()).reversed()
                .thenComparingInt(t -> StringUtils.hasText(t.getFileUrl()) ? 0 : 1)
                .thenComparing(t -> t.getSortOrder() == null ? 100 : t.getSortOrder()));

        List<Map<String, Object>> topTracks = sortedTracks.stream().limit(10).map(t -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", t.getId());
            m.put("title", t.getTitle());
            m.put("artist", t.getArtist());
            m.put("category", t.getCategory());
            m.put("categoryLabel", CATEGORY_LABELS.getOrDefault(t.getCategory(), t.getCategory()));
            m.put("playCount", t.getPlayCount() == null ? 0L : t.getPlayCount());
            m.put("todayPlays", todayTrackMap.getOrDefault(t.getId(), 0L));
            m.put("hasAudio", StringUtils.hasText(t.getFileUrl()));
            return m;
        }).toList();

        // 分类播放统计
        Map<String, long[]> catAgg = new LinkedHashMap<>();
        for (String cat : List.of("INSTRUMENTAL", "GEM", "JAY", "EMO")) {
            catAgg.put(cat, new long[]{0L, 0L});
        }
        for (MusicTrack t : allTracks) {
            String cat = CATEGORY_LABELS.containsKey(t.getCategory()) ? t.getCategory() : "INSTRUMENTAL";
            long[] arr = catAgg.computeIfAbsent(cat, k -> new long[]{0L, 0L});
            arr[0] += 1;
            arr[1] += (t.getPlayCount() == null ? 0L : t.getPlayCount());
        }
        List<Map<String, Object>> byCategory = new ArrayList<>();
        for (Map.Entry<String, long[]> e : catAgg.entrySet()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("category", e.getKey());
            m.put("label", CATEGORY_LABELS.getOrDefault(e.getKey(), e.getKey()));
            m.put("trackCount", e.getValue()[0]);
            m.put("plays", e.getValue()[1]);
            byCategory.add(m);
        }

        Map<String, Object> topTrackInfo = null;
        if (!sortedTracks.isEmpty() && (sortedTracks.get(0).getPlayCount() != null && sortedTracks.get(0).getPlayCount() > 0)) {
            MusicTrack best = sortedTracks.get(0);
            topTrackInfo = Map.of(
                    "id", best.getId(),
                    "title", best.getTitle(),
                    "artist", best.getArtist(),
                    "playCount", best.getPlayCount()
            );
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("days", safeDays);
        res.put("totalTracks", totalTracks);
        res.put("playableCount", playableCount);
        res.put("pendingCount", pendingCount);
        res.put("totalPlays", totalPlays);
        res.put("todayPlays", todayPlays);
        res.put("weekPlays", weekPlays);
        res.put("uniqueListeners7d", uniqueListeners7d);
        res.put("topTrack", topTrackInfo);
        res.put("dailyTrend", dailyTrend);
        res.put("topTracks", topTracks);
        res.put("byCategory", byCategory);
        return res;
    }

    private long queryLong(String sql, Object... args) {
        try {
            Long v = jdbcTemplate.queryForObject(sql, Long.class, args);
            return v == null ? 0L : v;
        } catch (Exception e) {
            return 0L;
        }
    }

    private long toLong(Object v) {
        if (v instanceof Number n) return n.longValue();
        if (v == null) return 0L;
        try {
            return Long.parseLong(String.valueOf(v));
        } catch (NumberFormatException e) {
            return 0L;
        }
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
