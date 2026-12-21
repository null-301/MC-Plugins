# 소스 빌드와 검증

일반 설치는 [README](README.md)를 참고하세요. 저장소의 `dist`에는 Paper와 JDK를 제외한 세 플러그인의 설치본이 있습니다.

## 빌드

JDK 25, PowerShell 7, 한 번 실행한 Paper 26.3 서버의 `libraries` 폴더가 필요합니다. 아래 예시는 저장소 루트에서 실행합니다. 경로에는 기존 서버가 있는 폴더를 지정합니다.

```powershell
./build.ps1 -Paper ./server
```

JDK를 별도로 지정할 때는 `-Jdk 'C:\Java\jdk-25'`를 추가합니다. `javac`와 `jar`는 JDK의 `bin`에서 찾습니다. 서버가 설치된 폴더는 참조만 합니다. 빌드는 `dist`를 갱신하며 서버를 재시작하거나 플러그인을 자동 교체하지 않습니다.

- `src`와 `resources`는 TailChase, `survival`은 RealNames입니다.
- `voice/src`와 `voice/resources`, `voice/web`을 합쳐 FriendsVoice를 빌드합니다.
- `test/RingTest.java`에서 2·4·5·6·7·8인 1,500판의 포획과 네 가지 공격 옵션, 하단 색을 확인합니다.
- `voice/test/RoomTest.java`에서 거리, 권한, 동의, 철회, 통화와 방송, 세션 만료 및 프록시 주소 제한을 검사합니다.

## 별도 Paper에서 동작 확인

Windows, Python 3, Node.js, Playwright, Chrome, OpenSSL이 필요합니다. `java`와 `openssl`은 PATH에서 찾을 수 있어야 합니다. `VOICE_CHROME`, `VOICE_OPENSSL`, `VOICE_PLAYWRIGHT` 환경 변수로 각 경로를 변경할 수 있습니다. 테스트에 사용되는 서버는 `paper.jar`와 본인이 동의한 `eula.txt`, `libraries`, `versions`, `cache`가 있어야 합니다.

```powershell
npm install --no-save --no-package-lock playwright
$env:TEST_PAPER=(Resolve-Path ./server).Path
python voice/test/fixture.py chase --tls --lobby-test
```

다른 터미널에서 서버 로그 `build/voice-test/boot.log`의 `Done`을 확인한 후 순서대로 실행합니다.

```powershell
node test/lobby.cjs
node voice/test/browser.cjs --tls
node test/settings.cjs
Add-Content build/voice-test/input.txt 'stop'
```

야생은 첫 터미널에서 `python voice/test/fixture.py survival --tls`로 시작하고 브라우저 테스트와 종료 명령만 사용합니다. 테스트 서버는 합성 계정을 사용하는 로컬 전용 환경입니다. 게임 25589, 웹 18787, TLS 19443을 외부에 열지 마세요. 테스트는 임시 인증서와 브라우저 내부의 가상 도메인, 합성 마이크를 사용합니다. 실제 운영 도메인·로그인 없이 검증할 수 있습니다.

## 설치본 교체

콘솔에서 `stop`으로 저장·종료하고 서버를 백업합니다. 기존 설정과 `state.yml`을 보존하고 필요한 JAR만 교체하세요. 이전 버전의 `team-attack: true`는 `LEADER`, `false`는 `NONE`으로 읽습니다. `member-attack`을 지정하면 이 값이 우선합니다. 이전 `egg-amplifier: 0`은 새 효과별 단계 1과 같습니다. 음성의 기존 고정 주소 설정은 [bind·proxy 설정](voice/README.md)으로 옮기세요.
