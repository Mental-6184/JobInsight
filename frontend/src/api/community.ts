import request from '@/utils/request'
import type {
  ApiResult,
  ChatConversationItem,
  ChatMessageItem,
  CommunityAuthor,
  CommunityCommentItem,
  CommunityPostItem,
  FriendRelationItem,
  PageResult
} from '@/types/api'

export function checkSensitiveContentApi(text: string) {
  return request
    .post<ApiResult<{ clean: boolean; hitCount: number }>>('/content/check', { text })
    .then((r) => r.data.data)
}

export function uploadCommunityImageApi(file: File) {
  const fd = new FormData()
  fd.append('file', file)
  return request
    .post<ApiResult<{ fileName: string; url: string }>>('/community/upload', fd, {
      headers: { 'Content-Type': 'multipart/form-data' },
      timeout: 30000
    })
    .then((r) => r.data.data)
}

export function listCommunityPostsApi(params: {
  postType?: string
  topic?: string
  keyword?: string
  page?: number
  size?: number
}) {
  return request
    .get<ApiResult<PageResult<CommunityPostItem>>>('/community/posts', { params })
    .then((r) => r.data.data)
}

export function createCommunityPostApi(payload: {
  postType: string
  topic?: string
  title?: string
  content: string
  images?: string[]
  sharePayload?: Record<string, any> | null
}) {
  return request.post<ApiResult<CommunityPostItem>>('/community/posts', payload).then((r) => r.data.data)
}

export function deleteCommunityPostApi(id: number) {
  return request.delete<ApiResult<void>>(`/community/posts/${id}`)
}

export function toggleCommunityLikeApi(id: number) {
  return request
    .post<ApiResult<{ liked: boolean; likeCount: number }>>(`/community/posts/${id}/like`)
    .then((r) => r.data.data)
}

export function listCommunityCommentsApi(postId: number) {
  return request
    .get<ApiResult<CommunityCommentItem[]>>(`/community/posts/${postId}/comments`)
    .then((r) => r.data.data)
}

export function createCommunityCommentApi(postId: number, content: string, replyToUserId?: number) {
  return request
    .post<ApiResult<CommunityCommentItem>>(`/community/posts/${postId}/comments`, {
      content,
      replyToUserId
    })
    .then((r) => r.data.data)
}

export function searchCommunityUsersApi(keyword = '') {
  return request
    .get<ApiResult<CommunityAuthor[]>>('/community/users/search', {
      params: { keyword: keyword || undefined }
    })
    .then((r) => r.data.data)
}

export function listFriendsApi() {
  return request
    .get<
      ApiResult<{
        friends: FriendRelationItem[]
        incoming: FriendRelationItem[]
        outgoing: FriendRelationItem[]
      }>
    >('/community/friends')
    .then((r) => r.data.data)
}

export function sendFriendRequestApi(targetUserId: number, note = '') {
  return request
    .post<ApiResult<{ status: string; message: string }>>('/community/friends/request', {
      targetUserId,
      note
    })
    .then((r) => r.data.data)
}

export function respondFriendRequestApi(relationId: number, accept: boolean) {
  return request.post<ApiResult<void>>(`/community/friends/${relationId}/respond`, { accept })
}

export function removeFriendApi(friendId: number) {
  return request.delete<ApiResult<void>>(`/community/friends/${friendId}`)
}

export function listConversationsApi() {
  return request
    .get<ApiResult<ChatConversationItem[]>>('/community/conversations')
    .then((r) => r.data.data)
}

export function listMessagesApi(peerId: number, afterId?: number, limit = 60) {
  return request
    .get<ApiResult<ChatMessageItem[]>>('/community/messages', {
      params: { peerId, afterId: afterId || undefined, limit }
    })
    .then((r) => r.data.data)
}

export function sendMessageApi(payload: {
  receiverId: number
  msgType: 'TEXT' | 'IMAGE' | 'OFFER' | 'INTERVIEW'
  content?: string
  payload?: any
}) {
  return request.post<ApiResult<ChatMessageItem>>('/community/messages', payload).then((r) => r.data.data)
}

export function getCommunityUnreadApi() {
  return request
    .get<ApiResult<{ unreadMessages: number; pendingFriends: number; total: number }>>(
      '/community/unread-count'
    )
    .then((r) => r.data.data)
}
