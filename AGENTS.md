# Logseq (fork)

## Mục đích
Logseq desktop/web/mobile (ClojureScript). Fork `datphanhuu99/logseq`: giữ chuẩn upstream.

## Stack
ClojureScript (shadow-cljs), Electron, Babashka (`bb`), pnpm, Tailwind, Capacitor (mobile).

## Build/test
- `bb dev:lint-and-test` lint + unit test; một test: `bb dev:test -v <ns/test>`
- E2E app: `cd clj-e2e && bb test`; E2E CLI: `bb -f cli-e2e/bb.edn test --skip-build`. Nếu chỉ nói "e2e" phải hỏi rõ loại.
- CLJS test: không biên dịch lại nếu source chưa đổi.

## Chạy để test UI/UX
- Web/dev: `pnpm install && pnpm watch` rồi mở `http://localhost:3001`
- Electron: `pnpm electron-watch`, rồi `pnpm dev-electron-app`
- Chụp màn hình: Playwright chromium headless trên URL web (xem `clj-e2e/`).

## Bản đồ
- `src/main/`: code chính (frontend, logseq.*); `src/electron/`: Electron; `src/resources/dicts/en.edn`: i18n
- `src/test/`, `clj-e2e/`, `cli-e2e/`: test
- `deps/`: thư viện con (db, graph-parser, db-sync...; migration D1 ở `deps/db-sync/worker/migrations/`)
- `cli/`, `sidecar/`: CLI và sidecar; `libs/`: plugin SDK
- `docs/agent-guide/`: hướng dẫn kiến trúc; `.agents/skills/`: skill của repo; `prompts/review.md`

## Bỏ qua khi đọc
`dist/`, `node_modules/`, `.clj-kondo/`, `.carve/`, `.batty/`, `static/`, `public/`; không đụng `logseq-merge`, `logseq-prod`, `logseq-ui`.

## Quy tắc code
- Fail-fast, không thêm lớp tương thích/giá trị mặc định che lỗi; một đường code.
- Keyword map dùng `-`, định nghĩa qua `logseq.common.defkeywords/defkeyword`; thuộc tính mới vào `built-in-properties`; tránh tạo class/property mới.
- Tránh shadow var, tránh `js/Buffer` trong code trình duyệt.
- Xoá property trong migration: thêm vào `logseq.db-sync.tx-sanitize/migration-deleted-attrs`.
- i18n: bắt buộc đọc `.agents/skills/logseq-i18n/SKILL.md` khi đổi text UI; chạy `bb lang:validate-translations`, `bb lang:lint-hardcoded`.
- Khi sửa file, đọc `AGENTS.md` trong thư mục con (ưu tiên hơn gốc).
- Spec: `spec-dev-tool --help`.

## Commit/PR
Ngắn, dạng mệnh lệnh (`fix: ...`, `enhance(rtc): ...`); không ghi tên agent ("Codex"...) trong commit/PR/nhánh.

## Lệch chuẩn
Theo upstream, không theo chuẩn commit tiếng Việt của managerProject.

## Sync server tự host
URL máy chủ logseq-sync điền sẵn trong Settings: đặt env `LOGSEQ_LOCAL_SYNC_URL` (vd. `https://<host>.<tailnet>.ts.net`) lúc build/watch (`LOGSEQ_LOCAL_SYNC_URL=... pnpm watch`). Không đặt thì ô trống, nhập tay trong Settings. Không commit hostname thật.
