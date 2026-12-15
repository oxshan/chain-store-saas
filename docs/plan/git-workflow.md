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

## 并行开发：先合"共享契约"
- 派出多个并行功能前，架构师先找出它们共同依赖、但 `main` 里还没有的东西：跨模块 `api` 接口与 DTO、错误码、共用表、前端 token 等，做成一个小 PR **先合进 main**。
- 各功能都从这个 main 拉分支，只引用、不重复定义；不在两个分支里各写一份再靠合并解决。
- 公共代码的归属：通用基础设施和通用错误码（`10xxxx`）放 `backend/common`；业务错误码、业务 DTO 跟着所属模块的 `api` 包走，不往 `common` 里堆。
- 前端：`admin-web` 与 `mall-h5` 真出现重复（请求层、接口类型）时，再用 pnpm workspace 抽共享包。

## 可中断、可续做（额度用完或会话中断时不丢进度）
1. **勤提交、早推送**：每完成一个可验证的小步骤（例如一张表 + 它的 Mapper + 测试、一个接口 + 测试、一个页面）就提交并推送到远程分支；开工后尽早开**草稿 PR**。最坏情况只丢最后一个小步骤。中间提交可以是 WIP，合并时会 squash。
2. **PR 描述维护进度清单**：草稿 PR 描述顶部保留一节「进度」，用勾选框列出本 PR 的步骤，标明已完成 / 进行中 / 未开始，并写「下一步」一行；每次推送时同步更新。任何人（包括换了一个工作者）接手时只看这一节就能继续。

```markdown
## 进度
- [x] 迁移：prd_category、prd_product、prd_sku
- [x] 分类接口 + 测试
- [ ] 商品接口 + 测试（进行中：保存 SKU 的校验）
- [ ] 后台商品列表页
下一步：补完 SKU 校验的测试，然后做商品列表页。
```

