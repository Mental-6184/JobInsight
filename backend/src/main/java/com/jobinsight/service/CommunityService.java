package com.jobinsight.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jobinsight.common.PageResult;
import com.jobinsight.entity.*;
import com.jobinsight.exception.BusinessException;
import com.jobinsight.mapper.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class CommunityService {

    private static final long MAX_IMAGE_BYTES = 5L * 1024L * 1024L;
    private static final Pattern SAFE_IMAGE_NAME = Pattern.compile("^[a-zA-Z0-9_-]{8,80}\\.(jpg|png|webp|gif)$");
    private static final Set<String> ALLOWED_POST_TYPES = Set.of("CHAT", "OFFER", "INTERVIEW", "HELP");
    private static final Set<String> ALLOWED_MSG_TYPES = Set.of("TEXT", "IMAGE", "OFFER", "INTERVIEW");

    private final CommunityPostMapper postMapper;
    private final CommunityCommentMapper commentMapper;
    private final CommunityPostLikeMapper likeMapper;
    private final UserFriendMapper friendMapper;
    private final ChatMessageMapper messageMapper;
    private final SysUserMapper userMapper;
    private final SysRoleMapper roleMapper;
    private final SensitiveWordService sensitiveWordService;
    private final ObjectMapper objectMapper;

    @Value("${jobinsight.community.storage-dir:./data/community}")
    private String storageDir;

    // ------------------------------------------------------------------ 图片上传与安全访问

    public Map<String, Object> uploadImage(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new BusinessException(400, "请选择要上传的图片");
        }
        if (file.getSize() > MAX_IMAGE_BYTES) {
            throw new BusinessException(400, "单张图片不能超过 5MB");
        }
        String detectedExt;
        try (InputStream head = file.getInputStream()) {
            byte[] h = new byte[12];
            int n = head.readNBytes(h, 0, h.length);
            detectedExt = detectImageFormat(h, n);
            if (detectedExt == null) {
                throw new BusinessException(400, "仅支持上传 JPG / PNG / WEBP / GIF 图片");
            }
        } catch (BusinessException ex) {
            throw ex;
        } catch (IOException e) {
            throw new BusinessException(500, "读取图片失败");
        }

        String savedName = UUID.randomUUID().toString().replace("-", "") + "." + detectedExt;
        try {
            Path dir = Paths.get(storageDir).toAbsolutePath().normalize();
            Files.createDirectories(dir);
            Path target = dir.resolve(savedName).normalize();
            if (!target.startsWith(dir)) {
                throw new BusinessException(400, "非法路径");
            }
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            log.error("Failed to save community image", e);
            throw new BusinessException(500, "保存图片失败");
        }
        return Map.of(
                "fileName", savedName,
                "url", "/api/v1/community/files/" + savedName
        );
    }

    public Path resolveSafeImagePath(String fileName) {
        if (!StringUtils.hasText(fileName) || !SAFE_IMAGE_NAME.matcher(fileName).matches()) {
            throw new BusinessException(400, "非法图片文件名");
        }
        Path dir = Paths.get(storageDir).toAbsolutePath().normalize();
        Path target = dir.resolve(fileName).normalize();
        if (!target.startsWith(dir)) {
            throw new BusinessException(400, "非法图片路径");
        }
        return target;
    }

    public String resolveImageContentType(String fileName) {
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".gif")) return "image/gif";
        return "image/jpeg";
    }

    private String detectImageFormat(byte[] h, int n) {
        if (n < 4) return null;
        if ((h[0] & 0xFF) == 0xFF && (h[1] & 0xFF) == 0xD8 && (h[2] & 0xFF) == 0xFF) return "jpg";
        if ((h[0] & 0xFF) == 0x89 && h[1] == 'P' && h[2] == 'N' && h[3] == 'G') return "png";
        if (h[0] == 'G' && h[1] == 'I' && h[2] == 'F' && h[3] == '8') return "gif";
        if (n >= 12 && h[0] == 'R' && h[1] == 'I' && h[2] == 'F' && h[3] == 'F'
                && h[8] == 'W' && h[9] == 'E' && h[10] == 'B' && h[11] == 'P') return "webp";
        return null;
    }

    // ------------------------------------------------------------------ 聊天广场动态

    public PageResult<Map<String, Object>> listPosts(Long currentUserId, String postType, String topic, String keyword, int page, int size) {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(30, Math.max(1, size));
        LambdaQueryWrapper<CommunityPost> qw = new LambdaQueryWrapper<CommunityPost>()
                .eq(CommunityPost::getStatus, 1)
                .orderByDesc(CommunityPost::getPinned)
                .orderByDesc(CommunityPost::getCreatedAt)
                .orderByDesc(CommunityPost::getId);
        if (StringUtils.hasText(postType) && ALLOWED_POST_TYPES.contains(postType.trim().toUpperCase(Locale.ROOT))) {
            qw.eq(CommunityPost::getPostType, postType.trim().toUpperCase(Locale.ROOT));
        }
        if (StringUtils.hasText(topic)) {
            qw.eq(CommunityPost::getTopic, topic.trim());
        }
        if (StringUtils.hasText(keyword)) {
            String k = keyword.trim();
            qw.and(w -> w.like(CommunityPost::getContent, k).or().like(CommunityPost::getTitle, k));
        }

        Page<CommunityPost> res = postMapper.selectPage(new Page<>(safePage, safeSize), qw);
        List<CommunityPost> rows = res.getRecords();
        if (rows.isEmpty()) {
            return new PageResult<>(List.of(), res.getTotal(), res.getCurrent(), res.getSize());
        }

        Set<Long> userIds = rows.stream().map(CommunityPost::getUserId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, Map<String, Object>> userMap = loadSafeUserMap(userIds);

        List<Long> postIds = rows.stream().map(CommunityPost::getId).toList();
        Set<Long> likedIds = likeMapper.selectList(new LambdaQueryWrapper<CommunityPostLike>()
                        .eq(CommunityPostLike::getUserId, currentUserId)
                        .in(CommunityPostLike::getPostId, postIds))
                .stream().map(CommunityPostLike::getPostId).collect(Collectors.toSet());

        Map<Long, String> friendStatusMap = loadFriendStatusMap(currentUserId, userIds);

        List<Map<String, Object>> records = rows.stream()
                .map(p -> toPostVO(p, userMap.get(p.getUserId()), likedIds.contains(p.getId()),
                        friendStatusMap.getOrDefault(p.getUserId(), "NONE"), currentUserId))
                .toList();
        return new PageResult<>(records, res.getTotal(), res.getCurrent(), res.getSize());
    }

    public Map<String, Object> createPost(Long currentUserId, Map<String, Object> body) {
        String postType = String.valueOf(body.getOrDefault("postType", "CHAT")).trim().toUpperCase(Locale.ROOT);
        if (!ALLOWED_POST_TYPES.contains(postType)) postType = "CHAT";

        String content = body.get("content") == null ? "" : String.valueOf(body.get("content")).trim();
        String title = body.get("title") == null ? "" : String.valueOf(body.get("title")).trim();
        String topic = body.get("topic") == null ? "" : String.valueOf(body.get("topic")).trim();
        if (topic.isEmpty()) {
            topic = switch (postType) {
                case "OFFER" -> "晒Offer";
                case "INTERVIEW" -> "面经分享";
                case "HELP" -> "求职互助";
                default -> "日常聊聊";
            };
        }

        List<String> images = sanitizeImageList(body.get("images"));
        if (content.isEmpty() && images.isEmpty() && body.get("sharePayload") == null) {
            throw new BusinessException(400, "写点什么、附张图片或选择卡片后再发布吧");
        }
        if (content.length() > 1500) {
            throw new BusinessException(400, "内容请控制在 1500 字以内");
        }
        if (title.length() > 120) {
            title = title.substring(0, 120);
        }

        // 敏感词校验
        sensitiveWordService.assertClean(title + " " + content, "动态内容");
        if (body.get("sharePayload") != null) {
            sensitiveWordService.assertClean(toJson(body.get("sharePayload")), "转发卡片");
        }

        CommunityPost post = new CommunityPost();
        post.setUserId(currentUserId);
        post.setPostType(postType);
        post.setTopic(topic.length() > 24 ? topic.substring(0, 24) : topic);
        post.setTitle(title.isEmpty() ? null : title);
        post.setContent(content);
        post.setImagesJson(images.isEmpty() ? null : toJson(images));
        post.setSharePayloadJson(body.get("sharePayload") == null ? null : toJson(body.get("sharePayload")));
        post.setLikeCount(0);
        post.setCommentCount(0);
        post.setPinned(0);
        post.setStatus(1);
        post.setCreatedAt(LocalDateTime.now());
        postMapper.insert(post);

        Map<Long, Map<String, Object>> userMap = loadSafeUserMap(Set.of(currentUserId));
        return toPostVO(post, userMap.get(currentUserId), false, "SELF", currentUserId);
    }

    public void deletePost(Long postId, Long currentUserId, boolean isOperator) {
        CommunityPost post = postMapper.selectById(postId);
        if (post == null) throw new BusinessException(404, "动态不存在");
        if (!isOperator && !Objects.equals(post.getUserId(), currentUserId)) {
            throw new BusinessException(403, "只能删除自己发布的动态");
        }
        postMapper.deleteById(postId);
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> toggleLike(Long postId, Long currentUserId) {
        CommunityPost post = postMapper.selectById(postId);
        if (post == null) throw new BusinessException(404, "动态不存在");
        CommunityPostLike existing = likeMapper.selectOne(new LambdaQueryWrapper<CommunityPostLike>()
                .eq(CommunityPostLike::getPostId, postId)
                .eq(CommunityPostLike::getUserId, currentUserId));
        boolean liked;
        if (existing != null) {
            likeMapper.deleteById(existing.getId());
            postMapper.adjustLikeCount(postId, -1);
            liked = false;
        } else {
            CommunityPostLike like = new CommunityPostLike();
            like.setPostId(postId);
            like.setUserId(currentUserId);
            like.setCreatedAt(LocalDateTime.now());
            likeMapper.insert(like);
            postMapper.adjustLikeCount(postId, 1);
            liked = true;
        }
        CommunityPost refreshed = postMapper.selectById(postId);
        return Map.of("liked", liked, "likeCount", refreshed == null ? 0 : refreshed.getLikeCount());
    }

    public List<Map<String, Object>> listComments(Long postId) {
        List<CommunityComment> comments = commentMapper.selectList(new LambdaQueryWrapper<CommunityComment>()
                .eq(CommunityComment::getPostId, postId)
                .orderByAsc(CommunityComment::getCreatedAt)
                .orderByAsc(CommunityComment::getId));
        if (comments.isEmpty()) return List.of();

        Set<Long> userIds = new HashSet<>();
        for (CommunityComment c : comments) {
            if (c.getUserId() != null) userIds.add(c.getUserId());
            if (c.getReplyToUserId() != null) userIds.add(c.getReplyToUserId());
        }
        Map<Long, Map<String, Object>> userMap = loadSafeUserMap(userIds);

        return comments.stream().map(c -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", c.getId());
            m.put("postId", c.getPostId());
            m.put("userId", c.getUserId());
            m.put("author", userMap.get(c.getUserId()));
            m.put("replyToUserId", c.getReplyToUserId());
            m.put("replyTo", c.getReplyToUserId() == null ? null : userMap.get(c.getReplyToUserId()));
            m.put("content", c.getContent());
            m.put("createdAt", c.getCreatedAt());
            return m;
        }).toList();
    }

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> createComment(Long postId, Long currentUserId, String content, Long replyToUserId) {
        CommunityPost post = postMapper.selectById(postId);
        if (post == null) throw new BusinessException(404, "动态不存在");
        String text = content == null ? "" : content.trim();
        if (text.isEmpty()) throw new BusinessException(400, "请输入评论内容");
        if (text.length() > 500) throw new BusinessException(400, "评论请控制在 500 字以内");
        sensitiveWordService.assertClean(text, "评论");

        CommunityComment c = new CommunityComment();
        c.setPostId(postId);
        c.setUserId(currentUserId);
        c.setReplyToUserId(replyToUserId);
        c.setContent(text);
        c.setCreatedAt(LocalDateTime.now());
        commentMapper.insert(c);
        postMapper.adjustCommentCount(postId, 1);

        Set<Long> uids = new HashSet<>();
        uids.add(currentUserId);
        if (replyToUserId != null) uids.add(replyToUserId);
        Map<Long, Map<String, Object>> userMap = loadSafeUserMap(uids);

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.getId());
        m.put("postId", c.getPostId());
        m.put("userId", c.getUserId());
        m.put("author", userMap.get(c.getUserId()));
        m.put("replyToUserId", c.getReplyToUserId());
        m.put("replyTo", c.getReplyToUserId() == null ? null : userMap.get(c.getReplyToUserId()));
        m.put("content", c.getContent());
        m.put("createdAt", c.getCreatedAt());
        return m;
    }

    // ------------------------------------------------------------------ 好友与用户检索

    public List<Map<String, Object>> searchUsers(Long currentUserId, String keyword) {
        LambdaQueryWrapper<SysUser> qw = new LambdaQueryWrapper<SysUser>()
                .eq(SysUser::getStatus, 1)
                .ne(SysUser::getId, currentUserId)
                .orderByDesc(SysUser::getCreatedAt)
                .last("LIMIT 30");
        if (StringUtils.hasText(keyword)) {
            String k = keyword.trim();
            qw.and(w -> w.like(SysUser::getUsername, k).or().like(SysUser::getNickname, k));
        }
        List<SysUser> users = userMapper.selectList(qw);
        Set<Long> ids = users.stream().map(SysUser::getId).collect(Collectors.toSet());
        Map<Long, String> relMap = loadFriendStatusMap(currentUserId, ids);
        Map<Long, Map<String, Object>> safeMap = loadSafeUserMap(ids);

        return users.stream().map(u -> {
            Map<String, Object> m = new LinkedHashMap<>(safeMap.getOrDefault(u.getId(), Map.of()));
            m.put("friendStatus", relMap.getOrDefault(u.getId(), "NONE"));
            return m;
        }).toList();
    }

    public Map<String, Object> listFriends(Long currentUserId) {
        List<UserFriend> rels = friendMapper.selectList(new LambdaQueryWrapper<UserFriend>()
                .and(w -> w.eq(UserFriend::getUserId, currentUserId).or().eq(UserFriend::getFriendId, currentUserId))
                .orderByDesc(UserFriend::getUpdatedAt));

        Set<Long> otherIds = new HashSet<>();
        for (UserFriend r : rels) {
            otherIds.add(Objects.equals(r.getUserId(), currentUserId) ? r.getFriendId() : r.getUserId());
        }
        Map<Long, Map<String, Object>> userMap = loadSafeUserMap(otherIds);

        List<Map<String, Object>> friends = new ArrayList<>();
        List<Map<String, Object>> incoming = new ArrayList<>();
        List<Map<String, Object>> outgoing = new ArrayList<>();
        Set<Long> addedFriendIds = new HashSet<>();

        for (UserFriend r : rels) {
            boolean iSent = Objects.equals(r.getUserId(), currentUserId);
            Long peerId = iSent ? r.getFriendId() : r.getUserId();
            Map<String, Object> peer = userMap.get(peerId);
            if (peer == null) continue;

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("relationId", r.getId());
            item.put("user", peer);
            item.put("note", r.getNote());
            item.put("status", r.getStatus());
            item.put("createdAt", r.getCreatedAt());

            if ("ACCEPTED".equals(r.getStatus())) {
                if (addedFriendIds.add(peerId)) friends.add(item);
            } else if ("PENDING".equals(r.getStatus())) {
                if (iSent) outgoing.add(item);
                else incoming.add(item);
            }
        }
        return Map.of("friends", friends, "incoming", incoming, "outgoing", outgoing);
    }

    public Map<String, Object> sendFriendRequest(Long currentUserId, Long targetUserId, String note) {
        if (targetUserId == null || Objects.equals(currentUserId, targetUserId)) {
            throw new BusinessException(400, "不能添加自己为好友");
        }
        SysUser target = userMapper.selectById(targetUserId);
        if (target == null || !Integer.valueOf(1).equals(target.getStatus())) {
            throw new BusinessException(404, "目标用户不存在");
        }
        String safeNote = note == null ? "" : note.trim();
        if (safeNote.length() > 80) safeNote = safeNote.substring(0, 80);
        sensitiveWordService.assertClean(safeNote, "好友验证消息");

        List<UserFriend> existing = friendMapper.selectList(new LambdaQueryWrapper<UserFriend>()
                .and(w -> w.eq(UserFriend::getUserId, currentUserId).eq(UserFriend::getFriendId, targetUserId))
                .or(w -> w.eq(UserFriend::getUserId, targetUserId).eq(UserFriend::getFriendId, currentUserId)));
        for (UserFriend r : existing) {
            if ("ACCEPTED".equals(r.getStatus())) {
                throw new BusinessException(400, "你们已经是好友了");
            }
            if ("PENDING".equals(r.getStatus())) {
                if (Objects.equals(r.getUserId(), targetUserId)) {
                    // 对方已发过申请，直接互加为好友
                    r.setStatus("ACCEPTED");
                    r.setUpdatedAt(LocalDateTime.now());
                    friendMapper.updateById(r);
                    return Map.of("status", "ACCEPTED", "message", "对方已向你发出申请，已自动成为好友");
                }
                throw new BusinessException(400, "已发送过好友申请，请等待对方确认");
            }
        }

        UserFriend req = new UserFriend();
        req.setUserId(currentUserId);
        req.setFriendId(targetUserId);
        req.setNote(safeNote);
        req.setStatus("PENDING");
        req.setCreatedAt(LocalDateTime.now());
        req.setUpdatedAt(LocalDateTime.now());
        friendMapper.insert(req);
        return Map.of("status", "PENDING", "relationId", req.getId(), "message", "好友申请已发送");
    }

    public void respondFriendRequest(Long currentUserId, Long relationId, boolean accept) {
        UserFriend rel = friendMapper.selectById(relationId);
        if (rel == null || !Objects.equals(rel.getFriendId(), currentUserId)) {
            throw new BusinessException(404, "好友申请不存在");
        }
        rel.setStatus(accept ? "ACCEPTED" : "REJECTED");
        rel.setUpdatedAt(LocalDateTime.now());
        friendMapper.updateById(rel);
    }

    public void removeFriend(Long currentUserId, Long friendId) {
        friendMapper.delete(new LambdaQueryWrapper<UserFriend>()
                .and(w -> w.eq(UserFriend::getUserId, currentUserId).eq(UserFriend::getFriendId, friendId))
                .or(w -> w.eq(UserFriend::getUserId, friendId).eq(UserFriend::getFriendId, currentUserId)));
    }

    // ------------------------------------------------------------------ 私聊会话与消息

    public List<Map<String, Object>> listConversations(Long currentUserId) {
        List<ChatMessage> msgs = messageMapper.selectList(new LambdaQueryWrapper<ChatMessage>()
                .and(w -> w.eq(ChatMessage::getSenderId, currentUserId).or().eq(ChatMessage::getReceiverId, currentUserId))
                .orderByDesc(ChatMessage::getId)
                .last("LIMIT 500"));

        Map<Long, ChatMessage> latestByPeer = new LinkedHashMap<>();
        Map<Long, Integer> unreadByPeer = new HashMap<>();
        for (ChatMessage m : msgs) {
            boolean iSent = Objects.equals(m.getSenderId(), currentUserId);
            Long peerId = iSent ? m.getReceiverId() : m.getSenderId();
            latestByPeer.putIfAbsent(peerId, m);
            if (!iSent && Integer.valueOf(0).equals(m.getIsRead())) {
                unreadByPeer.merge(peerId, 1, Integer::sum);
            }
        }

        // 同时把已同意的好友补进会话列表（即使尚未发过消息，方便直接开聊）
        List<UserFriend> accepted = friendMapper.selectList(new LambdaQueryWrapper<UserFriend>()
                .eq(UserFriend::getStatus, "ACCEPTED")
                .and(w -> w.eq(UserFriend::getUserId, currentUserId).or().eq(UserFriend::getFriendId, currentUserId)));
        for (UserFriend r : accepted) {
            Long peerId = Objects.equals(r.getUserId(), currentUserId) ? r.getFriendId() : r.getUserId();
            latestByPeer.putIfAbsent(peerId, null);
        }

        if (latestByPeer.isEmpty()) return List.of();
        Map<Long, Map<String, Object>> userMap = loadSafeUserMap(latestByPeer.keySet());
        Map<Long, String> relMap = loadFriendStatusMap(currentUserId, latestByPeer.keySet());

        List<Map<String, Object>> out = new ArrayList<>();
        for (Map.Entry<Long, ChatMessage> e : latestByPeer.entrySet()) {
            Long peerId = e.getKey();
            Map<String, Object> peer = userMap.get(peerId);
            if (peer == null) continue;
            ChatMessage last = e.getValue();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("peer", peer);
            row.put("friendStatus", relMap.getOrDefault(peerId, "NONE"));
            row.put("unreadCount", unreadByPeer.getOrDefault(peerId, 0));
            if (last != null) {
                row.put("lastMessage", summarizeMessage(last));
                row.put("lastTime", last.getCreatedAt());
                row.put("lastMsgId", last.getId());
            } else {
                row.put("lastMessage", "已是好友，打个招呼吧");
                row.put("lastTime", null);
                row.put("lastMsgId", 0);
            }
            out.add(row);
        }
        return out;
    }

    public List<Map<String, Object>> listMessages(Long currentUserId, Long peerId, Long afterId, int limit) {
        int safeLimit = Math.min(100, Math.max(10, limit));
        LambdaQueryWrapper<ChatMessage> qw = new LambdaQueryWrapper<ChatMessage>()
                .and(w -> w.and(w1 -> w1.eq(ChatMessage::getSenderId, currentUserId).eq(ChatMessage::getReceiverId, peerId))
                        .or(w2 -> w2.eq(ChatMessage::getSenderId, peerId).eq(ChatMessage::getReceiverId, currentUserId)));
        if (afterId != null && afterId > 0) {
            qw.gt(ChatMessage::getId, afterId).orderByAsc(ChatMessage::getId);
        } else {
            qw.orderByDesc(ChatMessage::getId).last("LIMIT " + safeLimit);
        }
        List<ChatMessage> rows = messageMapper.selectList(qw);
        if (afterId == null || afterId <= 0) {
            Collections.reverse(rows);
        }
        // 自动标记对方发来的未读消息为已读
        messageMapper.markConversationRead(peerId, currentUserId);

        Map<Long, Map<String, Object>> userMap = loadSafeUserMap(Set.of(currentUserId, peerId));
        return rows.stream().map(m -> toMessageVO(m, userMap)).toList();
    }

    public Map<String, Object> sendMessage(Long currentUserId, Map<String, Object> body) {
        Long receiverId = body.get("receiverId") == null ? null : Long.valueOf(String.valueOf(body.get("receiverId")));
        if (receiverId == null || Objects.equals(receiverId, currentUserId)) {
            throw new BusinessException(400, "请选择有效的聊天对象");
        }
        SysUser peer = userMapper.selectById(receiverId);
        if (peer == null || !Integer.valueOf(1).equals(peer.getStatus())) {
            throw new BusinessException(404, "对方账号不存在或已停用");
        }
        String msgType = String.valueOf(body.getOrDefault("msgType", "TEXT")).trim().toUpperCase(Locale.ROOT);
        if (!ALLOWED_MSG_TYPES.contains(msgType)) msgType = "TEXT";

        String content = body.get("content") == null ? "" : String.valueOf(body.get("content")).trim();
        Object payload = body.get("payload");
        if ("TEXT".equals(msgType) && content.isEmpty()) {
            throw new BusinessException(400, "消息不能为空");
        }
        if (content.length() > 1000) {
            throw new BusinessException(400, "单条消息请控制在 1000 字以内");
        }
        if ("IMAGE".equals(msgType)) {
            String url = payload == null ? "" : String.valueOf(payload).trim();
            if (!url.startsWith("/api/v1/community/files/")) {
                throw new BusinessException(400, "非法图片地址");
            }
            payload = Map.of("url", url);
        }

        sensitiveWordService.assertClean(content, "私聊消息");
        if (payload != null && !"IMAGE".equals(msgType)) {
            sensitiveWordService.assertClean(toJson(payload), "分享卡片");
        }

        ChatMessage m = new ChatMessage();
        m.setSenderId(currentUserId);
        m.setReceiverId(receiverId);
        m.setMsgType(msgType);
        m.setContent(content);
        m.setPayloadJson(payload == null ? null : toJson(payload));
        m.setIsRead(0);
        m.setCreatedAt(LocalDateTime.now());
        messageMapper.insert(m);

        Map<Long, Map<String, Object>> userMap = loadSafeUserMap(Set.of(currentUserId, receiverId));
        return toMessageVO(m, userMap);
    }

    public Map<String, Object> getUnreadCount(Long currentUserId) {
        long unreadMsgs = messageMapper.selectCount(new LambdaQueryWrapper<ChatMessage>()
                .eq(ChatMessage::getReceiverId, currentUserId)
                .eq(ChatMessage::getIsRead, 0));
        long pendingFriends = friendMapper.selectCount(new LambdaQueryWrapper<UserFriend>()
                .eq(UserFriend::getFriendId, currentUserId)
                .eq(UserFriend::getStatus, "PENDING"));
        return Map.of(
                "unreadMessages", unreadMsgs,
                "pendingFriends", pendingFriends,
                "total", unreadMsgs + pendingFriends
        );
    }

    // ------------------------------------------------------------------ 辅助方法

    private Map<Long, Map<String, Object>> loadSafeUserMap(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) return Map.of();
        List<SysUser> users = userMapper.selectBatchIds(ids);
        Map<Long, Map<String, Object>> map = new HashMap<>();
        for (SysUser u : users) {
            Map<String, Object> info = new LinkedHashMap<>();
            info.put("userId", u.getId());
            info.put("username", u.getUsername());
            info.put("nickname", StringUtils.hasText(u.getNickname()) ? u.getNickname() : u.getUsername());
            info.put("avatar", u.getAvatar());
            List<String> roles = roleMapper.selectRolesByUserId(u.getId()).stream().map(SysRole::getRoleCode).toList();
            info.put("role", roles.isEmpty() ? "ROLE_USER" : roles.get(0));
            map.put(u.getId(), info);
        }
        return map;
    }

    private Map<Long, String> loadFriendStatusMap(Long currentUserId, Collection<Long> targetIds) {
        if (targetIds == null || targetIds.isEmpty()) return Map.of();
        List<UserFriend> rels = friendMapper.selectList(new LambdaQueryWrapper<UserFriend>()
                .and(w -> w.eq(UserFriend::getUserId, currentUserId).in(UserFriend::getFriendId, targetIds))
                .or(w -> w.eq(UserFriend::getFriendId, currentUserId).in(UserFriend::getUserId, targetIds)));
        Map<Long, String> map = new HashMap<>();
        map.put(currentUserId, "SELF");
        for (UserFriend r : rels) {
            boolean iSent = Objects.equals(r.getUserId(), currentUserId);
            Long peerId = iSent ? r.getFriendId() : r.getUserId();
            if ("ACCEPTED".equals(r.getStatus())) {
                map.put(peerId, "ACCEPTED");
            } else if ("PENDING".equals(r.getStatus())) {
                map.putIfAbsent(peerId, iSent ? "PENDING_OUT" : "PENDING_IN");
            }
        }
        return map;
    }

    private Map<String, Object> toPostVO(CommunityPost p, Map<String, Object> author, boolean liked, String friendStatus, Long currentUserId) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", p.getId());
        m.put("userId", p.getUserId());
        m.put("author", author);
        m.put("postType", p.getPostType());
        m.put("topic", p.getTopic());
        m.put("title", p.getTitle());
        m.put("content", p.getContent());
        m.put("images", parseJsonList(p.getImagesJson()));
        m.put("sharePayload", parseJsonObj(p.getSharePayloadJson()));
        m.put("likeCount", p.getLikeCount());
        m.put("commentCount", p.getCommentCount());
        m.put("liked", liked);
        m.put("pinned", p.getPinned());
        m.put("friendStatus", Objects.equals(p.getUserId(), currentUserId) ? "SELF" : friendStatus);
        m.put("createdAt", p.getCreatedAt());
        return m;
    }

    private Map<String, Object> toMessageVO(ChatMessage m, Map<Long, Map<String, Object>> userMap) {
        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("id", m.getId());
        vo.put("senderId", m.getSenderId());
        vo.put("receiverId", m.getReceiverId());
        vo.put("sender", userMap.get(m.getSenderId()));
        vo.put("msgType", m.getMsgType());
        vo.put("content", m.getContent());
        vo.put("payload", parseJsonObj(m.getPayloadJson()));
        vo.put("isRead", m.getIsRead());
        vo.put("createdAt", m.getCreatedAt());
        return vo;
    }

    private String summarizeMessage(ChatMessage m) {
        if ("IMAGE".equals(m.getMsgType())) return "[图片]";
        if ("OFFER".equals(m.getMsgType())) return "[Offer 卡片] " + (m.getContent() == null ? "" : m.getContent());
        if ("INTERVIEW".equals(m.getMsgType())) return "[面经转发] " + (m.getContent() == null ? "" : m.getContent());
        return m.getContent() == null ? "" : m.getContent();
    }

    private List<String> sanitizeImageList(Object raw) {
        if (!(raw instanceof List<?> list)) return List.of();
        List<String> out = new ArrayList<>();
        for (Object o : list) {
            if (o == null) continue;
            String s = String.valueOf(o).trim();
            if (s.startsWith("/api/v1/community/files/") && out.size() < 4) {
                out.add(s);
            }
        }
        return out;
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return null;
        }
    }

    private List<String> parseJsonList(String json) {
        if (!StringUtils.hasText(json)) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    private Map<String, Object> parseJsonObj(String json) {
        if (!StringUtils.hasText(json)) return null;
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            return null;
        }
    }
}
