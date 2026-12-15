# Git 开发流程

> 适用于所有开发者（主人、软件工程师 bot、worker）。

## 分支
| 分支 | 用途 | 规则 |
|---|---|---|
| `main` | 随时可部署的主干 | 只能通过 PR 合并；不直接推送（文档类小改动除外） |
| `feature/<名字>` | 一个功能一个分支，名字与 backlog / issue 一致，如 `feature/product-catalog` | 从最新 `main` 拉出；完成后 PR 合回 `main` |
| `fix/<简述>` | 修 bug | 同上 |
| `docs/<简述>` | 较大的文档改动 | 同上 |

开发中定期把 `main` 合入（或 rebase）自己的分支，避免最后冲突。

## Issue → 分支 → PR
1. 每个功能对应一个 issue（标题 `F<n> 名称（feature/<名字>）`），里程碑 `v1 第一期`。
2. 标签：`design-ready` = 设计已细化可开工；`blocked` = 依赖未合并；`backend` / `frontend` 表示涉及端。
3. 开工：从 `main` 拉分支，提交草稿 PR（Draft），描述里写 `Closes #<issue>`。
4. 完成：转为 Ready for review；CI 全绿后由架构师审查，提意见由开发者修改。
5. 合并：主人合并，使用 **Squash and merge**，合并后删除分支；issue 随 PR 自动关闭。

## 提交信息
[Conventional Commits](https://www.conventionalcommits.org/)：`<type>(<模块>): <说明>`。
- type：`feat` / `fix` / `refactor` / `test` / `docs` / `chore` / `ci`
- 模块：`platform`、`auth`、`store`、`mall`、`product`、`inventory`、`order`、`fulfillment`、`payment`、`member`、`marketing`、`common`、`admin-web`、`mall-h5`、`mock`
- 例：`feat(product): distribute HQ products to branches`

## PR 要求
- 一个 PR 只做一个功能；体量过大（> 2000 行非生成代码）拆成多个 PR。
- 必须包含：Flyway 迁移（如有表变更）、单元测试与集成测试（含商户隔离测试）、对应页面、接口变更同步到 OpenAPI。
- 改动与 `docs/` 中已定的设计不一致时，先在 issue 里说明并得到架构师确认，同一个 PR 里同步更新文档。

## 数据库迁移
- Flyway 脚本放 `backend/app/src/main/resources/db/migration`，命名 `V<yyyyMMddHHmm>__<模块>_<说明>.sql`（按时间戳避免并行分支冲突）。
- 已合并的迁移脚本**不可修改**，只能新增。

## 原型
- 原型在 Cape 里画，用 `scripts/sync-design.sh` 单向同步到 `design/cape/`，清单见 `design/README.md`。
- 原型改动单独开 `design/<说明>` 分支提 PR；不要在 `design/cape/` 里手改文件。
