# 隔离的单任务授权验证

在项目根目录运行 `python3 -I -B tests/coordination/check.py`。使用 build/ubuntu-tree-6 指向的已解包运行时。测试只在临时 HOME 加载 Cordis 插件，以合成模型运行，私有入口关闭。目录位于打包范围之外。

本地测试控制器只负责选定目标和依次提交基线、A、B。它在 A 提交前指定合成 Host 身份、会话、精确请求 ID。Host 侧插件通过真实 session/event 观察 turn/start 序号和 user/message.source.rpcId。二者匹配才签发一次短期随机授权，限定同一 Host 进程内的一个任务，默认 30 秒，最长 60 秒。进程退出、撤销或到期后失效。委派方只得到不含正文的状态与停止能力标记，不能查询会话目录、发送新请求、转交审批或复用配对身份。测试里的委派调用由同进程夹具模拟。未接 Codex 账号或开放传输端点。

停止始终关闭。已核对上游提交 22a53e17f6b4c38096bfa655da76c46f2f9887b3。packages/api/session-controller/src/types.ts 第 311 行只接收 sessionId，index.ts 第 334 行转交到 commands.ts 第 554–566 行，最终调用 agent.cancel。packages/core/agent-loop/src/agent.ts 第 189–198 行中止当前 phase 的 abort 控制器，第 416 行可能为下一轮替换控制器。当前调用没有任何任务或代次条件，keepInbox 只影响队列保留。ReZ 的普通配对入口也仅允许这里的 sessionId 形状。禁止从协作层降级调用该接口。

## 上游最小改动位置

1. 在 core/agent-loop/src/agent.ts 的 running phase（第 60 行）保存本次活动的唯一代次，在 turn/start 和录入用户请求时绑定已提交的唯一 rpcId（第 324、445–455 行）。同轮合并、重试、维护、替换和终止时撤销或更新此绑定。代次必须区分重新附着和重启。
2. 在 core/agent/src/runtime-types.ts 第 213 行附近声明独立的条件取消方法。由 Agent 在第 189–198 行实际中止处同步核对授权有效期、未撤销、活动身份、请求 ID、代次和控制器归属。匹配后立即中止捕获的该控制器，中间不得等待或调用可重入回调。失败直接拒绝。保留原普通会话 API。
3. 仅在受信 Host 内部调用该方法。若将来需要跨进程协议，再由 api/session-controller/src/{types,index,commands}.ts 另加受限操作，服务端从授权解析目标，禁止省略条件回落到普通 cancel。停止受理后仍以该代次的 turn/end 为准。

当前适配器只观察状态。夹具在 A 执行中、B 开始的事件边界和 B 接收请求后分别发起停止，验证均被拒绝且 A 的终态不串到 B。另验错误身份、跨会话、错误请求、换代、过期、撤销、越权动作和额外参数。过期测试使用注入的单调时钟精确到达截止时间。
