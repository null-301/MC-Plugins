# FriendsVoice 설치와 사용

**한 명당 브라우저 탭 하나**만 있으면 됩니다. 참가자는 별도 모드를 설치할 필요가 없습니다. 1920×1080 이상 가로 모니터의 데스크톱 Chrome을 기준으로 만들었습니다. 서버 플러그인 하나가 웹 화면과 음성 중계를 함께 제공합니다.

[전체 설치](../README.md) · [서버 설정 예시](resources/config.yml) · [플러그인 JAR](../dist/FriendsVoice.jar)

[입장 화면](preview/entry.png) · [기본 화면](preview/dashboard.png) · [관리자 선택](preview/admin.png) · [청취 알림](preview/consent.png) · [통화 화면](preview/call.png)

## 1. 웹 주소 준비

본인이 관리하는 전용 주소를 준비하세요. 아래 `voice.example.org`는 예시입니다. 다른 사이트가 쓰는 웹 포트나 DNS 레코드를 덮어쓰지 마세요.

```text
마크 게임      ── TCP 25565 ────────▶ Paper
웹과 마이크    ── HTTPS/WSS 443 ────▶ 웹 프록시 ── HTTP/WS 8787 ──▶ FriendsVoice
```

1. 전용 호스트의 A 레코드를 웹 프록시가 있는 공인 IPv4로 연결합니다. IPv6로도 웹 프록시가 연결되는 경우에만 AAAA를 추가합니다.
2. 공유기를 쓴다면 게임은 TCP 25565를 게임 서버로, 웹은 TCP 80·443을 웹 프록시로 연결합니다. 이미 웹 서버가 있다면 그 장비에 음성 전용 호스트만 추가하세요. **TCP 8787은 인터넷에 개방하지 마세요.** 별도 음성 UDP는 필요 없습니다.
3. 설치 중 도메인을 입력했으면 `server/Caddyfile`이 생성됩니다. 같은 PC에서 [Caddy](https://caddyserver.com/docs/quick-starts/reverse-proxy)를 실행할 경우 다음 명령으로 웹 프록시를 켜고 계속 실행합니다. 자동 인증서 발급에는 도메인의 도달 가능 여부를 확인하는 절차가 있습니다.

   ```powershell
   caddy run --config server/Caddyfile --adapter caddyfile
   ```

4. 기존 Paper에 수동 설치할 때는 서버를 끄고 `FriendsVoice.jar`를 `plugins`에 넣습니다. `plugins/FriendsVoice/config.yml`에 아래 내용을 넣습니다. `origin`은 브라우저 주소와 같아야 하며 마지막에 `/`를 붙이지 않습니다.

```yaml
origin: https://voice.example.org
port: 8787
bind: 127.0.0.1
proxy: 127.0.0.1
roles:
  listen: []
  broadcast: []
  call: []
```

인터넷 운영은 Paper `online-mode=true`와 HTTPS가 필요합니다. 기본 HTTP 예시는 Paper도 `server-ip=127.0.0.1`로 한정한 로컬 개발용입니다. 기존 OpenAudioMc와 명령어가 겹쳐 함께 사용할 수 없습니다. 이전 JAR은 서버를 끈 뒤 별도 보관하세요. 이전 설정을 남긴다면 `options.voicechat-radius: 50`과 `options.voicechat-moderation-support: false`가 필요합니다. 새 설치에는 OpenAudioMc가 필요 없습니다.

### 이미 nginx가 있는 경우

유효한 인증서가 등록된 **음성 도메인 전용** HTTPS server 블록 안에 다음 위치 설정을 넣습니다. 이 예시는 같은 PC 기준입니다. 별도 Caddy는 필요 없습니다.

```nginx
location / {
    proxy_pass http://127.0.0.1:8787;
    proxy_http_version 1.1;
    proxy_set_header Host $http_host;
    proxy_set_header Origin $http_origin;
    proxy_set_header Upgrade $http_upgrade;
    proxy_set_header Connection "upgrade";
    proxy_buffering off;
    proxy_read_timeout 90s;
    access_log off;
}
```

[nginx의 WebSocket 안내](https://nginx.org/en/docs/http/websocket.html)도 참고하세요. 프록시와 마크가 서로 다른 PC라면 `bind`에 게임 서버의 사설 IPv4, `proxy`에 실제로 연결해 오는 웹 프록시의 사설 IPv4를 씁니다. `proxy_pass`에도 게임 서버의 사설 주소를 사용하세요. 두 주소는 고정해 두세요. 프록시에서 중계기까지는 암호화되지 않으므로 신뢰하는 내부망에서만 사용하세요. 연결은 실제 TCP 주소로 제한합니다.

## 2. 참가자가 할 일

1. 게임에서 `/audio` 또는 `/음성`을 입력하고 **음성 채팅 열기**를 누릅니다. 본인 링크는 60초 안에 1회만 쓸 수 있습니다. 주소나 화면을 공유하지 마세요. 링크를 다시 발급하면 기존 연결이 종료됩니다.
2. **이번 접속 동안 관리자 원거리 청취 허용**은 선택 사항입니다. 기본은 꺼짐입니다. 선택하지 않아도 **마이크를 끄고 입장**으로 근거리 대화를 들을 수 있습니다.
3. **마이크 켜기**를 누르고 마이크 권한을 허용합니다. 같은 차원에서 높이 차이를 포함해 50블록 이내의 사람끼리 들립니다. 50블록에서는 들리고 51블록에서는 들리지 않습니다.
4. **마이크 끄기**는 송신을 멈춥니다. **모두 음소거**는 듣기와 송신을 끄고 통화도 종료합니다. 듣기를 다시 켜도 마이크는 꺼져 있습니다.

원거리 청취에 동의하면 관리자가 이번 연결 동안 추가 승인 없이 이름을 선택해 들을 수 있습니다. 실제 전달 중에는 관리자 이름이 패널과 탭에 표시됩니다. **동의 철회**로 원거리 전달을 중단할 수 있으며 일반 근거리 대화는 유지됩니다. 마이크를 껐다 켜면 동의는 남아도 관리자가 다시 선택해야 합니다. 퇴장·재접속 시 동의는 초기화됩니다. 서버에서 녹음하지 않습니다.

## 3. 관리자 권한

아래 세 목록은 독립적입니다. 실제 정품 UUID를 따옴표로 감싸 `listen: ['관리자-UUID']`처럼 입력하고 서버를 재시작합니다. 비워 두면 OP에게도 자동 부여되지 않습니다. 별도 권한 관리 플러그인도 사용할 수 있습니다.

| 목록 | 권한 | 사용법 |
|---|---|---|
| `listen` | `friendsvoice.listen` | 허용하고 마이크를 켠 참가자 이름을 눌러 한 명만 청취합니다. 이름을 바꾸면 대상이 전환됩니다. 관리자 마이크는 꺼지고 다른 근거리 대화는 차단됩니다. |
| `broadcast` | `friendsvoice.broadcast` | 마이크를 켠 뒤 전체 방송을 시작합니다. 듣기를 끈 참가자와 1:1 통화자는 제외됩니다. 종료하면 마이크가 꺼집니다. |
| `call` | `friendsvoice.call` | 이름으로 초대합니다. 상대는 발신자 이름을 확인하고 30초 안에 수락하거나 거절합니다. 둘 다 마이크를 직접 켭니다. 종료하면 둘 다 마이크가 꺼집니다. |

1:1 통화는 일반 대화, 방송, 관리자 청취와 분리됩니다. 이미 수신된 소리는 되돌릴 수 없습니다. 서버는 철회 처리 시점부터 원거리 전달을 차단하고 관리자 브라우저는 해당 재생 대기분을 제거합니다.

## 4. 문제 해결

| 증상 | 확인할 항목 |
|---|---|
| 사이트에 안내만 보임 | 게임에서 새 개인 링크를 받아 엽니다. |
| 마이크 버튼이 동작하지 않음 | HTTPS 인증서, 브라우저의 사이트별 마이크 권한, OS 입력 장치를 확인합니다. |
| 502 오류 | Paper 로그의 `Voice ready`와 설정의 `bind`, `proxy`, 포트를 확인합니다. |
| 입장 직후 종료 | `/ws` 업그레이드, Host·Origin, 사용한 링크의 만료 여부와 게임 접속 상태를 확인합니다. |
| 소리가 끊김 | 브라우저 탭 절전과 서버 업로드를 확인합니다. PCM16 16kHz 모노로 송신자 한 명에서 수신자 한 명까지 초당 약 256kbit가 필요합니다. |
