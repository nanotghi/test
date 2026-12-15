# JumpMapDonation — 인수인계 문서 (다른 Claude용)

작성: 2026-12-12. 이 문서는 지금까지의 작업 최종 상태를 다른 Claude 세션이 바로 이어받을 수 있게 정리한 것입니다.
사용자는 한국어 사용자이며(Asia/Seoul), 코딩 비전문가에 가깝습니다. 설명은 한국어로, 단계별로, 파일 이름/붙여 넣을 코드까지 구체적으로 주세요.

## 1. 프로젝트 한 줄 요약
치지직(Chzzk) 후원으로 마인크래프트 "방해 점프맵"에 효과를 거는 Paper 플러그인 `JumpMapDonation`.
후원이 오면 **서버에 접속한 모든 플레이어에게 같은 효과**가 걸립니다. 스트리머 5명이 각자 방송하며, 서버는 사용자 PC에서 돌립니다(ngrok 사용). 서버 버전 **Minecraft 26.3**.

## 2. 기준 코드 (중요)
- 최종 산출물은 **사용자가 직접 수정한 `JumpMapDonation-modified.zip`을 기준**으로 룰렛/HUD/반전 개선을 얹은 것입니다. 처음부터 만든 버전(`JumpMapDonation.zip`)과 다릅니다. 이어서 작업할 때는 `JumpMapDonation-roulette.zip`이 최신입니다.
- 빌드: Gradle + shadow, **사용자 기존 설정 유지** (Java 17, `paper-api 1.20.4 compileOnly`, shadow 8.1.1, `io.socket:socket.io-client:1.0.1`). GitHub Actions로 빌드, **`-plain`이 없는 jar**를 서버에 넣습니다. 사용자의 저장소는 `nanotghi/test`이고 프로젝트는 `JumpMapDonation/` 하위 폴더에 있습니다.
- 26.x 관련 API 호환은 **리플렉션으로 처리**해서 빌드 API를 올리지 않았습니다(아래 5번).
- 이 샌드박스에는 Paper API/네트워크가 없어서 **Paper에 대해 컴파일/실행 테스트를 하지 못했습니다.** 문법 검사(javac, 심볼 오류 제외)와 리소스팩 생성만 검증했습니다.

## 3. 후원 항목과 가격 (사용자 config 기준, `match-mode: EXACT`)
| 항목 | key | 가격 | 동작 |
|---|---|---|---|
| 즉사 | instant-death | 20000 | 체력 0 |
| 디버프 | debuff | 5000 | 켜진 디버프 6종 중 랜덤 1개(한 번만 뽑아 전원 동일) — **룰렛은 이 항목에만** |
| 밀치기 | knockback | 3000 | 뒤로 밀기 |
| 태초 | reset | 300000 | 점프맵 시작 지점(`settings.reset`)으로 텔레포트 |
| 디버프 제거 | debuff-remove | 5500 | 포션/구속/반전 해제(+설정 시 잃은 칸 복구) |
| 아이템 지급 | item-give | 10000 | 낚시대(내구도1)/화염저항/느린낙하 물약/엔더진주 중 1종 |
| 불운의 1분 | bad-luck-minute | 50000 | 10초 간격 6회, 디버프+밀치기 중 랜덤(회차별로 미리 뽑아 전원 동일). **룰렛 없음** |
| 제자리 걸음 | walk-in-place | 30000 | 받은 위치 기억, 3~30초 랜덤 뒤 그 위치로 텔레포트 |
디버프 6종: 체력 1칸 제거(HEALTH_DOWN), 구속(BIND), 독, 실명, 배고픔 1칸 제거, 조작키 반전. 체력/배고픔 칸 삭제는 `permanent-loss.duration-seconds: 60` 뒤 복구(칸마다), `min-hearts/min-hunger-shanks: 1`.
연대 사망(`settings.shared-death.enabled`): 한 명 죽으면 나머지도 사망. `scope.mode: ALL`, `broadcast-message: false`.

## 4. 치지직 연동 (SSAPI 없이 직접)
- 공식 Open API: OAuth(authorization_code/refresh_token, refresh는 1회용·회전), 세션 `GET /open/v1/sessions/auth`, Socket.IO 2.x(socket.io-client 1.0.1), `POST /open/v1/sessions/events/subscribe/donation?sessionKey=`. 스코프 "후원 조회" 필수(없으면 403).
- 멀티 계정 허브(`ChzzkHub`): 스트리머별 로그인 토큰을 `plugins/JumpMapDonation/chzzk/`에 저장. 서버 PC는 `/jmchzzk login`(로컬 콜백 `http://localhost:8080/callback`), 다른 PC 스트리머는 `/jmchzzk logincode`(주소 붙여넣기). 5명 모두 동작해야 하며 사용자 말로는 "다른 사람 연동도 이제 됨". 토큰 30일 만료.
- SSAPI 경로 `/jumpmapdonate <player> <amount> <name>`도 남아 있음. **보안 이슈: 이 명령어에 권한 제한이 없어 일반 플레이어가 직접 입력해 효과를 발동할 수 있음.** 사용자에게 권한(`jumpmapdonation.admin`) 추가를 제안했고 **아직 답/적용 안 됨**.
- OP는 후원 수신 자체에는 불필요. `/jmchzzk ...`, `/jmprice`, `/jmrestore`만 `jumpmapdonation.admin`(기본 OP).

## 5. 이번에 추가한 기능
### 5-1. 디버프 룰렛 (리소스팩 HUD)
- 디버프 후원 시 대상 전원 화면 위쪽 박스 안에서 이름이 **한 줄씩 위로 돌다 감속해 결과에서 멈추고, 그 순간 효과가 적용**됨. 대기열 처리. 켜진 디버프가 1개뿐이면 룰렛 없이 즉시 적용.
- 리소스팩 적용된 플레이어: 보스바 이름에 글리프 이미지 표시(`HudRoulette`). 미적용자: 기존 타이틀 룰렛(`RouletteAnimator`).
- 플레이어별 위치 `/jmhud 왼쪽|가운데|오른쪽`, `margin <px>`, `gui <가로폭>`(1920÷GUI배율 3=640), `test`, `pack`. 설정은 `hud-settings.yml`. `/jmhud`는 팩 적용 여부도 표시. 권한 `jumpmapdonation.hud`(기본 모두).
- 글리프 규칙(플러그인 `HudRoulette`와 `tools/generate_pack.py`가 반드시 일치): `U+E000+f` 스크롤 프레임(24장, f=오프셋/4), `U+E100+i` 고정 라벨(즉사,밀치기,태초,디버프 제거 — 현재 코드에서는 `/jmhud test`만 사용), `U+E200+b` 폭 2^b 공백. 폰트 id `jumpmapdonation:roulette`. 행 높이 16, 스텝 4, 박스 192x24, 가운데 줄 시작 y=4, 박스 advance 193.
- **교훈**: 글꼴 글리프 이미지는 256x256 글꼴 텍스처에 들어가야 해서 **가로 256px 초과 시 조용히 "빈 네모(missing glyph)"로 표시**됨(로그 오류 없음). 현재 이미지는 240x30(height=24로 표시). 이미지 크기를 키우면 안 됨.
- 팩: `resourcepack/JumpMapDonationPack.zip`, **SHA-1 `93fcc5ade53570ed13420c74c4222877af7d7de0`**, pack.mcmeta `min_format 75 / max_format 99`(26.3 리소스팩 버전 ≈97.1). 보스바 막대 스프라이트(`boss_bar/white_*`)를 투명 처리 → **서버의 모든 보스바가 안 보임**. 호스팅: `https://raw.githubusercontent.com/nanotghi/test/main/JumpMapDonation/resourcepack/JumpMapDonationPack.zip`(공개 저장소). 팩을 바꾸면 sha1도 바꿔야 함. 재생성: `python3 tools/generate_pack.py --top 6`(Pillow, 한글 글꼴 필요).
- 서버 `config.yml`에 `hud:`/`roulette:` 블록이 있어야 함(플러그인은 기존 config를 덮어쓰지 않음). `hud.resource-pack.url/sha1`, `assume-loaded`, `default-position: LEFT`, `margin: 8`, `gui-width: 640`.
- 팩 적용 확인은 `PlayerResourcePackStatusEvent`(SUCCESSFULLY_LOADED)의 메모리 집합 기반. 서버 재시작/재접속 시 초기화되므로 `/jmhud pack` 필요할 수 있음.

### 5-2. 조작키 반전 개선 (`settings.reverse-controls`)
- `mode: SMOOTH`(신규, 기본) / `LEGACY`(이동 변위 뒤집기, 앞으로 가려는 힘 때문에 끊김). SMOOTH: 걷기 속도 0 + 매 틱 `Player#getCurrentInput()`(리플렉션, Paper 1.21.3+)으로 키를 읽어 반대 방향 속도(`smooth.walk/sprint/sneak-speed` 0.216/0.28/0.065)를 직접 부여, 수직 속도는 직전 틱 높이 변화로 추정. 지원 안 되면 자동 LEGACY.
- `swap-jump-sneak: true`: 점프력 속성(`jump_strength`, 레지스트리 리플렉션)을 0으로 → 스페이스는 웅크리기(느린 이동+웅크린 자세), Shift는 점프(땅에서 vy=0.42, 10틱 쿨다운). 종료/제거/퇴장/비정상 종료 시 걷기 속도·점프력 복구(접속 시 `fixLeftoverSpeed`).
- **실서버 미검증**: 끊김 정도, 점프 느낌, 공중에서 입력 없을 때 가로 속도가 0이 되는 점 등은 사용자 테스트 후 조정 필요.

## 6. 현재 열려 있는 문제 / 다음 할 일
1. **실제 5000원(디버프) 후원에서 박스 룰렛이 안 뜸** (`/jmhud test`는 정상 표시됨). 사용자가 최신 진단 버전을 받았음(`RouletteAnimator`가 룰렛 시작 시 서버 로그에 `룰렛 시작(결과: …) - HUD 박스: n명 / 타이틀: 이름[hud.enabled=…, 팩적용확인=…, assume-loaded=…]` 출력). **사용자의 서버 로그 줄/증상(아무것도 안 뜨는지, 가운데 타이틀이 뜨는지) 회신을 기다리는 중.** 유력 가설: 팩 적용 확인 집합이 비어 있어 타이틀로 대체되었거나, 서버 config에 새 블록이 없음.
2. `/jumpmapdonate` 권한 추가 여부 미결정(위 4번).
3. 사용자 서버 `config.yml`에 `mode: SMOOTH`, `roulette`, `hud` 블록을 직접 추가했는지 확인 필요(안 하면 LEGACY, 팩 미전송).
4. GitHub 저장소의 팩 zip을 새 파일(SHA-1 `93fc…`)로 교체했는지, 로컬 `resourcepacks`에 넣은 옛 `JumpMapDonationPack.zip`과 겹치지 않는지 확인.
5. SMOOTH 반전/점프-웅크리기 교체의 실제 체감 조정, `plugin.yml`의 `api-version`은 사용자 기존값 유지(변경 안 함).

## 7. 파일 구조 (최신 zip `JumpMapDonation-roulette.zip`)
`src/main/java/com/jumpmap/donation/` — `JumpMapDonationPlugin`, `DonationItem`(8종), `DebuffType`, `PriceManager`, `EffectManager`(Plan, 디버프/아이템/불운/제자리걸음/반전 SMOOTH), `PermanentLossManager`, `PlayerStateListener`(이동 반전 LEGACY, 연대 사망, 접속/퇴장 처리), `DonationHandler`(대상 필터링, 룰렛 연동 `applyNow`), `RouletteAnimator`, `HudRoulette`, `HudSettings`; `commands/` — `DonationCommand`, `PriceAdminCommand`, `ChzzkCommand`, `RestoreCommand`, `HudCommand`; `chzzk/` — API, 허브, 토큰, 소켓, OAuth 콜백 서버 등. `tools/generate_pack.py`, `resourcepack/`, `README.md`(사용법), 이 문서.

## 8. 작업 방식 메모
- 사용자에게는 파일(zip)로 전달하고, GitHub 웹 업로드 → Actions 빌드 → jar 교체 흐름으로 씁니다. 업로드 경로/폴더 때문에 빌드가 실패한 적이 있어(루트에 `settings.gradle` 필요, 워크플로는 자동 탐지) 폴더 위치를 항상 확인하세요.
- 사용자가 스크린샷/로그를 주면 그것을 근거로 진단하세요(클라이언트 로그는 `%appdata%\.minecraft\logs\latest.log`, 서버 로그는 서버 폴더).
- 확인하지 못한 것은 확인하지 못했다고 말하고, 가격/동작을 임의로 바꾸지 마세요(사용자 config 값이 정본).
