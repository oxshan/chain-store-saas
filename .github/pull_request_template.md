## 关联
Closes #

## 进度
<!-- 草稿期间维护：勾选框列出步骤，写清下一步；见 docs/plan/git-workflow.md「可中断、可续做」 -->
- [ ] 
下一步：

## 改动
-

## 自查
- [ ] 符合 docs/architecture 下的接口规范与数据模型；有偏离已在 issue 中确认并同步更新文档
- [ ] 有表变更时附 Flyway 迁移（时间戳命名，未修改已合并脚本）
- [ ] 单元测试 + 集成测试通过，含商户隔离测试
- [ ] 对应的后台 / H5 页面已完成，对照 Cape 原型
- [ ] 遵守 CONVENTIONS.md：包结构分层、命名（XxxReqDTO / XxxRspDTO 等）、条件查询写 Mapper XML、Service 不拼查询条件、一个类一个文件
- [ ] 模块边界：只依赖其他模块的 api 包，只读写本模块前缀的表

## 截图
