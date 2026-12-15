# JumpMapDonation

치지직 후원이 들어오면 점프맵 방해 효과를 서버에 있는 **모든 플레이어에게 똑같이** 적용하는 플러그인입니다.
스트리머 여러 명(각자 자기 방송)의 후원을 한 서버에서 받을 수 있습니다.

## 후원 항목 (가격 설정용 key)
| 항목 | key | 설명 |
|---|---|---|
| 즉사 | `instant-death` | 즉시 사망 |
| 디버프 | `debuff` | 아래 6종 중 하나를 **랜덤**으로 뽑아 전원에게 같은 디버프 |
| 밀치기 | `knockback` | 바라보는 반대 방향으로 밀어냄 |
| 태초 | `reset` | 점프맵 시작 지점으로 텔레포트 |
| 디버프 제거 | `debuff-remove` | 포션 효과, 구속, 조작키 반전 해제 |
| 아이템 지급 | `item-give` | 낚시대(내구도 1) / 화염저항 물약 / 느린낙하 물약 / 엔더진주 중 랜덤 1종을 전원에게 지급 (인벤토리가 가득 차면 발밑에 떨어짐) |
| 불운의 1분 | `bad-luck-minute` | 10초 간격 6회(첫 회 즉시), 켜져 있는 디버프 + 밀치기 중 랜덤. 회차별 효과는 미리 한 번만 뽑아 전원이 같은 순서로 받음 |
| 제자리 걸음 | `walk-in-place` | 받은 위치를 기억했다가 3~30초 랜덤 뒤 그 위치로 텔레포트 |

디버프 랜덤 후보(6종)
- **체력 1칸 삭제**: 최대 체력이 하트 1칸(2) 줄어듭니다. `settings.permanent-loss.duration-seconds`(기본 60초) 뒤에 칸마다 자동으로 돌아옵니다. 죽어도, 재접속·재시작해도 시간은 계속 흐릅니다. `0` 으로 두면 예전처럼 영구 삭제입니다.
- **배고픔 1칸 삭제**: 마인크래프트는 배고픔 칸 수를 바꿀 수 없어서, 배고픔 수치의 상한을 2씩 낮춥니다 (오른쪽 칸이 빈 모양). 체력과 똑같이 시간이 지나면 돌아옵니다.
- **구속**: 일정 시간 제자리에 묶임 (시야는 돌릴 수 있음)
- **독**, **실명**
- **조작키 반전**: 일정 시간 동안 플레이어가 누른 방향의 반대로 이동합니다 (W=뒤, A=오른쪽, 점프 중 공중 이동도 반대). 구속과 달리 움직일 수는 있습니다.

`config.yml` 의 `settings.debuffs` 에서 후보를 true/false 로 켜고 끌 수 있습니다.

### 삭제된 칸 복구
- 시간이 지나면 자동 복구됩니다. 바로 되돌리려면 **`/jmrestore all`** (또는 `/jmrestore <플레이어>`)로 복구합니다. 접속 중이 아닌 사람은 다음 접속 때 복구됩니다.
- `settings.permanent-loss.restore-on-debuff-remove: true` 로 바꾸면 '디버프 제거' 후원도 삭제된 칸을 복구합니다.
- `min-hearts`, `min-hunger-shanks` 로 최소 남길 칸 수를 정합니다 (기본 1칸).

## 연대 사망
`settings.shared-death.enabled: true` 면 접속 중인 사람 중 **한 명이라도 죽으면 나머지도 같이 죽습니다.** `scope.exclude-players` 에 있는 사람과 관전 모드 플레이어는 죽이지도, 죽이는 쪽에도 들지 않습니다. 끄려면 `false`.

## 서버 전체 적용
`config.yml` 의 `scope` 로 정합니다.
- `mode: ALL` (기본): 후원 1건이 오면 접속 중인 **모든 플레이어**에게 같은 효과. 디버프도 한 번만 뽑아 전원이 같은 디버프를 받습니다.
- `mode: TARGET`: 한 명에게만.
- `exclude-players`: 항상 제외할 닉네임(운영자 등), `skip-spectators`: 관전 모드 제외.

## 빌드 (jar 만들기)
GitHub 에 올리면 `.github/workflows/build.yml` 이 자동으로 빌드합니다. Actions 탭에서 `JumpMapDonation-jar` 를 받으세요.
서버 `plugins/` 폴더에는 `JumpMapDonation-1.0.0.jar` 를 넣으세요 (이름에 `-plain` 이 **없는** 것).
Paper API 버전은 `build.gradle` 에서 서버 버전에 맞게 조정하세요.

## 치지직 직접 연동 (SSAPI 없이, 스트리머 여러 명)
마인크래프트 서버를 한 PC에서 실행하는 경우를 기준으로 합니다.

### 1. 앱 등록 (한 번)
치지직 개발자 센터에서 애플리케이션을 만듭니다.
- 앱 ID/이름에 `chzzk`, `치지직`, `naver`, `네이버` 는 쓸 수 없습니다.
- 로그인 리디렉션 URL: `http://localhost:8080/callback`
- **API Scopes: "후원 조회" 반드시 체크** (빠뜨리면 아래 403 오류가 납니다)
- Client ID / Client Secret 을 메모합니다.

### 2. 설정
`plugins/JumpMapDonation/config.yml`
```yaml
chzzk:
  enabled: true
  client-id: "발급받은 ID"
  client-secret: "발급받은 Secret"   # 비밀번호와 같습니다. 남에게 보여주지 마세요.
  redirect-uri: "http://localhost:8080/callback"
```
적용: `/jmchzzk reload`

### 3. 스트리머마다 로그인 (각자 1회)
`/jmchzzk login 철수` → 나온 주소를 브라우저에서 열어 **그 스트리머의 치지직 계정**으로 로그인하고 **후원 조회 권한을 허용**합니다.
- 서버 PC의 브라우저에서 로그인하면 자동으로 끝납니다 ("치지직 로그인 완료").
- **다른 PC에서 로그인하는 스트리머**: 주소를 그 사람에게 보내서 로그인하게 합니다. 로그인 후 페이지가 안 열려도(localhost 연결 실패) 괜찮으니, **주소창의 주소를 전부 복사**해서 보내달라고 하세요. 서버에서
  `/jmchzzk logincode 철수 <복사한 주소>` 를 실행하면 끝납니다. (로그인 주소는 15분 안에 쓰세요. 로그인 요청은 한 명씩 차례로 진행하세요.)
- 이름(`철수`)은 자유롭게 정할 수 있고(한글/영문/숫자/_/-, 20자 이하) 방송 메시지에 표시됩니다.

### 4. 확인
- `/jmchzzk status` : 계정별로 "후원 수신 중" 인지 확인
- `/jmchzzk test 1000` : 후원이 온 것처럼 효과 시험 (치지직과 무관)
- 다른 계정으로 소액 후원해서 실제로 걸리는지 확인

명령어: `/jmchzzk login <이름> | logincode <이름> <주소> | logout <이름> | start [이름] | stop [이름] | status | test <금액> [닉네임] | reload`

### 문제 해결
- **`HTTP 403 ... 후원 조회 스코프가 필요합니다`**: 로그인한 계정이 후원 조회 권한을 받지 못한 것입니다.
  개발자 센터 앱의 API Scopes 에 "후원 조회"를 켜고 저장 → `/jmchzzk logout <이름>` → `/jmchzzk login <이름>` 으로 다시 로그인하면서 권한 허용.
  (권한은 로그인할 때 정해지므로, 설정을 바꾼 뒤에는 반드시 다시 로그인해야 합니다.)
- **리디렉션 오류**: 개발자 센터에 등록한 URL 과 `chzzk.redirect-uri` 가 한 글자라도 다르면 안 됩니다.
- **"포트 사용 중"**: 8080 을 다른 프로그램이 쓰는 경우입니다. 이때도 `logincode` 방식으로 로그인할 수 있습니다.
- **스트리머마다 앱을 따로 만들어야 하는 경우**(다른 사람 계정으로 로그인이 안 될 때): `config.yml` 의 `chzzk.accounts` 에 이름별로 `client-id` / `client-secret` 을 적으세요.

로그인 정보는 `plugins/JumpMapDonation/chzzk/` 폴더에 계정별로 저장됩니다. 이 폴더와 `client-secret` 은 남에게 주지 마세요.
이전 버전(계정 하나)의 로그인 정보는 계정 이름 `기본` 으로 자동 이전됩니다.

## SSAPI 연동 (선택)
SSAPI-Minecraft 의 `config.yml`:
```yaml
commands:
  donation:
    enabled: true
    format: "jumpmapdonate {player} {amount} {donator_name}"
```
치지직 직접 연동과 **동시에 켜면 후원 1건이 두 번 적용**되니 하나만 쓰세요.

## 가격 관리 명령어
```
/jmprice list
/jmprice set <항목키> <가격>      예: /jmprice set debuff 1000
/jmprice mode <EXACT|THRESHOLD>
/jmprice spawn                    '태초' 위치를 현재 위치로 저장
/jmprice reload                   config.yml 다시 불러오기
/jmrestore <all|플레이어>          영구 삭제된 체력/배고픔 칸 복구
```
권한: `jumpmapdonation.admin` (기본 OP).
- EXACT: 후원 금액이 항목 가격과 정확히 같을 때만 발동 / THRESHOLD: 후원 금액 이하 중 가장 비싼 항목
- 항목끼리 가격이 같으면 먼저 정의된 항목만 발동되니 서로 다르게 설정하세요 (중복 시 콘솔에 경고).

## 참고
- 설치 후 점프맵 시작 지점에서 `/jmprice spawn` 을 실행해 '태초' 위치를 저장하세요.
- 조작키 반전은 서버가 이동 방향을 뒤집어 주는 방식이라, 핑이 높으면 화면이 조금 끌리듯(래버밴딩) 보일 수 있습니다. 반대쪽이 벽이면 제자리에 멈춥니다.

## 디버프 룰렛 (리소스팩)

'디버프' 후원이 오면 대상 전원 화면에서 박스 안의 이름이 한 줄씩 위로 돌다가 결과에서 멈추고, 그 순간 효과가 적용됩니다. 불운의 1분 등 다른 항목은 룰렛 없이 바로 적용됩니다.

1. `resourcepack/JumpMapDonationPack.zip` 을 GitHub 릴리스 등 직접 다운로드 주소로 올립니다.
2. `config.yml` 의 `hud.resource-pack.url` / `sha1`(`JumpMapDonationPack.zip.sha1` 값)을 채웁니다.
3. 팩을 거부/실패한 사람은 타이틀 룰렛이 나옵니다. 각자 `/jmhud 왼쪽|가운데|오른쪽`, `margin`, `gui`, `test` 로 위치 조정.
4. 박스 그림/글꼴/세로 위치는 `tools/generate_pack.py` 로 다시 만듭니다. (이 팩은 보스바 막대를 투명하게 만듭니다.)

## 조작키 반전 모드

`settings.reverse-controls.mode` 로 고릅니다.
- `SMOOTH`: 걷기 속도를 0 으로 만들고 누른 키(W/A/S/D)를 읽어 반대 방향 속도를 직접 줍니다. 앞으로 가려는 힘이 없어서 더 부드럽습니다. Paper 1.21.3 이상 필요(자동 감지, 안 되면 LEGACY 로 동작).
- `LEGACY`: 이동 변위를 서버가 뒤집는 예전 방식.
`swap-jump-sneak: true` 이면 SMOOTH 반전 중 스페이스는 웅크리기(느린 이동), Shift 는 점프로 바뀝니다. 가장자리 보호 같은 웅크리기 고유 기능과, Shift 를 눌렀을 때 화면이 낮아지는 동작은 클라이언트가 처리해서 바꿀 수 없습니다.
SMOOTH 에서 속도가 안 맞으면 `smooth.walk-speed / sprint-speed / sneak-speed` 를 조절하세요.

## 밀치기만 개인 적용
`settings.knockback.personal: true` 이면 밀치기 후원은 서버 전체가 아니라 **후원받은 스트리머 본인**만 밀칩니다.
치지직 로그인 이름과 마인크래프트 닉네임이 다르면 `settings.knockback.streamer-map` 에 `로그인이름: 마크닉네임` 으로 적습니다.
스트리머가 접속 중이 아니면 효과는 적용되지 않습니다. (불운의 1분 속 밀치기는 기존대로 전원)
