# JumpMapDonation

SSAPI-Minecraft와 연동해서, 후원 금액에 따라 점프맵 방해 효과를 발동시키는 플러그인입니다.

## 항목 (가격 설정용 key)
- 즉사 `instant-death`
- 디버프 `debuff` — 발동할 때마다 아래 7종 중 하나가 **랜덤**으로 적용
  (체력 1칸 제거 / 구속 / 독 / 실명 / 배고픔 1칸 제거 / 조작키 반전 / 밀치기)
  `config.yml` 의 `settings.debuffs` 에서 각 디버프를 true/false 로 켜고 끌 수 있습니다.
- 태초 `reset` — 점프맵 시작 지점으로 텔레포트
- 디버프 제거 `debuff-remove`

## 빌드 (jar 만들기)
JDK 17 + Gradle 이 있으면: `gradle build` → `build/libs/JumpMapDonation-1.0.0.jar`
GitHub에 올리면 `.github/workflows/build.yml` 이 자동으로 빌드해서 Actions 탭에서 jar를 받을 수 있습니다.
jar를 서버 `plugins/` 폴더에 넣으세요. Paper API 버전은 build.gradle 에서 서버 버전에 맞게 조정하세요.

## SSAPI-Minecraft 연동
SSAPI config.yml:
```yaml
commands:
  donation:
    enabled: true
    format: "jumpmapdonate {player} {amount} {donator_name}"
```

## 명령어
```
/jmprice list
/jmprice set <항목키> <가격>      예: /jmprice set debuff 1000
/jmprice mode <EXACT|THRESHOLD>
/jmprice spawn                    '태초' 위치를 현재 위치로 저장 (권한: jumpmapdonation.admin)
/jmprice reload                   config.yml 다시 불러오기
```

## 참고
- '조작키 반전'과 '밀치기'는 서버에서 이동을 보정하는 방식이라 클라이언트 키 입력 자체를 바꾸지는 않습니다.
- 설치 후 반드시 점프맵 시작 지점에서 `/jmprice spawn` 을 실행하세요.

## 가격 설정 주의
EXACT 모드에서 두 항목의 가격이 같으면 먼저 정의된 항목만 발동됩니다. 가격은 항목끼리 서로 다르게 설정하세요 (중복 시 서버 콘솔에 경고가 출력됩니다).
