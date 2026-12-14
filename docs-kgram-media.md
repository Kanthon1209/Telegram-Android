# OpenIM 非文本消息（kgram #7）— 图片 + 语音 + 文件

基线谱系：`feat/android-openim-media`（图片）→ object URL / binary uplink → `feat/android-openim-voice`（语音）
→ connection-state → disable-multiaccount → **`feat/android-openim-file`（本分支，文件 105）**。

## 已实现
1. **图片 (102)** — 发送 / 接收 / 历史；`PictureElem`；`[图片]` 预览
2. **语音 (103)** — 发送 / 接收 / 历史；`SoundElem`；Telegram 语音气泡；`[语音]` 预览
3. **文件 (105)** — 发送 / 接收 / 历史；`FileElem`（sourceUrl / fileName / fileSize）；Telegram 文档气泡；`[文件]` 预览
   - 发送：本地 document path → `/object/initiate_form_data`（与图片/语音同路上传）→ WSS `1003` binary FileElem
   - 单聊仍 `friendVerify`；**不**走管理员代发 / `import_friend`
   - `pull_msg_by_seq` 与 WS 2001 接纳 105；非文本页不再因全是文件而误判拉完（空洞仍继续翻页）
4. **Feature policy**：`IMAGE` / `VOICE` / `FILE` 均已 wired；文档入口不再被 `blockedSend` 拦截

## 本地验证
```bash
./kgram-auth-tests/run.sh
```

## 缺口
- 视频(104)/合并转发等未接
- 无本地 path 的纯内存 document 发送未接
- 上传进度 UI / 失败重试未做
- 未合 main；需真机网关验收后再合
