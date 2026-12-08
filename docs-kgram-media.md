# OpenIM 非文本消息（kgram #7）— 图片最小闭环

基线：`test/apk-groups-livekit-20261208`（`57c3a03a`）上的 `feat/android-openim-media`。

## 已实现
1. **接收 / 历史**
   - `pull_msg_by_seq` 不再丢弃 `contentType=102`（仍跳过语音/视频/文件等）
   - 解析 OpenIM `PictureElem`（source/big/snapshot URL）
   - WS 2001 推送同样接纳图片
   - TG 气泡：`TL_messageMediaPhoto` + 占位文案 `[图片]`；后台把 URL 下到 FileLoader 路径后刷新
   - 会话列表 latestMsg 预览显示 `[图片]`
2. **发送（第二刀，已接）**
   - 聊天选图：本地文件 → `POST /object/initiate_form_data|multipart`（既有 MinIO 上传）→ WSS `1003` 发 PictureElem
   - **不**走管理员代发 / `import_friend`
   - 单聊仍 `friendVerify`（`is_friend` 互为好友才发）；群聊顺带支持
3. **顺带修复**：`searchHistoryByConversation` 按 `conversationID` 拉历史（此前误用未定义的 sendID/recvID，群历史实际编译不过）

## 本地验证
```bash
./kgram-auth-tests/run.sh
```

## 真机建议
1. 用 OpenIM 官方客户端或 API 给测试账号发一张图，kgram 历史/实时应出现图片气泡（或先 `[图片]` 后出图）
2. kgram 选图发送：对方（官方 demo 或另一台 kgram）应收到 contentType=102
3. 非好友单聊发送应被门闩拦住

## 缺口
- 语音(103)/视频(104)/文件(105)/合并转发等未接
- 无本地 path 的纯 `TL_photo`（仅内存）发送未接
- 图片原图/缩略图分级、失败重试、上传进度 UI 未做
- 群相册 / 媒体浏览页未接
- 未合 main；需真机网关验收后再合
