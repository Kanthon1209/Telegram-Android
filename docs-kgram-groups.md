# OpenIM 群聊适配（kgram #13）

## 已实现
- 会话列表解析 `sg_` / `g_` 群会话，映射为 TG 负 dialogId（`KgramGroupIds` 持久化）
- 建群：`MessagesController.createChat` → `KgramTgBridge.createGroupOpenIM` → `POST /im/group/create_group`（用户 token）
- 加群：`joinGroupOpenIM` → `/group/join_group`
- 群内文本收发：WSS `reqIdentifier=1003`（`OpenIMWebSocket.sendGroupTextMessage`，sessionType=3 + groupID）；实时靠 WS 2001
- 历史：`pull_msg_by_seq` 按 `sg_<groupID>` conversationID
- 单聊仍保持 friendVerify；群聊不走好友门闩，且不调用 import_friend / admin send_msg

## 本地验证
```bash
./kgram-auth-tests/run.sh
```

## 真机建议
1. 两账号互为好友后，新建群并邀请
2. 会话列表应出现群（负 id）
3. 群内互发文本，确认 WS 推送与历史分页

## 剩余缺口
- 群资料/成员管理 UI、退群踢人、群申请审批
- 群媒体消息
- 群已读回执精细化（当前群侧弱化 1:1 outbox）
- APK 未在本环境完整编包（需 Android SDK/NDK）
