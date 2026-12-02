# Nguồn các skill trong dự án

Skill được tải ngày 2026-12-02 (clone `--depth 1`). License gốc của từng repo nằm trong `.claude/skill-licenses/`.

| Skill (thư mục) | Repo nguồn | Đường dẫn trong repo | Commit |
| --- | --- | --- | --- |
| compose-component-design, compose-animations, compose-state-and-effects, kotlin-concurrency-and-flow, gradle-run, compose-performance, android-benchmark-comparison, compose-ui-testing-patterns | chrisbanes/skills | `skills/<tên>` | 07c5350cea4d15ff1398429a40af33d30db8904f |
| android-dev, android-data-layer, android-retrofit, modularization, coil-compose | rcosteira79/android-skills | `plugins/android-skills/skills/<tên>` | fa39ae26f224fac45b32280f66ac839ae57b4c64 |
| fastapi-templates | wshobson/agents | `plugins/api-scaffolding/skills/fastapi-templates` | c96b5f6552dba32e4492307493ee613581430715 |
| openapi-spec-generation | wshobson/agents | `plugins/documentation-generation/skills/openapi-spec-generation` | c96b5f6552dba32e4492307493ee613581430715 |
| postgresql-table-design | wshobson/agents | `plugins/database-design/skills/postgresql-table-design` | c96b5f6552dba32e4492307493ee613581430715 |
| database-migration | wshobson/agents | `plugins/framework-migration/skills/database-migration` | c96b5f6552dba32e4492307493ee613581430715 |
| auth-implementation-patterns | wshobson/agents | `plugins/developer-essentials/skills/auth-implementation-patterns` | c96b5f6552dba32e4492307493ee613581430715 |
| security-guidance | OWASP/secure-agent-playbook | `plugins/code-security-skills/skills/security-guidance` (+ `data/` thay cho symlink `references`) | 65d4efd2cd0b081d52101e9708792b944e4ddebb |
| mobile-security-* (10 skill) | almasumdev/awesome-mobile-security-agent-skills | `.github/skills/<nhóm>/<tên>` | d29a1f8efad4728fa512711f5cc6bd1e472be5bf |
| docker-compose-patterns, docker-build-strategies | docker/skills | `skills/<tên>` | 19943770ff36bcc38582d7df221e9c3679072705 |
| ui-ux-pro-max | nextlevelbuilder/ui-ux-pro-max-skill | `.claude/skills/ui-ux-pro-max` | a242a3ed43da69dd0bcf265f54a6082111ec1988 |
| brainstorming, writing-plans, test-driven-development, systematic-debugging, requesting-code-review, verification-before-completion | obra/superpowers | `skills/<tên>` | 22f0b463e7a5e579904dd6211a520321035526f7 |

## Ghi chú
- Link `postgresql-table-design` và `database-migration` trong `skill.md` trỏ tới skills.sh; đường dẫn thật trong repo nằm ở bảng trên.
- Mobile security: chỉ lấy 10 skill liên quan Android (token-storage, tls-pinning, mitm-prevention, api-abuse-protection, root-jailbreak-detection, code-obfuscation, keystore-keychain, secure-storage, mobile-owasp-masvs, secrets-management) và làm phẳng tên thành `mobile-security-<tên>` vì Claude Code chỉ nhận `.claude/skills/<tên>/SKILL.md`.
- 6 custom skill tự xây dựng cho đề tài: `secure-qr-ticketing`, `wallet-transaction`, `booking-and-queue`, `secure-authentication`, `park-business-rules`, `security-integration-testing`.
