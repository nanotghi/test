로아 주간 레이드 체크 — 윈도우 프로그램

[exe 만들기 — 둘 중 하나]
A) GitHub에서 자동으로 (파이썬 설치 필요 없음)
   1. GitHub에서 새 저장소를 만들고, 이 폴더의 파일을 모두 올립니다 (.github 폴더 포함)
   2. 저장소의 Actions 탭 → "Build LoaRaidChecker.exe" 가 끝날 때까지 2~3분 기다립니다
   3. 완료된 실행 기록을 눌러 아래 Artifacts의 LoaRaidChecker를 내려받고 압축을 풉니다
B) 파이썬이 있는 PC에서: exe로_만들기.bat 더블클릭 → dist\LoaRaidChecker.exe

[사용법]
1. LoaRaidChecker.exe 더블클릭 → 검은 창이 뜨고 체크 화면이 브라우저로 열립니다
2. 처음 한 번: 설정에서 API 키·대표 캐릭터를 넣고 "저장하고 불러오기"
3. OBS 브라우저 소스 URL에 http://localhost:7780/overlay  (로컬 파일 체크 해제)
4. 체크 화면에서 레이드를 체크하면 방송 화면에 1초 안에 반영됩니다
※ 방송 중에는 검은 창을 닫지 마세요. 닫으면 오버레이가 멈춥니다.
※ 마지막 방송 화면 상태는 exe 옆의 loa_overlay_state.json에 저장됩니다.
