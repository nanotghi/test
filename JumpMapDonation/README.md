# JumpMapDonation

치지직 후원이 들어오면 점프맵 방해 효과를 서버에 있는 **모든 플레이어에게 똑같이** 적용하는 플러그인입니다.
치지직에서 후원을 받는 방법은 두 가지입니다.

- **치지직 직접 연동** (SSAPI 없이, 이 플러그인만으로) — 아래 "치지직 직접 연동"
- **SSAPI-Minecraft 연동** — 아래 "SSAPI 연동 (선택)"

## 후원 항목 (가격 설정용 key)
| 항목 | key | 설명 |
|---|---|---|
| 즉사 | `instant-death` | 즉시 사망 |
| 디버프 | `debuff` | 아래 6종 중 하나를 **랜덤**으로 뽑아 전원에게 같은 디버프 |
| 밀치기 | `knockback` | 바라보는 반대 방향으로 밀어냄 |
| 태초 | `reset` | 점프맵 시작 지점으로 텔레포트 |
| 디버프 제거 | `debuff-remove` | 나쁜 포션 효과·구속·제자리 걸음 예약·조작키 반전·진행 중인 불운의 1분까지 **모든 디버프 삭제** (화염저항/느린낙하 등 좋은 효과는 유지) |
| 아이템 지급 | `item-give` | 아래 5종 중 **랜덤 1종** 지급 (전원 동일): 낚시대(내구도 1), 화염저항 물약, 느린낙하 물약, 엔더진주, 네더라이트 갑옷 한 세트(내구도 1, 빈 칸은 바로 착용) |
| 제자리 걸음 | `walk-in-place` | 후원받은 순간의 위치를 기억했다가 3~30초 랜덤 뒤에 그 위치로 텔레포트 |
| 불운의 1분 | `bad-luck-minute` | 10초 간격 6회, 매번 (디버프 6종 + 밀치기) 중 랜덤 적용. 전원이 같은 순서로 받음 |

디버프 랜덤 후보(6종): 체력 1칸 제거, 구속, 독, 실명, 배고픔 1칸 제거, 조작키 반전.
`config.yml` 의 `settings.debuffs` 에서 후보를 true/false 로 켜고 끌 수 있습니다.

## 서버 전체 적용
`config.yml` 의 `scope` 로 정합니다.
- `mode: ALL` (기본): 후원 1건이 오면 접속 중인 **모든 플레이어**에게 같은 효과. 디버프는 한 번만 뽑아서 전원이 같은 디버프를 받습니다.
- `mode: TARGET`: 한 명에게만 (치지직은 `target-players`, SSAPI 는 명령어의 플레이어).
- `exclude-players`: 항상 제외할 닉네임 (운영자 등), `skip-spectators`: 관전 모드 제외.

## 빌드 (jar 만들기)
GitHub 에 올리면 `.github/workflows/build.yml` 이 자동으로 빌드합니다. Actions 탭에서 `JumpMapDonation-jar` 를 받으세요.
직접 빌드하려면 JDK 17 + Gradle 에서 `gradle build`.
서버 `plugins/` 폴더에는 `JumpMapDonation-1.0.0.jar` 를 넣으세요 (이름에 `-plain` 이 **없는** 것).
Paper API 버전은 `build.gradle` 에서 서버 버전에 맞게 조정하세요.

## 치지직 직접 연동 (SSAPI 없이)
마인크래프트 서버를 스트리머 본인 PC에서 실행하는 경우를 기준으로 합니다.

1. **앱 등록**: 치지직 개발자 센터에서 애플리케이션을 만듭니다.
   - 앱 ID/이름에 `chzzk`, `치지직`, `naver`, `네이버` 는 쓸 수 없습니다.
   - 로그인 리디렉션 URL: `http://localhost:8080/callback`
   - 권한(API Scopes): **후원 조회**
   - 발급된 Client ID / Client Secret 을 메모합니다.
2. **설정**: `plugins/JumpMapDonation/config.yml` 의 `chzzk` 항목을 채웁니다.
   ```yaml
   chzzk:
     enabled: true
     client-id: "발급받은 ID"
     client-secret: "발급받은 Secret"   # 비밀번호와 같습니다. 남에게 보여주지 마세요.
     redirect-uri: "http://localhost:8080/callback"   # 개발자 센터에 등록한 것과 똑같이
   ```
3. 서버에서 `/jmchzzk reload` 를 실행합니다.
4. **로그인(최초 1회)**: `/jmchzzk login` → 나온 주소를 **이 PC의 브라우저**에서 열어 스트리머 계정으로 로그인하고 권한을 허용합니다.
   마인크래프트에 "치지직 로그인 완료" 가 뜨면 끝입니다. 이후에는 서버를 켤 때 자동으로 연결됩니다.
5. **확인**: `/jmchzzk status` (후원 수신 중이어야 함), `/jmchzzk test 1000` (후원이 온 것처럼 시험).

명령어: `/jmchzzk login | logout | start | stop | status | test <금액> [닉네임] | reload`

참고
- 로그인 정보는 `plugins/JumpMapDonation/chzzk-token.json` 에 저장됩니다. 이 파일도 남에게 주지 마세요.
- 연결이 끊기면 자동으로 새 세션을 받아 다시 연결합니다. 30일 넘게 접속하지 않으면 다시 `/jmchzzk login` 이 필요할 수 있습니다.
- `{amount}` 는 치즈 1개 = 1원 기준의 금액입니다. 가격 설정도 그 기준으로 하세요.

## SSAPI 연동 (선택)
SSAPI-Minecraft 의 `config.yml`:
```yaml
commands:
  donation:
    enabled: true
    format: "jumpmapdonate {player} {amount} {donator_name}"
```
이 경우 치지직 직접 연동은 꺼 두세요 (`chzzk.enabled: false`). 둘 다 켜면 후원 1건이 두 번 적용됩니다.

## 가격 관리 명령어
```
/jmprice list
/jmprice set <항목키> <가격>      예: /jmprice set debuff 1000
/jmprice mode <EXACT|THRESHOLD>
/jmprice spawn                    '태초' 위치를 현재 위치로 저장
/jmprice reload                   config.yml 다시 불러오기
```
권한: `jumpmapdonation.admin` (기본 OP).
- EXACT: 후원 금액이 항목 가격과 정확히 같을 때만 발동
- THRESHOLD: 후원 금액 이하 중 가장 비싼 항목 발동
- 항목끼리 가격이 같으면 먼저 정의된 항목만 발동되니 서로 다르게 설정하세요 (중복 시 콘솔에 경고).

## 참고
- '조작키 반전' 과 '밀치기' 는 서버에서 이동을 보정하는 방식이라 클라이언트 키 입력 자체를 바꾸지는 않습니다.
- 설치 후 점프맵 시작 지점에서 `/jmprice spawn` 을 실행해 '태초' 위치를 저장하세요.
