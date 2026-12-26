package com.jobinsight.controller;

import com.jobinsight.common.PageResult;
import com.jobinsight.common.Result;
import com.jobinsight.security.RateLimit;
import com.jobinsight.security.SecurityUtils;
import com.jobinsight.service.CommunityService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

@Tag(name = "职析社区与聊天", description = "聊天广场动态、Offer/面经转发、图片上传、好友申请与私聊")
@RestController
@RequiredArgsConstructor
public class CommunityController {

    private final CommunityService communityService;

    @Operation(summary = "上传社区/私聊图片（魔数校验，≤5MB）")
    @RateLimit(maxRequests = 30, windowSeconds = 60, keyPrefix = "community_upload")
    @PostMapping("/api/v1/community/upload")
    public Result<Map<String, Object>> uploadImage(@RequestParam("file") MultipartFile file) {
        return Result.success(communityService.uploadImage(file));
    }

    @Operation(summary = "安全读取社区/私聊图片")
    @GetMapping("/api/v1/community/files/{fileName}")
    public ResponseEntity<InputStreamResource> viewImage(@PathVariable String fileName) throws IOException {
        Path path = communityService.resolveSafeImagePath(fileName);
        if (!Files.exists(path) || !Files.isRegularFile(path)) {
            return ResponseEntity.notFound().build();
        }
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(communityService.resolveImageContentType(fileName)));
        headers.setCacheControl("public, max-age=604800");
        headers.setContentLength(Files.size(path));
        return ResponseEntity.ok().headers(headers).body(new InputStreamResource(Files.newInputStream(path)));
    }

    @Operation(summary = "分页获取聊天广场动态")
    @GetMapping("/api/v1/community/posts")
    public Result<PageResult<Map<String, Object>>> listPosts(
            @RequestParam(required = false) String postType,
            @RequestParam(required = false) String topic,
            @RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "15") int size
    ) {
        return Result.success(communityService.listPosts(SecurityUtils.getCurrentUserId(), postType, topic, keyword, page, size));
    }

    @Operation(summary = "发布广场动态（支持图文、Offer卡片、面经转发）")
    @RateLimit(maxRequests = 20, windowSeconds = 60, keyPrefix = "community_post")
    @PostMapping("/api/v1/community/posts")
    public Result<Map<String, Object>> createPost(@RequestBody Map<String, Object> body) {
        return Result.success(communityService.createPost(SecurityUtils.getCurrentUserId(), body));
    }

    @Operation(summary = "删除动态（本人或运营/管理员）")
    @DeleteMapping("/api/v1/community/posts/{id}")
    public Result<Void> deletePost(@PathVariable Long id) {
        List<String> roles = SecurityUtils.getCurrentRoles();
        boolean isOp = roles.contains("ROLE_SUPER_ADMIN") || roles.contains("ROLE_ADMIN") || roles.contains("ROLE_OPERATOR");
        communityService.deletePost(id, SecurityUtils.getCurrentUserId(), isOp);
        return Result.success();
    }

    @Operation(summary = "点赞或取消点赞")
    @PostMapping("/api/v1/community/posts/{id}/like")
    public Result<Map<String, Object>> toggleLike(@PathVariable Long id) {
        return Result.success(communityService.toggleLike(id, SecurityUtils.getCurrentUserId()));
    }

    @Operation(summary = "获取动态评论列表")
    @GetMapping("/api/v1/community/posts/{id}/comments")
    public Result<List<Map<String, Object>>> listComments(@PathVariable Long id) {
        return Result.success(communityService.listComments(id));
    }

    @Operation(summary = "发布评论")
    @RateLimit(maxRequests = 40, windowSeconds = 60, keyPrefix = "community_comment")
    @PostMapping("/api/v1/community/posts/{id}/comments")
    public Result<Map<String, Object>> createComment(@PathVariable Long id, @RequestBody Map<String, Object> body) {
        String content = body.get("content") == null ? "" : String.valueOf(body.get("content"));
        Long replyTo = body.get("replyToUserId") == null ? null : Long.valueOf(String.valueOf(body.get("replyToUserId")));
        return Result.success(communityService.createComment(id, SecurityUtils.getCurrentUserId(), content, replyTo));
    }

    @Operation(summary = "搜索平台用户（用于加好友/私聊）")
    @GetMapping("/api/v1/community/users/search")
    public Result<List<Map<String, Object>>> searchUsers(@RequestParam(required = false) String keyword) {
        return Result.success(communityService.searchUsers(SecurityUtils.getCurrentUserId(), keyword));
    }

    @Operation(summary = "获取好友列表与申请记录")
    @GetMapping("/api/v1/community/friends")
    public Result<Map<String, Object>> listFriends() {
        return Result.success(communityService.listFriends(SecurityUtils.getCurrentUserId()));
    }

    @Operation(summary = "发起好友申请")
    @RateLimit(maxRequests = 20, windowSeconds = 60, keyPrefix = "friend_req")
    @PostMapping("/api/v1/community/friends/request")
    public Result<Map<String, Object>> sendFriendRequest(@RequestBody Map<String, Object> body) {
        Long targetUserId = body.get("targetUserId") == null ? null : Long.valueOf(String.valueOf(body.get("targetUserId")));
        String note = body.get("note") == null ? "" : String.valueOf(body.get("note"));
        return Result.success(communityService.sendFriendRequest(SecurityUtils.getCurrentUserId(), targetUserId, note));
    }

    @Operation(summary = "处理好友申请（同意/拒绝）")
    @PostMapping("/api/v1/community/friends/{relationId}/respond")
    public Result<Void> respondFriendRequest(@PathVariable Long relationId, @RequestBody Map<String, Object> body) {
        boolean accept = Boolean.TRUE.equals(body.get("accept")) || "true".equalsIgnoreCase(String.valueOf(body.get("accept")));
        communityService.respondFriendRequest(SecurityUtils.getCurrentUserId(), relationId, accept);
        return Result.success();
    }

    @Operation(summary = "删除好友")
    @DeleteMapping("/api/v1/community/friends/{friendId}")
    public Result<Void> removeFriend(@PathVariable Long friendId) {
        communityService.removeFriend(SecurityUtils.getCurrentUserId(), friendId);
        return Result.success();
    }

    @Operation(summary = "获取私聊会话列表")
    @GetMapping("/api/v1/community/conversations")
    public Result<List<Map<String, Object>>> listConversations() {
        return Result.success(communityService.listConversations(SecurityUtils.getCurrentUserId()));
    }

    @Operation(summary = "获取与指定用户的私聊消息")
    @GetMapping("/api/v1/community/messages")
    public Result<List<Map<String, Object>>> listMessages(
            @RequestParam Long peerId,
            @RequestParam(required = false) Long afterId,
            @RequestParam(defaultValue = "60") int limit
    ) {
        return Result.success(communityService.listMessages(SecurityUtils.getCurrentUserId(), peerId, afterId, limit));
    }

    @Operation(summary = "发送私聊消息（文字/表情/图片/Offer卡片/面经转发）")
    @RateLimit(maxRequests = 60, windowSeconds = 60, keyPrefix = "community_dm")
    @PostMapping("/api/v1/community/messages")
    public Result<Map<String, Object>> sendMessage(@RequestBody Map<String, Object> body) {
        return Result.success(communityService.sendMessage(SecurityUtils.getCurrentUserId(), body));
    }

    @Operation(summary = "获取未读私信与待处理好友申请数")
    @GetMapping("/api/v1/community/unread-count")
    public Result<Map<String, Object>> unreadCount() {
        return Result.success(communityService.getUnreadCount(SecurityUtils.getCurrentUserId()));
    }
}
