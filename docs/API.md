# BB Cast Local Automation API / 本地自动化接口

BB Cast exposes a LAN HTTP API on `http://<TV-IP>:6688` (or `http://bbcast.local:6688`; falls back to `8866`, `8888`, `6666` if `6688` is busy). You can integrate it with **iOS Shortcuts**, **Home Assistant**, or local scripts without any cloud service.

BB Cast 在局域网提供 HTTP 接口，地址为 `http://<电视IP>:6688`（或 `http://bbcast.local:6688`；`6688` 被占用时自动顺延至 `8866`、`8888`、`6666`），可直接接入 **iOS 快捷指令**、**Home Assistant** 或本地脚本，全程不经过云端。

> **Security / 安全提示**：LAN traffic uses plain HTTP. Use only on a trusted home network. All mutating requests check `Host` (TV IP / `bbcast.local` / `localhost`) and browser `Origin` (non-browser tools like `curl`, Shortcuts, and Home Assistant do not send `Origin` and work out of the box).
> 局域网通信为明文 HTTP，仅建议在受信任家庭网络中使用。状态变更接口校验 `Host` 与浏览器 `Origin`（`curl`、快捷指令、Home Assistant 等原生客户端不带 `Origin` 头可直接调用）。

---

## 1. Authentication / 鉴权

Every `/api/*` endpoint (except `/api/pair*`) requires a device token obtained from pairing:

除 `/api/pair*` 外，所有 `/api/*` 接口均需携带已授权设备的令牌：

- **Header（推荐）**: `X-BB-Token: <token>`
- **Query parameter**: `?t=<token>` (useful for `GET` downloads / `<img>` / WebSocket)
- **Language header（可选）**: `X-BB-Lang: zh-CN | zh-TW | en | ja | ko`

### How to get a token / 获取令牌

1. **Recommended（推荐）**: Pair once in your browser on the TV's web page, then copy `localStorage.getItem('bbcast-token')` from DevTools (or read the `token` field from `GET /api/whoami`).
2. **One-shot pairing via QR key**:
   ```sh
   curl -s -X POST http://bbcast.local:6688/api/pair \
     -H 'Content-Type: application/json' \
     -d '{"key":"<pairing-key-from-tv-qr>","clientId":"home-assistant"}'
   # -> {"token":"..."}
   ```
   *(Each QR pairing key is single-use and rotates immediately after a successful pair / 二维码配对码一次性生效，成功换取令牌后自动轮换。)*

### Permissions / 设备权限

- Devices paired via QR default to `canInstall: true` (full control + APK push/install/uninstall/app management).
- Devices approved manually on TV default to `canInstall: false` (remote control, typing, app launch, URL open, sleep timer only).
- You can toggle each device's permission at any time in **TV Settings › Authorized devices / 电视设置 › 已授权设备**.

---

## 2. Endpoints / 常用接口

### Remote keys / 发送遥控按键

`POST /api/key?key=<KEY>`

Allowed `<KEY>` values (whitelist / 仅接受白名单值):

| Category / 分类 | Keys / 按键名 |
| :--- | :--- |
| Navigation / 方向与导航 | `UP`, `DOWN`, `LEFT`, `RIGHT`, `OK`, `BACK`, `HOME`, `MENU`, `SETTINGS` |
| Power & Volume / 待机与音量 | `POWER`, `VOL_UP`, `VOL_DOWN`, `MUTE` |
| Input / 输入控制 | `DEL`, `ENTER` |
| Media / 媒体控制 | `MEDIA_PREV`, `MEDIA_REW`, `MEDIA_PLAY_PAUSE`, `MEDIA_FF`, `MEDIA_NEXT` |

```sh
curl -s -X POST "http://bbcast.local:6688/api/key?key=HOME" \
  -H "X-BB-Token: $TOKEN"
# -> {"ok":true,"result":"..."}
```

### Remote text input / 远程输入文字

- `POST /api/text?composing=0` (raw UTF-8 text body — commits text into the focused TV input field / 直接上屏)
- `POST /api/text?composing=1` (live composing preview / 实时预览未上屏)
- `POST /api/text/clear` (clear TV input field / 清空输入框)

```sh
curl -s -X POST "http://bbcast.local:6688/api/text?composing=0" \
  -H "X-BB-Token: $TOKEN" \
  --data-raw "https://example.com/playlist.m3u"
```

### Open URL or download APK on TV / 发送链接到电视（打开网页或直链下载安装）

`POST /api/open-url`

- Regular `http://` / `https://` URLs open directly in the TV's browser or matching app.
- Direct package URLs (`.apk`, `.apk.1`, `.apks`, `.xapk`, `.apkm`) prompt for confirmation on the TV, download directly on the TV with ABI check, and install. *(Requires `canInstall: true`)*

```sh
curl -s -X POST "http://bbcast.local:6688/api/open-url" \
  -H "X-BB-Token: $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"url":"https://example.com"}'
```

### Installed apps / 已装应用控制

- `GET /api/apps` — list launchable apps (`pkg`, `name`, `version`, `size`, `system`, `self`)
- `POST /api/apps/{pkg}/open` — launch app / 打开应用
- `POST /api/apps/{pkg}/stop` — force-stop app (ADB Enhanced mode + `canInstall`) / 强行停止
- `POST /api/apps/{pkg}/clear` — clear app data (ADB Enhanced mode + `canInstall`, non-system only) / 清除数据
- `POST /api/apps/{pkg}/uninstall` — trigger system uninstall dialog (`canInstall`) / 调起卸载确认
- `GET /api/apps/{pkg}/export` — download installed `.apk` or split `.apks` bundle / 导出安装包

```sh
curl -s -X POST "http://bbcast.local:6688/api/apps/com.google.android.youtube.tv/open" \
  -H "X-BB-Token: $TOKEN"
```

### Sleep timer / 定时休眠

`POST /api/sleep`

- `minutes`: `1`–`720` sets a countdown that sends `POWER` when time is up; `0` cancels the timer.
- Supports query parameter `?minutes=30` or JSON body `{"minutes":30}`.

```sh
curl -s -X POST "http://bbcast.local:6688/api/sleep?minutes=30" \
  -H "X-BB-Token: $TOKEN"
# -> {"ok":true,"sleepAt":1798765432100,"result":"已设定 30 分钟后休眠"}
```

### Status & Screenshot / 状态与截屏

- `GET /api/whoami` — verify token & check `canInstall` permission
- `GET /api/state` — full JSON status (model, Android version, ABI, RAM, remote mode, self-check items)
- `GET /api/screenshot` — returns JPEG image of TV screen (Android 11+ with Accessibility enabled; rate-limited to ~1 req/s)
- `GET /api/files` — list saved files in `Download/BBCast/`

```sh
curl -s "http://bbcast.local:6688/api/screenshot" \
  -H "X-BB-Token: $TOKEN" -o tv.jpg
```

---

## 3. Recipes / 集成示例

### iOS Shortcuts / iOS 快捷指令

Example: **"TV Sleep in 30 min" / “电视 30 分钟后休眠”**

1. Add action **URL**: `http://bbcast.local:6688/api/sleep?minutes=30` (or use your TV's static LAN IP).
2. Add action **Get Contents of URL**:
   - **Method**: `POST`
   - **Headers**: `X-BB-Token` = `<your-device-token>`
3. Optional: add **Get Dictionary Value** (`result`) + **Show Notification** to confirm on your iPhone.

Example: **"Share URL to TV" / “把当前网页发到电视”**

1. Enable **Show in Share Sheet** (accepts URLs).
2. **Get Contents of URL** → `POST http://bbcast.local:6688/api/open-url`
   - Header: `X-BB-Token: <your-device-token>`
   - Request Body: JSON → `url` = `Shortcut Input`.

*(Tip: If you add the BB Cast web page to your Home Screen as a PWA on Android/Chrome, you can also use the system Share menu directly without Shortcuts!)*

### Home Assistant (`configuration.yaml`)

```yaml
rest_command:
  tv_key:
    url: "http://192.168.1.50:6688/api/key?key={{ key }}"
    method: POST
    headers:
      X-BB-Token: !secret bbcast_token

  tv_open_app:
    url: "http://192.168.1.50:6688/api/apps/{{ pkg }}/open"
    method: POST
    headers:
      X-BB-Token: !secret bbcast_token

  tv_sleep:
    url: "http://192.168.1.50:6688/api/sleep?minutes={{ minutes }}"
    method: POST
    headers:
      X-BB-Token: !secret bbcast_token

  tv_open_url:
    url: "http://192.168.1.50:6688/api/open-url"
    method: POST
    content_type: "application/json"
    headers:
      X-BB-Token: !secret bbcast_token
    payload: '{"url":"{{ url }}"}'
```

Then call in automations / scripts:

```yaml
action: rest_command.tv_sleep
data:
  minutes: 45
```
