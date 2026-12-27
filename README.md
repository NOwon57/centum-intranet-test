# centum-intranet-test

센텀 법무사 사무소 **시험 서버 배포본**입니다. Cloudflare가 이 브랜치(main)를 저절로 가져가 폴더마다 다른 주소에서 보여 줍니다.

| 폴더 | 주소 | 내용 |
|---|---|---|
| `home/` | https://test.centumlaw.kr | 홈페이지. 로그인 창과 인트라넷 코드가 없음 |
| `my/` | https://test-my.centumlaw.kr | 의뢰인 진행 조회 |
| `office/` | https://test-office.centumlaw.kr | 인트라넷(직원 전용) |

폴더마다 `index.html`(화면) · `img/`(그림) · `robots.txt`(검색 엔진에 안 나오게) · `_headers`(보안 머리말)가 있고, 조회와 인트라넷에는 `wrangler.jsonc`(Cloudflare 설정) · `sw.js`(비공개 파일을 받아 주는 서비스 워커) · `pdfjs/`(PDF 미리보기)가 더 있습니다. 홈페이지의 Cloudflare 설정은 맨 위에 있습니다.
맨 위의 `index.html`은 예전 주소(GitHub Pages)로 온 사람을 새 주소로 넘겨 주는 안내 화면입니다.

여기 파일은 직접 고치지 않습니다. 원본과 배포 도구는 **비공개 저장소 `NOwon57/centum-intranet`**에 있고, 그 안의 `deploy/publish.sh`로 만든 결과만 여기에 올립니다.

시험용 서버입니다. 실제 의뢰인 자료는 넣지 마세요.
